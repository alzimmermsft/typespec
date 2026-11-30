// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaFile;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaPackage;
import com.microsoft.typespec.http.client.generator.core.model.projectmodel.TextFile;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OutputPathTests extends JavaSettingsTestBase {
    @Test
    void rejectsDuplicateProducersAcrossArtifactKinds() {
        PackageWithSources javaPackage = new PackageWithSources();
        JavaFile first = new JavaFile("src/main/java/Generated.java");
        javaPackage.addJavaFile(first);
        IllegalStateException error = assertThrows(IllegalStateException.class,
            () -> javaPackage.addTextFile(new TextFile("src/main/./java/Generated.java", "conflict")));
        assertTrue(error.getMessage().contains("Generated.java"));
        assertEquals(1, javaPackage.getJavaFiles().size());
        assertEquals(first, javaPackage.getJavaFiles().get(0));
        assertTrue(javaPackage.getTextFiles().isEmpty());
    }

    private static final class PackageWithSources extends JavaPackage {
        private PackageWithSources() {
            super(new TestPlugin(Map.of()));
        }

        @Override
        protected void addJavaFile(JavaFile javaFile) {
            super.addJavaFile(javaFile);
        }

        @Override
        protected void addTextFile(TextFile textFile) {
            super.addTextFile(textFile);
        }
    }
}
