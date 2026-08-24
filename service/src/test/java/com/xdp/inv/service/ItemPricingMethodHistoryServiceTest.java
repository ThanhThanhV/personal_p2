package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemPricingMethodHistory;
import com.xdp.inv.repository.ItemPricingMethodHistoryRepo;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ItemPricingMethodHistoryServiceTest {

    private final ItemPricingMethodHistoryRepo historyRepo = mock(ItemPricingMethodHistoryRepo.class);
    private final ItemPricingMethodHistoryService service = new ItemPricingMethodHistoryService(historyRepo);

    private RequestContext context;
    private Item item;

    @BeforeEach
    void setUp() {
        context = mock(RequestContext.class);
        when(context.getCompanyId()).thenReturn(10L);
        when(context.getRequester()).thenReturn("tester");
        when(context.getRequestTime()).thenReturn(Instant.parse("2026-08-24T03:00:00Z"));

        item = Item.builder()
                .id(100L)
                .companyId(10L)
                .pricingMethod("average")
                .build();

        when(historyRepo.save(any(ItemPricingMethodHistory.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createsInitialHistoryUsingBusinessDateAndNormalizedMethod() {
        when(historyRepo.findFirstByCompanyIdAndItemIdAndEffectiveToIsNullOrderByEffectiveFromDesc(10L, 100L))
                .thenReturn(Optional.empty());

        ItemPricingMethodHistory result = service.recordCurrentMethod(
                context, item, ItemPricingMethodHistoryService.ITEM_CREATE);

        assertThat(result.getPricingMethod()).isEqualTo("AVERAGE");
        assertThat(result.getEffectiveFrom()).isEqualTo(LocalDate.of(2026, 8, 24));
        assertThat(result.getEffectiveTo()).isNull();
        assertThat(result.getReason()).isEqualTo(ItemPricingMethodHistoryService.ITEM_CREATE);
        verify(historyRepo).acquireHistoryLock("item-pricing-method-history:10:100");
    }

    @Test
    void unchangedMethodDoesNotCreateRedundantInterval() {
        ItemPricingMethodHistory current = current("AVERAGE", LocalDate.of(2026, 8, 20));
        when(historyRepo.findFirstByCompanyIdAndItemIdAndEffectiveToIsNullOrderByEffectiveFromDesc(10L, 100L))
                .thenReturn(Optional.of(current));

        ItemPricingMethodHistory result = service.recordCurrentMethod(
                context, item, ItemPricingMethodHistoryService.ITEM_UPDATE);

        assertThat(result).isSameAs(current);
        verify(historyRepo, never()).save(any(ItemPricingMethodHistory.class));
    }

    @Test
    void changeOnSameDayUpdatesSingleEffectiveRow() {
        ItemPricingMethodHistory current = current("FIFO", LocalDate.of(2026, 8, 24));
        when(historyRepo.findFirstByCompanyIdAndItemIdAndEffectiveToIsNullOrderByEffectiveFromDesc(10L, 100L))
                .thenReturn(Optional.of(current));

        service.recordCurrentMethod(context, item, ItemPricingMethodHistoryService.ITEM_UPDATE);

        assertThat(current.getPricingMethod()).isEqualTo("AVERAGE");
        assertThat(current.getEffectiveTo()).isNull();
        assertThat(current.getReason()).isEqualTo(ItemPricingMethodHistoryService.ITEM_UPDATE);
        verify(historyRepo).save(current);
    }

    @Test
    void changeOnLaterDayClosesOldIntervalAndCreatesNewCurrentInterval() {
        ItemPricingMethodHistory current = current("FIFO", LocalDate.of(2026, 8, 20));
        when(historyRepo.findFirstByCompanyIdAndItemIdAndEffectiveToIsNullOrderByEffectiveFromDesc(10L, 100L))
                .thenReturn(Optional.of(current));

        ItemPricingMethodHistory result = service.recordCurrentMethod(
                context, item, ItemPricingMethodHistoryService.ITEM_UPDATE);

        ArgumentCaptor<ItemPricingMethodHistory> captor = ArgumentCaptor.forClass(ItemPricingMethodHistory.class);
        verify(historyRepo, org.mockito.Mockito.times(2)).save(captor.capture());
        List<ItemPricingMethodHistory> saved = captor.getAllValues();

        assertThat(saved.get(0)).isSameAs(current);
        assertThat(current.getEffectiveTo()).isEqualTo(LocalDate.of(2026, 8, 24));
        assertThat(current.getReason()).isEqualTo("OLD_REASON");
        assertThat(saved.get(1)).isSameAs(result);
        assertThat(result.getPricingMethod()).isEqualTo("AVERAGE");
        assertThat(result.getEffectiveFrom()).isEqualTo(LocalDate.of(2026, 8, 24));
        assertThat(result.getEffectiveTo()).isNull();
    }

    @Test
    void rejectsEffectiveDateBeforeCurrentInterval() {
        ItemPricingMethodHistory current = current("FIFO", LocalDate.of(2026, 8, 25));
        when(historyRepo.findFirstByCompanyIdAndItemIdAndEffectiveToIsNullOrderByEffectiveFromDesc(10L, 100L))
                .thenReturn(Optional.of(current));

        assertThatThrownBy(() -> service.recordCurrentMethod(
                context, item, ItemPricingMethodHistoryService.ITEM_UPDATE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Ngày hiệu lực mới");
    }

    private ItemPricingMethodHistory current(String method, LocalDate effectiveFrom) {
        return ItemPricingMethodHistory.builder()
                .id(1L)
                .companyId(10L)
                .itemId(100L)
                .pricingMethod(method)
                .effectiveFrom(effectiveFrom)
                .reason("OLD_REASON")
                .build();
    }
}
