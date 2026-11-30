// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.template;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClassType;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.ClientEnumValue;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.EnumType;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaFile;
import java.util.List;
import org.junit.jupiter.api.Test;

class FixedEnumTemplateTests {
    @Test
    void emitsOneLookupArrayWithoutConflictingWithEnumConstants() {
        EnumType type = new EnumType.Builder().packageName("example")
            .name("Status")
            .description("A status.")
            .values(List.of(new ClientEnumValue("LOOKUP_VALUES", "Ready"), new ClientEnumValue("ALIAS", "ready")))
            .elementType(ClassType.STRING)
            .build();
        JavaFile file = new JavaFile("Status.java");
        EnumTemplate.getInstance().write(type, file);
        String source = file.getContents().toString();

        assertTrue(source.contains("private static final Status[] LOOKUP_VALUES_ = values();"), source);
        assertTrue(source.contains("for (Status item : LOOKUP_VALUES_)"), source);
        assertTrue(source.contains(".equalsIgnoreCase(value)"), source);
        assertEquals(source.indexOf("values()"), source.lastIndexOf("values()"), source);
    }
}
