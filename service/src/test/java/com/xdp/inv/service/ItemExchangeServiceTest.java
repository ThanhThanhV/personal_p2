package com.xdp.inv.service;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.inv.repository.ItemExchangeHistoryRepo;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistorySource;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.md.sdk.dto.UnitInfo;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ItemExchangeServiceTest {

    private final ItemExchangeRepo exchangeRepo = mock(ItemExchangeRepo.class);
    private final ItemExchangeHistoryRepo historyRepo = mock(ItemExchangeHistoryRepo.class);
    private final ItemClient itemClient = mock(ItemClient.class);
    private final UnitSharedService unitSharedService = mock(UnitSharedService.class);
    private final ItemExchangeService service = new ItemExchangeService(
            exchangeRepo, historyRepo, itemClient, unitSharedService);

    @BeforeEach
    void setUpUnits() {
        when(unitSharedService.getUnitByCompany(anyLong())).thenReturn(java.util.Map.of(
                "EA", mock(UnitInfo.class),
                "BOX", mock(UnitInfo.class),
                "PACK", mock(UnitInfo.class),
                "PACK_A", mock(UnitInfo.class),
                "PACK_B", mock(UnitInfo.class)));
    }

    @Test
    void internalExchangeWritersRequireItemTransaction() throws Exception {
        assertThat(transactionPropagation("create", RequestContext.class,
                ItemExchangeRequest.class)).isEqualTo(Propagation.REQUIRED);
        assertThat(transactionPropagation("update", RequestContext.class, Long.class,
                ItemExchangeRequest.class)).isEqualTo(Propagation.REQUIRED);
        assertThat(transactionPropagation("changeStatus", RequestContext.class, Long.class,
                Integer.class)).isEqualTo(Propagation.REQUIRED);
        assertThat(transactionPropagation("replaceForItem", RequestContext.class, Item.class,
                List.class, ItemExchangeHistorySource.class)).isEqualTo(Propagation.MANDATORY);
        assertThat(transactionPropagation("ensureBaseExchange", RequestContext.class, Item.class,
                ItemExchangeHistorySource.class)).isEqualTo(Propagation.MANDATORY);
        assertThat(transactionPropagation("ensureBaseExchanges", RequestContext.class,
                java.util.Collection.class, ItemExchangeHistorySource.class))
                .isEqualTo(Propagation.MANDATORY);
        assertThat(transactionPropagation("recordHistory", RequestContext.class,
                java.util.Collection.class, ItemExchangeHistorySource.class))
                .isEqualTo(Propagation.MANDATORY);
    }

    @Test
    void exchangeUpdateQueriesUsePessimisticWriteLock() throws Exception {
        assertThat(lockMode("findByCompanyIdAndIdForUpdate", Long.class, Long.class))
                .isEqualTo(LockModeType.PESSIMISTIC_WRITE);
        assertThat(lockMode("findByCompanyIdAndItemIdForUpdate", Long.class, Long.class))
                .isEqualTo(LockModeType.PESSIMISTIC_WRITE);
        assertThat(lockMode("findByCompanyIdAndItemIdInForUpdate", Long.class, java.util.Set.class))
                .isEqualTo(LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    void updateExchangeWritesNewImmutableHistorySnapshot() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemExchange existing = ItemExchange.builder()
                .id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE)
                .lock(false).status(1).build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("12")).quantityStep(new BigDecimal("0.5"))
                .build();
        when(exchangeRepo.findByCompanyIdAndIdForUpdate(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build()));
        when(exchangeRepo.save(existing)).thenReturn(existing);

        service.update(context, 100L, request);

        verify(historyRepo).save(argThat(history ->
                history.getItemExchangeId().equals(100L)
                        && history.getRate().compareTo(new BigDecimal("12")) == 0
                        && history.getQuantityStep().compareTo(new BigDecimal("0.5")) == 0
                        && history.getChangeSource() == ItemExchangeHistorySource.UI_API
                        && history.getCreateBy().equals("api-user")));
    }

    @Test
    void unchangedExchangeUpdateDoesNotSaveOrWriteHistory() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemExchange existing = ItemExchange.builder()
                .id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE)
                .lock(false).status(1).build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE)
                .lock(false).build();
        when(exchangeRepo.findByCompanyIdAndIdForUpdate(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build()));

        ItemExchange result = service.update(context, 100L, request);

        assertThat(result).isSameAs(existing);
        verify(exchangeRepo, never()).save(any(ItemExchange.class));
        verifyNoInteractions(historyRepo);
    }

    @Test
    void movingExchangeToAnotherItemIsRejected() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemExchange existing = ItemExchange.builder()
                .id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE)
                .lock(false).status(1).build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(20L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE)
                .lock(false).build();
        when(exchangeRepo.findByCompanyIdAndIdForUpdate(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        when(itemClient.getById(context, 20L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(20L).code("ITEM-20").unit("EA")
                        .serialRequired(false).build()));
        assertThatThrownBy(() -> service.update(context, 100L, request))
                .isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).save(any(ItemExchange.class));
        verifyNoInteractions(historyRepo);
    }

    @Test
    void rollbackDoesNotEvictItemExchangeCache() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            RequestContext context = RequestContext.of(7L, "api-user");
            ItemExchange existing = ItemExchange.builder()
                    .id(100L).companyId(7L).itemId(10L)
                    .fromUnit("BOX").toUnit("EA")
                    .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE)
                    .lock(false).status(1).build();
            ItemExchangeRequest request = ItemExchangeRequest.builder()
                    .itemId(10L).fromUnit("BOX").toUnit("EA")
                    .rate(new BigDecimal("12")).quantityStep(BigDecimal.ONE)
                    .lock(false).build();
            when(exchangeRepo.findByCompanyIdAndIdForUpdate(7L, 100L))
                    .thenReturn(java.util.Optional.of(existing));
            when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                    ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                            .serialRequired(false).build()));
            when(exchangeRepo.save(existing)).thenReturn(existing);

            service.update(context, 100L, request);

            verify(itemClient, never()).removeCache(any(), anySet());
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> {
                sync.beforeCompletion();
                sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            });
            verify(itemClient, never()).removeCache(any(), anySet());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void changingExchangeStatusAlsoWritesHistorySnapshot() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemExchange existing = ItemExchange.builder()
                .id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE)
                .lock(false).status(1).build();
        when(exchangeRepo.findByCompanyIdAndIdForUpdate(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        when(exchangeRepo.save(existing)).thenReturn(existing);

        service.changeStatus(context, 100L, 0);

        verify(historyRepo).save(argThat(history ->
                history.getItemExchangeId().equals(100L)
                        && history.getStatus().equals(0)
                        && history.getChangeSource() == ItemExchangeHistorySource.UI_API));
    }

    @Test
    void convertsUsingShortestDirectedPathWithoutCreatingReverseEdges() {
        ItemDTO item = item(false,
                exchange("BOX", "PACK", "5", "1"),
                exchange("PACK", "EA", "2", "1"),
                exchange("BOX", "EA", "12", "1"),
                exchange("EA", "EA", "1", "0.000000000001"));

        assertThat(service.convertQuantity(
                10L, "BOX", "EA", new BigDecimal("2"), item))
                .isEqualByComparingTo("24");

        assertThatThrownBy(() -> service.convertQuantity(
                10L, "EA", "BOX", new BigDecimal("24"), item))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void normalizesUnitCodesAndRejectsInvalidCharacters() {
        ItemDTO item = item(false,
                exchange("BOX", "EA", "12", "1"),
                exchange("EA", "EA", "1", "0.000000000001"));

        assertThat(service.convertQuantity(
                10L, " box ", " ea ", BigDecimal.ONE, item))
                .isEqualByComparingTo("12");
        assertThatThrownBy(() -> service.convertQuantity(
                10L, "B OX", "EA", BigDecimal.ONE, item))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.convertQuantity(
                10L, "B@X", "EA", BigDecimal.ONE, item))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsConflictingShortestPaths() {
        ItemDTO item = item(false,
                exchange("BOX", "PACK_A", "5", "1"),
                exchange("PACK_A", "EA", "2", "1"),
                exchange("BOX", "PACK_B", "4", "1"),
                exchange("PACK_B", "EA", "3", "1"));

        assertThatThrownBy(() -> service.convertQuantity(
                10L, "BOX", "EA", BigDecimal.ONE, item))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void enforcesConfiguredStepAndSerialIntegerPolicy() {
        ItemDTO measured = item(false,
                exchange("KG", "KG", "1", "0.001"));
        assertThat(service.convertQuantity(
                10L, "KG", "KG", new BigDecimal("1.235"), measured))
                .isEqualByComparingTo("1.235");
        assertThatThrownBy(() -> service.convertQuantity(
                10L, "KG", "KG", new BigDecimal("1.2355"), measured))
                .isInstanceOf(BusinessException.class);

        ItemDTO serial = item(true, exchange("EA", "EA", "1", "1"));
        assertThatThrownBy(() -> service.convertQuantity(
                10L, "EA", "EA", new BigDecimal("1.5"), serial))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsZeroAndNegativeConversionQuantities() {
        ItemDTO item = item(false, exchange("EA", "EA", "1", "0.001"));

        assertThatThrownBy(() -> service.convertQuantity(
                10L, "EA", "EA", BigDecimal.ZERO, item))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.convertQuantity(
                10L, "EA", "EA", new BigDecimal("-1"), item))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.convertQuantities(item, new BigDecimal("-1")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsNegativeRateOnExchangeUpdate() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemExchange existing = ItemExchange.builder()
                .id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE)
                .lock(false).status(1).build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("-10")).quantityStep(BigDecimal.ONE)
                .build();
        when(exchangeRepo.findByCompanyIdAndIdForUpdate(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build()));

        assertThatThrownBy(() -> service.update(context, 100L, request))
                .isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).save(any(ItemExchange.class));
        verifyNoInteractions(historyRepo);
    }

    @Test
    void createsMissingSerialBaseExchangeWithStepOneAndHistory() {
        RequestContext context = RequestContext.of(7L, "tester");
        Item item = Item.builder()
                .id(10L).companyId(7L).code("PHONE").unit("EA")
                .serialRequired(true).build();
        when(exchangeRepo.findByCompanyIdAndItemIdForUpdate(7L, 10L)).thenReturn(List.of());
        when(exchangeRepo.save(any(ItemExchange.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ItemExchange created = service.ensureBaseExchange(
                context, item, ItemExchangeHistorySource.MD_SYNC);

        assertThat(created.getFromUnit()).isEqualTo("EA");
        assertThat(created.getToUnit()).isEqualTo("EA");
        assertThat(created.getRate()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(created.getQuantityStep()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(created.getLock()).isTrue();
        verify(historyRepo).save(any(ItemExchangeHistory.class));
    }

    @Test
    void batchEnsureReusesPersistedBaseWithoutCreatingDuplicate() {
        RequestContext context = RequestContext.of(7L, "tester");
        Item item = Item.builder()
                .id(10L).companyId(7L).code("PHONE").unit("EA")
                .serialRequired(true).build();
        ItemExchange base = ItemExchange.builder()
                .id(100L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE)
                .quantityStep(BigDecimal.ONE).lock(true).status(1).build();
        when(exchangeRepo.findByCompanyIdAndItemIdInForUpdate(7L, java.util.Set.of(10L)))
                .thenReturn(List.of(base));

        service.ensureBaseExchanges(
                context, List.of(item), ItemExchangeHistorySource.ITEM_IMPORT);

        verify(exchangeRepo, never()).saveAll(anyCollection());
        verify(historyRepo, never()).saveAll(anyCollection());
    }

    @Test
    void batchEnsureCreatesMissingSerialBaseOnce() {
        RequestContext context = RequestContext.of(7L, "tester");
        Item item = Item.builder()
                .id(10L).companyId(7L).code("PHONE").unit("EA")
                .serialRequired(true).build();
        when(exchangeRepo.findByCompanyIdAndItemIdInForUpdate(7L, java.util.Set.of(10L)))
                .thenReturn(List.of());
        when(exchangeRepo.saveAll(anyCollection()))
                .thenAnswer(invocation -> List.copyOf(invocation.getArgument(0)));

        service.ensureBaseExchanges(
                context, List.of(item), ItemExchangeHistorySource.ITEM_IMPORT);

        verify(exchangeRepo, times(1)).saveAll(argThat(exchanges -> {
            var iterator = exchanges.iterator();
            if (!iterator.hasNext()) {
                return false;
            }
            ItemExchange exchange = iterator.next();
            return !iterator.hasNext()
                    && exchange.getQuantityStep().compareTo(BigDecimal.ONE) == 0;
        }));
        verify(historyRepo, times(1)).saveAll(anyCollection());
    }

    private static ItemDTO item(boolean serial, ItemExchangeDTO... exchanges) {
        return ItemDTO.builder()
                .id(10L)
                .code("ITEM-10")
                .unit("EA")
                .serialRequired(serial)
                .exchanges(List.of(exchanges))
                .build();
    }

    private static Propagation transactionPropagation(String method, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ItemExchangeService.class.getMethod(method, parameterTypes)
                .getAnnotation(Transactional.class)
                .propagation();
    }

    private static LockModeType lockMode(String method, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ItemExchangeRepo.class.getMethod(method, parameterTypes)
                .getAnnotation(Lock.class)
                .value();
    }

    private static ItemExchangeDTO exchange(String from, String to, String rate, String step) {
        return ItemExchangeDTO.builder()
                .id((long) (from + to).hashCode())
                .fromUnit(from)
                .toUnit(to)
                .rate(new BigDecimal(rate))
                .quantityStep(new BigDecimal(step))
                .status(1)
                .build();
    }
}
