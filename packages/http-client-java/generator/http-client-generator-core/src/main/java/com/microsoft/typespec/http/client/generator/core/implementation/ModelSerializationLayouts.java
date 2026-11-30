// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.implementation;

import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModel;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientModelProperty;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Caches model layouts only while rendering, when mapping and inheritance transformations have finished.
 */
public final class ModelSerializationLayouts {
    private static final ThreadLocal<ModelSerializationLayouts> CURRENT = new ThreadLocal<>();

    private final Map<ClientModel, Layout> layouts = new IdentityHashMap<>();

    private ModelSerializationLayouts() {
    }

    public static <T> T render(Supplier<T> action) {
        ModelSerializationLayouts previous = CURRENT.get();
        CURRENT.set(new ModelSerializationLayouts());
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    public static List<ClientModel> parents(ClientModel model, Supplier<List<ClientModel>> discoverParents) {
        Layout layout = currentLayout(model);
        if (layout == null) {
            return discoverParents.get();
        }
        if (layout.parents == null) {
            layout.parents = List.copyOf(discoverParents.get());
        }
        return layout.parents;
    }

    public static List<ClientModelProperty> inheritedProperties(ClientModel model, boolean oldestFirst,
        Supplier<List<ClientModelProperty>> collectProperties) {
        Layout layout = currentLayout(model);
        if (layout == null) {
            return collectProperties.get();
        }
        List<ClientModelProperty> properties = oldestFirst ? layout.oldestFirst : layout.nearestFirst;
        if (properties == null) {
            properties = List.copyOf(collectProperties.get());
            if (oldestFirst) {
                layout.oldestFirst = properties;
            } else {
                layout.nearestFirst = properties;
            }
        }
        return properties;
    }

    public static ClientModelPropertiesManager properties(ClientModel model, JavaSettings settings) {
        Layout layout = currentLayout(model);
        if (layout == null) {
            return new ClientModelPropertiesManager(model, settings);
        }
        return layout.propertyManagers.computeIfAbsent(settings, key -> new ClientModelPropertiesManager(model, key));
    }

    private static Layout currentLayout(ClientModel model) {
        ModelSerializationLayouts context = CURRENT.get();
        return context == null ? null : context.layouts.computeIfAbsent(model, key -> new Layout());
    }

    private static final class Layout {
        private List<ClientModel> parents;
        private List<ClientModelProperty> oldestFirst;
        private List<ClientModelProperty> nearestFirst;
        private final Map<JavaSettings, ClientModelPropertiesManager> propertyManagers = new IdentityHashMap<>();
    }
}
