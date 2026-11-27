package com.xdp.inv.service.stock;

import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import org.springframework.beans.BeanUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ItemWarehouseAvailabilityListServiceTest {

    private final ItemWarehouseAvailabilityRepo repository = mock(ItemWarehouseAvailabilityRepo.class);

    private final MdInventoryCatalog mdInventoryCatalog = mock(MdInventoryCatalog.class);

    private final ItemWarehouseAvailabilityService service = new ItemWarehouseAvailabilityService(repository, mdInventoryCatalog);

    private final RequestContext context = RequestContext.of(137L, "psp-test");

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4})
    void missingEitherFilterReturnsEmptyWithoutReadingStock(int missing) {
        ItemWarehouseAvailabilityListRequest request = request();
        if (missing == 0) {
            request = new ItemWarehouseAvailabilityListRequest();
        } else if (missing == 1) {
            request.setItemCodes(null);
        } else if (missing == 2) {
            request.setItemCodes(Set.of());
        } else if (missing == 3) {
            request.setSiteCodes(null);
        } else {
            request.setSiteCodes(Set.of());
        }

        ItemWarehouseAvailabilityListResponse response = service.list(context, request);

        assertThat(response.getTotalElements()).isZero();
        assertThat(response.getContent()).isEmpty();
        assertThat(response.getSummary()).isEmpty();
        verifyNoInteractions(repository);
    }

    @Test
    void currentReadsBothListsAndTotalsOnceWithoutPagination() {
        ItemWarehouseAvailabilityListRequest request = request();
        ItemWarehouseAvailabilityListResponse expected = new ItemWarehouseAvailabilityListResponse();
        when(repository.list(137L, resolved(request), null, false)).thenReturn(expected);

        assertThat(service.list(context, request)).isSameAs(expected);
        verify(repository).list(137L, resolved(request), null, false);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void rangeAndOneSidedDatesUseAvailabilityRulesWithoutChangingRequest() {
        ItemWarehouseAvailabilityListRequest request = request();
        request.setFromDate(context.getRequestTime().minusSeconds(60));
        when(repository.list(137L, resolved(request), context.getRequestTime(), true))
                .thenReturn(new ItemWarehouseAvailabilityListResponse());

        service.list(context, request);
        verify(repository).list(137L, resolved(request), context.getRequestTime(), true);
        assertThat(request.getToDate()).isNull();

        Instant toDate = Instant.parse("2026-10-03T00:00:00Z");
        request.setFromDate(Instant.parse("2026-10-02T00:00:00Z"));
        request.setToDate(toDate);
        when(repository.list(137L, resolved(request), toDate, true))
                .thenReturn(new ItemWarehouseAvailabilityListResponse());
        service.list(context, request);

        request.setFromDate(null);
        when(repository.list(137L, resolved(request), toDate, true))
                .thenReturn(new ItemWarehouseAvailabilityListResponse());
        service.list(context, request);
        verify(repository).list(137L, resolved(request), toDate, true);
        assertThat(request.getItemIds()).isNull();
        assertThat(request.getSiteIds()).isNull();
    }

    @Test
    void rejectsInvalidCodesAndBoundsBeforeReadingStock() {
        ItemWarehouseAvailabilityListRequest request = request();
        request.setItemCodes(Set.of(" "));
        invalid(request);

        Set<String> nullCodes = new HashSet<>();
        nullCodes.add(null);
        request.setItemCodes(nullCodes);
        invalid(request);

        request.setItemCodes(new HashSet<>(IntStream.rangeClosed(1, 501).mapToObj(Integer::toString).toList()));
        invalid(request);

        request.setSiteCodes(request.getItemCodes());
        request.setItemCodes(Set.of("ITEM"));
        invalid(request);

        request.setSiteCodes(Set.of(""));
        invalid(request);
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsInvalidDatesEvenWhenFiltersAreMissing() {
        ItemWarehouseAvailabilityListRequest request = request();
        request.setFromDate(context.getRequestTime());
        invalid(request);

        request.setToDate(request.getFromDate().minusSeconds(1));
        invalid(request);

        request.setToDate(request.getFromDate());
        request.setItemCodes(null);
        invalid(request);
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsInvalidContextAndNullPayload() {
        invalid(null);
        assertThatThrownBy(() -> service.list(null, request())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.list(RequestContext.of(0L, "test"), request()))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    private void invalid(ItemWarehouseAvailabilityListRequest request) {
        assertThatThrownBy(() -> service.list(context, request)).isInstanceOf(BusinessException.class);
    }

    private ItemWarehouseAvailabilityListRequest request() {
        when(mdInventoryCatalog.itemsByCodes(context, Set.of("ITEM")))
                .thenReturn(Map.of("ITEM", ItemDTO.builder().id(10L).build()));
        when(mdInventoryCatalog.sitesByCodes(context, Set.of("SITE")))
                .thenReturn(Map.of("SITE", SiteDTO.builder().id(20L).build()));
        ItemWarehouseAvailabilityListRequest request = new ItemWarehouseAvailabilityListRequest();
        request.setSiteCodes(Set.of("SITE"));
        request.setItemCodes(Set.of("ITEM"));
        return request;
    }

    private ItemWarehouseAvailabilityListRequest resolved(ItemWarehouseAvailabilityListRequest input) {
        ItemWarehouseAvailabilityListRequest result = new ItemWarehouseAvailabilityListRequest();
        BeanUtils.copyProperties(input, result);
        result.setItemIds(Set.of(10L));
        result.setSiteIds(Set.of(20L));
        return result;
    }
}
