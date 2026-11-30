// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microsoft.typespec.http.client.generator.core.GenerationContext;
import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import com.microsoft.typespec.http.client.generator.core.mapper.ClientMethodMapper;
import com.microsoft.typespec.http.client.generator.core.mapper.Mappers;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModels;
import com.microsoft.typespec.http.client.generator.model.EmitterOptions;
import io.clientcore.core.serialization.json.JsonReader;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class GenerationContextTests extends JavaSettingsTestBase {
    @Test
    void replacingThePluginHostDoesNotInheritOptionalSettings() throws IOException {
        try (GenerationContext ignored = GenerationContext.open()) {
            new TypeSpecPlugin(options("first", ", \"partial-update\": true"), false);
            assertTrue(JavaSettings.getInstance().isHandlePartialUpdate());
            new TypeSpecPlugin(options("second", ""), false);
            assertEquals("second", JavaSettings.getInstance().getPackage());
            assertFalse(JavaSettings.getInstance().isHandlePartialUpdate());
        }
    }

    @Test
    void nestedRunsHaveIndependentSettingsAndMapperCaches() throws IOException {
        try (GenerationContext outer = GenerationContext.open()) {
            new TypeSpecPlugin(options("outer", ", \"partial-update\": true"), false);
            ClientMethodMapper mapper = Mappers.getClientMethodMapper();
            ClientModels models = ClientModels.getInstance();
            try (GenerationContext inner = GenerationContext.open()) {
                new TypeSpecPlugin(options("inner", ""), false);
                assertEquals("inner", JavaSettings.getInstance().getPackage());
                assertFalse(JavaSettings.getInstance().isHandlePartialUpdate());
                assertNotSame(mapper, Mappers.getClientMethodMapper());
                assertNotSame(models, ClientModels.getInstance());
            }
            assertEquals("outer", JavaSettings.getInstance().getPackage());
            assertTrue(JavaSettings.getInstance().isHandlePartialUpdate());
            assertSame(mapper, Mappers.getClientMethodMapper());
            assertSame(models, ClientModels.getInstance());
        }
    }

    private static EmitterOptions options(String namespace, String overrides) throws IOException {
        try (JsonReader reader
            = JsonReader.fromString("{\"flavor\": \"azure\", \"namespace\": \"" + namespace + "\"" + overrides + "}")) {
            return EmitterOptions.fromJson(reader);
        }
    }
}
