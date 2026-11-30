// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.template;

import static com.microsoft.typespec.http.client.generator.core.util.ClientModelUtil.includePropertyInConstructor;

import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import com.microsoft.typespec.http.client.generator.core.implementation.ClientModelPropertiesManager;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModel;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModelProperty;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.IType;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.IterableType;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaBlock;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaClass;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaIfBlock;
import com.microsoft.typespec.http.client.generator.core.util.ClientModelUtil;
import io.clientcore.core.utils.CoreUtils;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Shared property plan and read/return support for the JSON and XML model writers. */
abstract class ModelSerializationWriter {
    final ClientModelPropertiesManager propertiesManager;
    final ClientModel model;
    final JavaSettings settings;
    final Consumer<JavaClass> addGeneratedAnnotation;
    final boolean isJsonMergePatchModel;

    ModelSerializationWriter(ClientModelPropertiesManager propertiesManager) {
        this.propertiesManager = propertiesManager;
        this.model = propertiesManager.getModel();
        this.settings = propertiesManager.getSettings();
        this.addGeneratedAnnotation = Templates.getModelTemplate()::addGeneratedAnnotation;
        this.isJsonMergePatchModel = ClientModelUtil.isJsonMergePatchModel(model, settings);
    }

    /**
     * Gets the additionalProperty model property from this model or its superclass.
     *
     * @return the additionalProperty model property from this model or its superclass.
     */
    ClientModelProperty getAdditionalPropertiesPropertyInModelOrFromSuper() {
        return propertiesManager.getAdditionalProperties() != null
            ? propertiesManager.getAdditionalProperties()
            : propertiesManager.getSuperAdditionalPropertiesProperty();
    }

    /**
     * Initializes the local variables needed to maintain what has been deserialized.
     *
     * @param methodBlock The method handling deserialization.
     */
    void initializeLocalVariables(JavaBlock methodBlock, boolean isXml) {
        if (propertiesManager.hasConstructorArguments()) {
            if (isXml) {
                // XML only needs to initialize the XML element properties. XML attribute properties are initialized
                // with
                // their XML value.
                propertiesManager
                    .forEachSuperXmlElement(element -> initializeLocalVariable(methodBlock, element, true, true));
                propertiesManager
                    .forEachXmlElement(element -> initializeLocalVariable(methodBlock, element, false, true));
            } else {
                propertiesManager.forEachSuperRequiredProperty(property -> {
                    if (property.isConstant()) {
                        // Constants are never deserialized.
                        return;
                    }
                    initializeLocalVariable(methodBlock, property, true);
                });
                propertiesManager
                    .forEachSuperSetterProperty(property -> initializeLocalVariable(methodBlock, property, true));
                propertiesManager.forEachRequiredProperty(property -> {
                    if (property.isConstant()) {
                        // Constants are never deserialized.
                        return;
                    }
                    initializeLocalVariable(methodBlock, property, false);
                });
                propertiesManager
                    .forEachSetterProperty(property -> initializeLocalVariable(methodBlock, property, false));
            }
        } else {
            methodBlock.line(model.getName() + " " + propertiesManager.getDeserializedModelName() + " = new "
                + model.getName() + "();");
        }

        ClientModelProperty additionalProperty = getAdditionalPropertiesPropertyInModelOrFromSuper();
        if (additionalProperty != null) {
            initializeLocalVariable(methodBlock, additionalProperty, false);
        }
    }

    private void initializeLocalVariable(JavaBlock methodBlock, ClientModelProperty property, boolean fromSuper) {
        initializeLocalVariable(methodBlock, property, fromSuper, false);
    }

