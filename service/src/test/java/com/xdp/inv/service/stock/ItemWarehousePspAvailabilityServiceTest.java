package com.xdp.inv.service.stock;

import com.xdp.inv.dto.request.ItemWarehousePspAvailabilityRequest;
import com.xdp.inv.dto.response.ItemWarehousePspAvailabilityResponse;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ItemWarehousePspAvailabilityServiceTest {

    private final ItemWarehouseAvailabilityRepo repository = mock(ItemWarehouseAvailabilityRepo.class);

    private final ItemWarehouseAvailabilityService service = new ItemWarehouseAvailabilityService(repository);

    private final RequestContext context = RequestContext.of(137L, "psp-test");

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4})
    void missingEitherFilterReturnsEmptyWithoutReadingStock(int missing) {
        ItemWarehousePspAvailabilityRequest request = request();
        if (missing == 0) {
            request = new ItemWarehousePspAvailabilityRequest();
        } else if (missing == 1) {
            request.setItemCodes(null);
        } else if (missing == 2) {
            request.setItemCodes(Set.of());
        } else if (missing == 3) {
            request.setSiteCodes(null);
        } else {
            request.setSiteCodes(Set.of());
        }

        ItemWarehousePspAvailabilityResponse response = service.searchPsp(context, request);

        assertThat(response.getTotalElements()).isZero();
        assertThat(response.getContent()).isEmpty();
        assertThat(response.getTotalsBySite()).isEmpty();
        verifyNoInteractions(repository);
    }

    @Test
    void currentReadsBothListsAndTotalsOnceWithoutPagination() {
        ItemWarehousePspAvailabilityRequest request = request();
        ItemWarehousePspAvailabilityResponse expected = new ItemWarehousePspAvailabilityResponse();
        when(repository.searchPsp(137L, request, null, false)).thenReturn(expected);

        assertThat(service.searchPsp(context, request)).isSameAs(expected);
        verify(repository).searchPsp(137L, request, null, false);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void rangeAndOneSidedDatesUseAvailabilityRulesWithoutChangingRequest() {
        ItemWarehousePspAvailabilityRequest request = request();
        request.setFromDate(context.getRequestTime().minusSeconds(60));
        when(repository.searchPsp(137L, request, context.getRequestTime(), true))
                .thenReturn(new ItemWarehousePspAvailabilityResponse());

        service.searchPsp(context, request);
        verify(repository).searchPsp(137L, request, context.getRequestTime(), true);
        assertThat(request.getToDate()).isNull();

        Instant toDate = Instant.parse("2026-10-03T00:00:00Z");
        request.setFromDate(Instant.parse("2026-10-02T00:00:00Z"));
        request.setToDate(toDate);
        when(repository.searchPsp(137L, request, toDate, true))
                .thenReturn(new ItemWarehousePspAvailabilityResponse());
        service.searchPsp(context, request);

        request.setFromDate(null);
        service.searchPsp(context, request);
        verify(repository, times(2)).searchPsp(137L, request, toDate, true);
    }

    @Test
    void rejectsInvalidCodesAndBoundsBeforeReadingStock() {
        ItemWarehousePspAvailabilityRequest request = request();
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
        ItemWarehousePspAvailabilityRequest request = request();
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
        assertThatThrownBy(() -> service.searchPsp(null, request())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.searchPsp(RequestContext.of(0L, "test"), request()))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    private void invalid(ItemWarehousePspAvailabilityRequest request) {
        assertThatThrownBy(() -> service.searchPsp(context, request)).isInstanceOf(BusinessException.class);
    }

    private ItemWarehousePspAvailabilityRequest request() {
        ItemWarehousePspAvailabilityRequest request = new ItemWarehousePspAvailabilityRequest();
        request.setSiteCodes(Set.of("SITE"));
        request.setItemCodes(Set.of("ITEM"));
        return request;
    }
}
