// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.implementation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClassType;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModel;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModelProperty;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ModelSerializationLayoutsTests {
    @Test
    void renderScopeReusesLayoutsWithoutExposingMutableCachedLists() {
        ClientModel model
            = new ClientModel.Builder().name("TestLayout").packageName("example").properties(List.of()).build();
        ClientModelProperty inherited = new ClientModelProperty.Builder().name("value")
            .wireType(ClassType.STRING)
            .clientType(ClassType.STRING)
            .build();
        JavaSettings settings = JavaSettings.getInstance();
        AtomicInteger calls = new AtomicInteger();
        ClientModelPropertiesManager first = ModelSerializationLayouts.render(() -> {
            List<ClientModelProperty> properties = ModelSerializationLayouts.inheritedProperties(model, true, () -> {
                calls.incrementAndGet();
                return List.of(inherited);
            });
            assertThrows(UnsupportedOperationException.class, properties::clear);
            assertSame(properties, ModelSerializationLayouts.inheritedProperties(model, true, () -> {
                calls.incrementAndGet();
                return List.of();
            }));
            ClientModelPropertiesManager layout = ModelSerializationLayouts.properties(model, settings);
            assertSame(layout, ModelSerializationLayouts.properties(model, settings));
            return layout;
        });
        assertEquals(1, calls.get());
        assertNotSame(first,
            ModelSerializationLayouts.render(() -> ModelSerializationLayouts.properties(model, settings)));
    }
}
