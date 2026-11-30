// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.extension.model.codemodel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.introspector.BeanAccess;
import org.yaml.snakeyaml.introspector.Property;

class AnnotatedPropertyUtilsTests {
    @Test
    void reusesReadOnlyAliasMapWithinEachAccessMode() {
        AnnotatedPropertyUtils utils = new AnnotatedPropertyUtils();
        Map<String, Property> fields = utils.getPropertiesMap(Bean.class, BeanAccess.FIELD);
        Map<String, Property> defaults = utils.getPropertiesMap(Bean.class, BeanAccess.DEFAULT);

        assertSame(fields, utils.getPropertiesMap(Bean.class, BeanAccess.FIELD));
        assertSame(defaults, utils.getPropertiesMap(Bean.class, BeanAccess.DEFAULT));
        assertNotSame(fields, defaults);
        assertEquals("backingValue", fields.get("backingValue").getName());
        assertFalse(fields.containsKey("wire-value"));
        assertSame(defaults.get("value"), defaults.get("wire-value"));
        assertSame(defaults.get("value"), utils.getProperty(Bean.class, "wire-value"));
        assertThrows(UnsupportedOperationException.class, defaults::clear);
    }

    public static final class Bean {
        private String backingValue;

        @YamlProperty("wire-value")
        public String getValue() {
            return backingValue;
        }

        public void setValue(String value) {
            backingValue = value;
        }
    }
}
