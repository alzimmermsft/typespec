# Microsoft Java client generator

The **Microsoft Java client generator** tool generates client libraries for accessing RESTful web services.

The `generic` and `azurev2` flavors generate HTTP operations directly and no longer require the ClientCore annotation
processor. The `use-rest-proxy: true` option retains the HTTP annotations for ClientCore's runtime `RestProxy`.

When regenerating an existing SDK, the generator finishes customization and formatting in a temporary directory
before replacing output files or removing stale sources. Files with identical contents keep their timestamps.

Stream-style JSON models can deserialize direct same-package subtypes without buffering when a string discriminator
is the first field. The reader still handles fields in any order and falls back to buffering for nested discriminators.

## Table of Contents

- [Prerequisites](#prerequisites)
- [Build](#build)
- [Test](#test)

## Prerequisites

- [Java 17 or above](https://docs.microsoft.com/java/openjdk/download)
- [Maven](https://maven.apache.org/download.cgi)

## Build

1. `mvn clean compile` (from packages/http-client-java/generator directory)

## Test

1. `mvn clean test` (from packages/http-client-java/generator directory)

## Debug

### Debugging Java Code

Run `Main` class

- Add `--add-exports jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED --add-exports jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED --add-exports jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED --add-exports jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED --add-exports jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED` to VM options.
