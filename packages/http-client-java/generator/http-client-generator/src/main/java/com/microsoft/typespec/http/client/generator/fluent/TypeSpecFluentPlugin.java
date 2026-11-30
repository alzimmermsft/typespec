// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.fluent;

import com.microsoft.typespec.http.client.generator.JavaSettingsAccessor;
import com.microsoft.typespec.http.client.generator.TypeSpecPlugin;
import com.microsoft.typespec.http.client.generator.core.extension.model.Message;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.CodeModel;
import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import com.microsoft.typespec.http.client.generator.core.mapper.Mappers;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.Client;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.TypeSpecMetadata;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaVisibility;
import com.microsoft.typespec.http.client.generator.core.util.ClientModelUtil;
import com.microsoft.typespec.http.client.generator.mgmt.FluentGen;
import com.microsoft.typespec.http.client.generator.mgmt.FluentNamer;
import com.microsoft.typespec.http.client.generator.mgmt.mapper.FluentMapper;
import com.microsoft.typespec.http.client.generator.mgmt.model.javamodel.FluentJavaPackage;
import com.microsoft.typespec.http.client.generator.mgmt.util.FluentUtils;
import com.microsoft.typespec.http.client.generator.model.EmitterOptions;
import com.microsoft.typespec.http.client.generator.util.FileUtil;
import io.clientcore.core.serialization.json.JsonReader;
import io.clientcore.core.utils.CoreUtils;
import io.clientcore.core.utils.IOExceptionCheckedFunction;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TypeSpecFluentPlugin extends FluentGen {
    private static final Logger LOGGER = LoggerFactory.getLogger(TypeSpecFluentPlugin.class);
    private final EmitterOptions emitterOptions;

    public TypeSpecFluentPlugin(EmitterOptions options, boolean sdkIntegration) {
        super(new TypeSpecPlugin.MockConnection(), "dummy", "dummy");
        this.emitterOptions = options;
        Map<String, Object> configured = defaultSettings();

        configured.put("namespace", options.getNamespace());
        if (options.getExperimentalAnnotation() == null) {
            configured.remove("experimental-annotation");
        } else {
            configured.put("experimental-annotation", options.getExperimentalAnnotation());
        }
        if (!CoreUtils.isNullOrEmpty(options.getOutputDir())) {
            configured.put("output-folder", options.getOutputDir());
        }
        if (!CoreUtils.isNullOrEmpty(options.getServiceName())) {
            configured.put("service-name", options.getServiceName());
        }
        if (options.getGenerateSamples() != null) {
            configured.put("generate-samples", options.getGenerateSamples());
        }
        if (options.getGenerateTests() != null) {
            configured.put("generate-tests", options.getGenerateTests());
        }
        if (options.getClientSideValidations() != null) {
            configured.put("client-side-validations", options.getClientSideValidations());
        }
        if (options.getArm()) {
            if (options.getPremium()) {
                configured.put("fluent", "premium");
            } else {
                configured.put("fluent", "lite");
            }
        }
        if (options.getPackageVersion() != null) {
            configured.put("package-version", options.getPackageVersion());
        }
        if (options.getEnableSyncStack() != null) {
            configured.put("enable-sync-stack", options.getEnableSyncStack());
        }
        configured.put("sdk-integration", sdkIntegration);
        configured.put("output-model-immutable", true);
        configured.put("stream-style-serialization", options.getStreamStyleSerialization());
        configured.put("uuid-as-string", options.getUuidAsString());
        configured.put("use-object-for-unknown", options.getUseObjectForUnknown());
        if (options.getRenameModel() != null) {
            configured.put("rename-model", options.getRenameModel());
        }

        // mgmt
        if (options.getAddInner() != null) {
            configured.put("add-inner", options.getAddInner());
        }
        if (options.getRemoveInner() != null) {
            configured.put("remove-inner", options.getRemoveInner());
        }
        if (options.getRemoveModel() != null) {
            configured.put("remove-model", options.getRemoveModel());
        }
        if (options.getPreserveModel() != null) {
            configured.put("preserve-model", options.getPreserveModel());
        }
        if (options.getGenerateAsyncMethods() != null) {
            configured.put("generate-async-methods", options.getGenerateAsyncMethods());
        }
        if (options.getPropertyIncludeAlways() != null) {
            // always serialize this property, even if the value is null
            configured.put("property-include-always", options.getPropertyIncludeAlways());
        }
        if (options.getResourceCollectionAssociations() != null) {
            configured.put("resource-collection-associations", options.getResourceCollectionAssociations());
        }
        if (options.getMetadataSuffix() != null) {
            configured.put("metadata-suffix", options.getMetadataSuffix());
        }

        if (options.getCustomizationClass() != null) {
            configured.put("customization-class",
                Paths.get(options.getOutputDir()).resolve(options.getCustomizationClass()).toAbsolutePath().toString());
        }

        this.settingsMap = Collections.unmodifiableMap(configured);
        JavaSettingsAccessor.setHost(this);
        LOGGER.info("Output folder: {}", options.getOutputDir());
        LOGGER.info("Namespace: {}", JavaSettings.getInstance().getPackage());
    }

    public CodeModel preProcess(CodeModel codeModel) {
        // transform code model
        FluentNamer fluentNamer = new TypeSpecFluentNamer(this, pluginName, sessionId, settingsMap, codeModel);
        return fluentNamer.processCodeModel();
    }

    public Client processClient(CodeModel codeModel) {
        // call FluentGen.handleMap
        return handleMap(codeModel);
    }

    public FluentJavaPackage processTemplates(CodeModel codeModel, Client client) {
        FluentJavaPackage javaPackage = handleTemplate(client);
        handleFluentLite(codeModel, client, javaPackage, codeModel.getApiVersionMap());
        if (JavaSettings.getInstance().getExperimentalAnnotation() != null) {
            javaPackage.addExperimentalAnnotation();
        }

        return javaPackage;
    }

    public TypeSpecMetadata createMetadata(CodeModel codeModel, Client client, List<String> generatedFiles) {
        return new TypeSpecMetadata.Builder().artifactId(FluentUtils.getArtifactId())
            .flavor(emitterOptions.getFlavor())
            .apiVersions(codeModel.getApiVersionMap())
            .crossLanguagePackageId(codeModel.getCrossLanguagePackageId())
            .crossLanguageVersion(codeModel.getCrossLanguageVersion())
            .crossLanguageDefinitions(collectCrossLanguageDefinitions(client))
            .generatedFiles(generatedFiles)
            .build();
    }

    @Override
    public void writeFile(String fileName, String content, List<Object> sourceMap) {
        Path outputFile = FileUtil.writeToFile(emitterOptions.getOutputDir(), fileName, content);
        LOGGER.info("Write file: {}", outputFile.toAbsolutePath());
    }

    @Override
    protected FluentMapper getFluentMapper() {
        FluentMapper fluentMapper = super.getFluentMapper();
        Mappers.setFactory(new TypeSpecFluentMapperFactory());
        return fluentMapper;
    }

    private final Map<String, Object> settingsMap;

    // from fluentnamer/readme.md
    private static Map<String, Object> defaultSettings() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("data-plane", false);

        defaults.put("sdk-integration", true);
        defaults.put("regenerate-pom", true);

        defaults.put("license-header", "MICROSOFT_MIT_SMALL_TYPESPEC");

        defaults.put("generic-response-type", false);
        defaults.put("generate-client-interfaces", true);
        defaults.put("client-logger", true);

        defaults.put("required-parameter-client-methods", true);
        defaults.put("client-flattened-annotation-target", "none");
        defaults.put("null-byte-array-maps-to-empty-array", true);
        defaults.put("graal-vm-config", true);
        defaults.put("sync-methods", "all");
        defaults.put("stream-style-serialization", false);

        defaults.put("polling", new LinkedHashMap<String, Object>());
        return defaults;
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T getValue(String key, IOExceptionCheckedFunction<String, T> converter) {
        return settingsMap == null ? null : (T) settingsMap.get(key);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T getValueWithJsonReader(String key, IOExceptionCheckedFunction<JsonReader, T> converter) {
        return settingsMap == null ? null : (T) settingsMap.get(key);
    }

    @Override
    public void message(Message message) {
        String log = message.getText();
        switch (message.getChannel()) {
            case INFORMATION:
                LOGGER.info(log);
                break;

            case WARNING:
                LOGGER.warn(log);
                break;

            case ERROR:
            case FATAL:
                LOGGER.error(log);
                break;

            case DEBUG:
                LOGGER.debug(log);
                break;

            default:
                LOGGER.info(log);
                break;
        }
    }

    private Map<String, String> collectCrossLanguageDefinitions(Client client) {
        if (!JavaSettings.getInstance().isFluentLite()) {
            return null;
        }

        final Map<String, String> crossLanguageDefinitionsMap = new TreeMap<>();

        String interfacePackage = ClientModelUtil.getServiceClientInterfacePackageName();

        // Client interface
        crossLanguageDefinitionsMap.put(interfacePackage + "." + client.getServiceClient().getInterfaceName(),
            client.getServiceClient().getApiMetadata().getCrossLanguageDefinitionId());

        client.getServiceClient()
            .getMethodGroupClients()
            .forEach(methodGroupClient -> crossLanguageDefinitionsMap.put(
                interfacePackage + "." + methodGroupClient.getInterfaceName(),
                methodGroupClient.getApiMetadata().getCrossLanguageDefinitionId()));

        client.getClientBuilders()
            .forEach(clientBuilder -> crossLanguageDefinitionsMap.put(
                clientBuilder.getPackageName() + "." + clientBuilder.getClassName(),
                clientBuilder.getApiMetadata().getCrossLanguageDefinitionId()));

        // Methods
        client.getServiceClient()
            .getMethodGroupClients()
            .forEach(methodGroupClient -> methodGroupClient.getClientMethods().forEach(method -> {
                if (method.getMethodVisibility() == JavaVisibility.Public) {
                    crossLanguageDefinitionsMap.put(
                        interfacePackage + "." + methodGroupClient.getInterfaceName() + "." + method.getName(),
                        method.getApiMetadata().getCrossLanguageDefinitionId());
                }
            }));

        // Client model
        client.getModels().forEach(model -> {
            crossLanguageDefinitionsMap.put(model.getPackage() + "." + model.getName(),
                model.getApiMetadata().getCrossLanguageDefinitionId());
        });

        // Enum
        client.getEnums().forEach(model -> {
            crossLanguageDefinitionsMap.put(model.getPackage() + "." + model.getName(),
                model.getApiMetadata().getCrossLanguageDefinitionId());
        });

        return crossLanguageDefinitionsMap;
    }
}
