package com.xdp.inv.service.external;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chạy HTTP thật với Postman simulation opt-in, không kết nối SO/DB dùng chung. */
@EnabledIfEnvironmentVariable(named = "SCM_SO_SIMULATION_URL", matches = "http://localhost:[0-9]+/sales")
class DoInventoryReferenceClientSimulationTest {
    @Test
    void readsTheExistingApprovedDoContractOverHttp() {
        DoInventoryReferenceClient client = new DoInventoryReferenceClient(RestClient.create());
        ReflectionTestUtils.setField(client, "baseUrl", System.getenv("SCM_SO_SIMULATION_URL"));
        ReflectionTestUtils.setField(client, "serviceKey", "simulation-key");

        List<DoTransactionDTO> rows = client.getApprovedDoLinesForInventory(RequestContext.of(137L, "tester"), Set.of(200L));

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(200L);
            assertThat(row.getRefHeaderCode()).isEqualTo("DO-001");
            assertThat(row.getItemCode()).isEqualTo("HH-001");
            assertThat(row.getQuantity()).isEqualByComparingTo("100");
        });
    }

    @Test
    void validatesRecordsAndReleasesUsageThroughTheRealHttpClient() {
        DoInventoryReferenceClient client = new DoInventoryReferenceClient(RestClient.create());
        ReflectionTestUtils.setField(client, "baseUrl", System.getenv("SCM_SO_SIMULATION_URL"));
        ReflectionTestUtils.setField(client, "serviceKey", "simulation-key");
        RequestContext context = RequestContext.of(137L, "tester");
        RefUsageSoDTO request = RefUsageSoDTO.builder()
                .sourceType("DO").sourceCode("DO-001").sourceTransId(200L)
                .targetType("INV-GI").targetCode("GI-001").targetTransId(1L).targetItemCode("HH-001")
                .quantity(BigDecimal.TEN).unit("PCS").build();
        List<RefUsageSoDTO> checked = client.validateDoGiUsages(context, List.of(request));
        assertThat(checked.getFirst().getBaseQuantity()).isEqualByComparingTo("10");
        client.recordDoGiUsages(context, checked);
        client.releaseDoGiUsages(context, checked);
        request.setQuantity(new BigDecimal("101"));
        assertThatThrownBy(() -> client.validateDoGiUsages(context, List.of(request)))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("8681");
                    assertThat(failure.getArgs()).contains(
                            "DO-001 / HH-001 Steel: remaining 100 PCS, requested 101 PCS");
                });
    }
}
