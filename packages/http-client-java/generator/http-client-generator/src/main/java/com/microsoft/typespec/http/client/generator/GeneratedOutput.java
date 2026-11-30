// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator;

import com.microsoft.typespec.http.client.generator.core.extension.plugin.JavaSettings;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.TypeSpecMetadata;
import com.microsoft.typespec.http.client.generator.core.model.javamodel.JavaPackage;
import com.microsoft.typespec.http.client.generator.util.FileUtil;
import io.clientcore.core.serialization.json.JsonReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class GeneratedOutput implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(GeneratedOutput.class);
    private static final Path MAIN_SOURCES = Path.of("src", "main");

    private final Path output;
    private final Path staging;
    private final Set<Path> files = new LinkedHashSet<>();

    GeneratedOutput(String directory) throws IOException {
        output = Path.of(directory).toAbsolutePath().normalize();
        Files.createDirectories(output);
        staging = Files.createTempDirectory(output, ".typespec-java-");
    }

    void stage(String name, String content) {
        Path path = relativePath(name);
        if (!files.add(path)) {
            throw new IllegalStateException("Multiple producers for generated file: " + path);
        }
        FileUtil.writeToFile(staging.toString(), path.toString(), content);
    }

    void stageProjectFiles(JavaPackage javaPackage) {
        javaPackage.getXmlFiles().forEach(file -> stage(file.getFilePath(), file.getContents().toString()));
        javaPackage.getTextFiles().forEach(file -> stage(file.getFilePath(), file.getContents()));
    }

    List<String> generatedSources() {
        return files.stream()
            .filter(GeneratedOutput::isMainSource)
            .map(path -> path.toString().replace('\\', '/'))
            .sorted()
            .collect(Collectors.toList());
    }

    void publish(String artifactId, String suffix, TypeSpecMetadata metadata, JavaSettings settings)
        throws IOException {
        String metadataName = "src/main/resources/META-INF/" + artifactId + "_metadata"
            + (suffix == null ? "" : "_" + suffix) + ".json";
        Path metadataPath = relativePath(metadataName);
        if (metadata != null) {
            stage(metadataName, metadata.toJsonString());
        }

        Set<Path> stale = previousSources(metadataPath);
        if (settings.isGenerateTests() || settings.isGenerateSamples()) {
            String generatedPackage = settings.getPackage("generated").replace('.', '/');
            if (settings.isGenerateTests()) {
                addGeneratedFiles(stale, Path.of("src", "test", "java", generatedPackage));
            }
            if (settings.isGenerateSamples()) {
                addGeneratedFiles(stale, Path.of("src", "samples", "java", generatedPackage));
            }
        }
        stale.removeAll(files);

        for (Path path : files) {
            if (!path.equals(metadataPath)) {
                publish(path);
            }
        }
        for (Path path : stale) {
            Files.deleteIfExists(output.resolve(path));
        }
        // Keep the previous manifest if any publish or cleanup operation fails.
        if (files.contains(metadataPath)) {
            publish(metadataPath);
        }
    }

    private void publish(Path path) throws IOException {
        Path destination = output.resolve(path);
        Path source = staging.resolve(path);
        if (Files.isRegularFile(destination) && Files.mismatch(source, destination) == -1) {
            return;
        }
        Files.createDirectories(destination.getParent());
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
        LOGGER.info("Write file: {}", destination);
    }

    private Set<Path> previousSources(Path metadataPath) {
        Set<Path> sources = new LinkedHashSet<>();
        Path file = output.resolve(metadataPath);
        if (Files.isRegularFile(file)) {
            try (Reader reader = Files.newBufferedReader(file); JsonReader json = JsonReader.fromReader(reader)) {
                TypeSpecMetadata metadata = TypeSpecMetadata.fromJson(json);
                if (metadata != null && metadata.getGeneratedFiles() != null) {
                    for (String name : metadata.getGeneratedFiles()) {
                        Path path = relativePath(name);
                        if (isMainSource(path)) {
                            sources.add(path);
                        }
                    }
                }
            } catch (IOException | IllegalArgumentException e) {
                LOGGER.warn("Unable to read generated sources from {}", file, e);
                sources.clear();
            }
        }
        return sources;
    }

    private void addGeneratedFiles(Set<Path> files, Path directory) throws IOException {
        Path path = output.resolve(directory);
        if (Files.isDirectory(path)) {
            try (Stream<Path> entries = Files.list(path)) {
                entries.filter(Files::isRegularFile)
                    .filter(GeneratedOutput::isJavaFile)
                    .map(output::relativize)
                    .forEach(files::add);
            }
        }
    }

    private static boolean isMainSource(Path path) {
        return path.startsWith(MAIN_SOURCES) && isJavaFile(path);
    }

    private static boolean isJavaFile(Path path) {
        return path.getFileName().toString().endsWith(".java");
    }

    private static Path relativePath(String name) {
        Path path = Path.of(name).normalize();
        if (path.getRoot() != null || path.startsWith("..") || path.toString().isEmpty()) {
            throw new IllegalArgumentException("Expected a relative generated file path: " + name);
        }
        return path;
    }

    @Override
    public void close() throws IOException {
        List<Path> paths;
        try (Stream<Path> entries = Files.walk(staging)) {
            paths = entries.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
        }
        for (Path path : paths) {
            Files.delete(path);
        }
    }
}
