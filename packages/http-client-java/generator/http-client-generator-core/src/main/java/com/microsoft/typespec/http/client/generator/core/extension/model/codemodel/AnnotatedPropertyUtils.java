// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.extension.model.codemodel;

import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.yaml.snakeyaml.introspector.BeanAccess;
import org.yaml.snakeyaml.introspector.Property;
import org.yaml.snakeyaml.introspector.PropertyUtils;

/**
 * PropertyUtils that leverage @YamlProperty annotation on getter methods.
 * 
 * @see YamlProperty
 */
public class AnnotatedPropertyUtils extends PropertyUtils {
    private final Map<BeanAccess, PropertyLookup> lookupByAccess = new EnumMap<>(BeanAccess.class);

    /**
     * Creates a new instance of AnnotatedPropertyUtils class.
     */
    public AnnotatedPropertyUtils() {
        super();
    }

    @Override
    protected Map<String, Property> getPropertiesMap(Class<?> type, BeanAccess bAccess) {
        return lookupByAccess.computeIfAbsent(bAccess, PropertyLookup::new).getPropertiesMap(type, bAccess);
    }

    // SnakeYAML's own discovery cache uses only the class as a key. Give each access mode its own cache.
    private static final class PropertyLookup extends PropertyUtils {
        private final BeanAccess access;
        private final Map<Class<?>, Map<String, Property>> properties = new HashMap<>();

        private PropertyLookup(BeanAccess access) {
            this.access = access;
        }

        @Override
        protected Map<String, Property> getPropertiesMap(Class<?> type, BeanAccess ignored) {
            return properties.computeIfAbsent(type, this::readAliases);
        }

        private Map<String, Property> readAliases(Class<?> type) {
            Map<String, Property> original = super.getPropertiesMap(type, access);
            Map<String, Property> withAliases = new LinkedHashMap<>(original);
            for (Property property : original.values()) {
                YamlProperty alias = property.getAnnotation(YamlProperty.class);
                if (alias != null) {
                    withAliases.put(alias.value(), property);
                }
            }
            return Collections.unmodifiableMap(withAliases);
        }
    }
}
