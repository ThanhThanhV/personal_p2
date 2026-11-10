package com.xdp.inv.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilitySummary;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.SoTransactionService;
import com.xdp.inv.service.stock.ItemWarehouseAvailabilityService;
import com.xdp.inv.service.stock.ItemWarehouseSuggestionService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.models.media.Schema;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ItemWarehouseAvailabilityListContractTest {

    private final ItemWarehouseAvailabilityService service = mock(ItemWarehouseAvailabilityService.class);

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ItemWarehouseController(
            mock(ItemWarehouseService.class), mock(SoTransactionService.class), service, mock(ItemWarehouseSuggestionService.class))).build();

    @Test
    void bindsCodesAndOffsetDatesAndReturnsIdsNamesAndSiteTotalsWithoutPaging() throws Exception {
        ItemWarehouseAvailabilityRow row = new ItemWarehouseAvailabilityRow();
        row.setItemId(20L);
        row.setItemCode("ITEM");
        row.setItemName("Hàng hóa");
        row.setSiteId(30L);
        row.setSiteCode("SITE");
        row.setSiteName("Nhà máy");
        row.setUnit("KG");
        row.setOnHand(new BigDecimal("100"));
        row.setAllocated(new BigDecimal("30"));
        row.setAvailable(new BigDecimal("70"));

        ItemWarehouseAvailabilitySummary total = new ItemWarehouseAvailabilitySummary();
        total.setSiteId(30L);
        total.setSiteCode("SITE");
        total.setSiteName("Nhà máy");
        total.setUnit("KG");
        total.setOnHand(row.getOnHand());
        total.setAllocated(row.getAllocated());
        total.setAvailable(row.getAvailable());

        ItemWarehouseAvailabilityListResponse response = new ItemWarehouseAvailabilityListResponse();
        response.setTotalElements(1);
        response.setContent(List.of(row));
        response.setSummary(List.of(total));
        when(service.list(any(), any())).thenReturn(response);

        mvc.perform(post("/item-warehouse/availability/list")
                        .header("cid", 137).header("uid", "psp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"siteCodes":["SITE"],"itemCodes":["ITEM"],
                                 "fromDate":"2026-10-02T07:00:00+07:00","toDate":"2026-10-03T00:00:00Z"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].itemId").value(20))
                .andExpect(jsonPath("$.data.content[0].itemName").value("Hàng hóa"))
                .andExpect(jsonPath("$.data.content[0].siteId").value(30))
                .andExpect(jsonPath("$.data.content[0].siteName").value("Nhà máy"))
                .andExpect(jsonPath("$.data.content[0].onHand").value(100))
                .andExpect(jsonPath("$.data.content[0].allocated").value(30))
                .andExpect(jsonPath("$.data.content[0].available").value(70))
                .andExpect(jsonPath("$.data.summary[0].siteId").value(30))
                .andExpect(jsonPath("$.data.summary[0].siteName").value("Nhà máy"))
                .andExpect(jsonPath("$.data.summary[0].available").value(70))
                .andExpect(jsonPath("$.data.page").doesNotExist())
                .andExpect(jsonPath("$.data.size").doesNotExist());

        ArgumentCaptor<RequestContext> context = ArgumentCaptor.forClass(RequestContext.class);
        ArgumentCaptor<ItemWarehouseAvailabilityListRequest> request = ArgumentCaptor.forClass(
                ItemWarehouseAvailabilityListRequest.class);
        verify(service).list(context.capture(), request.capture());
        assertThat(context.getValue().getCompanyId()).isEqualTo(137L);
        assertThat(context.getValue().getRequester()).isEqualTo("psp");
        assertThat(request.getValue().getItemCodes()).containsExactly("ITEM");
        assertThat(request.getValue().getSiteCodes()).containsExactly("SITE");
        assertThat(request.getValue().getFromDate()).isEqualTo(Instant.parse("2026-10-02T00:00:00Z"));
        assertThat(request.getValue().getToDate()).isEqualTo(Instant.parse("2026-10-03T00:00:00Z"));
    }

    @Test
    void rejectsMalformedDateAndMissingTenantBeforeService() throws Exception {
        mvc.perform(post("/item-warehouse/availability/list").header("cid", 137)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fromDate\":\"2026-10-02\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/item-warehouse/availability/list")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void emptyFiltersReturnEmptyListsThroughTheRealService() throws Exception {
        MockMvc realMvc = MockMvcBuilders.standaloneSetup(new ItemWarehouseController(
                mock(ItemWarehouseService.class), mock(SoTransactionService.class),
                new ItemWarehouseAvailabilityService(null, null), mock(ItemWarehouseSuggestionService.class))).build();
        realMvc.perform(post("/item-warehouse/availability/list").header("cid", 137)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.content").isEmpty())
                .andExpect(jsonPath("$.data.summary").isEmpty());
    }

    @Test
    void swaggerDescribesDatesCodesTotalsAndNoPagination() throws Exception {
        Method method = ItemWarehouseController.class.getDeclaredMethod("listAvailability",
                Long.class, String.class, ItemWarehouseAvailabilityListRequest.class);
        assertThat(method.getAnnotation(ActionMapping.class)).isNotNull();
        assertThat(method.getAnnotation(Operation.class).description())
                .contains("HIỆN TẠI", "[fromDate,toDate)", "không phân trang");
        RequestBody body = method.getParameters()[2].getAnnotation(RequestBody.class);
        for (ExampleObject example : body.content()[0].examples()) {
            JsonNode json = new ObjectMapper().readTree(example.value());
            assertThat(json.has("siteCodes")).isTrue();
            assertThat(json.has("itemCodes")).isTrue();
            assertThat(json.has("fromDate")).isTrue();
            assertThat(json.has("toDate")).isTrue();
        }

        for (Class<?> type : List.of(ItemWarehouseAvailabilityListRequest.class,
                ItemWarehouseAvailabilityListResponse.class, ItemWarehouseAvailabilityRow.class,
                ItemWarehouseAvailabilitySummary.class)) {
            Schema<?> schema = ModelConverters.getInstance().readAll(type).get(type.getSimpleName());
            assertThat(schema).isNotNull();
            assertThat(schema.getProperties()).doesNotContainKeys("page", "size");
            schema.getProperties().forEach((name, field) ->
                    assertThat(((Schema<?>) field).getDescription()).as(type.getSimpleName() + "." + name)
                            .isNotBlank());
        }
        Schema<?> envelope = ModelConverters.getInstance()
                .readAll(ItemWarehouseController.AvailabilityListEnvelope.class)
                .get("ItemWarehouseAvailabilityListEnvelope");
        assertThat(envelope.getProperties().get("data").get$ref())
                .endsWith("/ItemWarehouseAvailabilityListResponse");
    }
}
