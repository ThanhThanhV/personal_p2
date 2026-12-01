package com.xdp.inv.service.stock;

import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.request.StockLimitAvailabilityRequest;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.inv.dto.response.StockLimitAvailabilityRow;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StockLimitAvailabilityServiceTest {
    private final ItemWarehouseAvailabilityRepo repository = mock(ItemWarehouseAvailabilityRepo.class);
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    private final StockLimitAvailabilityService service = new StockLimitAvailabilityService(repository, catalog);
    private final RequestContext context = RequestContext.of(137L, "stock-consumer");

    @Test
    void returnsMatchingStockRowsUnchangedWithOptionalItemThresholds() {
        StockLimitAvailabilityRequest request = request();
        request.setItemCodes(Set.of("A", "B"));
        request.setSiteCodes(Set.of("S1", "S2"));
        request.setWarehouseCodes(Set.of("W1", "W2"));
        when(catalog.itemsByCodes(context, request.getItemCodes())).thenReturn(Map.of(
                "A", item("A", 1L, 80, 200), "B", item("B", 2L, null, null)));
        when(catalog.sitesByCodes(context, request.getSiteCodes())).thenReturn(Map.of(
                "S1", SiteDTO.builder().id(10L).code("S1").build(),
                "S2", SiteDTO.builder().id(20L).code("S2").build()));
        when(catalog.warehousesByCodes(context, request.getWarehouseCodes())).thenReturn(Map.of(
                "W1", WarehouseDTO.builder().id(11L).code("W1").build(),
                "W2", WarehouseDTO.builder().id(21L).code("W2").build()));
        ItemWarehouseAvailabilityRow first = stock(1L, 10L, 11L, "50", "5");
        first.setLocationType("WAREHOUSE");
        when(catalog.locationsByIds(context, Set.of())).thenReturn(Map.of());
        ItemWarehouseAvailabilityRow second = stock(2L, 20L, 21L, "7", "9");
        respond(List.of(first, second));

        List<StockLimitAvailabilityRow> rows = service.search(context, request);

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getOnHand()).isEqualByComparingTo("50");
        assertThat(rows.get(0).getAvailable()).isEqualByComparingTo("45");
        assertThat(rows.get(0).getSiteCode()).isEqualTo("S1");
        assertThat(rows.get(0).getWarehouseCode()).isEqualTo("W1");
        assertThat(rows.get(0).getLocationType()).isEqualTo("WAREHOUSE");
        assertThat(rows.get(0).getMinOnHand()).isEqualTo(80);
        assertThat(rows.get(0).getMaxOnHand()).isEqualTo(200);
        assertThat(rows.get(0).getMinMaxUnit()).isEqualTo("EA");
        assertThat(rows.get(1).getMinOnHand()).isNull();
        assertThat(rows.get(1).getMaxOnHand()).isNull();
        assertThat(rows.get(1).getAvailable()).isEqualByComparingTo("-2");
        ArgumentCaptor<ItemWarehouseAvailabilityListRequest> filter =
                ArgumentCaptor.forClass(ItemWarehouseAvailabilityListRequest.class);
        verify(repository).list(eq(137L), filter.capture(), eq(null), eq(false));
        assertThat(filter.getValue().getItemIds()).containsExactlyInAnyOrder(1L, 2L);
        assertThat(filter.getValue().getSiteIds()).containsExactlyInAnyOrder(10L, 20L);
        assertThat(filter.getValue().getWarehouseIds()).containsExactlyInAnyOrder(11L, 21L);
        assertThat(first.getItemCode()).isNull();
    }

    @Test
    void keepsEachWarehouseRowAndRawThresholdValuesForTheCallerToSaveAndValidate() {
        StockLimitAvailabilityRequest request = request();
        when(catalog.itemsByCodes(context, Set.of("A"))).thenReturn(Map.of("A", item("A", 1L, -1, 0)));
        ItemWarehouseAvailabilityRow first = stock(1L, 10L, 11L, "5", "2");
        ItemWarehouseAvailabilityRow second = stock(1L, 10L, 21L, "6", "1");
        second.setUnit("BOX");
        respond(List.of(first, second));

        List<StockLimitAvailabilityRow> rows = service.search(context, request);

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getOnHand()).isEqualByComparingTo("5");
        assertThat(rows.get(1).getOnHand()).isEqualByComparingTo("6");
        assertThat(rows.get(1).getWarehouseId()).isEqualTo(21L);
        assertThat(rows.get(1).getUnit()).isEqualTo("BOX");
        assertThat(rows.get(1).getMinMaxUnit()).isEqualTo("EA");
        assertThat(rows.get(1).getMinOnHand()).isEqualTo(-1);
        assertThat(rows.get(1).getMaxOnHand()).isZero();
    }

    @Test
    void alwaysReadsCurrentStockAndMissingSiteWarehouseFiltersAreNotAdded() {
        StockLimitAvailabilityRequest request = request();
        when(catalog.itemsByCodes(context, Set.of("A"))).thenReturn(Map.of("A", item("A", 1L, 0, null)));
        when(catalog.sitesByIds(context, Set.of(10L)))
                .thenReturn(Map.of(10L, SiteDTO.builder().id(10L).code("S1").build()));
        when(catalog.warehousesByIds(context, Set.of(11L)))
                .thenReturn(Map.of(11L, WarehouseDTO.builder().id(11L).code("W1").build()));
        respond(List.of(stock(1L, 10L, 11L, "100", "30")));

        StockLimitAvailabilityRow row = service.search(context, request).getFirst();

        assertThat(row.getMinOnHand()).isZero();
        assertThat(row.getMaxOnHand()).isNull();
        assertThat(row.getSiteCode()).isEqualTo("S1");
        assertThat(row.getWarehouseCode()).isEqualTo("W1");
        ArgumentCaptor<ItemWarehouseAvailabilityListRequest> filter =
                ArgumentCaptor.forClass(ItemWarehouseAvailabilityListRequest.class);
        verify(repository).list(eq(137L), filter.capture(), eq(null), eq(false));
        assertThat(filter.getValue().getSiteIds()).isEmpty();
        assertThat(filter.getValue().getWarehouseIds()).isEmpty();
        assertThat(filter.getValue().getFromDate()).isNull();
        assertThat(filter.getValue().getToDate()).isNull();
    }

    @Test
    void warehouseAndItemOnlyCanReadEndOfPeriodWithCurrentThresholds() {
        StockLimitAvailabilityRequest request = request();
        request.setWarehouseCodes(Set.of("W1"));
        request.setFromDate(Instant.parse("2026-11-01T00:00:00+07:00"));
        request.setToDate(Instant.parse("2026-12-01T00:00:00+07:00"));
        when(catalog.itemsByCodes(context, Set.of("A"))).thenReturn(Map.of("A", item("A", 1L, 80, 200)));
        when(catalog.warehousesByCodes(context, Set.of("W1")))
                .thenReturn(Map.of("W1", WarehouseDTO.builder().id(11L).code("W1").build()));
        ItemWarehouseAvailabilityListResponse response = new ItemWarehouseAvailabilityListResponse();
        response.setContent(List.of(stock(1L, 10L, 11L, "110", "30")));
        when(repository.list(eq(137L), any(), eq(request.getToDate()), eq(true))).thenReturn(response);

        StockLimitAvailabilityRow row = service.search(context, request).getFirst();

        assertThat(row.getOnHand()).isEqualByComparingTo("110");
        assertThat(row.getAllocated()).isEqualByComparingTo("30");
        assertThat(row.getAvailable()).isEqualByComparingTo("80");
        assertThat(row.getMinOnHand()).isEqualTo(80);
        assertThat(row.getMaxOnHand()).isEqualTo(200);
        ArgumentCaptor<ItemWarehouseAvailabilityListRequest> filter =
                ArgumentCaptor.forClass(ItemWarehouseAvailabilityListRequest.class);
        verify(repository).list(eq(137L), filter.capture(), eq(request.getToDate()), eq(true));
        assertThat(filter.getValue().getSiteIds()).isEmpty();
        assertThat(filter.getValue().getWarehouseIds()).containsExactly(11L);
        assertThat(filter.getValue().getFromDate()).isEqualTo(request.getFromDate());
        assertThat(filter.getValue().getToDate()).isEqualTo(request.getToDate());
    }

    @Test
    void oneSidedDatesUseRequestTimeOrExplicitEndWithoutMutatingInput() {
        StockLimitAvailabilityRequest request = request();
        request.setFromDate(context.getRequestTime().minusSeconds(60));
        when(catalog.itemsByCodes(context, Set.of("A"))).thenReturn(Map.of("A", item("A", 1L, null, null)));
        when(repository.list(eq(137L), any(), eq(context.getRequestTime()), eq(true)))
                .thenReturn(new ItemWarehouseAvailabilityListResponse());
        assertThat(service.search(context, request)).isEmpty();
        verify(repository).list(eq(137L), any(), eq(context.getRequestTime()), eq(true));
        assertThat(request.getToDate()).isNull();

        request.setFromDate(null);
        request.setToDate(Instant.parse("2026-12-01T00:00:00+07:00"));
        when(repository.list(eq(137L), any(), eq(request.getToDate()), eq(true)))
                .thenReturn(new ItemWarehouseAvailabilityListResponse());
        assertThat(service.search(context, request)).isEmpty();
        verify(repository).list(eq(137L), any(), eq(request.getToDate()), eq(true));
    }

    @Test
    void invalidDateRangesFailBeforeLookupEvenForUnknownItems() {
        StockLimitAvailabilityRequest request = request();
        request.setFromDate(context.getRequestTime());
        invalid(request);
        request.setToDate(request.getFromDate());
        invalid(request);
        request.setToDate(request.getFromDate().minusSeconds(1));
        invalid(request);
        verifyNoInteractions(repository, catalog);
    }

    @Test
    void noStockDoesNotInventZeroRowsEvenWhenItemHasThresholds() {
        StockLimitAvailabilityRequest request = request();
        when(catalog.itemsByCodes(context, Set.of("A"))).thenReturn(Map.of("A", item("A", 1L, 10, 20)));
        respond(List.of());
        assertThat(service.search(context, request)).isEmpty();
    }

    @Test
    void unknownCodesReturnEmptyWithoutExpandingTheStockRead() {
        StockLimitAvailabilityRequest request = request();
        assertThat(service.search(context, request)).isEmpty();
        when(catalog.itemsByCodes(context, Set.of("A"))).thenReturn(Map.of("A", item("A", 1L, null, null)));
        request.setSiteCodes(Set.of("UNKNOWN"));
        assertThat(service.search(context, request)).isEmpty();
        request.setSiteCodes(null);
        request.setWarehouseCodes(Set.of("UNKNOWN"));
        assertThat(service.search(context, request)).isEmpty();
        verifyNoInteractions(repository);
    }

    @Test
    void invalidFiltersAndTenantFailBeforeAnyIo() {
        assertThatThrownBy(() -> service.search(null, request())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(RequestContext.of(0L, "test"), request()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(context, null)).isInstanceOf(BusinessException.class);
        invalid(new StockLimitAvailabilityRequest());
        StockLimitAvailabilityRequest request = request();
        request.setSiteCodes(Set.of(" "));
        invalid(request);
        request = request();
        request.setWarehouseCodes(new HashSet<>());
        request.getWarehouseCodes().add(null);
        invalid(request);
        request = request();
        request.setItemCodes(IntStream.range(0, 501).mapToObj(Integer::toString).collect(Collectors.toSet()));
        invalid(request);
        verifyNoInteractions(repository, catalog);
    }

    private void respond(List<ItemWarehouseAvailabilityRow> rows) {
        ItemWarehouseAvailabilityListResponse response = new ItemWarehouseAvailabilityListResponse();
        response.setContent(rows);
        when(repository.list(eq(137L), any(), eq(null), eq(false))).thenReturn(response);
    }

    private StockLimitAvailabilityRequest request() {
        StockLimitAvailabilityRequest request = new StockLimitAvailabilityRequest();
        request.setItemCodes(Set.of("A"));
        return request;
    }

    private ItemDTO item(String code, Long id, Integer min, Integer max) {
        return ItemDTO.builder().id(id).code(code).unit("EA").minOnHand(min).maxOnHand(max).build();
    }

    private ItemWarehouseAvailabilityRow stock(Long item, Long site, Long warehouse, String onHand, String held) {
        ItemWarehouseAvailabilityRow row = new ItemWarehouseAvailabilityRow();
        row.setItemId(item);
        row.setSiteId(site);
        row.setWarehouseId(warehouse);
        row.setUnit("EA");
        row.setOnHand(new BigDecimal(onHand));
        row.setAllocated(new BigDecimal(held));
        row.setAvailable(row.getOnHand().subtract(row.getAllocated()));
        return row;
    }

    private void invalid(StockLimitAvailabilityRequest request) {
        assertThatThrownBy(() -> service.search(context, request)).isInstanceOf(BusinessException.class);
    }
}
