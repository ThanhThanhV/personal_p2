package com.xdp.inv.migrate.service.revalue;

import com.xdp.inv.migrate.controller.InventoryRevalueController;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult.Difference;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Binding/envelope HTTP thật ở MVC standalone; không khẳng định gateway/auth beta đã triển khai. */
class InventoryRevalueHttpContractTest {

    private final InventoryRevalueService service = mock(InventoryRevalueService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new InventoryRevalueController(service)).build();

    @Test
    void fullSizeCompanyAndDefaultCheckBindAndErrorsKeepDetailedIssueEnvelope() throws Exception {
        when(service.revalue(any(), any())).thenThrow(RevalueRows.error("NEGATIVE_LOT", "lot_master",
                RevalueFixture.row("id", 501, "lot_id", 501), "Lô thiếu tồn tại ngày phiếu GI-TEST."));
        mvc.perform(post("/migrate-data/inventory/revalue").header("cid", "8399534749773824")
                        .header("uid", "tester").queryParam("key", "test-only-key")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"reason":"Kiểm tra giá nhập 0","documents":[{"code":"GR-TEST",
                                  "action":"CORRECT_SOURCE_COST","items":[{"transactionId":101,"newUnitCost":0}]}]}
                                """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(InventoryWorkspaceValidationException.CODE))
                .andExpect(jsonPath("$.data.readyToApply").value(false))
                .andExpect(jsonPath("$.data.issues[0].rule").value("NEGATIVE_LOT"))
                .andExpect(jsonPath("$.data.issues[0].lot_id").value(501));
        ArgumentCaptor<RequestContext> context = ArgumentCaptor.forClass(RequestContext.class);
        ArgumentCaptor<InventoryRevalueRequest> request = ArgumentCaptor.forClass(InventoryRevalueRequest.class);
        verify(service).revalue(context.capture(), request.capture());
        assertThat(context.getValue().getCompanyId()).isEqualTo(8399534749773824L);
        assertThat(request.getValue().getCheck()).isTrue();
        assertThat(request.getValue().getKey()).isEqualTo("test-only-key");
        assertThat(request.getValue().getDocuments().getFirst().getItems().getFirst().getNewUnitCost()).isZero();
    }

    @Test
    void responseSerializesMoneyAndNestedSnapshotsAsPlainJson() throws Exception {
        Difference difference = new Difference("lot_master", 501, Map.of("unit_cost", BigDecimal.ZERO),
                Map.of("unit_cost", new BigDecimal("120"), "old_data", Map.of("lastCost", new BigDecimal("100"))));
        when(service.revalue(any(), any())).thenReturn(new InventoryRevalueResult("CHECKED", "Đã kiểm tra",
                8399534749773824L, "inventory-revalue-1", true, "a".repeat(64), "SITE", "2026-06-01",
                List.of(), List.of(20L), 1, Map.of("lot_master", 1L), List.of(difference), false,
                Map.of("siteMinusLayerValue", BigDecimal.ZERO), List.of(), "DEFERRED"));
        mvc.perform(post("/migrate-data/inventory/revalue").header("cid", "8399534749773824")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.companyId").value(8399534749773824L))
                .andExpect(jsonPath("$.data.differences[0].after.unit_cost").value(120))
                .andExpect(jsonPath("$.data.differences[0].after.old_data.lastCost").value(100))
                .andExpect(jsonPath("$.data.glStatus").value("DEFERRED"));
    }

    @Test
    void missingCompanyIsRejectedBeforeService() throws Exception {
        mvc.perform(post("/migrate-data/inventory/revalue").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void physicalMutationIsRejectedDuringHttpBindingBeforeService() throws Exception {
        mvc.perform(post("/migrate-data/inventory/revalue").header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"documents":[{"code":"GR-TEST","items":[{"transactionId":101,"quantity":999}]}]}
                                """))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
