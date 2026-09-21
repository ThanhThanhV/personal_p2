package com.xdp.inv.controller;

import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.math.BigDecimal;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ItemExchangeUiContractTest {
    private final ItemExchangeService service = mock(ItemExchangeService.class);
    private final ItemExchangeController controller = new ItemExchangeController(service);

    @Test void capabilitiesAndPagingDefaultsAreAvailableThroughHttp() throws Exception {
        when(service.isBidirectionalEnabled(7L)).thenReturn(true);
        when(service.findConfigurationPage(any(), eq(101L), isNull(), eq(0), eq(20)))
                .thenReturn(new PageImpl<>(List.of(ItemExchangeDTO.builder().id(9001L).itemId(101L)
                        .status(0).fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).build()),
                        PageRequest.of(0, 20), 1));
        var http = MockMvcBuilders.standaloneSetup(controller).build();
        http.perform(get("/exchange/capabilities").header("cid", "7")).andExpect(status().isOk())
                .andExpect(jsonPath("$..bidirectionalEnabled").value(org.hamcrest.Matchers.hasItem(true)));
        http.perform(get("/exchange/item/101/rules").header("cid", "7").header("uid", "ui"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$..totalElements").value(org.hamcrest.Matchers.hasItem(1)))
                .andExpect(jsonPath("$..status").value(org.hamcrest.Matchers.hasItem(0)));
        verify(service).findConfigurationPage(argThat(c -> c.getCompanyId().equals(7L)), eq(101L), isNull(), eq(0), eq(20));
    }

    @Test void historyPagePassesSelectedPageAndTenantThroughHttp() throws Exception {
        when(service.searchHistory(any(), eq(9001L), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(2, 10), 20));
        MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(new org.springframework.data.web.PageableHandlerMethodArgumentResolver()).build()
                .perform(post("/exchange/9001/history/search?page=2&size=10&sort=createDate,asc").header("cid", "8").header("uid", "ui"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$..page").value(org.hamcrest.Matchers.hasItem(2)));
        verify(service).searchHistory(argThat(c -> c.getCompanyId().equals(8L)), eq(9001L), argThat(p -> p.getPageNumber() == 2 && p.getPageSize() == 10 && p.getSort().getOrderFor("createDate").isAscending()));
    }

    @Test void detailUsesDtoAndRetainsExistingConfigurationFields() {
        var entity = ItemExchange.builder().id(9001L).itemId(101L).companyId(7L)
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).quantityStep(BigDecimal.ONE)
                .status(1).lock(false).build();
        when(service.findById(any(), eq(9001L))).thenReturn(entity);
        var response = controller.findById(7L, "ui", 9001L);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        // Verify transport serialization preserves the fields used by the existing UI.
        var json = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(response.getBody());
        assertThat(json.findValue("fromUnit").asText()).isEqualTo("BOX");
        assertThat(json.findValue("quantityStep").decimalValue()).isEqualByComparingTo(BigDecimal.ONE);
    }
    @Test void atomicReplaceAcceptsOneArrayForTheSelectedCompany() throws Exception {
        when(service.replaceConfiguration(any(), eq(101L), anyList())).thenReturn(List.of());
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(post("/exchange/item/101/replace").header("cid", "137").header("uid", "ui")
                        .contentType("application/json")
                        .content("[{\"fromUnit\":\"BOX\",\"toUnit\":\"PACK\",\"rate\":5,\"quantityStep\":1},{\"fromUnit\":\"BOX\",\"toUnit\":\"EA\",\"rate\":30,\"quantityStep\":1}]"))
                .andExpect(status().isOk());
        verify(service).replaceConfiguration(argThat(c -> c.getCompanyId().equals(137L)), eq(101L), argThat(r ->
                r.size() == 2 && r.get(0).getRate().compareTo(new BigDecimal("5")) == 0));
    }
}