    private void initializeLocalVariable(JavaBlock methodBlock, ClientModelProperty property, boolean fromSuper,
        boolean isXml) {
        if (includePropertyInConstructor(property, settings) && !settings.isDisableRequiredJsonAnnotation()) {
            // Required properties need an additional boolean variable to indicate they've been found.
            methodBlock.line("boolean " + property.getName() + "Found = false;");
        }

        // Always instantiate the local variable.
        // If the property is part of the constructor or set by a setter method from the super class, initialize the
        // local variable with the client type. Otherwise, initialize as the wire type to prevent multiple
        // conversions
        // between wire and client types.
        IType type = getDeserializationType(property, fromSuper);
        String defaultValue
            = property.isPolymorphicDiscriminator() ? property.getDefaultValue() : type.defaultValueExpression();
        // Constructor-based XML deserialization appends unwrapped elements to locals, not initialized fields.
        // Optional lists have no lazy null check, and should remain empty when no matching elements occur.
        if (isXml && !property.isRequired() && !property.isXmlWrapper() && type instanceof IterableType) {
            defaultValue = "new ArrayList<>()";
        }
        methodBlock.line(type + " " + property.getName() + " = " + defaultValue + ";");
    }

    IType getDeserializationType(ClientModelProperty property, boolean fromSuper) {
        return includePropertyInConstructor(property, settings) || (fromSuper && useInheritedPropertySetter(property))
            ? property.getClientType()
            : property.getWireType();
    }

    boolean useInheritedPropertySetter(ClientModelProperty property) {
        return (!ClientModelUtil.readOnlyNotInCtor(model, property, settings) && !property.getClientFlatten())
            || model.isAllPolymorphicModelsInSamePackage();
    }

    /**
     * Adds the while loop that handles reading the JSON object until it is fully consumed.
     *
     * @param methodBlock The method handling deserialization.
     * @param initializeFieldNameVariable Whether the {@code fieldNameVariableName} variable needs to be
     * initialized. If this is a nested while loop the variable doesn't need to be initialized.
     * @param isXml Whether the reader while loop is for XML reading.
     * @param whileBlock The consumer that adds deserialization logic into the while loop.
     */
    void addReaderWhileLoop(JavaBlock methodBlock, boolean initializeFieldNameVariable, boolean isXml,
        Consumer<JavaBlock> whileBlock) {
        addReaderWhileLoop("reader", methodBlock, initializeFieldNameVariable, isXml, whileBlock);
    }

    /**
     * Adds the while loop that handles reading the JSON object until it is fully consumed.
     *
     * @param readerVariableName The name of the local reader variable.
     * @param methodBlock The method handling deserialization.
     * @param initializeFieldNameVariable Whether the {@code fieldNameVariableName} variable needs to be
     * initialized. If this is a nested while loop the variable doesn't need to be initialized.
     * @param isXml Whether the reader while loop is for XML reading.
     * @param whileBlock The consumer that adds deserialization logic into the while loop.
     */
    void addReaderWhileLoop(String readerVariableName, JavaBlock methodBlock, boolean initializeFieldNameVariable,
        boolean isXml, Consumer<JavaBlock> whileBlock) {
        String whileCheck = isXml
            ? readerVariableName + ".nextElement() != XmlToken.END_ELEMENT"
            : readerVariableName + ".nextToken() != JsonToken.END_OBJECT";
        String fieldNameVariableName = isXml
            ? propertiesManager.getXmlReaderNameVariableName()
            : propertiesManager.getJsonReaderFieldNameVariableName();

        methodBlock.block("while (" + whileCheck + ")", whileAction -> {
            String fieldNameInitialization = "";
            if (initializeFieldNameVariable) {
                fieldNameInitialization = isXml ? "QName" : "String";
            }

            methodBlock.line("%s %s = %s.get%sName();", fieldNameInitialization, fieldNameVariableName,
                readerVariableName, isXml ? "Element" : "Field");

            if (!isXml) {
                methodBlock.line(readerVariableName + ".nextToken();");
            }
            methodBlock.line("");

            whileBlock.accept(methodBlock);
        });
    }

