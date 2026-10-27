package com.xdp.inv.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.response.ItemWarehouseSuggestResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemSuggestResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Đảm bảo cột HSD từ query không bị mất khi projection được trả thành JSON cho giao diện. */
class ItemExpirySuggestProjectionTest {

    private final SpelAwareProxyProjectionFactory projectionFactory = new SpelAwareProxyProjectionFactory();

    private final ObjectMapper objectMapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(classes = {ItemSuggestResponse.class, ItemWarehouseSuggestResponse.class})
    void formulaPolicyIsExposedInSuggestResponse(Class<?> projectionType) {
        Object projection = projectionFactory.createProjection(projectionType, Map.of(
                "expiryManaged", true,
                "expiryCalculationMethod", ExpiryCalculationMethod.TRANSACTION_DATE,
                "expiryDays", 30,
                "expiryPolicyVersion", 3L));

        JsonNode json = objectMapper.valueToTree(projection);

        assertThat(json.path("expiryManaged").booleanValue()).isTrue();
        assertThat(json.path("expiryCalculationMethod").textValue())
                .isEqualTo(ExpiryCalculationMethod.TRANSACTION_DATE);
        assertThat(json.path("expiryDays").intValue()).isEqualTo(30);
        assertThat(json.path("expiryPolicyVersion").longValue()).isEqualTo(3L);
    }

    @ParameterizedTest
    @ValueSource(classes = {ItemSuggestResponse.class, ItemWarehouseSuggestResponse.class})
    void manualPolicyPreservesNullExpiryDays(Class<?> projectionType) {
        Object projection = projectionFactory.createProjection(projectionType, Map.of(
                "expiryManaged", true,
                "expiryCalculationMethod", ExpiryCalculationMethod.MANUAL,
                "expiryPolicyVersion", 4L));

        JsonNode json = objectMapper.valueToTree(projection);

        assertThat(json.path("expiryManaged").booleanValue()).isTrue();
        assertThat(json.path("expiryCalculationMethod").textValue())
                .isEqualTo(ExpiryCalculationMethod.MANUAL);
        assertThat(json.path("expiryDays").isNull()).isTrue();
        assertThat(json.path("expiryPolicyVersion").longValue()).isEqualTo(4L);
    }
}
