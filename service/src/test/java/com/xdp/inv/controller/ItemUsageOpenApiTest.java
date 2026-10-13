package com.xdp.inv.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.repository.ItemUnitUsageRepository;
import com.xdp.scm_inv.sdk.dto.ItemUsageDTO;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.models.media.Schema;
import org.junit.jupiter.api.Test;

import java.lang.reflect.ParameterizedType;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ItemUsageOpenApiTest {

    @Test
    void generatedSchemaDocumentsEveryFieldAndKeepsStorageSourcesAsAnEnumArray() {
        Map<String, Schema> schemas = ModelConverters.getInstance().readAll(ItemUsageDTO.class);
        Schema<?> dto = schemas.get("ItemUsageDTO");

        assertThat(dto.getProperties()).containsOnlyKeys(
                "found", "storageChecked", "unit", "pricingMethod", "documentCode", "documentStatus",
                "storageSources", "targetUnit", "unitChangeValid", "unitChangeMessage", "inactiveChecked", "inactiveMessage");
        assertThat(dto.getRequired()).containsExactlyInAnyOrder("found", "storageChecked", "storageSources");
        dto.getProperties().values().forEach(property -> {
            Schema<?> field = (Schema<?>) property;
            assertThat(field.getDescription()).isNotBlank();
        });

        Schema<?> sources = (Schema<?>) dto.getProperties().get("storageSources");
        assertThat(sources.getType()).isEqualTo("array");
        assertThat(sources.getItems().getType()).isEqualTo("string");
        assertThat(sources.getItems().getEnum()).isEqualTo(
                Arrays.stream(ItemUnitUsageRepository.Source.values()).map(Enum::name).toList());
        assertThat(((Schema<?>) dto.getProperties().get("documentStatus")).getType()).isEqualTo("integer");
        assertThat(((Schema<?>) dto.getProperties().get("unitChangeValid")).getType()).isEqualTo("boolean");
    }

    @Test
    void endpointUsesItsGenericResponseEnvelopeWithTypedData() throws NoSuchMethodException {
        var method = ItemUsageController.class.getMethod(
                "check", Long.class, String.class, String.class, boolean.class, String.class, boolean.class);
        var operation = method.getAnnotation(Operation.class);
        var success = Arrays.stream(operation.responses())
                .filter(response -> "200".equals(response.responseCode())).findFirst().orElseThrow();
        assertThat(success.useReturnTypeSchema()).isTrue();

        var responseType = ((ParameterizedType) method.getGenericReturnType()).getActualTypeArguments()[0];
        var resolved = ModelConverters.getInstance().resolveAsResolvedSchema(
                new AnnotatedType(responseType).resolveAsRef(true));
        Schema<?> envelope = resolved.referencedSchemas.get(resolved.schema.get$ref().replace("#/components/schemas/", ""));
        assertThat(envelope.getProperties()).containsKeys("code", "success", "message", "data");
        assertThat(((Schema<?>) envelope.getProperties().get("data")).get$ref()).endsWith("/ItemUsageDTO");
        assertThat(resolved.referencedSchemas).containsKey("ItemUsageDTO");
    }

    @Test
    void examplesKeepBusinessDecisionsInsideSuccessfulEnvelopeAndNumericCodesOnFailures() throws Exception {
        var method = ItemUsageController.class.getMethod(
                "check", Long.class, String.class, String.class, boolean.class, String.class, boolean.class);
        var mapper = new ObjectMapper();
        for (var response : method.getAnnotation(Operation.class).responses()) {
            for (var example : response.content()[0].examples()) {
                var json = mapper.readTree(example.value());
                if ("200".equals(response.responseCode())) {
                    assertThat(json.path("code").asText()).isEqualTo("0");
                    assertThat(json.path("success").asBoolean()).isTrue();
                    assertThat(json.path("data").path("storageSources").isArray()).isTrue();
                    ItemUsageDTO data = mapper.treeToValue(json.path("data"), ItemUsageDTO.class);
                    assertThat(data.found()).isNotNull();
                    assertThat(data.storageChecked()).isNotNull();
                    if (data.targetUnit() != null) {
                        assertThat(data.unitChangeValid()).isNotNull();
                        if (!data.unitChangeValid()) {
                            assertThat(data.unitChangeMessage()).isNotBlank();
                        }
                    }
                } else {
                    assertThat(json.path("code").asText()).matches("SCM-INV-\\d+");
                    assertThat(json.path("success").asBoolean()).isFalse();
                    assertThat(json.path("message").asText()).isNotBlank();
                }
            }
        }
    }
}
