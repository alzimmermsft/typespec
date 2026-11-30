// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

/**
 * Owns mutable state for a synchronous generation run. Static generator facades resolve their state here so
 * nested or concurrent runs do not share models, settings, or factories. Different flavors still need different
 * class loaders because some runtime type mappings are initialized as class constants.
 */
public final class GenerationContext implements AutoCloseable {
    private static final ThreadLocal<GenerationContext> CURRENT = new ThreadLocal<>();
    private static final GenerationContext LEGACY = new GenerationContext(null);

    private final ConcurrentMap<Class<?>, Object> state = new ConcurrentHashMap<>();
    private final GenerationContext previous;

    private GenerationContext(GenerationContext previous) {
        this.previous = previous;
    }

    public static GenerationContext open() {
        GenerationContext context = new GenerationContext(CURRENT.get());
        CURRENT.set(context);
        return context;
    }

    private static GenerationContext current() {
        GenerationContext context = CURRENT.get();
        return context == null ? LEGACY : context;
    }

    public static <T> T get(Class<T> key) {
        return key.cast(current().state.get(key));
    }

    public static <T> void set(Class<T> key, T value) {
        ConcurrentMap<Class<?>, Object> state = current().state;
        if (value == null) {
            state.remove(key);
        } else {
            state.put(key, value);
        }
    }

    public static <T> T getOrCreate(Class<T> key, Supplier<? extends T> initializer) {
        ConcurrentMap<Class<?>, Object> state = current().state;
        T existing = key.cast(state.get(key));
        if (existing != null) {
            return existing;
        }
        // Initializers can look up other run state, so do not hold a map lock while calling them.
        T value = initializer.get();
        existing = key.cast(state.putIfAbsent(key, value));
        return existing != null ? existing : value;
    }

    @Override
    public void close() {
        if (CURRENT.get() != this) {
            throw new IllegalStateException("Generation contexts must be closed in reverse order on their own thread.");
        }
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
