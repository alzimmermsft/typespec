// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.microsoft.typespec.http.client.generator.core.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.Language;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.Languages;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.Parameter;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.Request;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.Schema;
import com.microsoft.typespec.http.client.generator.core.extension.model.codemodel.StringSchema;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClientMethodParameterProcessorTests {
    @Test
    void cachesBothPlansAndKeepsSignatureMembershipByParameter() {
        Parameter first = stringParameter("first");
        Parameter second = stringParameter("second");
        Parameter notInSignature = stringParameter("first");
        Request request = new Request();
        request.setParameters(List.of(first, notInSignature, second));
        request.setSignatureParameters(List.of(second, first));
        ClientMethodParameterProcessor processor = new ClientMethodParameterProcessor(request, false);

        ClientMethodParametersDetails normal = processor.plan(false);
        ClientMethodParametersDetails binary = processor.plan(true);
        assertSame(normal, processor.plan(false));
        assertSame(binary, processor.plan(true));
        assertNotSame(normal, binary);
        assertEquals(List.of(first, second),
            normal.getParameterTuples()
                .map(tuple -> tuple.codeModelParameter)
                .collect(java.util.stream.Collectors.toList()));
    }

    private static Parameter stringParameter(String name) {
        Language language = new Language();
        language.setName(name);
        Languages languages = new Languages();
        languages.setJava(language);
        languages.setDefault(language);
        Parameter parameter = new Parameter();
        parameter.setLanguage(languages);
        StringSchema schema = new StringSchema();
        schema.setType(Schema.AllSchemaTypes.STRING);
        parameter.setSchema(schema);
        return parameter;
    }
}
