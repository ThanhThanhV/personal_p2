package com.xdp.inv.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.SoTransactionService;
import com.xdp.inv.service.stock.ItemWarehouseAvailabilityService;
import com.xdp.inv.service.stock.ItemWarehouseSuggestionService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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

class ItemWarehouseAvailabilityContractTest {

    private final ItemWarehouseAvailabilityService service = mock(ItemWarehouseAvailabilityService.class);

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ItemWarehouseController(
            mock(ItemWarehouseService.class), mock(SoTransactionService.class), service, mock(ItemWarehouseSuggestionService.class))).build();

    @Test
    void httpContractBindsOffsetInstantsAndReturnsTheStandardEnvelope() throws Exception {
        ItemWarehouseAvailabilityRow row = new ItemWarehouseAvailabilityRow();
        row.setOnHand(new BigDecimal("100"));
        row.setAllocated(new BigDecimal("30"));
        row.setAvailable(new BigDecimal("70"));
        row.setAllocatedSo(new BigDecimal("20"));
        row.setAllocatedDo(new BigDecimal("3"));
        row.setAllocatedGi(new BigDecimal("7"));

        ItemWarehouseAvailabilityResponse response = new ItemWarehouseAvailabilityResponse();
        response.setContent(List.of(row));
        when(service.search(any(), any())).thenReturn(response);

        mvc.perform(post("/item-warehouse/availability")
                        .header("cid", 137)
                        .header("uid", "consumer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "itemIds": [20],
                                  "warehouseIds": [31],
                                  "siteIds": [30],
                                  "locationIds": [40],
                                  "fromDate": "2026-10-02T07:00:00+07:00",
                                  "toDate": "2026-10-03T00:00:00Z"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.content[0].onHand").value(100))
                .andExpect(jsonPath("$.data.content[0].allocated").value(30))
                .andExpect(jsonPath("$.data.content[0].available").value(70))
                .andExpect(jsonPath("$.data.content[0].allocatedSo").value(20))
                .andExpect(jsonPath("$.data.content[0].allocatedDo").value(3))
                .andExpect(jsonPath("$.data.content[0].allocatedGi").value(7))
                .andExpect(jsonPath("$.data.content[0].allocations").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].allocationCount").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].allocationsTruncated").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].history").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].current").doesNotExist())
                .andExpect(jsonPath("$.data.historical").doesNotExist());

        ArgumentCaptor<RequestContext> context = ArgumentCaptor.forClass(RequestContext.class);
        ArgumentCaptor<ItemWarehouseAvailabilityRequest> request = ArgumentCaptor.forClass(
                ItemWarehouseAvailabilityRequest.class);
        verify(service).search(context.capture(), request.capture());

        assertThat(context.getValue().getCompanyId()).isEqualTo(137L);
        assertThat(context.getValue().getRequester()).isEqualTo("consumer");
        assertThat(request.getValue().getFromDate()).isEqualTo(Instant.parse("2026-10-02T00:00:00Z"));
        assertThat(request.getValue().getLocationIds()).containsExactly(40L);
        assertThat(request.getValue().getSize()).isEqualTo(50);
    }

    @Test
    void malformedDateOrMissingTenantNeverReachesService() throws Exception {
        mvc.perform(post("/item-warehouse/availability")
                        .header("cid", 137)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromDate\":\"2026-10-02\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/item-warehouse/availability")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void swaggerExamplesAndEveryNewFieldHaveUsableSchemas() throws Exception {
        Method method = ItemWarehouseController.class.getDeclaredMethod("availability",
                Long.class, String.class, ItemWarehouseAvailabilityRequest.class);
        assertThat(method.getAnnotation(ActionMapping.class)).isNotNull();
        assertThat(method.getAnnotation(Operation.class).description()).contains("HIỆN TẠI", "[fromDate,toDate)");
        assertThat(method.getAnnotation(ApiResponses.class).value()).hasSize(2);

        RequestBody body = method.getParameters()[2].getAnnotation(RequestBody.class);
        assertThat(body.required()).isTrue();

        for (ExampleObject example : body.content()[0].examples()) {
            JsonNode json = new ObjectMapper().readTree(example.value());
            assertThat(json.get("itemIds").isArray()).isTrue();
            assertThat(json.has("allocationLimit")).isFalse();
        }

        for (Class<?> type : List.of(
                ItemWarehouseAvailabilityRequest.class,
                ItemWarehouseAvailabilityResponse.class,
                ItemWarehouseAvailabilityRow.class
        )) {
            Schema<?> schema = ModelConverters.getInstance().readAll(type).get(type.getSimpleName());
            assertThat(schema).isNotNull();

            schema.getProperties().forEach((name, property) -> {
                Schema<?> field = (Schema<?>) property;

                if (field.get$ref() != null) {
                    String reference = field.get$ref().substring(field.get$ref().lastIndexOf('/') + 1);
                    field = ModelConverters.getInstance().readAll(type).get(reference);
                }

                assertThat(field).as(type.getSimpleName() + "." + name).isNotNull();
                assertThat(field.getDescription()).as(type.getSimpleName() + "." + name).isNotBlank();
            });
        }

        Schema<?> rowSchema = ModelConverters.getInstance().readAll(ItemWarehouseAvailabilityRow.class)
                .get("ItemWarehouseAvailabilityRow");
        assertThat(rowSchema.getProperties())
                .containsKeys("onHand", "allocated", "available", "allocatedSo", "allocatedDo", "allocatedGi")
                .doesNotContainKeys("history", "current", "openingOnHand", "inbound", "outbound", "closingOnHand",
                        "allocations", "allocationCount", "allocationsTruncated");

        Schema<?> requestSchema = ModelConverters.getInstance().readAll(ItemWarehouseAvailabilityRequest.class)
                .get("ItemWarehouseAvailabilityRequest");
        assertThat(requestSchema.getProperties()).doesNotContainKey("allocationLimit");

        Schema<?> envelope = ModelConverters.getInstance().readAll(ItemWarehouseController.AvailabilityEnvelope.class)
                .get("ItemWarehouseAvailabilityEnvelope");
        assertThat(envelope.getProperties()).containsKey("data");
        assertThat(envelope.getProperties().get("data").get$ref()).endsWith("/ItemWarehouseAvailabilityResponse");
    }

    @Test
    void absentHoldTypesAreOmittedFromJson() {
        ItemWarehouseAvailabilityRow row = new ItemWarehouseAvailabilityRow();
        row.setOnHand(new BigDecimal("100"));
        row.setAllocated(BigDecimal.ZERO);
        row.setAvailable(new BigDecimal("100"));

        JsonNode withoutHolds = new ObjectMapper().valueToTree(row);
        assertThat(withoutHolds.has("allocatedSo")).isFalse();
        assertThat(withoutHolds.has("allocatedDo")).isFalse();
        assertThat(withoutHolds.has("allocatedGi")).isFalse();
        assertThat(withoutHolds.get("allocated").decimalValue()).isZero();

        row.setAllocatedSo(new BigDecimal("5"));
        JsonNode withSo = new ObjectMapper().valueToTree(row);
        assertThat(withSo.get("allocatedSo").decimalValue()).isEqualByComparingTo("5");
        assertThat(withSo.has("allocatedDo")).isFalse();
        assertThat(withSo.has("allocatedGi")).isFalse();
    }
}
