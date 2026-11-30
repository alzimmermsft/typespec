// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.template;

import static com.microsoft.typespec.http.client.generator.core.template.StreamSerializationModelTemplate.getSimpleXmlDeserialization;
import static com.microsoft.typespec.http.client.generator.core.template.StreamSerializationModelTemplate.getXmlNameConditional;
import static com.microsoft.typespec.http.client.generator.core.util.ClientModelUtil.includePropertyInConstructor;

import com.microsoft.typespec.http.client.generator.core.implementation.ClientModelPropertiesManager;
import com.microsoft.typespec.http.client.generator.core.implementation.ClientModelPropertyWithMetadata;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClassType;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModel;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModelProperty;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.IType;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.IterableType;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.MapType;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaBlock;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaClass;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaIfBlock;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaVisibility;
import io.clientcore.core.utils.CoreUtils;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class XmlModelSerializationWriter extends ModelSerializationWriter {
    XmlModelSerializationWriter(ClientModelPropertiesManager propertiesManager) {
        super(propertiesManager);
    }

    void write(JavaClass classBlock) {
        writeToXml(classBlock);
        if (isSuperTypeWithDiscriminator(model)) {
            writeSuperTypeFromXml(classBlock);
        } else {
            writeTerminalTypeFromXml(classBlock);
        }
    }

    private void writeToXml(JavaClass classBlock) {
        addGeneratedAnnotation.accept(classBlock);
        classBlock.annotation("Override");
        classBlock.publicMethod("XmlWriter toXml(XmlWriter xmlWriter) throws XMLStreamException",
            methodBlock -> methodBlock.methodReturn("toXml(xmlWriter, null)"));

        addGeneratedAnnotation.accept(classBlock);
        classBlock.annotation("Override");
        classBlock.publicMethod(
            "XmlWriter toXml(XmlWriter xmlWriter, String rootElementName) throws XMLStreamException", methodBlock -> {
                String modelXmlName = propertiesManager.getXmlRootElementName();
                methodBlock.line("rootElementName = rootElementName == null || rootElementName.isEmpty() ? \""
                    + modelXmlName + "\" : rootElementName;");
                methodBlock.line("xmlWriter.writeStartElement(rootElementName);");

                String modelXmlNamespace = propertiesManager.getXmlRootElementNamespace();
                if (modelXmlNamespace != null) {
                    methodBlock.line("xmlWriter.writeNamespace("
                        + propertiesManager.getXmlNamespaceConstant(modelXmlNamespace) + ");");
                }

                propertiesManager
                    .forEachXmlNamespaceWithPrefix((prefix, namespace) -> methodBlock.line("xmlWriter.writeNamespace(\""
                        + prefix + "\", " + propertiesManager.getXmlNamespaceConstant(namespace) + ");"));

                // Assumption for XML is polymorphic discriminators are attributes.
                ClientModelPropertyWithMetadata discriminatorProperty = propertiesManager.getDiscriminatorProperty();
                model.getParentPolymorphicDiscriminators()
                    .stream()
                    .filter(discriminator -> discriminatorProperty == null
                        || !Objects.equals(discriminator.getSerializedName(),
                            discriminatorProperty.getProperty().getSerializedName()))
                    .forEach(discriminator -> serializeXml(methodBlock, discriminator, !model.isPolymorphic()));
                if (discriminatorProperty != null) {
                    serializeXml(methodBlock, discriminatorProperty.getProperty(), false);
                }

                propertiesManager.forEachSuperXmlAttribute(property -> serializeXml(methodBlock, property, true));
                propertiesManager.forEachXmlAttribute(property -> serializeXml(methodBlock, property, false));

                // Valid XML should only either have elements or text.
                if (propertiesManager.hasXmlElements()) {
                    propertiesManager.forEachSuperXmlElement(property -> serializeXml(methodBlock, property, true));
                    propertiesManager.forEachXmlElement(property -> serializeXml(methodBlock, property, false));
                } else {
                    propertiesManager.forEachSuperXmlText(property -> serializeXml(methodBlock, property, true));
                    propertiesManager.forEachXmlText(property -> serializeXml(methodBlock, property, false));
                }

                methodBlock.methodReturn("xmlWriter.writeEndElement()");
            });
    }

    /**
     * Serializes an XML element.
     *
     * @param methodBlock The method handling serialization.
     * @param element The XML element being serialized.
     * @param fromSuperType Whether the property is defined in the super type.
     */
    private void serializeXml(JavaBlock methodBlock, ClientModelProperty element, boolean fromSuperType) {
        IType clientType = element.getClientType();
        IType wireType = element.getWireType();
        String propertyValueGetter;
        if (fromSuperType) {
            propertyValueGetter = (clientType != wireType)
                ? wireType.convertFromClientType(element.getGetterName() + "()")
                : element.getGetterName() + "()";
        } else {
            propertyValueGetter = "this." + element.getName();
        }

        // Attempt to determine whether the wire type is simple serialization.
        // This is primitives, boxed primitives, a small set of string based models, and other ClientModels.
        String xmlSerializationMethodCall
            = wireType.xmlSerializationMethodCall("xmlWriter", element.isXmlText() ? null : element.getXmlName(),
                propertiesManager.getXmlNamespaceConstant(element.getXmlNamespace()), propertyValueGetter,
                element.isXmlAttribute(), false, true);
        if (xmlSerializationMethodCall != null) {
            Consumer<JavaBlock> serializationLogic = javaBlock -> javaBlock.line(xmlSerializationMethodCall + ";");

            // If the property is from a super type and the client type is different from the wire type then a null
            // check is required to prevent a NullPointerException when converting the value.
            if (fromSuperType && clientType != wireType && clientType.isNullable()) {
                methodBlock.ifBlock(element.getGetterName() + "() != null", serializationLogic);
            } else {
                serializationLogic.accept(methodBlock);
            }
        } else if (wireType instanceof ClassType && ((ClassType) wireType).isSwaggerType()) {
            methodBlock.line("xmlWriter.writeXml(" + propertyValueGetter + ");");
        } else if (wireType instanceof IterableType) {
            IType elementType = ((IterableType) wireType).getElementType();

            methodBlock.ifBlock(propertyValueGetter + " != null", ifAction -> {
                if (element.isXmlWrapper()) {
                    String writeStartElement = element.getXmlNamespace() == null
                        ? "xmlWriter.writeStartElement(\"" + element.getXmlName() + "\");"
                        : "xmlWriter.writeStartElement("
                            + propertiesManager.getXmlNamespaceConstant(element.getXmlNamespace()) + ", \""
                            + element.getXmlName() + "\");";
                    ifAction.line(writeStartElement);
                }

                String xmlWrite = elementType.xmlSerializationMethodCall("xmlWriter", element.getXmlListElementName(),
                    propertiesManager.getXmlNamespaceConstant(element.getXmlListElementNamespace()), "element", false,
                    false, true);
                ifAction.line("for (%s element : %s) {", elementType, propertyValueGetter);
                ifAction.indent(() -> ifAction.line(xmlWrite + ";"));
                ifAction.line("}");

                if (element.isXmlWrapper()) {
                    ifAction.line("xmlWriter.writeEndElement();");
                }
            });
        } else if (wireType instanceof MapType) {
            // Assumption is that the key type for the Map is a String. This may not always hold true and when that
            // becomes reality this will need to be reworked to handle that case.
            IType valueType = ((MapType) wireType).getValueType();

            methodBlock.ifBlock(propertyValueGetter + " != null", ifAction -> {
                ifAction.line("xmlWriter.writeStartElement(\"" + element.getXmlName() + "\");");

                if (valueType instanceof ClassType && ((ClassType) valueType).isSwaggerType()) {
                    String writeStartElement = (element.getXmlNamespace() != null)
                        ? "xmlWriter.writeStartElement("
                            + propertiesManager.getXmlNamespaceConstant(element.getXmlNamespace()) + ", key);"
                        : "xmlWriter.writeStartElement(key);";

                    ifAction.line("for (Map.Entry<String, %s> entry : %s.entrySet()) {", valueType,
                        propertyValueGetter);
                    ifAction.indent(() -> {
                        ifAction.line(writeStartElement);
                        ifAction.line("xmlWriter.writeXml(entry.getValue());");
                        ifAction.line("xmlWriter.writeEndElement();");
                    });
                    ifAction.line("}");
                } else {
                    String xmlWrite = valueType.xmlSerializationMethodCall("xmlWriter", "entry.getKey()",
                        propertiesManager.getXmlNamespaceConstant(element.getXmlNamespace()), "entry.getValue()", false,
                        true, true);

                    ifAction.line("for (Map.Entry<String, %s> entry : %s.entrySet()) {", valueType,
                        propertyValueGetter);
                    ifAction.indent(() -> ifAction.line(xmlWrite + ";"));
                    ifAction.line("}");
                }

                ifAction.line("xmlWriter.writeEndElement();");
            });
        } else {
            // TODO (alzimmer): Resolve this as serialization logic generation needs to handle all cases.
            throw new RuntimeException(
                "Unknown wire type " + wireType + " in XML element serialization. " + "Need to add support for it.");
        }
    }

    /**
     * Writes a super type's {@code fromXml(XmlReader)} method.
     *
     * @param classBlock The class having {@code fromXml(XmlReader)} written to it.
     */
    private void writeSuperTypeFromXml(JavaClass classBlock) {
        // Handling polymorphic fields while determining which subclass, or the class itself, to deserialize handles
        // the
        // discriminator type always as a String. This is permissible as the found discriminator is never being used
        // in
        // a setter or for setting a field, unlike in the actual deserialization method where it needs to be the
        // same
        // type as the field.
        ClientModelProperty discriminatorProperty = propertiesManager.getDiscriminatorProperty().getProperty();
        readXmlObject(classBlock, false, methodBlock -> {
            // Assumption for now for XML, only XML properties are used for handling inheritance.
            // If this found to be wrong in the future copy the concept of bufferObject and resettable from
            // azure-json
            // into azure-xml as bufferElement and resettable.
            methodBlock.line("// Get the XML discriminator attribute.");
            if (discriminatorProperty.getXmlNamespace() != null) {
                methodBlock.line("String discriminatorValue = reader.getStringAttribute("
                    + propertiesManager.getXmlNamespaceConstant(discriminatorProperty.getXmlNamespace()) + ", " + "\""
                    + discriminatorProperty.getSerializedName() + "\");");
            } else {
                methodBlock.line("String discriminatorValue = reader.getStringAttribute(null, " + "\""
                    + discriminatorProperty.getSerializedName() + "\");");
            }

            methodBlock.line("// Use the discriminator value to determine which subtype should be deserialized.");

            // Add deserialization for the super type itself.
            JavaIfBlock ifBlock = null;

            // Add deserialization for all child types.
            List<ClientModel> directChildTypes = model.getDirectPolymorphicDerivedModels();
            List<ClientModel> childTypes = model.getPolymorphicDerivedModels();
            for (ClientModel childType : childTypes) {
                boolean sameDiscriminator = Objects.equals(childType.getPolymorphicDiscriminatorName(),
                    model.getPolymorphicDiscriminatorName());
                if (!sameDiscriminator && !directChildTypes.contains(childType)) {
                    continue;
                }

                String deserializationMethod = (isSuperTypeWithDiscriminator(childType)
                    && sameDiscriminator
                    && Objects.equals(childType.getPackage(), model.getPackage()))
                        ? ".fromXmlInternal(reader, finalRootElementName)"
                        : ".fromXml(reader, finalRootElementName)";
                ifBlock = ifOrElseIf(methodBlock, ifBlock,
                    "\"" + childType.getSerializedName() + "\".equals(discriminatorValue)",
                    ifStatement -> ifStatement.methodReturn(childType.getName() + deserializationMethod));
            }

            if (ifBlock == null) {
                methodBlock.methodReturn("fromXmlInternal(reader, finalRootElementName)");
            } else {
                ifBlock.elseBlock(elseBlock -> elseBlock.methodReturn("fromXmlInternal(reader, finalRootElementName)"));
            }
        });

        readXmlObject(classBlock, true, this::writeFromXmlDeserialization);
    }

    /**
     * Adds a static method to the class with the signature that handles reading the XML string into the object
     * type.
     * <p>
     * If {@code superTypeReading} is true the method will be package-private and named
     * {@code fromXmlWithKnownDiscriminator} instead of being public and named {@code fromXml}. This is done as
     * super types use their {@code fromXml} method to determine the discriminator value and pass the reader to the
     * specific type being deserialized. The specific type being deserialized may be the super type itself, so it
     * cannot pass to {@code fromXml} as this will be a circular call and if the specific type being deserialized is
     * an intermediate type (a type having both super and subclasses) it will attempt to perform discriminator
     * validation which has already been done.
     *
     * @param classBlock The class where the {@code fromXml} method is being written.
     * @param superTypeReading Whether the object reading is for a super type.
     * @param deserializationBlock Logic for deserializing the object.
     */
    private void readXmlObject(JavaClass classBlock, boolean superTypeReading,
        Consumer<JavaBlock> deserializationBlock) {
        JavaVisibility visibility = superTypeReading ? JavaVisibility.PackagePrivate : JavaVisibility.Public;
        String methodName = superTypeReading ? "fromXmlInternal" : "fromXml";

        if (!superTypeReading) {
            fromXmlJavadoc(classBlock, false);
            addGeneratedAnnotation.accept(classBlock);
            classBlock.publicStaticMethod(model.getName() + " fromXml(XmlReader xmlReader) throws XMLStreamException",
                methodBlock -> methodBlock.methodReturn("fromXml(xmlReader, null)"));

            fromXmlJavadoc(classBlock, true);
        }

        addGeneratedAnnotation.accept(classBlock);
        classBlock.staticMethod(visibility, model.getName() + " " + methodName
            + "(XmlReader xmlReader, String rootElementName) throws XMLStreamException", methodBlock -> {
                // For now, use the basic readObject which will return null if the XmlReader is pointing to
                // JsonToken.NULL.
                //
                // Support for a default value if null will need to be supported and for objects that get their
                // value
                // from a JSON value instead of JSON object or are an array type.
                String requiredElementName = propertiesManager.getXmlRootElementName();
                String requiredNamespace = propertiesManager.getXmlRootElementNamespace();

                methodBlock.line("String finalRootElementName = rootElementName == null || rootElementName.isEmpty() ? "
                    + "\"" + requiredElementName + "\" : rootElementName;");
                if (requiredNamespace != null) {
                    methodBlock.line(
                        "return xmlReader.readObject(" + propertiesManager.getXmlNamespaceConstant(requiredNamespace)
                            + ", finalRootElementName, reader -> {");
                } else {
                    methodBlock.line("return xmlReader.readObject(finalRootElementName, reader -> {");
                }

                deserializationBlock.accept(methodBlock);

                methodBlock.line("});");
            });
    }

    private void fromXmlJavadoc(JavaClass classBlock, boolean hasRootElementName) {
        classBlock.javadocComment(javadocComment -> {
            javadocComment.description("Reads an instance of " + model.getName() + " from the XmlReader.");
            javadocComment.param("xmlReader", "The XmlReader being read.");
            if (hasRootElementName) {
                javadocComment.param("rootElementName",
                    "Optional root element name to override the default defined by the model. Used to support "
                        + "cases where the model can deserialize from different root element names.");
            }
            javadocComment.methodReturns("An instance of " + model.getName() + " if the XmlReader was pointing to an "
                + "instance of it, or null if it was pointing to XML null.");

            // TODO (alzimmer): Make the throws statement more descriptive by including the polymorphic
            // discriminator property name and the required property names. For now this covers the base
            // functionality.
            String throwsStatement = null;
            if (propertiesManager.hasConstructorArguments() && model.isPolymorphic()) {
                throwsStatement = "If the deserialized XML object was missing any required properties or the "
                    + "polymorphic discriminator value is invalid.";
            } else if (propertiesManager.hasConstructorArguments()) {
                throwsStatement = "If the deserialized XML object was missing any required properties.";
            } else if (model.isPolymorphic()) {
                throwsStatement = "If the deserialized XML object has an invalid polymorphic discriminator value.";
            }

            if (throwsStatement != null) {
                javadocComment.methodThrows("IllegalStateException", throwsStatement);
            }

            javadocComment.methodThrows("XMLStreamException",
                "If an error occurs while reading the " + model.getName() + ".");
        });
    }

    /**
     * Writes a terminal type's {@code fromXml(XmlReader)} method.
     * <p>
     * A terminal type is either a type without polymorphism or is the terminal type in a polymorphic hierarchy.
     *
     * @param classBlock The class having {@code fromXml(XmlReader)} written to it.
     */
    private void writeTerminalTypeFromXml(JavaClass classBlock) {
        readXmlObject(classBlock, false, this::writeFromXmlDeserialization);
    }

    private void writeFromXmlDeserialization(JavaBlock methodBlock) {
        // Add the deserialization logic.
        methodBlock.indent(() -> {
            // Initialize local variables to track what has been deserialized.
            initializeLocalVariables(methodBlock, true);

            // Assumption for XML is polymorphic discriminators are attributes.
            if (propertiesManager.getDiscriminatorProperty() != null) {
                deserializeXmlAttribute(methodBlock, propertiesManager.getDiscriminatorProperty().getProperty(), false);
            }

            // Read the XML attribute properties first.
            propertiesManager
                .forEachSuperXmlAttribute(attribute -> deserializeXmlAttribute(methodBlock, attribute, true));
            propertiesManager.forEachXmlAttribute(attribute -> deserializeXmlAttribute(methodBlock, attribute, false));

            // Read the XML text next.
            propertiesManager.forEachSuperXmlText(text -> deserializeXmlText(methodBlock, text, true));
            propertiesManager.forEachXmlText(text -> deserializeXmlText(methodBlock, text, false));

            // Model didn't have any XML elements, return early.
            String fieldNameVariableName = propertiesManager.getXmlReaderNameVariableName();
            if (!propertiesManager.hasXmlElements()) {
                // If the model was attributes only a simplified read loop is needed to ensure the end element token
                // is reached.
                if (!propertiesManager.hasXmlTexts()) {
                    methodBlock.block("while (reader.nextElement() != XmlToken.END_ELEMENT)",
                        whileBlock -> whileBlock.line("reader.skipElement();"));
                }
                return;
            }

            // Add the outermost while loop to read the JSON object.
            addReaderWhileLoop(methodBlock, true, true, whileBlock -> {
                JavaIfBlock ifBlock = null;

                if (propertiesManager.getDiscriminatorProperty() != null
                    && !propertiesManager.getDiscriminatorProperty().getProperty().isXmlAttribute()) {
                    ClientModelProperty discriminatorProperty
                        = propertiesManager.getDiscriminatorProperty().getProperty();
                    String ifStatement = String.format("\"%s\".equals(%s)",
                        propertiesManager.getExpectedDiscriminator(), fieldNameVariableName);

                    ifBlock = methodBlock.ifBlock(ifStatement, ifAction -> {
                        ifAction.line("String %s = reader.getStringElement().getLocalPart();",
                            discriminatorProperty.getName());
                        String ifStatement2 = String.format("!%s.equals(%s)", discriminatorProperty.getDefaultValue(),
                            discriminatorProperty.getName());
                        ifAction.ifBlock(ifStatement2, ifAction2 -> ifAction2.line(
                            "throw new IllegalStateException(\"'%s' was expected to be non-null and equal to '\"%s\"'. "
                                + "The found '%s' was '\" + %s + \"'.\");",
                            discriminatorProperty.getSerializedName(), propertiesManager.getExpectedDiscriminator(),
                            discriminatorProperty.getSerializedName(), discriminatorProperty.getName()));
                    });
                }

                // Loop over all properties and generate their deserialization handling.
                AtomicReference<JavaIfBlock> ifBlockReference = new AtomicReference<>(ifBlock);
                propertiesManager.forEachSuperXmlElement(element -> {
                    if (element.isRequired() && element.isConstant()) {
                        return;
                    }
                    handleXmlPropertyDeserialization(element, whileBlock, ifBlockReference, true);
                });
                propertiesManager.forEachXmlElement(element -> {
                    if (element.isRequired() && element.isConstant()) {
                        // the element is element of a constant, which can only have one value
                        // skip de-serialize
                        return;
                    }
                    handleXmlPropertyDeserialization(element, whileBlock, ifBlockReference, false);
                });

                ifBlock = ifBlockReference.get();

                // All properties have been checked for, add an else block that will either ignore unknown
                // properties or add them into an additional properties bag.
                handleUnknownXmlFieldDeserialization(whileBlock, ifBlock);
            });
        });

        // Add the validation and return logic.
        handleReadReturn(methodBlock);
    }

    private void deserializeXmlAttribute(JavaBlock methodBlock, ClientModelProperty attribute, boolean fromSuper) {
        if (attribute.isRequired() && attribute.isConstant() && !attribute.isPolymorphicDiscriminator()) {
            return;
        }

        String xmlAttributeDeserialization = getSimpleXmlDeserialization(attribute.getWireType(), null,
            attribute.getXmlName(), propertiesManager.getXmlNamespaceConstant(attribute.getXmlNamespace()), true);

        if (attribute.isPolymorphicDiscriminator() && CoreUtils.isNullOrEmpty(model.getDerivedModels())) {
            // Only validate the discriminator if the model has no derived models.
            // Super types will deserialize as themselves if the discriminator doesn't match what's expected.
            methodBlock.line("String discriminatorValue = " + xmlAttributeDeserialization + ";");
            String ifStatement = String.format("!%s.equals(discriminatorValue)", attribute.getDefaultValue());
            methodBlock.ifBlock(ifStatement,
                ifAction2 -> ifAction2.line(
                    "throw new IllegalStateException(\"'%s' was expected to be non-null and equal to '%s'. "
                        + "The found '%s' was '\" + discriminatorValue + \"'.\");",
                    attribute.getSerializedName(), propertiesManager.getExpectedDiscriminator(),
                    attribute.getSerializedName()));

            xmlAttributeDeserialization = "discriminatorValue";
        }

        generateSimpleXmlDeserializationLogic(methodBlock, attribute, xmlAttributeDeserialization, fromSuper, true);
    }

    private void deserializeXmlText(JavaBlock methodBlock, ClientModelProperty text, boolean fromSuper) {
        String xmlTextDeserialization = getSimpleXmlDeserialization(text.getWireType(), null, null, null, false);
        generateSimpleXmlDeserializationLogic(methodBlock, text, xmlTextDeserialization, fromSuper, true);
    }

    private void generateSimpleXmlDeserializationLogic(JavaBlock methodBlock, ClientModelProperty property,
        String simpleDeserialization, boolean fromSuper, boolean declareLocal) {
        IType wireType = property.getWireType();
        IType deserializationType = getDeserializationType(property, fromSuper);
        boolean convertToClientType = deserializationType != wireType;
        boolean nullableConversion = convertToClientType && wireType.isNullable();
        boolean declareVariable = declareLocal && propertiesManager.hasConstructorArguments();
        if (declareVariable && nullableConversion) {
            methodBlock.line(deserializationType + " " + property.getName() + " = "
                + deserializationType.defaultValueExpression() + ";");
        }

        BiConsumer<String, JavaBlock> setValue = (value, block) -> {
            if (!propertiesManager.hasConstructorArguments()) {
                handleSettingDeserializedValue(block, property, value, fromSuper);
            } else {
                String declaration = declareVariable && !nullableConversion ? deserializationType + " " : "";
                block.line(declaration + property.getName() + " = " + value + ";");
            }
        };

        if (nullableConversion) {
            String holderName = property.getName() + "Holder";
            methodBlock.line(wireType + " " + holderName + " = " + simpleDeserialization + ";");
            methodBlock.ifBlock(holderName + " != null",
                ifBlock -> setValue.accept(wireType.convertToClientType(holderName), ifBlock));
        } else {
            setValue.accept(
                convertToClientType ? wireType.convertToClientType(simpleDeserialization) : simpleDeserialization,
                methodBlock);
        }
    }

    private void handleXmlPropertyDeserialization(ClientModelProperty property, JavaBlock methodBlock,
        AtomicReference<JavaIfBlock> ifBlockReference, boolean fromSuper) {
        // Property will be handled later by flattened deserialization.
        // XML should never have flattening.
        if (property.getNeedsFlatten()) {
            return;
        }

        JavaIfBlock ifBlock = ifBlockReference.get();
        ifBlockReference.set(handleXmlPropertyDeserialization(property, methodBlock, ifBlock, fromSuper));
    }

    private JavaIfBlock handleXmlPropertyDeserialization(ClientModelProperty property, JavaBlock methodBlock,
        JavaIfBlock ifBlock, boolean fromSuper) {
        String xmlElementName = (property.getClientType() instanceof IterableType && !property.isXmlWrapper())
            ? property.getXmlListElementName()
            : property.getXmlName();
        String xmlNamespace = propertiesManager.getXmlNamespaceConstant(property.getXmlNamespace());

        if (CoreUtils.isNullOrEmpty(xmlElementName)) {
            return ifBlock;
        }

        String condition = getXmlNameConditional(xmlElementName, xmlNamespace,
            propertiesManager.getXmlReaderNameVariableName(), true);
        return ifOrElseIf(methodBlock, ifBlock, condition,
            deserializationBlock -> generateXmlDeserializationLogic(deserializationBlock, property, fromSuper));
    }

    private void generateXmlDeserializationLogic(JavaBlock deserializationBlock, ClientModelProperty property,
        boolean fromSuper) {
        IType wireType = property.getWireType();

        // Attempt to determine whether the wire type is simple deserialization.
        // This is primitives, boxed primitives, a small set of string based models, and other ClientModels.
        String simpleDeserialization = getSimpleXmlDeserialization(wireType, property.getXmlName(), null, null, false);
        if (simpleDeserialization != null) {
            generateSimpleXmlDeserializationLogic(deserializationBlock, property, simpleDeserialization, fromSuper,
                false);
        } else if (wireType instanceof IterableType) {
            IType elementType = ((IterableType) wireType).getElementType();
            boolean sameNames = Objects.equals(property.getXmlName(), property.getXmlListElementName());
            String elementDeserialization = getSimpleXmlDeserialization(elementType,
                sameNames ? property.getXmlName() : property.getXmlListElementName(), null, null, false);
            String fieldAccess;
            if (propertiesManager.hasConstructorArguments()) {
                // Cases with constructor arguments will have a local variable based on the name of the property.
                fieldAccess = property.getName();
            } else if (fromSuper) {
                // Cases where the property is from the super type will need to access the getter.
                fieldAccess = propertiesManager.getDeserializedModelName() + "." + property.getGetterName() + "()";
            } else {
                // Otherwise access the property directly.
                fieldAccess = propertiesManager.getDeserializedModelName() + "." + property.getName();
            }

            if (!property.isXmlWrapper()) {
                // for non-required property, the variable would be initialized to empty List in declaration
                if (property.isRequired() && settings.isRequiredFieldsAsConstructorArgs()) {
                    deserializationBlock.ifBlock(fieldAccess + " == null", ifStatement -> {
                        if (fromSuper) {
                            ifStatement.line(propertiesManager.getDeserializedModelName() + "."
                                + property.getSetterName() + "(new ArrayList<>());");
                        } else {
                            ifStatement.line(fieldAccess + " = new ArrayList<>();");
                        }
                    });
                }
                deserializationBlock.line(fieldAccess + ".add(" + elementDeserialization + ");");
            } else {
                deserializationBlock.block("while (reader.nextElement() != XmlToken.END_ELEMENT)", whileBlock -> {
                    whileBlock.line("elementName = reader.getElementName();");
                    String condition = getXmlNameConditional(property.getXmlListElementName(),
                        propertiesManager.getXmlNamespaceConstant(property.getXmlListElementNamespace()), "elementName",
                        true);
                    whileBlock.ifBlock(condition, ifBlock -> {
                        // TODO (alzimmer): Handle nested container types when needed.
                        ifBlock.ifBlock(fieldAccess + " == null", ifStatement -> {
                            if (fromSuper) {
                                ifStatement.line(propertiesManager.getDeserializedModelName() + "."
                                    + property.getSetterName() + "(new ArrayList<>());");
                            } else {
                                ifStatement.line(fieldAccess + " = new ArrayList<>();");
                            }
                        });

                        ifBlock.line(fieldAccess + ".add(" + elementDeserialization + ");");
                    }).elseBlock(elseBlock -> elseBlock.line("reader.skipElement();"));
                });
            }
        } else if (wireType instanceof MapType) {
            IType valueType = ((MapType) wireType).getValueType();
            String fieldAccess = propertiesManager.hasConstructorArguments()
                ? property.getName()
                : propertiesManager.getDeserializedModelName() + "." + property.getName();

            String valueDeserialization
                = getSimpleXmlDeserialization(valueType, property.getXmlName(), null, null, false);
            deserializationBlock.block("while (reader.nextElement() != XmlToken.END_ELEMENT)", whileBlock -> {
                // TODO (alzimmer): Handle nested container types when needed.
                // Assumption is that the key type for the Map is a String. This may not always hold true and when
                // that
                // becomes reality this will need to be reworked to handle that case.
                whileBlock.ifBlock(fieldAccess + " == null",
                    ifStatement -> ifStatement.line(fieldAccess + " = new LinkedHashMap<>();"));

                whileBlock
                    .line(fieldAccess + ".put(reader.getElementName().getLocalPart(), " + valueDeserialization + ");");
            });
        } else {
            // TODO (alzimmer): Resolve this as deserialization logic generation needs to handle all cases.
            throw new RuntimeException("Unknown wire type " + wireType + ". Need to add support for it.");
        }

        // If the property was required, mark it as found.
        if (includePropertyInConstructor(property, settings) && !settings.isDisableRequiredJsonAnnotation()) {
            deserializationBlock.line(property.getName() + "Found = true;");
        }
    }

    private void handleUnknownXmlFieldDeserialization(JavaBlock methodBlock, JavaIfBlock ifBlock) {
        ClientModelProperty additionalProperties = getAdditionalPropertiesPropertyInModelOrFromSuper();
        String fieldNameVariableName = propertiesManager.getXmlReaderNameVariableName();
        Consumer<JavaBlock> unknownFieldConsumer = javaBlock -> {
            if (additionalProperties != null) {
                javaBlock.ifBlock(additionalProperties.getName() + " == null",
                    ifAction -> ifAction.line(additionalProperties.getName() + " = new LinkedHashMap<>();"));
                javaBlock.line();

                // Assumption, additional properties is a Map of String-Object
                IType valueType = ((MapType) additionalProperties.getWireType()).getValueType();
                if (valueType == ClassType.OBJECT) {
                    // String fieldName should be a local variable accessible in this spot of code.
                    javaBlock.line(
                        additionalProperties.getName() + ".put(" + fieldNameVariableName + ", reader.readUntyped());");
                } else {
                    // Another assumption, the additional properties value type is simple.
                    javaBlock.line(additionalProperties.getName() + ".put(" + fieldNameVariableName + ", "
                        + getSimpleXmlDeserialization(valueType, null, null, null, false) + ");");
                }
            } else {
                javaBlock.line("reader.skipElement();");
            }
        };

        if (ifBlock == null) {
            unknownFieldConsumer.accept(methodBlock);
        } else {
            ifBlock.elseBlock(unknownFieldConsumer);
        }
    }

}