    /**
     * Handles validating that all required properties have been found and creating the return type.
     * <p>
     * Properties are split into two concepts, required and optional properties, and those concepts are split into
     * an additional two groups, properties declared by super types and by the model type.
     *
     * @param methodBlock The method handling deserialization.
     */
    void handleReadReturn(JavaBlock methodBlock) {
        StringBuilder constructorArgs = new StringBuilder();

        propertiesManager
            .forEachSuperConstructorProperty(arg -> addConstructorParameter(constructorArgs, arg.getName()));
        propertiesManager.forEachConstructorProperty(arg -> addConstructorParameter(constructorArgs, arg.getName()));

        // If there are required properties of any type we must check that all required fields were found.
        if (propertiesManager.hasRequiredProperties()) {
            StringBuilder ifStatementBuilder = new StringBuilder();
            propertiesManager.forEachSuperRequiredProperty(property -> addRequiredCheck(ifStatementBuilder, property));
            propertiesManager.forEachRequiredProperty(property -> addRequiredCheck(ifStatementBuilder, property));

            if (ifStatementBuilder.length() > 0) {
                methodBlock.ifBlock(ifStatementBuilder.toString(),
                    ifAction -> createObjectAndReturn(methodBlock, constructorArgs.toString()));

                if (propertiesManager.getRequiredPropertiesCount() == 1) {
                    StringBuilder stringBuilder = new StringBuilder();
                    propertiesManager
                        .forEachSuperRequiredProperty(property -> stringBuilder.append(property.getSerializedName()));
                    propertiesManager
                        .forEachRequiredProperty(property -> stringBuilder.append(property.getSerializedName()));
                    methodBlock
                        .line("throw new IllegalStateException(\"Missing required property: " + stringBuilder + "\");");
                } else {
                    methodBlock.line("List<String> missingProperties = new ArrayList<>();");
                    propertiesManager
                        .forEachSuperRequiredProperty(property -> addFoundValidationIfCheck(methodBlock, property));
                    propertiesManager
                        .forEachRequiredProperty(property -> addFoundValidationIfCheck(methodBlock, property));

                    methodBlock.line();
                    methodBlock.line(
                        "throw new IllegalStateException(\"Missing required property/properties: \" + String.join(\", \", missingProperties));");
                }
            } else {
                createObjectAndReturn(methodBlock, constructorArgs.toString());
            }
        } else {
            createObjectAndReturn(methodBlock, constructorArgs.toString());
        }
    }

    private void createObjectAndReturn(JavaBlock methodBlock, String constructorArgs) {
        if (propertiesManager.hasConstructorArguments()) {
            if (propertiesManager.getSetterPropertiesCount() == 0
                && propertiesManager.getReadOnlyPropertiesCount() == 0
                && propertiesManager.getAdditionalProperties() == null
                && propertiesManager.getSuperAdditionalPropertiesProperty() == null) {
                methodBlock.methodReturn("new " + model.getName() + "(" + constructorArgs + ")");
                return;
            }

            methodBlock.line(model.getName() + " " + propertiesManager.getDeserializedModelName() + " = new "
                + model.getName() + "(" + constructorArgs + ");");

            BiConsumer<ClientModelProperty, Boolean> handleSettingDeserializedValue = (property,
                fromSuper) -> handleSettingDeserializedValue(methodBlock, property, property.getName(), fromSuper);

            propertiesManager
                .forEachSuperReadOnlyProperty(property -> handleSettingDeserializedValue.accept(property, true));
            propertiesManager
                .forEachSuperSetterProperty(property -> handleSettingDeserializedValue.accept(property, true));
            propertiesManager
                .forEachReadOnlyProperty(property -> handleSettingDeserializedValue.accept(property, false));
            propertiesManager.forEachSetterProperty(property -> handleSettingDeserializedValue.accept(property, false));
        }

        if (propertiesManager.getAdditionalProperties() != null) {
            handleSettingDeserializedValue(methodBlock, propertiesManager.getAdditionalProperties(),
                propertiesManager.getAdditionalProperties().getName(), false);
        } else if (propertiesManager.getSuperAdditionalPropertiesProperty() != null) {
            handleSettingDeserializedValue(methodBlock, propertiesManager.getSuperAdditionalPropertiesProperty(),
                propertiesManager.getSuperAdditionalPropertiesProperty().getName(), true);
        }

        methodBlock.line();
        methodBlock.methodReturn(propertiesManager.getDeserializedModelName());
    }

