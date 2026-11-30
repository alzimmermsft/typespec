// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator;

import com.microsoft.typespec.http.client.generator.core.Javagen;
import com.microsoft.typespec.http.client.generator.core.extension.jsonrpc.Connection;
import com.microsoft.typespec.http.client.generator.core.extension.model.Message;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.CodeModel;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.LongRunningOperationIdMetadata;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.Schema;
import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import com.microsoft.typespec.http.client.generator.core.mapper.Mappers;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.AsyncSyncClient;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.Client;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientException;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModel;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ConvenienceMethod;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.TypeSpecMetadata;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaPackage;
import com.microsoft.typespec.http.client.generator.core.preprocessor.Preprocessor;
import com.microsoft.typespec.http.client.generator.core.preprocessor.tranformer.Transformer;
import com.microsoft.typespec.http.client.generator.core.util.ClientModelUtil;
import com.microsoft.typespec.http.client.generator.core.util.SseUtil;
import com.microsoft.typespec.http.client.generator.mapper.TypeSpecAzureVNextMapperFactory;
import com.microsoft.typespec.http.client.generator.mapper.TypeSpecClientCoreMapperFactory;
import com.microsoft.typespec.http.client.generator.mapper.TypeSpecMapperFactory;
import com.microsoft.typespec.http.client.generator.model.EmitterOptions;
import com.microsoft.typespec.http.client.generator.util.FileUtil;
import com.microsoft.typespec.http.client.generator.util.ModelUtil;
import io.clientcore.core.serialization.json.JsonReader;
import io.clientcore.core.utils.CoreUtils;
import io.clientcore.core.utils.IOExceptionCheckedFunction;
import java.io.OutputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TypeSpecPlugin extends Javagen {

    private static final Logger LOGGER = LoggerFactory.getLogger(TypeSpecPlugin.class);

    private final EmitterOptions emitterOptions;

    public Client processClient(CodeModel codeModel) {
        // transform code model
        codeModel = new Transformer().transform(Preprocessor.convertOptionalConstantsToEnum(codeModel));
        filterLroOperationIdMetadata(codeModel);

        // map to client model
        return Mappers.getClientMapper().map(codeModel);
    }

    private void filterLroOperationIdMetadata(CodeModel codeModel) {
        JavaSettings settings = JavaSettings.getInstance();
        Map<Schema, LongRunningOperationIdMetadata> supported = new IdentityHashMap<>();
        if (codeModel.getClients() != null) {
            codeModel.getClients()
                .stream()
                .filter(client -> client.getOperationGroups() != null)
                .flatMap(client -> client.getOperationGroups().stream())
                .filter(group -> group.getOperations() != null)
                .flatMap(group -> group.getOperations().stream())
                .filter(operation -> operation.getConvenienceApi() != null && operation.getLroMetadata() != null)
                .filter(operation -> ClientModelUtil.supportsLroOperationId(settings,
                    settings.getPollingSettings(Mappers.getProxyMethodMapper().getOperationId(operation, settings))))
                .forEach(operation -> {
                    Schema schema = operation.getLroMetadata().getPollResultType();
                    LongRunningOperationIdMetadata current = operation.getLroMetadata().getOperationId();
                    if (schema == null || current == null) {
                        return;
                    }
                    LongRunningOperationIdMetadata merged
                        = supported.computeIfAbsent(schema, ignored -> new LongRunningOperationIdMetadata());
                    if (current.hasPathSource() && !merged.hasPathSource()) {
                        merged.setPathTemplate(current.getPathTemplate());
                        merged.setPathParameterSerializedName(current.getPathParameterSerializedName());
                        merged.setPollingHeaderName(current.getPollingHeaderName());
                    }
                    if (current.getPropertySerializedName() != null) {
                        merged.setPropertySerializedName(current.getPropertySerializedName());
                    }
                });
        }
        if (codeModel.getSchemas() != null && codeModel.getSchemas().getObjects() != null) {
            codeModel.getSchemas()
                .getObjects()
                .stream()
                .filter(
                    schema -> schema.getExtensions() != null && schema.getExtensions().getXmsLroOperationId() != null)
                .forEach(schema -> schema.getExtensions().setXmsLroOperationId(supported.get(schema)));
        }
    }

    public JavaPackage processTemplates(CodeModel codeModel, Client client, JavaSettings settings) {
        return super.writeToTemplates(codeModel, client, settings);
    }

    TypeSpecMetadata createMetadata(CodeModel codeModel, Client client, List<String> generatedFiles) {
        return new TypeSpecMetadata.Builder().artifactId(ClientModelUtil.getArtifactId())
            .flavor(emitterOptions.getFlavor())
            .apiVersions(codeModel.getApiVersionMap())
            .crossLanguagePackageId(codeModel.getCrossLanguagePackageId())
            .crossLanguageVersion(codeModel.getCrossLanguageVersion())
            .crossLanguageDefinitions(collectCrossLanguageDefinitions(client))
            .generatedFiles(generatedFiles)
            .build();
    }

    @Override
    protected void writeClientModels(Client client, JavaPackage javaPackage, JavaSettings settings) {
        // Client model
        client.getModels().stream().filter(ModelUtil::isGeneratingModel).forEach(model -> {
            javaPackage.addModel(model.getPackage(), model.getName(), model);
        });

        // Enum
        client.getEnums().stream().filter(ModelUtil::isGeneratingModel).forEach(model -> {
            javaPackage.addEnum(model.getPackage(), model.getName(), model);
        });

        // Response
        client.getResponseModels()
            .stream()
            .filter(ModelUtil::isGeneratingModel)
            .forEach(model -> javaPackage.addClientResponse(model.getPackage(), model.getName(), model));

        // Exception
        for (ClientException exception : client.getExceptions()) {
            javaPackage.addException(exception.getPackage(), exception.getName(), exception);
        }

        // Union
        client.getUnionModels().stream().filter(ModelUtil::isGeneratingModel).forEach(javaPackage::addUnionModel);
    }

    @Override
    protected void writeHelperClasses(Client client, CodeModel codeModel, JavaPackage javaPackage,
        JavaSettings settings) {
        if (settings.isAzureV1()) {
            List<ClientModel> sseBaseModels = client.getModels()
                .stream()
                .filter(ModelUtil::isGeneratingModel)
                .filter(model -> model.hasUsage(
                    com.microsoft.typespec.http.client.generator.core.model.clientmodel.ImplementationDetails.Usage.SSE))
                .filter(model -> model.getSseMetadata() != null && model.getSseMetadata().isBaseModel())
                .collect(Collectors.toList());
            if (!sseBaseModels.isEmpty()) {
                String runtimePackage = SseUtil.getRuntimePackage();
                javaPackage.addJavaFromResources(runtimePackage, SseUtil.SERVER_SENT_EVENT_STREAM_HELPER);
                javaPackage.addJavaFromResources(runtimePackage, "ServerSentEventStreamResponse");
                sseBaseModels.forEach(javaPackage::addSseEventSerializer);
            }
        }

        if (settings.getExperimentalAnnotation() != null) {
            javaPackage.addExperimentalAnnotation();
        }

        // JsonMergePatchHelper
        List<ClientModel> jsonMergePatchModels = client.getModels()
            .stream()
            .filter(
                model -> ModelUtil.isGeneratingModel(model) && ClientModelUtil.isJsonMergePatchModel(model, settings))
            .collect(Collectors.toList());
        if (!jsonMergePatchModels.isEmpty()) {
            javaPackage.addJsonMergePatchHelper(jsonMergePatchModels);
        }

        // MultipartFormDataHelper
        final boolean generateMultipartFormDataHelper = client.getModels()
            .stream()
            .filter(ModelUtil::isGeneratingModel)
            .anyMatch(ClientModelUtil::isMultipartModel);
        if (generateMultipartFormDataHelper) {
            if (JavaSettings.getInstance().isAzureV1()) {
                javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                    ClientModelUtil.MULTI_PART_FORM_DATA_HELPER_CLASS_NAME);
            } else {
                javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                    ClientModelUtil.GENERIC_MULTI_PART_FORM_DATA_HELPER_CLASS_NAME,
                    ClientModelUtil.MULTI_PART_FORM_DATA_HELPER_CLASS_NAME);
            }
        }

        // XmlSerializer, only for the azure-core (v1) data-plane flavor
        final boolean generateXmlSerializer = JavaSettings.getInstance().isAzureV1()
            && JavaSettings.getInstance().isDataPlaneClient()
            && client.getModels().stream().filter(ModelUtil::isGeneratingModel).anyMatch(ClientModel::isUsedInXml);
        if (generateXmlSerializer) {
            javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                ClientModelUtil.XML_SERIALIZER_CLASS_NAME);
            javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                ClientModelUtil.XML_SERIALIZER_PROVIDERS_CLASS_NAME);
        }

        // OperationLocationPollingStrategy
        final boolean requireOperationLocationPollingStrategy
            = ClientModelUtil.requireOperationLocationPollingStrategy(codeModel);
        if (requireOperationLocationPollingStrategy) {
            if (JavaSettings.getInstance().isAzureV2()) {
                javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                    ClientModelUtil.CLIENT_CORE_OPERATION_LOCATION_POLLING_STRATEGY,
                    ClientModelUtil.OPERATION_LOCATION_POLLING_STRATEGY);
                javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                    ClientModelUtil.CLIENT_CORE_POLLING_UTILS, ClientModelUtil.POLLING_UTILS);
            } else {
                javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                    ClientModelUtil.OPERATION_LOCATION_POLLING_STRATEGY);
                javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                    ClientModelUtil.SYNC_OPERATION_LOCATION_POLLING_STRATEGY);
                javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                    ClientModelUtil.POLLING_UTILS);
            }

        }

        // OperationIdPollingStrategy
        if (JavaSettings.getInstance().isAzureV1()
            && !JavaSettings.getInstance().isFluent()
            && ClientModelUtil.requireOperationIdPollingStrategy(codeModel)) {
            javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                ClientModelUtil.OPERATION_ID_POLLING_STRATEGY);
            javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                ClientModelUtil.SYNC_OPERATION_ID_POLLING_STRATEGY);
            if (!requireOperationLocationPollingStrategy) {
                javaPackage.addJavaFromResources(settings.getPackage(settings.getImplementationSubpackage()),
                    ClientModelUtil.POLLING_UTILS);
            }
        }
    }

    @Override
    public void writeFile(String fileName, String content, List<Object> sourceMap) {
        Path outputFile = FileUtil.writeToFile(emitterOptions.getOutputDir(), fileName, content);
        LOGGER.info("Write file: {}", outputFile.toAbsolutePath());
    }

    private final Map<String, Object> settingsMap;

    private static Map<String, Object> defaultSettings() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("data-plane", true);

        defaults.put("sdk-integration", true);
        defaults.put("regenerate-pom", true);

        defaults.put("license-header", "MICROSOFT_MIT_SMALL_TYPESPEC");
        defaults.put("generate-client-interfaces", false);
        defaults.put("generate-client-as-impl", true);
        defaults.put("generate-sync-async-clients", true);
        defaults.put("generate-builder-per-client", false);
        defaults.put("sync-methods", "all");
        defaults.put("enable-sync-stack", true);
        defaults.put("enable-page-size", true);

        defaults.put("polling", new LinkedHashMap<String, Object>());

        defaults.put("client-logger", true);
        defaults.put("required-fields-as-ctor-args", true);
        defaults.put("required-parameter-client-methods", true);
        defaults.put("generic-response-type", true);
        defaults.put("output-model-immutable", true);
        defaults.put("client-flattened-annotation-target", "disabled");
        defaults.put("disable-required-property-annotation", true);
        // Defaulting to KeyCredential and not providing TypeSpec services to generate with AzureKeyCredential.
        defaults.put("use-key-credential", true);
        defaults.put("use-rest-proxy", false);
        return defaults;
    }

    public static class MockConnection extends Connection {
        public MockConnection() {
            super(new OutputStream() {
                @Override
                public void write(int b) {
                    // NO-OP
                }
            }, null);
            // it's a mock connection, we don't need it to do anything
            stop();
        }
    }

    public TypeSpecPlugin(EmitterOptions options, boolean sdkIntegration) {
        super(new MockConnection(), "dummy", "dummy");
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
        if (options.getPartialUpdate() != null) {
            configured.put("partial-update", options.getPartialUpdate());
        }
        if (options.getRequiredFieldsAsConstructorArgs() != null) {
            configured.put("required-fields-as-ctor-args", options.getRequiredFieldsAsConstructorArgs());
        }
        if (!CoreUtils.isNullOrEmpty(options.getServiceVersions())) {
            configured.put("service-versions", options.getServiceVersions());
        }
        if (options.getGenerateSamples() != null) {
            configured.put("generate-samples", options.getGenerateSamples());
        }
        if (options.getGenerateTests() != null) {
            configured.put("generate-tests", options.getGenerateTests());
        }
        if (options.getEnableSyncStack() != null) {
            configured.put("enable-sync-stack", options.getEnableSyncStack());
        }
        if (options.getMaxOverload() != null) {
            configured.put("max-overload", options.getMaxOverload());
        }
        if (options.getStreamStyleSerialization() != null) {
            configured.put("stream-style-serialization", options.getStreamStyleSerialization());
        }
        if (options.getUseObjectForUnknown()) {
            configured.put("use-object-for-unknown", emitterOptions.getUseObjectForUnknown());
        }
        if (options.getUseRestProxy() != null) {
            configured.put("use-rest-proxy", emitterOptions.getUseRestProxy());
        }

        configured.put("sdk-integration", sdkIntegration);
        configured.put("regenerate-pom", sdkIntegration);

        if (options.getCustomTypes() != null) {
            configured.put("custom-types", options.getCustomTypes());
        }

        if (options.getCustomTypeSubpackage() != null) {
            configured.put("custom-types-subpackage", options.getCustomTypeSubpackage());
        }

        if (options.getModelsSubpackage() != null) {
            configured.put("models-subpackage", options.getModelsSubpackage());
        }

        if (options.getCustomizationClass() != null) {
            configured.put("customization-class",
                Paths.get(options.getOutputDir()).resolve(options.getCustomizationClass()).toAbsolutePath().toString());
        }

        if (options.getPolling() != null) {
            configured.put("polling", options.getPolling());
        }

        if (options.getUseDefaultHttpStatusCodeToExceptionTypeMapping() != null) {
            configured.put("use-default-http-status-code-to-exception-type-mapping",
                options.getUseDefaultHttpStatusCodeToExceptionTypeMapping());
        }

        if (options.getRenameModel() != null) {
            configured.put("rename-model", options.getRenameModel());
        }

        if (options.getFlavor() != null) {
            configured.put("flavor", options.getFlavor());
        }

        if (options.getFlavor() != null && !"azure".equalsIgnoreCase(options.getFlavor())) {
            configured.put("data-plane", false);

            configured.put("sync-methods", "sync-only");
            configured.put("enable-page-size", false);
            configured.put("use-default-http-status-code-to-exception-type-mapping", false);
            configured.put("generate-samples", false);
            configured.put("generate-tests", false);

            if (options.getLicenseHeader() != null) {
                configured.put("license-header", options.getLicenseHeader());
            } else {
                configured.remove("license-header");
            }
            configured.put("disable-typed-headers-methods", true);
        }

        if (options.getFlavor() != null && "azurev2".equalsIgnoreCase(options.getFlavor())) {
            configured.put("data-plane", false);
            configured.put("sdk-integration", false);
            configured.put("license-header", "MICROSOFT_MIT_SMALL_TYPESPEC");
            configured.put("use-default-http-status-code-to-exception-type-mapping", false);

            configured.put("sync-methods", "sync-only");
            configured.put("generate-samples", false);
            configured.put("generate-tests", false);
            configured.put("disable-typed-headers-methods", true);
        }

        this.settingsMap = Collections.unmodifiableMap(configured);
        JavaSettingsAccessor.setHost(this);
        LOGGER.info("Output folder: {}", options.getOutputDir());
        LOGGER.info("Namespace: {}", JavaSettings.getInstance().getPackage());

        if (options.getFlavor() != null && options.getFlavor().equalsIgnoreCase("azure")) {
            Mappers.setFactory(new TypeSpecMapperFactory());
        } else if (options.getFlavor() != null && options.getFlavor().equalsIgnoreCase("azurev2")) {
            Mappers.setFactory(new TypeSpecAzureVNextMapperFactory());
        } else {
            Mappers.setFactory(new TypeSpecClientCoreMapperFactory());
        }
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
        final Map<String, String> crossLanguageDefinitionsMap = new TreeMap<>();

        // Client
        client.getAsyncClients()
            .forEach(asyncClient -> crossLanguageDefinitionsMap.put(
                asyncClient.getPackageName() + "." + asyncClient.getClassName(),
                asyncClient.getApiMetadata().getCrossLanguageDefinitionId()));

        client.getSyncClients()
            .forEach(syncClient -> crossLanguageDefinitionsMap.put(
                syncClient.getPackageName() + "." + syncClient.getClassName(),
                syncClient.getApiMetadata().getCrossLanguageDefinitionId()));

        client.getClientBuilders()
            .forEach(clientBuilder -> crossLanguageDefinitionsMap.put(
                clientBuilder.getPackageName() + "." + clientBuilder.getClassName(),
                clientBuilder.getApiMetadata().getCrossLanguageDefinitionId()));

        // Method
        for (AsyncSyncClient asyncClient : client.getAsyncClients()) {
            List<ConvenienceMethod> convenienceMethods = asyncClient.getConvenienceMethods();
            for (ConvenienceMethod convenienceMethod : convenienceMethods) {
                convenienceMethod.getConvenienceMethods()
                    .stream()
                    .filter(method -> !method.getName().endsWith("Async"))
                    .forEach(method -> crossLanguageDefinitionsMap.put(
                        asyncClient.getPackageName() + "." + asyncClient.getClassName() + "." + method.getName(),
                        method.getApiMetadata().getCrossLanguageDefinitionId()));

                if (!convenienceMethod.getProtocolMethod().getName().endsWith("Async")) {
                    crossLanguageDefinitionsMap.put(
                        asyncClient.getPackageName() + "." + asyncClient.getClassName() + "."
                            + convenienceMethod.getProtocolMethod().getName(),
                        convenienceMethod.getProtocolMethod().getApiMetadata().getCrossLanguageDefinitionId());
                }
            }
        }

        for (AsyncSyncClient syncClient : client.getSyncClients()) {
            List<ConvenienceMethod> convenienceMethods = syncClient.getConvenienceMethods();
            for (ConvenienceMethod convenienceMethod : convenienceMethods) {
                convenienceMethod.getConvenienceMethods()
                    .stream()
                    .filter(method -> !method.getName().endsWith("Async"))
                    .forEach(method -> crossLanguageDefinitionsMap.put(
                        syncClient.getPackageName() + "." + syncClient.getClassName() + "." + method.getName(),
                        method.getApiMetadata().getCrossLanguageDefinitionId()));

                if (!convenienceMethod.getProtocolMethod().getName().endsWith("Async")) {
                    crossLanguageDefinitionsMap.put(
                        syncClient.getPackageName() + "." + syncClient.getClassName() + "."
                            + convenienceMethod.getProtocolMethod().getName(),
                        convenienceMethod.getProtocolMethod().getApiMetadata().getCrossLanguageDefinitionId());
                }
            }
        }

        // Client model
        client.getModels()
            .stream()
            .filter(ModelUtil::isGeneratingModel)
            .filter(model -> !model.hasUsage(
                com.microsoft.typespec.http.client.generator.core.model.clientmodel.ImplementationDetails.Usage.SSE))
            .forEach(model -> {
                crossLanguageDefinitionsMap.put(model.getPackage() + "." + model.getName(),
                    model.getApiMetadata().getCrossLanguageDefinitionId());
            });

        // Enum
        client.getEnums().stream().filter(ModelUtil::isGeneratingModel).forEach(model -> {
            crossLanguageDefinitionsMap.put(model.getPackage() + "." + model.getName(),
                model.getApiMetadata().getCrossLanguageDefinitionId());
        });

        return crossLanguageDefinitionsMap;
    }
}
