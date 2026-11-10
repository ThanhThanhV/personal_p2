package com.xdp.inv.service.stock;

import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ItemWarehouseAvailabilityServiceTest {

    private final ItemWarehouseAvailabilityRepo repository = mock(ItemWarehouseAvailabilityRepo.class);

    private final MdInventoryCatalog mdInventoryCatalog = mock(MdInventoryCatalog.class);

    private final ItemWarehouseAvailabilityService service = new ItemWarehouseAvailabilityService(repository, mdInventoryCatalog);

    private final RequestContext context = RequestContext.of(137L, "availability-test");

    @Test
    void noDatesUsesCurrentOnlyInOneRepositoryCall() {
        ItemWarehouseAvailabilityRequest request = new ItemWarehouseAvailabilityRequest();
        when(repository.search(137L, request, null, false)).thenReturn(new ItemWarehouseAvailabilityResponse());

        ItemWarehouseAvailabilityResponse response = service.search(context, request);

        assertThat(response.getPage()).isZero();
        assertThat(response.getSize()).isEqualTo(50);

        verify(repository).search(137L, request, null, false);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void fromOnlyResolvesUpperInstantWithoutMutatingInput() {
        ItemWarehouseAvailabilityRequest request = new ItemWarehouseAvailabilityRequest();
        request.setFromDate(context.getRequestTime().minusSeconds(60));
        when(repository.search(137L, request, context.getRequestTime(), true))
                .thenReturn(new ItemWarehouseAvailabilityResponse());

        ItemWarehouseAvailabilityResponse response = service.search(context, request);

        assertThat(response.getSize()).isEqualTo(50);
        verify(repository).search(137L, request, context.getRequestTime(), true);
        assertThat(request.getFromDate()).isEqualTo(context.getRequestTime().minusSeconds(60));
        assertThat(request.getToDate()).isNull();
    }

    @Test
    void toOnlyMeansFromBeginningOfHistory() {
        ItemWarehouseAvailabilityRequest request = new ItemWarehouseAvailabilityRequest();
        request.setToDate(Instant.parse("2026-10-29T00:00:00Z"));
        when(repository.search(137L, request, request.getToDate(), true))
                .thenReturn(new ItemWarehouseAvailabilityResponse());

        assertThat(service.search(context, request).getContent()).isEmpty();

        verify(repository).search(137L, request, request.getToDate(), true);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 201})
    void rejectsInvalidPageSizeBeforeQuery(int size) {
        ItemWarehouseAvailabilityRequest request = new ItemWarehouseAvailabilityRequest();
        request.setSize(size);

        invalid(request);
    }

    @Test
    void rejectsInvalidDatesIdsTenantAndPaging() {
        ItemWarehouseAvailabilityRequest request = new ItemWarehouseAvailabilityRequest();
        request.setFromDate(Instant.parse("2026-10-29T00:00:00Z"));
        request.setToDate(request.getFromDate());
        invalid(request);

        request.setToDate(request.getFromDate().minusSeconds(1));
        invalid(request);

        request.setFromDate(null);
        request.setToDate(null);
        request.setItemIds(Set.of(-1L));
        invalid(request);

        request.setItemIds(new HashSet<>(LongStream.rangeClosed(1, 501).boxed().toList()));
        invalid(request);

        request.setItemIds(null);
        Set<Long> nullIds = new HashSet<>();
        nullIds.add(null);
        request.setLocationIds(nullIds);
        invalid(request);

        request.setLocationIds(null);
        request.setPage(-1);
        invalid(request);

        request.setPage(0);
        assertThatThrownBy(() -> service.search(RequestContext.of(0L, "test"), request))
                .isInstanceOf(BusinessException.class);

        invalid(null);
    }

    @Test
    void returnsHoldTotalsWithoutEnrichmentOrChangingQuantities() {
        ItemWarehouseAvailabilityRequest request = new ItemWarehouseAvailabilityRequest();
        ItemWarehouseAvailabilityResponse response = new ItemWarehouseAvailabilityResponse();
        ItemWarehouseAvailabilityRow row = new ItemWarehouseAvailabilityRow();
        row.setOnHand(new BigDecimal("100"));
        row.setAllocated(new BigDecimal("30"));
        row.setAvailable(new BigDecimal("70"));
        row.setAllocatedSo(new BigDecimal("20"));
        row.setAllocatedGi(new BigDecimal("10"));
        response.setContent(List.of(row));
        when(repository.search(137L, request, null, false)).thenReturn(response);

        ItemWarehouseAvailabilityResponse result = service.search(context, request);

        assertThat(result.getContent()).singleElement().satisfies(value -> {
            assertThat(value.getOnHand()).isEqualByComparingTo("100");
            assertThat(value.getAllocated()).isEqualByComparingTo("30");
            assertThat(value.getAvailable()).isEqualByComparingTo("70");
            assertThat(value.getAllocatedSo()).isEqualByComparingTo("20");
            assertThat(value.getAllocatedDo()).isNull();
            assertThat(value.getAllocatedGi()).isEqualByComparingTo("10");
        });

        verify(repository).search(137L, request, null, false);
        verifyNoMoreInteractions(repository);
    }

    private void invalid(ItemWarehouseAvailabilityRequest request) {
        assertThatThrownBy(() -> service.search(context, request)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }
}
