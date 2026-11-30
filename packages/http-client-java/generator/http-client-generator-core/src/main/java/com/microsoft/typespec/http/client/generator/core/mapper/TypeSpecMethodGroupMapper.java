// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.mapper;

import com.microsoft.typespec.http.client.generator.core.GenerationContext;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.Client;
import com.microsoft.typespec.http.client.generator.core.util.ClientModelUtil;
import com.microsoft.typespec.http.client.generator.core.util.SchemaUtil;

/**
 * Mapper entry point for TypeSpec-specific method group customizations.
 */
public class TypeSpecMethodGroupMapper extends MethodGroupMapper {

    protected TypeSpecMethodGroupMapper() {
        super();
    }

    public static TypeSpecMethodGroupMapper getInstance() {
        return GenerationContext.getOrCreate(TypeSpecMethodGroupMapper.class, TypeSpecMethodGroupMapper::new);
    }

    @Override
    protected String getServiceClientName(Client client) {
        // TypeSpec will not automatically append "Client" to the service client name.
        String baseName = SchemaUtil.getJavaName(client);
        return ClientModelUtil.getClientImplementClassName(baseName);
    }
}
