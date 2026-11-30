// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UnchangedOutputTests extends JavaSettingsTestBase {
    @Test
    void preservesTimestampsOfUnchangedSourcesTestsAndSamples(@TempDir Path directory) throws IOException {
        configureJavaSettings(Map.of("namespace", "example", "generate-tests", "true", "generate-samples", "true"));
        JavaSettings settings = JavaSettings.getInstance();
        String generated = settings.getPackage("generated").replace('.', '/');
        Map<String, String> files = Map.of("src/main/java/example/Service.java", "class Service {}",
            "src/test/java/" + generated + "/ServiceTest.java", "class ServiceTest {}",
            "src/samples/java/" + generated + "/Sample.java", "class Sample {}");
        FileTime oldTime = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
        for (Map.Entry<String, String> entry : files.entrySet()) {
            Path file = directory.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue());
            Files.setLastModifiedTime(file, oldTime);
        }

        try (GeneratedOutput output = new GeneratedOutput(directory.toString())) {
            files.forEach(output::stage);
            output.publish("test", null, null, settings);
        }
        for (String file : files.keySet()) {
            assertEquals(oldTime, Files.getLastModifiedTime(directory.resolve(file)));
        }
    }
}