    private static void addConstructorParameter(StringBuilder constructor, String parameterName) {
        if (constructor.length() > 0) {
            constructor.append(", ");
        }

        constructor.append(parameterName);
    }

    private void addRequiredCheck(StringBuilder ifCheck, ClientModelProperty property) {
        // XML attributes and text don't need checks.
        if (property.isXmlAttribute() || property.isXmlText() || !includePropertyInConstructor(property, settings)) {
            return;
        }

        // Constants are ignored during deserialization.
        if (property.isConstant()) {
            return;
        }

        // Required properties aren't being validated for being found.
        if (settings.isDisableRequiredJsonAnnotation()) {
            return;
        }

        if (ifCheck.length() > 0) {
            ifCheck.append(" && ");
        }

        ifCheck.append(property.getName()).append("Found");
    }

    private void addFoundValidationIfCheck(JavaBlock methodBlock, ClientModelProperty property) {
        // XML attributes and text don't need checks.
        if (property.isXmlAttribute() || property.isXmlText() || !includePropertyInConstructor(property, settings)) {
            return;
        }

        // Constants are ignored during deserialization.
        if (property.isConstant()) {
            return;
        }

        // Required properties aren't being validated for being found.
        if (settings.isDisableRequiredJsonAnnotation()) {
            return;
        }

        methodBlock.ifBlock("!" + property.getName() + "Found",
            ifAction -> ifAction.line("missingProperties.add(\"" + property.getSerializedName() + "\");"));
    }

    void handleSettingDeserializedValue(JavaBlock methodBlock, ClientModelProperty property, String value,
        boolean fromSuper) {
        String modelVariableName = propertiesManager.getDeserializedModelName();
        // If the property is defined in a super class use the setter as this will be able to set the value in the
        // super class.
        if (fromSuper
            // If the property is flattened or read-only from parent, and not all polymorphic models are in the same
            // package, it will be shadowed in child class.
            && useInheritedPropertySetter(property)) {
            if (model.isPolymorphic() && isJsonMergePatchModel) {
                // Polymorphic JSON merge patch needs special handling as the setter methods are used to track
                // whether
                // the property is included in patch serialization. To prevent deserialization from requiring parent
                // defined properties to always be included in serialization, access helpers are used to set the
                // value
                // without marking the property as included in the patch.
                ClientModel definingModel = ClientModelUtil.getDefiningModel(model, property);
                methodBlock.line("JsonMergePatchHelper.get" + definingModel.getName() + "Accessor()."
                    + property.getSetterName() + "(" + modelVariableName + ", " + value + ");");
            } else {
                methodBlock.line(modelVariableName + "." + property.getSetterName() + "(" + value + ");");
            }
        } else {
            methodBlock.line(modelVariableName + "." + property.getName() + " = " + value + ";");
        }
    }

    static boolean isSuperTypeWithDiscriminator(ClientModel child) {
        return !CoreUtils.isNullOrEmpty(child.getPolymorphicDiscriminatorName())
            && !CoreUtils.isNullOrEmpty(child.getDerivedModels());
    }

    /**
     * Helper method for adding a base if condition or an else if condition.
     *
     * @param baseBlock Base code block where an if condition would be added.
     * @param ifBlock If block where an else if condition would be added.
     * @param condition The conditional statement.
     * @param action The conditional action.
     * @return An if block for further chaining.
     */
    static JavaIfBlock ifOrElseIf(JavaBlock baseBlock, JavaIfBlock ifBlock, String condition,
        Consumer<JavaBlock> action) {
        return (ifBlock == null) ? baseBlock.ifBlock(condition, action) : ifBlock.elseIfBlock(condition, action);
    }
}
