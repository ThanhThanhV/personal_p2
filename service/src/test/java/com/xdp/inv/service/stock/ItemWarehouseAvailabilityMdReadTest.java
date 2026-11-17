package com.xdp.inv.service.stock;

import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest.ModeSum;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ItemWarehouseAvailabilityMdReadTest {

    private final ItemWarehouseAvailabilityRepo repository = mock(ItemWarehouseAvailabilityRepo.class);
    private final MdInventoryCatalog mdInventoryCatalog = mock(MdInventoryCatalog.class);
    private final ItemWarehouseAvailabilityService service = new ItemWarehouseAvailabilityService(repository, mdInventoryCatalog);
    private final RequestContext context = RequestContext.of(137L, "availability-md");

    @Test
    void intersectsCodesWithIdsBeforeQueryWithoutMutatingRequest() {
        ItemWarehouseAvailabilityListRequest request = new ItemWarehouseAvailabilityListRequest();
        request.setSiteCodes(Set.of("SITE"));
        request.setItemCodes(Set.of("ITEM"));
        request.setItemIds(Set.of(10L, 11L));
        when(mdInventoryCatalog.sitesByCodes(context, Set.of("SITE")))
                .thenReturn(Map.of("SITE", SiteDTO.builder().id(20L).build()));
        when(mdInventoryCatalog.itemsByCodes(context, Set.of("ITEM")))
                .thenReturn(Map.of("ITEM", ItemDTO.builder().id(10L).build()));
        when(repository.list(eq(137L), any(), eq(null), eq(false)))
                .thenReturn(new ItemWarehouseAvailabilityListResponse());

        service.list(context, request);

        ArgumentCaptor<ItemWarehouseAvailabilityListRequest> resolved = ArgumentCaptor.forClass(ItemWarehouseAvailabilityListRequest.class);
        verify(repository).list(eq(137L), resolved.capture(), eq(null), eq(false));
        assertThat(resolved.getValue().getSiteIds()).containsExactly(20L);
        assertThat(resolved.getValue().getItemIds()).containsExactly(10L);
        assertThat(request.getSiteIds()).isNull();
        assertThat(request.getItemIds()).containsExactlyInAnyOrder(10L, 11L);
    }

    @Test
    void unmatchedOrConflictingSelectorDoesNotQueryAllStock() {
        ItemWarehouseAvailabilityListRequest request = request(ModeSum.SITE);
        request.setItemCodes(Set.of("MISSING"));
        assertThat(service.list(context, request).getContent()).isEmpty();
        when(mdInventoryCatalog.itemsByCodes(context, Set.of("MISSING")))
                .thenReturn(Map.of("MISSING", ItemDTO.builder().id(99L).build()));
        assertThat(service.list(context, request).getContent()).isEmpty();
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @EnumSource(ModeSum.class)
    void computesEverySummaryModeAfterMdUnitFallbackWithoutChangingAmounts(ModeSum mode) {
        ItemWarehouseAvailabilityListRequest request = request(mode);
        ItemWarehouseAvailabilityRow first = row(10L, 30L, null, "-2", "1", "-3");
        ItemWarehouseAvailabilityRow second = row(11L, 31L, "EA", "8", "4", "4");
        ItemWarehouseAvailabilityListResponse raw = new ItemWarehouseAvailabilityListResponse();
        raw.setContent(List.of(first, second));
        raw.setTotalElements(2);
        raw.setModeSum(mode);
        when(repository.list(137L, request, null, false)).thenReturn(raw);
        when(mdInventoryCatalog.itemsByIds(context, Set.of(10L, 11L))).thenReturn(Map.of(
                10L, ItemDTO.builder().id(10L).code("MD10").unit("EA").build(),
                11L, ItemDTO.builder().id(11L).code("MD11").unit("BOX").build()));

        ItemWarehouseAvailabilityListResponse result = service.list(context, request);

        assertThat(result.getContent()).hasSize(2);
        assertThat(result.getTotalElements()).isEqualTo(2);
        assertThat(first.getUnit()).isEqualTo("EA");
        assertThat(second.getUnit()).isEqualTo("EA");
        assertThat(first.getAvailable()).isEqualByComparingTo("-3");
        assertThat(first.getItemCode()).isEqualTo("MD10");
        if (mode == ModeSum.NONE) {
            assertThat(result.getSummary()).isEmpty();
        } else if (mode == ModeSum.SITE) {
            assertThat(result.getSummary()).singleElement().satisfies(sum -> {
                assertThat(sum.getOnHand()).isEqualByComparingTo("6");
                assertThat(sum.getAllocated()).isEqualByComparingTo("5");
                assertThat(sum.getAvailable()).isEqualByComparingTo("1");
                assertThat(sum.getItemId()).isNull();
                assertThat(sum.getWarehouseId()).isNull();
                assertThat(sum.getUnit()).isEqualTo("EA");
            });
        } else {
            assertThat(result.getSummary()).hasSize(2);
            assertThat(result.getSummary().stream().map(sum -> sum.getAvailable())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1");
        }
    }

    @Test
    void missingMdMetadataKeepsPagedBucketIdsAndCount() {
        ItemWarehouseAvailabilityRequest request = new ItemWarehouseAvailabilityRequest();
        ItemWarehouseAvailabilityResponse raw = new ItemWarehouseAvailabilityResponse();
        raw.setTotalElements(250);
        ItemWarehouseAvailabilityRow row = row(10L, 30L, "EA", "1", "0", "1");
        row.setItemName("stale");
        raw.setContent(List.of(row));
        when(repository.search(137L, request, null, false)).thenReturn(raw);

        ItemWarehouseAvailabilityResponse result = service.search(context, request);

        assertThat(result.getTotalElements()).isEqualTo(250);
        assertThat(result.getContent()).singleElement().satisfies(value -> {
            assertThat(value.getItemId()).isEqualTo(10L);
            assertThat(value.getWarehouseId()).isEqualTo(30L);
            assertThat(value.getItemName()).isNull();
            assertThat(value.getAvailable()).isEqualByComparingTo("1");
        });
    }

    @Test
    void mdFailureDoesNotReturnEmptySuccessfulStock() {
        ItemWarehouseAvailabilityListRequest request = request(ModeSum.SITE);
        request.setItemCodes(Set.of("ITEM"));
        IllegalStateException failure = new IllegalStateException("MD unavailable");
        when(mdInventoryCatalog.itemsByCodes(context, Set.of("ITEM"))).thenThrow(failure);
        assertThatThrownBy(() -> service.list(context, request)).isSameAs(failure);
        verifyNoInteractions(repository);
    }

    private ItemWarehouseAvailabilityListRequest request(ModeSum mode) {
        ItemWarehouseAvailabilityListRequest request = new ItemWarehouseAvailabilityListRequest();
        request.setSiteIds(Set.of(20L));
        request.setItemIds(Set.of(10L, 11L));
        request.setModeSum(mode);
        return request;
    }

    private ItemWarehouseAvailabilityRow row(Long item, Long warehouse, String unit,
            String onHand, String allocated, String available) {
        ItemWarehouseAvailabilityRow row = new ItemWarehouseAvailabilityRow();
        row.setItemId(item);
        row.setSiteId(20L);
        row.setWarehouseId(warehouse);
        row.setUnit(unit);
        row.setOnHand(new BigDecimal(onHand));
        row.setAllocated(new BigDecimal(allocated));
        row.setAvailable(new BigDecimal(available));
        return row;
    }
}
