package com.xdp.inv.controller;

import com.xdp.inv.dto.request.StockLimitAvailabilityRequest;
import com.xdp.inv.dto.response.StockLimitAvailabilityRow;
import com.xdp.inv.service.stock.StockLimitAvailabilityService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StockLimitAvailabilityContractTest {
    private final StockLimitAvailabilityService service = mock(StockLimitAvailabilityService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new StockLimitAvailabilityController(service)).build();

    @Test
    void bindsMultipleCodesAndReturnsCurrentStockWithoutCompanyTotalsOrEvaluation() throws Exception {
        StockLimitAvailabilityRow row = new StockLimitAvailabilityRow();
        row.setItemCode("A");
        row.setOnHand(BigDecimal.TEN);
        row.setMinOnHand(0);
        row.setSiteCode("S1");
        row.setWarehouseCode("W1");
        when(service.search(any(), any())).thenReturn(List.of(row));
        mvc.perform(post("/stock-limit/availability").header("cid", 137)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"itemCodes":["A","B"],"siteCodes":["S1","S2"],
                                 "warehouseCodes":["W1","W2"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].itemCode").value("A"))
                .andExpect(jsonPath("$.data[0].onHand").value(10))
                .andExpect(jsonPath("$.data[0].minOnHand").value(0))
                .andExpect(jsonPath("$.data[0].maxOnHand").isEmpty())
                .andExpect(jsonPath("$.data[0].siteCode").value("S1"))
                .andExpect(jsonPath("$.data[0].warehouseCode").value("W1"))
                .andExpect(jsonPath("$.data[0].companyOnHand").doesNotExist())
                .andExpect(jsonPath("$.data[0].belowMin").doesNotExist())
                .andExpect(jsonPath("$.data[0].aboveMax").doesNotExist());
        ArgumentCaptor<RequestContext> context = ArgumentCaptor.forClass(RequestContext.class);
        ArgumentCaptor<StockLimitAvailabilityRequest> request =
                ArgumentCaptor.forClass(StockLimitAvailabilityRequest.class);
        verify(service).search(context.capture(), request.capture());
        assertThat(context.getValue().getCompanyId()).isEqualTo(137L);
        assertThat(context.getValue().getRequester()).isEqualTo("system");
        assertThat(request.getValue().getItemCodes()).containsExactlyInAnyOrder("A", "B");
        assertThat(request.getValue().getSiteCodes()).containsExactlyInAnyOrder("S1", "S2");
        assertThat(request.getValue().getWarehouseCodes()).containsExactlyInAnyOrder("W1", "W2");
        assertThat(StockLimitAvailabilityController.class.getMethod("availability", Long.class, String.class,
                StockLimitAvailabilityRequest.class).getAnnotation(ActionMapping.class)).isNotNull();
    }

    @Test
    void bindsDateRangeWithOffsetAndWarehouseWithoutSite() throws Exception {
        when(service.search(any(), any())).thenReturn(List.of());
        mvc.perform(post("/stock-limit/availability").header("cid", 137)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"itemCodes":["A"],"warehouseCodes":["W1"],
                                 "fromDate":"2026-11-01T00:00:00+07:00",
                                 "toDate":"2026-12-01T00:00:00+07:00"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        ArgumentCaptor<StockLimitAvailabilityRequest> request =
                ArgumentCaptor.forClass(StockLimitAvailabilityRequest.class);
        verify(service).search(any(), request.capture());
        assertThat(request.getValue().getFromDate()).isEqualTo(Instant.parse("2026-10-31T17:00:00Z"));
        assertThat(request.getValue().getToDate()).isEqualTo(Instant.parse("2026-11-30T17:00:00Z"));
        assertThat(request.getValue().getSiteCodes()).isNull();
    }

    @Test
    void malformedJsonAndMissingTenantNeverReachService() throws Exception {
        mvc.perform(post("/stock-limit/availability").header("cid", 137)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"toDate\":\"2026-11-30\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/stock-limit/availability").header("cid", 137)
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/stock-limit/availability")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCodes\":[\"A\"]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
