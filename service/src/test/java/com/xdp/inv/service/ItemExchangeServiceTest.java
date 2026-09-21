package com.xdp.inv.service;

import com.xdp.inv.dto.projection.ItemLockIdentity;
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
    private final RedisLockService redisLockService = mock(RedisLockService.class);
    private ItemExchangeService service = new ItemExchangeService(
            exchangeRepo, historyRepo, itemClient, unitSharedService, redisLockService, conversionProperties(false, 7L));

    @BeforeEach
    void setUpUnits() {
        when(exchangeRepo.findItemIdByCompanyIdAndId(7L, 100L)).thenReturn(java.util.Optional.of(10L));
        when(exchangeRepo.findItemLockIdentities(anyLong(), anySet())).thenAnswer(invocation -> {
            java.util.Set<Long> ids = invocation.getArgument(1);
            return ids.stream().sorted().map(id -> {
                var identity = mock(ItemLockIdentity.class);
                when(identity.getId()).thenReturn(id);
                when(identity.getCode()).thenReturn("ITEM" + id);
                return identity;
            }).toList();
        });
        when(unitSharedService.getUnitByCompany(anyLong())).thenReturn(java.util.Map.of(
                "EA", mock(UnitInfo.class),
                "BOX", mock(UnitInfo.class),
                "KG", mock(UnitInfo.class),
                "CAI", mock(UnitInfo.class),
                "KH", mock(UnitInfo.class),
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
    void exchangeRepositoryUsesRedisInsteadOfDatabaseLocks() {
        for (var method : ItemExchangeRepo.class.getDeclaredMethods()) {
            assertThat(method.getAnnotation(org.springframework.data.jpa.repository.Lock.class))
                    .as(method.getName())
                    .isNull();
            var query = method.getAnnotation(org.springframework.data.jpa.repository.Query.class);
            if (query != null) {
                assertThat(query.value().toUpperCase(java.util.Locale.ROOT))
                        .as(method.getName())
                        .doesNotContain("FOR UPDATE");
            }
        }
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
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build()));
        when(exchangeRepo.save(existing)).thenReturn(existing);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "EA", "EA", "1", true), existing));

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
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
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
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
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
            when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                    .thenReturn(java.util.Optional.of(existing));
            when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                    ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                            .serialRequired(false).build()));
            when(exchangeRepo.save(existing)).thenReturn(existing);
            when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                    persisted(99L, "EA", "EA", "1", true), existing));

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
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build()));
        when(exchangeRepo.save(existing)).thenReturn(existing);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "EA", "EA", "1", true), existing));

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
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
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
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of());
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
    void createRejectsDisconnectedRuleBeforeHistoryAndCacheEviction() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM-10").unit("KG")
                .serialRequired(false).build();
        ItemExchange disconnected = persisted(101L, "CAI", "KH", "2", false);
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(item));
        when(exchangeRepo.save(any(ItemExchange.class))).thenReturn(disconnected);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "KG", "KG", "1", true), disconnected));

        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("CAI").toUnit("KH")
                .rate(new BigDecimal("2")).quantityStep(BigDecimal.ONE).build();

        assertThatThrownBy(() -> service.create(context, request))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo("6528"));
        verifyNoInteractions(historyRepo);
        verify(itemClient, never()).removeCache(any(), anySet());
    }

    @Test
    void createAcceptsRuleWhenTargetAlreadyReachesBase() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM-10").unit("KG")
                .serialRequired(false).build();
        ItemExchange created = persisted(102L, "CAI", "KH", "2", false);
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(item));
        when(exchangeRepo.save(any(ItemExchange.class))).thenReturn(created);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "KG", "KG", "1", true),
                persisted(101L, "KH", "KG", "5", false), created));

        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("CAI").toUnit("KH")
                .rate(new BigDecimal("2")).quantityStep(BigDecimal.ONE).build();

        assertThat(service.create(context, request)).isSameAs(created);
        verify(historyRepo).save(any(ItemExchangeHistory.class));
    }

    @Test
    void disablingBridgeRuleIsRejectedWhenItDisconnectsAnotherUnit() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemExchange bridge = persisted(100L, "KH", "KG", "5", false);
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(bridge));
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(10L).code("ITEM-10").unit("KG")
                        .serialRequired(false).build()));
        when(exchangeRepo.save(bridge)).thenReturn(bridge);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "KG", "KG", "1", true),
                persisted(101L, "CAI", "KH", "2", false), bridge));

        assertThatThrownBy(() -> service.changeStatus(context, 100L, 0))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo("6528"));
        verifyNoInteractions(historyRepo);
        verify(itemClient, never()).removeCache(any(), anySet());
    }

    @Test
    void rejectsDecimalQuantityStepForSerialItemConfiguration() {
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(BigDecimal.TEN).quantityStep(new BigDecimal("0.5"))
                .build();

        assertThatThrownBy(() -> service.normalizeAndValidateRequests(
                List.of(request), true))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo("6527"));
        assertThat(request.getQuantityStep()).isEqualByComparingTo("0.5");
    }

    @Test
    void defaultsMissingQuantityStepToOneForSerialItemConfiguration() {
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(BigDecimal.TEN)
                .build();

        service.normalizeAndValidateRequests(List.of(request), true);

        assertThat(request.getQuantityStep()).isEqualByComparingTo(BigDecimal.ONE);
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
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L)))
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
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L)))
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

    @Test
    void bidirectionalReleaseFlagEnablesReverseForAllConversionEntrypoints() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, unitSharedService, redisLockService, conversionProperties(true, 7L));
        ItemDTO dto = item(false, exchange("BOX", "EA", "10", "1"), exchange("EA", "EA", "1", "0.001"));
        assertThat(service.convertQuantity(10L, "EA", "BOX", BigDecimal.TEN, dto)).isEqualByComparingTo("1");
        assertThat(service.convertQuantities(dto, BigDecimal.TEN).get("BOX")).isEqualByComparingTo("1");
        RequestContext context = RequestContext.of(7L, "tester");
        when(itemClient.getByCode(context, "ITEM-10")).thenReturn(List.of(dto));
        assertThat(service.convertToAllUnits(context, "ITEM-10", BigDecimal.TEN, "EA").get("BOX"))
                .isEqualByComparingTo("1");
    }
    @Test
    void conflictingReverseWriteFailsBeforeHistoryOrCacheEviction() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, unitSharedService, redisLockService, conversionProperties(true, 7L));
        RequestContext context = RequestContext.of(7L, "tester");
        ItemExchange forward = ItemExchange.builder().id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).quantityStep(BigDecimal.ONE).status(1).build();
        ItemExchange reverse = ItemExchange.builder().id(101L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("BOX").rate(new BigDecimal("0.2")).quantityStep(BigDecimal.ONE).status(1).build();
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(item(false)));
        when(exchangeRepo.save(any(ItemExchange.class))).thenReturn(reverse);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(forward, reverse));
        var request = ItemExchangeRequest.builder().itemId(10L).fromUnit("EA").toUnit("BOX")
                .rate(new BigDecimal("0.2")).quantityStep(BigDecimal.ONE).build();
        assertThatThrownBy(() -> service.create(context, request)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(historyRepo);
        verify(itemClient, never()).removeCache(any(), anySet());
        var order = inOrder(exchangeRepo, redisLockService);
        order.verify(exchangeRepo).findByUnique(7L, 10L, "EA", "BOX");
        order.verify(exchangeRepo).save(any(ItemExchange.class));
    }
    @Test
    void bidirectionalBatchAcquiresRedisOnceAndValidatesPreloadedRowsIncludingNewBase() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, unitSharedService, redisLockService, conversionProperties(true, 7L));
        RequestContext context = RequestContext.of(7L, "tester");
        Item first = Item.builder().id(10L).companyId(7L).code("FIRST").unit("EA").serialRequired(false).build();
        Item second = Item.builder().id(20L).companyId(7L).code("SECOND").unit("EA").serialRequired(true).build();
        ItemExchange base = ItemExchange.builder().id(100L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).quantityStep(BigDecimal.ONE)
                .lock(true).status(1).build();
        var ids = java.util.Set.of(10L, 20L);
        when(exchangeRepo.findConfigurationBatch(7L, ids)).thenReturn(List.of(base));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(invocation -> List.copyOf(invocation.getArgument(0)));
        service.ensureBaseExchanges(context, List.of(second, first, first), ItemExchangeHistorySource.ITEM_IMPORT);
        var order = inOrder(exchangeRepo, redisLockService);
        order.verify(exchangeRepo).findItemLockIdentities(7L, ids);
        order.verify(redisLockService).acquireItemLocksUntilTransactionCompletion(List.of(
                "lock:item:company:7:code:ITEM10", "lock:item:company:7:code:ITEM20",
                "lock:item:company:7:id:10", "lock:item:company:7:id:20"));
        order.verify(exchangeRepo).findConfigurationBatch(7L, ids);
        order.verify(exchangeRepo).saveAll(argThat(rows -> java.util.stream.StreamSupport.stream(rows.spliterator(), false).count() == 1));
        verify(exchangeRepo, never()).findByCompanyIdAndItemId(anyLong(), anyLong());
        verifyNoInteractions(itemClient);
        verify(historyRepo).saveAll(argThat(rows -> java.util.stream.StreamSupport.stream(rows.spliterator(), false).count() == 1));
    }

    @Test
    void unchangedBidirectionalBatchStillRejectsConflictsWithoutPerItemReads() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, unitSharedService, redisLockService, conversionProperties(true, 7L));
        RequestContext context = RequestContext.of(7L, "tester");
        Item item = Item.builder().id(10L).companyId(7L).unit("EA").serialRequired(false).build();
        ItemExchange base = ItemExchange.builder().id(100L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).quantityStep(BigDecimal.ONE)
                .lock(true).status(1).build();
        ItemExchange forward = ItemExchange.builder().id(101L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).quantityStep(BigDecimal.ONE).status(1).build();
        ItemExchange reverse = ItemExchange.builder().id(102L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("BOX").rate(new BigDecimal("0.2")).quantityStep(BigDecimal.ONE).status(1).build();
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L)))
                .thenReturn(List.of(base, forward, reverse));
        assertThatThrownBy(() -> service.ensureBaseExchanges(context, List.of(item), ItemExchangeHistorySource.ITEM_IMPORT))
                .isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).findByCompanyIdAndItemId(anyLong(), anyLong());
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verifyNoInteractions(historyRepo);
    }

    @Test
    void batchFailsClosedIfAnyParentItemIsMissingBeforeExchangeWrites() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, unitSharedService, redisLockService, conversionProperties(true, 7L));
        RequestContext context = RequestContext.of(7L, "tester");
        Item item = Item.builder().id(10L).companyId(7L).unit("EA").build();
        when(exchangeRepo.findItemLockIdentities(7L, java.util.Set.of(10L))).thenReturn(List.of());
        assertThatThrownBy(() -> service.ensureBaseExchanges(context, List.of(item), ItemExchangeHistorySource.ITEM_IMPORT))
                .isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).findConfigurationBatch(anyLong(), anySet());
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verifyNoInteractions(historyRepo);
    }
    @Test
    void redisProtectsExchangeWritesEvenWhileBidirectionalFlagIsDisabled() {
        RequestContext context = RequestContext.of(7L, "tester");
        ItemExchange existing = ItemExchange.builder().id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).quantityStep(BigDecimal.ONE).status(1).build();
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L)).thenReturn(java.util.Optional.of(existing));
        when(itemClient.getById(context, 10L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build()));
        when(exchangeRepo.save(existing)).thenReturn(existing);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "EA", "EA", "1", true), existing));
        service.changeStatus(context, 100L, 0);
        var order = inOrder(exchangeRepo, redisLockService);
        order.verify(exchangeRepo).findItemIdByCompanyIdAndId(7L, 100L);
        order.verify(exchangeRepo).findItemLockIdentities(7L, java.util.Set.of(10L));
        order.verify(redisLockService).acquireItemLocksUntilTransactionCompletion(List.of(
                "lock:item:company:7:code:ITEM10", "lock:item:company:7:id:10"));
        order.verify(exchangeRepo).findByCompanyIdAndId(7L, 100L);
    }

    @Test
    void redisLockFailureStopsBeforeConfigurationReadsOrWrites() {
        RequestContext context = RequestContext.of(7L, "tester");
        doThrow(new BusinessException(com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.item_validate_lock_timeout))
                .when(redisLockService).acquireItemLocksUntilTransactionCompletion(anyList());
        assertThatThrownBy(() -> service.changeStatus(context, 100L, 0)).isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).findByCompanyIdAndId(anyLong(), anyLong());
        verify(exchangeRepo, never()).save(any());
        verifyNoInteractions(historyRepo);
    }
    private static ItemDTO item(boolean serial, ItemExchangeDTO... exchanges) {
        return ItemDTO.builder()
                .id(10L)
                .code("ITEM-10")
                .companyId(7L)
                .unit("EA")
                .serialRequired(serial)
                .exchanges(List.of(exchanges))
                .build();
    }

    @Test void uiPagingRejectsInvalidBoundsAndStatusBeforeQuerying() {
        var context = RequestContext.of(7L, "tester");
        assertThatThrownBy(() -> service.findConfigurationPage(context, 10L, null, -1, 20)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.findConfigurationPage(context, 10L, null, 0, 101)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.findConfigurationPage(context, 10L, 2, 0, 20)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.searchHistory(context, 100L, org.springframework.data.domain.Pageable.unpaged())).isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).findConfigurationPage(anyLong(), anyLong(), any(), any());
        verify(historyRepo, never()).findByCompanyIdAndItemExchangeId(anyLong(), anyLong(), any());
    }
    @Test void historySearchUsesPageableSortWithStableIdAndRejectsUnknownFields() {
        var context = RequestContext.of(7L, "tester");
        var requested = org.springframework.data.domain.PageRequest.of(2, 10,
                org.springframework.data.domain.Sort.by("createDate").ascending());
        when(historyRepo.findByCompanyIdAndItemExchangeId(anyLong(), anyLong(), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        service.searchHistory(context, 100L, requested);
        verify(historyRepo).findByCompanyIdAndItemExchangeId(eq(7L), eq(100L), argThat(p ->
                p.getPageNumber() == 2 && p.getPageSize() == 10
                        && p.getSort().getOrderFor("createDate").isAscending()
                        && p.getSort().getOrderFor("id").isDescending()));
        clearInvocations(historyRepo);
        assertThatThrownBy(() -> service.searchHistory(context, 100L,
                org.springframework.data.domain.PageRequest.of(0, 101))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.searchHistory(context, 100L,
                org.springframework.data.domain.PageRequest.of(0, 20, org.springframework.data.domain.Sort.by("unknown"))))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(historyRepo);
    }
    @Test void bidirectionalConversionIsRestrictedToConfiguredCompanies() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, unitSharedService,
                redisLockService, conversionProperties(true, 7L));
        var dto = item(false, exchange("BOX", "EA", "10", "1"), exchange("EA", "EA", "1", "1"));
        assertThat(service.isBidirectionalEnabled(7L)).isTrue();
        assertThat(service.isBidirectionalEnabled(8L)).isFalse();
        assertThat(service.isBidirectionalEnabled(null)).isFalse();
        assertThat(service.convertQuantity(RequestContext.of(7L, "tester"), "ITEM-10", "EA", "BOX", BigDecimal.TEN, dto))
                .isEqualByComparingTo("1");
        assertThatThrownBy(() -> service.convertQuantity(RequestContext.of(8L, "tester"), "ITEM-10", "EA", "BOX", BigDecimal.TEN, dto))
                .isInstanceOf(BusinessException.class);
        dto.setCompanyId(8L);
        assertThatThrownBy(() -> service.convertQuantity(10L, "EA", "BOX", BigDecimal.TEN, dto))
                .isInstanceOf(BusinessException.class);
        assertThat(service.convertQuantities(dto, BigDecimal.TEN)).doesNotContainKey("BOX");
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, unitSharedService,
                redisLockService, conversionProperties(true));
        assertThat(service.isBidirectionalEnabled(7L)).isFalse();
    }

    private static com.xdp.inv.config.ScmProperties conversionProperties(boolean enabled, Long... companies) {
        var properties = new com.xdp.inv.config.ScmProperties();
        properties.getItemExchange().setBidirectionalEnabled(enabled);
        properties.getItemExchange().setUseCompanies(new java.util.HashSet<>(List.of(companies)));
        return properties;
    }
    private static Propagation transactionPropagation(String method, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ItemExchangeService.class.getMethod(method, parameterTypes)
                .getAnnotation(Transactional.class)
                .propagation();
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

    private static ItemExchange persisted(
            Long id, String from, String to, String rate, boolean locked
    ) {
        return ItemExchange.builder()
                .id(id).companyId(7L).itemId(10L)
                .fromUnit(from).toUnit(to).rate(new BigDecimal(rate))
                .quantityStep(BigDecimal.ONE).lock(locked).status(1).build();
    }
}
