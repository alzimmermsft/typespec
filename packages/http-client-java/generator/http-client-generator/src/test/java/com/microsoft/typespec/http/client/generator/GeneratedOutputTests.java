// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.TypeSpecMetadata;
import com.microsoft.typespec.http.client.generator.core.postprocessor.Postprocessor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GeneratedOutputTests extends JavaSettingsTestBase {
    private static final String OLD = "src/main/java/Old.java";
    private static final String NEW = "src/main/java/New.java";
    private static final String MANIFEST = "src/main/resources/META-INF/test_metadata.json";

    @Test
    void postprocessingFailureKeepsPreviousOutput(@TempDir Path directory) throws IOException {
        prepareExistingOutput(directory);
        String oldManifest = Files.readString(directory.resolve(MANIFEST));
        TestPlugin plugin = new TestPlugin(Map.of());
        JavaSettings.setHost(plugin);
        try (GeneratedOutput output = new GeneratedOutput(directory.toString())) {
            assertThrows(RuntimeException.class, () -> new Postprocessor(plugin)
                .postProcess(Map.of(NEW, "class New { void broken(;) {} }"), output::stage));
        }

        assertEquals("class Old {}", Files.readString(directory.resolve(OLD)));
        assertEquals(oldManifest, Files.readString(directory.resolve(MANIFEST)));
        assertFalse(Files.exists(directory.resolve(NEW)));
    }

    @Test
    void publishesOnlyFinalSourcesAndRemovesStaleSources(@TempDir Path directory) throws IOException {
        prepareExistingOutput(directory);
        try (GeneratedOutput output = new GeneratedOutput(directory.toString())) {
            output.stage(NEW, "class New {}");
            output.stage("src/test/java/NewTest.java", "class NewTest {}");
            assertEquals(List.of(NEW), output.generatedSources());
            output.publish("test", null,
                new TypeSpecMetadata.Builder().generatedFiles(output.generatedSources()).build(),
                JavaSettings.getInstance());
        }

        assertFalse(Files.exists(directory.resolve(OLD)));
        assertEquals("class New {}", Files.readString(directory.resolve(NEW)));
        assertEquals(new TypeSpecMetadata.Builder().generatedFiles(List.of(NEW)).build().toJsonString(),
            Files.readString(directory.resolve(MANIFEST)));
    }

    private static void prepareExistingOutput(Path directory) throws IOException {
        Files.createDirectories(directory.resolve(OLD).getParent());
        Files.writeString(directory.resolve(OLD), "class Old {}");
        Files.createDirectories(directory.resolve(MANIFEST).getParent());
        Files.writeString(directory.resolve(MANIFEST),
            new TypeSpecMetadata.Builder().generatedFiles(List.of(OLD)).build().toJsonString());
    }
}
