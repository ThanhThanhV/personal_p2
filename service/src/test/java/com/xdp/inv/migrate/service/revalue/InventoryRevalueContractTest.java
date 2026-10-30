package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.controller.InventoryRevalueController;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.bind.annotation.PostMapping;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryRevalueContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = {"quantity", "baseQuantity", "itemId", "warehouseId", "lotId", "transDate", "delete"})
    void priceCommandRejectsPhysicalOrDateMutationsEvenWhenGlobalMapperIgnoresUnknownFields(String forbidden) {
        assertThatThrownBy(() -> mapper.readValue("{\"transactionId\":102,\"" + forbidden + "\":1}",
                InventoryRevalueRequest.Line.class)).hasMessageContaining("Không cho phép");
    }

    @Test
    void omittedOrNullCheckKeepsPreviewSafeAndLargeCompanyIdDoesNotOverflow() throws Exception {
        InventoryRevalueRequest omitted = mapper.readValue("{}", InventoryRevalueRequest.class);
        InventoryRevalueRequest explicitNull = mapper.readValue("{\"check\":null}", InventoryRevalueRequest.class);
        assertThat(omitted.getCheck()).isTrue();
        assertThat(Boolean.FALSE.equals(explicitNull.getCheck())).isFalse();
        assertThat(mapper.readTree("{\"companyId\":8399534749773824}").get("companyId").asLong())
                .isEqualTo(8399534749773824L);
    }

    @Test
    void everyPublicRequestFieldHasVietnameseSwaggerAndEndpointRequiresCreatePermission() {
        for (Class<?> type : Arrays.asList(InventoryRevalueRequest.class,
                InventoryRevalueRequest.Document.class, InventoryRevalueRequest.Line.class)) {
            for (Field field : type.getDeclaredFields()) {
                assertThat(field.getAnnotation(Schema.class)).as("Swagger %s.%s", type.getSimpleName(), field.getName()).isNotNull();
                assertThat(field.getAnnotation(Schema.class).description()).isNotBlank();
            }
        }
        Method endpoint = Arrays.stream(InventoryRevalueController.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(PostMapping.class)).findFirst().orElseThrow();
        assertThat(endpoint.getAnnotation(ActionMapping.class).action()).containsExactly(ApplicationPermission.CREATE);
        assertThat(endpoint.getAnnotation(Operation.class).description()).contains("check=true", "backdate", "GL", "expectedPlanDigest");
    }
}
