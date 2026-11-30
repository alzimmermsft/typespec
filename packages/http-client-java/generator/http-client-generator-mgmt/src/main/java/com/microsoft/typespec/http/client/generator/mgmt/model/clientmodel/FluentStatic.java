// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.mgmt.model.clientmodel;

import com.microsoft.typespec.http.client.generator.core.GenerationContext;
import com.microsoft.typespec.http.client.generator.core.model.clientmodel.Client;
import com.microsoft.typespec.http.client.generator.mgmt.util.FluentJavaSettings;

/**
 * Convenient class for global variables.
 *
 * Avoid using it unless no better solution.
 */
public class FluentStatic {

    private Client client;

    private FluentClient fluentClient;

    private FluentJavaSettings fluentJavaSettings;

    private FluentStatic() {
    }

    private static FluentStatic current() {
        return GenerationContext.getOrCreate(FluentStatic.class, FluentStatic::new);
    }

    /**
     * @return the client on service client and method groups.
     */
    public static Client getClient() {
        return current().client;
    }

    public static void setClient(Client client) {
        current().client = client;
    }

    /**
     * @return the client on Fluent manager, resource collections and instances (models)
     */
    public static FluentManager getFluentManager() {
        return current().fluentClient.getManager();
    }

    public static void setFluentClient(FluentClient fluentClient) {
        current().fluentClient = fluentClient;
    }

    /**
     * @return settings for Fluent.
     */
    public static FluentJavaSettings getFluentJavaSettings() {
        return current().fluentJavaSettings;
    }

    public static void setFluentJavaSettings(FluentJavaSettings fluentJavaSettings) {
        current().fluentJavaSettings = fluentJavaSettings;
    }
}
