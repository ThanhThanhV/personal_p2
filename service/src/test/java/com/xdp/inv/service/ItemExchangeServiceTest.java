package com.xdp.inv.service;

import com.xdp.inv.dto.projection.ItemLockIdentity;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.inv.repository.ItemExchangeHistoryRepo;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistorySource;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistoryAction;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.md.sdk.dto.UnitInfo;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
    private final ItemRepo itemRepo = mock(ItemRepo.class);
    private final UnitSharedService unitSharedService = mock(UnitSharedService.class);
    private final RedisLockService redisLockService = mock(RedisLockService.class);
    private ItemExchangeService service = new ItemExchangeService(
            exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService, redisLockService, conversionProperties(false, 7L));

    @BeforeEach
    void setUpUnits() {
        when(exchangeRepo.findItemIdByCompanyIdAndId(7L, 100L)).thenReturn(java.util.Optional.of(10L));
        when(exchangeRepo.findItemLockIdentities(anyLong(), anySet())).thenAnswer(invocation -> {
            java.util.Set<Long> ids = invocation.getArgument(1);
            return ids.stream().sorted().map(id -> {
                ItemLockIdentity identity = mock(ItemLockIdentity.class);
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
    void syncedIdentityRenameUsesStoredActiveRulesAndPreviewDoesNotLockOrWrite() {
        RequestContext context = RequestContext.of(7L, "md");
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        ItemExchange identity = persisted(101L, "EA", "EA", "1", true);
        ItemExchange inactive = persisted(102L, "BOX", "EA", "10", false);
        inactive.setStatus(0);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(identity, inactive));

        List<ItemExchangeRequest> result = service.previewSyncedBaseUnitChange(context, item, "KG", false);

        assertThat(result).singleElement().satisfies(rule -> {
            assertThat(rule.getFromUnit()).isEqualTo("KG");
            assertThat(rule.getToUnit()).isEqualTo("KG");
            assertThat(rule.getRate()).isEqualByComparingTo("1");
        });
        assertThat(identity.getFromUnit()).isEqualTo("EA");
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verifyNoInteractions(redisLockService, historyRepo, itemClient);
    }

    @Test
    void syncedComplexConversionUsesExactStoredPathUnderItemLock() {
        RequestContext context = RequestContext.of(7L, "md");
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(101L, "EA", "EA", "1", true),
                persisted(102L, "BOX", "PACK", "2", false),
                persisted(103L, "PACK", "EA", "5", false)));

        List<ItemExchangeRequest> result = service.prepareSyncedBaseUnitChange(context, item, "BOX", false);

        assertThat(result).anySatisfy(rule -> {
            assertThat(rule.getFromUnit()).isEqualTo("EA");
            assertThat(rule.getToUnit()).isEqualTo("BOX");
            assertThat(rule.getRate()).isEqualByComparingTo("0.1");
        });
        verify(redisLockService).acquireItemLocksUntilTransactionCompletion(anyList());
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verifyNoInteractions(historyRepo);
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
    void batchMetadataKeepsActiveGetterContractAndReadsExchangesWithoutCacheOrPerItemQueries() {
        RequestContext context = RequestContext.of(7L, "tester");
        java.util.Set<Long> ids = java.util.Set.of(10L, 20L, 30L);
        ItemDTO first = ItemDTO.builder().id(10L).code("ITEM-10").unit("EA").status(1).build();
        ItemDTO active = ItemDTO.builder().id(20L).code("ITEM-20").unit("EA").status(1).build();
        ItemExchangeDTO conversion = exchange("BOX", "EA", "10", "1");
        conversion.setItemId(10L);
        when(itemRepo.getItemDTOByIds(7L, ids)).thenAnswer(call -> java.util.stream.Stream.of(first, active));
        when(exchangeRepo.getItemExchangeDTOByIds(7L, ids)).thenAnswer(call -> java.util.stream.Stream.of(conversion));

        java.util.Map<Long, ItemDTO> result = service.getItemMapWithExchanges(context, ids);

        assertThat(result).containsOnlyKeys(10L, 20L);
        assertThat(result.get(10L).getStatus()).isEqualTo(1);
        assertThat(result.get(10L).getExchanges()).containsExactly(conversion);
        assertThat(result.get(20L).getStatus()).isEqualTo(1);
        assertThat(result.get(20L).getExchanges()).isEmpty();
        verify(itemRepo).getItemDTOByIds(7L, ids);
        verify(exchangeRepo).getItemExchangeDTOByIds(7L, ids);
        verifyNoMoreInteractions(itemRepo, exchangeRepo);
        verifyNoInteractions(itemClient);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void tps390SnapshotDeletesOmittedRulesEvenWithoutDeleteFlags(boolean locked) {
        RequestContext context = RequestContext.of(137L, "tester");
        long itemId = 693674585352448L;
        Item item = Item.builder().id(itemId).companyId(137L).code("TPS-000390")
                .unit("TA").serialRequired(false).build();
        ItemExchange base = persisted(693687281600768L, "TA", "TA", "1", true);
        ItemExchange thung = persisted(693687281600769L, "THUNG", "TA", "10", false);
        ItemExchange omitted = persisted(103L, "BOX", "TA", "20", locked);
        List<ItemExchange> database = new java.util.ArrayList<>(List.of(base, thung, omitted));
        database.forEach(row -> {
            row.setCompanyId(137L);
            row.setItemId(itemId);
        });
        when(unitSharedService.getUnitByCompany(137L)).thenReturn(java.util.Map.of(
                "TA", mock(UnitInfo.class), "THUNG", mock(UnitInfo.class), "BOX", mock(UnitInfo.class)));
        when(exchangeRepo.findConfigurationBatch(137L, java.util.Set.of(itemId))).thenReturn(database);
        doAnswer(call -> {
            java.util.Set<Long> ids = call.getArgument(2);
            database.removeIf(row -> ids.contains(row.getId()));
            return null;
        }).when(exchangeRepo).removeConfigurationByIds(eq(137L), eq(java.util.Set.of(itemId)), anySet());

        List<ItemExchange> result = service.replaceForItem(context, item, List.of(
                ItemExchangeRequest.of(base, item.getCode()), ItemExchangeRequest.of(thung, item.getCode())),
                ItemExchangeHistorySource.UI_API);

        assertThat(database).containsExactly(base, thung);
        assertThat(result).containsExactly(base, thung);
        verify(exchangeRepo).findConfigurationBatch(137L, java.util.Set.of(itemId));
        verify(exchangeRepo).removeConfigurationByIds(137L, java.util.Set.of(itemId), java.util.Set.of(103L));
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verify(historyRepo).saveAll(argThat(histories -> {
            List<ItemExchangeHistory> rows = java.util.stream.StreamSupport.stream(histories.spliterator(), false).toList();
            return rows.size() == 1 && rows.getFirst().getItemExchangeId().equals(103L)
                    && rows.getFirst().getStatus() == 0 && !rows.getFirst().getLock()
                    && ItemExchangeHistoryAction.DELETE.name().equals(rows.getFirst().getAction());
        }));
        assertThat(omitted.getStatus()).isEqualTo(1);
        assertThat(omitted.getLock()).isEqualTo(locked);
        clearInvocations(exchangeRepo, historyRepo);
        service.replaceForItem(context, item, List.of(
                ItemExchangeRequest.of(base, item.getCode()), ItemExchangeRequest.of(thung, item.getCode())),
                ItemExchangeHistorySource.UI_API);
        verify(exchangeRepo, never()).removeConfigurationByIds(anyLong(), anySet(), anySet());
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verifyNoInteractions(historyRepo);
        verifyNoInteractions(itemClient);
    }

    @Test
    void deletedHistoryRemainsReadableWithoutLoadingTheRemovedConfiguration() {
        var history = ItemExchangeHistory.builder().id(99001L).companyId(7L)
                .itemExchangeId(100L).itemId(10L).status(0)
                .action(ItemExchangeHistoryAction.DELETE.name()).build();
        when(historyRepo.findAllByCompanyIdAndItemExchangeIdOrderByCreateDateDescIdDesc(7L, 100L))
                .thenReturn(List.of(history));

        assertThat(service.findHistory(RequestContext.of(7L, "tester"), 100L)).singleElement()
                .satisfies(response -> {
                    assertThat(response.action()).isEqualTo(ItemExchangeHistoryAction.DELETE.name());
                    assertThat(response.itemExchangeId()).isEqualTo(100L);
                });

        verify(historyRepo).findAllByCompanyIdAndItemExchangeIdOrderByCreateDateDescIdDesc(7L, 100L);
        verifyNoMoreInteractions(historyRepo);
        verifyNoInteractions(exchangeRepo, itemRepo, itemClient);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void explicitBaseChangeReplacesOldRulesAndWritesHistory(boolean previousConversionLocked) {
        RequestContext context = RequestContext.of(7L, "user");
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        ItemExchange oldBase = persisted(101L, "EA", "EA", "1", true);
        ItemExchange conversion = persisted(102L, "BOX", "EA", "10", previousConversionLocked);
        List<ItemExchange> rows = new java.util.ArrayList<>(List.of(oldBase, conversion));
        doAnswer(call -> {
            java.util.Set<Long> ids = call.getArgument(2);
            rows.removeIf(row -> ids.contains(row.getId()));
            return null;
        }).when(exchangeRepo).removeConfigurationByIds(eq(7L), eq(java.util.Set.of(10L)), anySet());
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L))).thenAnswer(invocation -> new java.util.ArrayList<>(rows));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(invocation -> {
            java.util.Collection<ItemExchange> saved = invocation.getArgument(0);
            for (ItemExchange row : saved) {
                if (rows.stream().noneMatch(existing -> existing.getId().equals(row.getId()))) {
                    rows.add(row);
                }
            }
            return List.copyOf(saved);
        });
        List<ItemExchangeRequest> planned = service.prepareBaseUnitChange(context, item, "KG", false, List.of());
        verify(exchangeRepo, never()).save(any());
        verifyNoInteractions(historyRepo);

        item.setUnit("KG");
        service.replaceAfterBaseUnitChange(context, item, "EA", planned, ItemExchangeHistorySource.UI_API);

        assertThat(rows).doesNotContain(oldBase, conversion);
        verify(exchangeRepo).removeConfigurationByIds(7L, java.util.Set.of(10L), java.util.Set.of(101L, 102L));
        assertThat(rows.stream().filter(row -> row.getStatus() == 1)).singleElement()
                .satisfies(base -> {
                    assertThat(base.getFromUnit()).isEqualTo("KG");
                    assertThat(base.getToUnit()).isEqualTo("KG");
                    assertThat(base.getRate()).isEqualByComparingTo(BigDecimal.ONE);
                    assertThat(base.getLock()).isTrue();
                });
        verify(historyRepo).saveAll(argThat(histories -> java.util.stream.StreamSupport.stream(histories.spliterator(), false).count() == 3));
        verify(exchangeRepo, never()).save(any());
    }

    @Test
    void emptySnapshotDeletesInactiveAndLockedRulesButKeepsUnchangedBase() {
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        ItemExchange base = persisted(101L, "EA", "EA", "1", true);
        ItemExchange oldRule = persisted(102L, "BOX", "EA", "10", true);
        ItemExchange inactive = persisted(103L, "PACK", "BOX", "5", false);
        inactive.setStatus(0);
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L)))
                .thenReturn(List.of(base, oldRule, inactive));

        List<ItemExchange> result = service.replaceForItem(RequestContext.of(7L, "tester"), item,
                List.of(), ItemExchangeHistorySource.UI_API);

        assertThat(result).containsExactly(base);
        assertThat(base.getWholeQuantityOnly()).isTrue();
        verify(exchangeRepo).removeConfigurationByIds(7L, java.util.Set.of(10L), java.util.Set.of(102L, 103L));
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verify(historyRepo).saveAll(argThat(histories ->
                java.util.stream.StreamSupport.stream(histories.spliterator(), false)
                        .allMatch(history -> history.getStatus() == 0 && !history.getLock()
                                && ItemExchangeHistoryAction.DELETE.name().equals(history.getAction()))
                        && java.util.stream.StreamSupport.stream(histories.spliterator(), false).count() == 2));
    }

    @Test
    void changedEndpointsRemoveOldEdgeAndUnchangedPairKeepsIdForRateUpdate() {
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        ItemExchange base = persisted(101L, "EA", "EA", "1", true);
        ItemExchange box = persisted(102L, "BOX", "EA", "10", false);
        ItemExchange pack = persisted(103L, "PACK", "BOX", "5", false);
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L))).thenReturn(List.of(base, box, pack));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        ItemExchangeRequest changedBox = ItemExchangeRequest.of(box, item.getCode());
        changedBox.setRate(new BigDecimal("12"));
        ItemExchangeRequest changedPack = ItemExchangeRequest.of(pack, item.getCode());
        changedPack.setToUnit("EA");
        changedPack.setRate(new BigDecimal("60"));

        List<ItemExchange> result = service.replaceForItem(RequestContext.of(7L, "tester"), item,
                List.of(ItemExchangeRequest.of(base, item.getCode()), changedBox, changedPack), ItemExchangeHistorySource.UI_API);

        assertThat(result).hasSize(3).contains(base, box).doesNotContain(pack);
        assertThat(box.getId()).isEqualTo(102L);
        assertThat(box.getRate()).isEqualByComparingTo("12");
        assertThat(result).anySatisfy(row -> {
            assertThat(row.getFromUnit()).isEqualTo("PACK");
            assertThat(row.getToUnit()).isEqualTo("EA");
            assertThat(row.getId()).isNotEqualTo(pack.getId());
        });
        verify(exchangeRepo).removeConfigurationByIds(7L, java.util.Set.of(10L), java.util.Set.of(103L));
        verify(exchangeRepo).saveAll(argThat(rows ->
                java.util.stream.StreamSupport.stream(rows.spliterator(), false).count() == 2));
        verify(historyRepo).saveAll(argThat(rows ->
                java.util.stream.StreamSupport.stream(rows.spliterator(), false).count() == 3));
    }

    @Test
    void omittedBridgeCannotBeUsedToValidateSubmittedGraphAndNoDeleteOccursOnFailure() {
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        ItemExchange base = persisted(101L, "EA", "EA", "1", true);
        ItemExchange bridge = persisted(102L, "BOX", "EA", "10", true);
        ItemExchange pack = persisted(103L, "PACK", "BOX", "5", false);
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L))).thenReturn(List.of(base, bridge, pack));

        assertThatThrownBy(() -> service.replaceForItem(RequestContext.of(7L, "tester"), item,
                List.of(ItemExchangeRequest.of(pack, item.getCode())), ItemExchangeHistorySource.UI_API))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo("6528"));

        verify(exchangeRepo, never()).removeConfigurationByIds(anyLong(), anySet(), anySet());
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verifyNoInteractions(historyRepo);
        assertThat(bridge.getStatus()).isEqualTo(1);
    }

    @Test
    void unchangedSnapshotDoesNotDeleteSaveOrWriteHistory() {
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        ItemExchange base = persisted(101L, "EA", "EA", "1", true);
        ItemExchange box = persisted(102L, "BOX", "EA", "10", false);
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L))).thenReturn(List.of(base, box));

        assertThat(service.replaceForItem(RequestContext.of(7L, "tester"), item,
                List.of(ItemExchangeRequest.of(base, item.getCode()), ItemExchangeRequest.of(box, item.getCode())),
                ItemExchangeHistorySource.UI_API)).containsExactly(base, box);

        verify(exchangeRepo, never()).removeConfigurationByIds(anyLong(), anySet(), anySet());
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verifyNoInteractions(historyRepo);
    }

    @Test
    void multipleBaseChangesUseOneConfigurationReadAndOneExchangeAndHistoryBatchWrite() {
        RequestContext context = RequestContext.of(7L, "tester");
        Item first = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("KG").build();
        Item second = Item.builder().id(20L).companyId(7L).code("ITEM20").unit("BOX").build();
        ItemExchange firstBase = persisted(101L, "EA", "EA", "1", true);
        ItemExchange secondBase = persisted(201L, "EA", "EA", "1", true);
        secondBase.setItemId(20L);
        when(exchangeRepo.findConfigurationBatch(7L, java.util.Set.of(10L, 20L)))
                .thenReturn(List.of(firstBase, secondBase));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(invocation -> List.copyOf(invocation.getArgument(0)));

        java.util.Map<Long, List<ItemExchange>> result = service.replaceAfterBaseUnitChanges(context,
                List.of(first, second), java.util.Map.of(10L, "EA", 20L, "EA"),
                java.util.Map.of(10L, List.of(), 20L, List.of()), ItemExchangeHistorySource.ITEM_IMPORT);

        verify(exchangeRepo).removeConfigurationByIds(7L, java.util.Set.of(10L, 20L), java.util.Set.of(101L, 201L));
        assertThat(result.get(10L)).singleElement().satisfies(row -> {
            assertThat(row.getFromUnit()).isEqualTo("KG");
            assertThat(row.getToUnit()).isEqualTo("KG");
            assertThat(row.getLock()).isTrue();
        });
        assertThat(result.get(20L)).singleElement().satisfies(row -> {
            assertThat(row.getFromUnit()).isEqualTo("BOX");
            assertThat(row.getToUnit()).isEqualTo("BOX");
            assertThat(row.getLock()).isTrue();
        });
        verify(exchangeRepo).findConfigurationBatch(7L, java.util.Set.of(10L, 20L));
        verify(exchangeRepo).saveAll(argThat(rows -> java.util.stream.StreamSupport.stream(rows.spliterator(), false).count() == 2));
        verify(exchangeRepo, never()).save(any());
        verify(historyRepo).saveAll(argThat(rows -> {
            List<ItemExchangeHistory> snapshots = java.util.stream.StreamSupport.stream(rows.spliterator(), false).toList();
            assertThat(snapshots).hasSize(4);
            assertThat(snapshots).filteredOn(history -> ItemExchangeHistoryAction.DELETE.name().equals(history.getAction()))
                    .extracting(ItemExchangeHistory::getItemExchangeId).containsExactly(101L, 201L);
            assertThat(snapshots).filteredOn(history -> ItemExchangeHistoryAction.SNAPSHOT.name().equals(history.getAction()))
                    .hasSize(2).allSatisfy(history -> assertThat(history.getStatus()).isEqualTo(1));
            return true;
        }));
        verify(historyRepo, never()).save(any());
        var order = inOrder(redisLockService, exchangeRepo, historyRepo);
        order.verify(exchangeRepo).findItemLockIdentities(7L, java.util.Set.of(10L, 20L));
        order.verify(redisLockService).acquireItemLocksUntilTransactionCompletion(anyList());
        order.verify(exchangeRepo).findConfigurationBatch(7L, java.util.Set.of(10L, 20L));
        order.verify(exchangeRepo).removeConfigurationByIds(7L, java.util.Set.of(10L, 20L), java.util.Set.of(101L, 201L));
        order.verify(exchangeRepo).saveAll(anyCollection());
        order.verify(historyRepo).saveAll(anyCollection());
        verifyNoMoreInteractions(exchangeRepo, historyRepo, redisLockService);
        verify(unitSharedService).getUnitByCompany(7L);
    }

    @Test
    void invalidLaterItemPreventsEveryBatchWrite() {
        RequestContext context = RequestContext.of(7L, "tester");
        Item first = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("KG").build();
        Item second = Item.builder().id(20L).companyId(7L).code("ITEM20").unit("BOX").build();
        ItemExchangeRequest disconnected = ItemExchangeRequest.builder().fromUnit("EA").toUnit("KG")
                .rate(BigDecimal.TEN).wholeQuantityOnly(false).build();

        assertThatThrownBy(() -> service.replaceAfterBaseUnitChanges(context, List.of(first, second),
                java.util.Map.of(10L, "EA", 20L, "EA"), java.util.Map.of(10L, List.of(), 20L, List.of(disconnected)),
                ItemExchangeHistorySource.ITEM_IMPORT)).isInstanceOf(BusinessException.class);

        verify(exchangeRepo, never()).saveAll(anyCollection());
        verify(exchangeRepo, never()).save(any());
        verify(exchangeRepo, never()).removeConfigurationByIds(anyLong(), anySet(), anySet());
        verifyNoInteractions(historyRepo);
    }

    @Test
    void disconnectedReplacementFailsBeforeWrites() {
        RequestContext context = RequestContext.of(7L, "user");
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        ItemExchangeRequest disconnected = ItemExchangeRequest.builder()
                .fromUnit("BOX").toUnit("PACK").rate(BigDecimal.TEN).wholeQuantityOnly(false).build();

        assertThatThrownBy(() -> service.prepareBaseUnitChange(context, item, "KG", false, List.of(disconnected)))
                .isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).save(any());
        verifyNoInteractions(historyRepo);
        assertThat(item.getUnit()).isEqualTo("EA");
    }

    @Test
    void unusedTpsItemAutomaticallyReplacesOldIdentityBeforeChangingBase() {
        RequestContext context = RequestContext.of(137L, "tester");
        Item item = Item.builder().id(692382142928896L).companyId(137L)
                .code("TPS-000389").unit("ML").serialRequired(false).build();
        when(unitSharedService.getUnitByCompany(137L)).thenReturn(java.util.Map.of(
                "ML", mock(UnitInfo.class), "BINH", mock(UnitInfo.class)));
        ItemExchange oldBase = ItemExchange.builder().id(101L).companyId(137L).itemId(item.getId())
                .fromUnit("ML").toUnit("ML").rate(BigDecimal.ONE).wholeQuantityOnly(false)
                .lock(true).status(1).build();
        when(exchangeRepo.findConfigurationBatch(137L, java.util.Set.of(item.getId())))
                .thenReturn(List.of(oldBase));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));

        List<ItemExchangeRequest> planned = service.prepareBaseUnitChange(context, item, "BINH", false,
                List.of(ItemExchangeRequest.builder().fromUnit("ML").toUnit("ML")
                        .rate(BigDecimal.ONE).wholeQuantityOnly(false).lock(true).build()));
        assertThat(item.getUnit()).isEqualTo("ML");
        assertThat(planned).hasSize(1);
        assertThat(planned.getFirst().getFromUnit()).isEqualTo("BINH");
        item.setUnit("BINH");
        List<ItemExchange> saved = service.replaceAfterBaseUnitChange(
                context, item, "ML", planned, ItemExchangeHistorySource.UI_API);

        verify(exchangeRepo).removeConfigurationByIds(137L, java.util.Set.of(item.getId()), java.util.Set.of(oldBase.getId()));
        assertThat(saved).anySatisfy(rule -> {
            assertThat(rule.getFromUnit()).isEqualTo("BINH");
            assertThat(rule.getToUnit()).isEqualTo("BINH");
            assertThat(rule.getRate()).isEqualByComparingTo("1");
            assertThat(rule.getLock()).isTrue();
            assertThat(rule.getStatus()).isEqualTo(1);
        });
        verify(historyRepo).saveAll(anyCollection());
        verifyNoInteractions(itemClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0000000000001", "100000000000000000000000000"})
    void replacementRateMustFitDatabaseWithoutRounding(String rate) {
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .fromUnit("BOX").toUnit("KG").rate(new BigDecimal(rate)).wholeQuantityOnly(false).build();

        assertThatThrownBy(() -> service.prepareBaseUnitChange(
                RequestContext.of(7L, "user"), item, "KG", false, List.of(request)))
                .isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).save(any());
        verifyNoInteractions(historyRepo);
    }

    @Test
    void invalidBaseChangeDoesNotWriteExchangeOrHistory() {
        RequestContext context = RequestContext.of(7L, "user");
        Item item = Item.builder().id(10L).companyId(7L).code("ITEM10").unit("EA").build();
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(101L, "EA", "EA", "1", true), persisted(102L, "BOX", "EA", "10", false)));

        assertThatThrownBy(() -> service.prepareBaseUnitChange(context, item, "KG", false, null))
                .isInstanceOf(BusinessException.class);

        assertThat(item.getUnit()).isEqualTo("EA");
        verify(exchangeRepo, never()).save(any());
        verifyNoInteractions(historyRepo);
    }
    @Test
    void exchangeRepositoryUsesRedisInsteadOfDatabaseLocks() {
        for (java.lang.reflect.Method method : ItemExchangeRepo.class.getDeclaredMethods()) {
            assertThat(method.getAnnotation(org.springframework.data.jpa.repository.Lock.class))
                    .as(method.getName())
                    .isNull();
            org.springframework.data.jpa.repository.Query query = method.getAnnotation(org.springframework.data.jpa.repository.Query.class);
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
                .rate(new BigDecimal("10")).wholeQuantityOnly(true)
                .lock(false).status(1).build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("12")).wholeQuantityOnly(false)
                .build();
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        stubItemById(10L, ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build());
        when(exchangeRepo.save(existing)).thenReturn(existing);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "EA", "EA", "1", true), existing));

        service.update(context, 100L, request);

        verify(historyRepo).save(argThat(history ->
                history.getItemExchangeId().equals(100L)
                        && history.getRate().compareTo(new BigDecimal("12")) == 0
                        && Boolean.FALSE.equals(history.getWholeQuantityOnly())
                        && ItemExchangeHistorySource.UI_API.name().equals(history.getChangeSource())
                        && history.getCreateBy().equals("api-user")));
    }

    @Test
    void unchangedExchangeUpdateDoesNotSaveOrWriteHistory() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemExchange existing = ItemExchange.builder()
                .id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).wholeQuantityOnly(true)
                .lock(false).status(1).build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).wholeQuantityOnly(true)
                .lock(false).build();
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        stubItemById(10L, ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build());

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
                .rate(new BigDecimal("10")).wholeQuantityOnly(true)
                .lock(false).status(1).build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(20L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10")).wholeQuantityOnly(true)
                .lock(false).build();
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        stubItemById(20L, ItemDTO.builder().id(20L).code("ITEM-20").unit("EA")
                        .serialRequired(false).build());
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
                    .rate(new BigDecimal("10")).wholeQuantityOnly(true)
                    .lock(false).status(1).build();
            ItemExchangeRequest request = ItemExchangeRequest.builder()
                    .itemId(10L).fromUnit("BOX").toUnit("EA")
                    .rate(new BigDecimal("12")).wholeQuantityOnly(true)
                    .lock(false).build();
            when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                    .thenReturn(java.util.Optional.of(existing));
            stubItemById(10L, ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                            .serialRequired(false).build());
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
                .rate(new BigDecimal("10")).wholeQuantityOnly(true)
                .lock(false).status(1).build();
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        stubItemById(10L, ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build());
        when(exchangeRepo.save(existing)).thenReturn(existing);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "EA", "EA", "1", true), existing));

        service.changeStatus(context, 100L, 0);

        verify(historyRepo).save(argThat(history ->
                history.getItemExchangeId().equals(100L)
                        && history.getStatus().equals(0)
                        && ItemExchangeHistoryAction.SNAPSHOT.name().equals(history.getAction())
                        && ItemExchangeHistorySource.UI_API.name().equals(history.getChangeSource())));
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
    void allowsDecimalWhenConfiguredAndRejectsFractionalSerialQuantity() {
        ItemDTO measured = item(false,
                exchange("KG", "KG", "1", "0.001"));
        assertThat(service.convertQuantity(
                10L, "KG", "KG", new BigDecimal("1.235"), measured))
                .isEqualByComparingTo("1.235");
        assertThat(service.convertQuantity(
                10L, "KG", "KG", new BigDecimal("1.2355"), measured))
                .isEqualByComparingTo("1.2355");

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
                .rate(new BigDecimal("10")).wholeQuantityOnly(true)
                .lock(false).status(1).build();
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("-10")).wholeQuantityOnly(true)
                .build();
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(existing));
        stubItemById(10L, ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build());

        assertThatThrownBy(() -> service.update(context, 100L, request))
                .isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).save(any(ItemExchange.class));
        verifyNoInteractions(historyRepo);
    }

    @Test
    void createsMissingSerialBaseExchangeWithWholeQuantityPolicyAndHistory() {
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
        assertThat(created.getWholeQuantityOnly()).isTrue();
        assertThat(created.getLock()).isTrue();
        verify(historyRepo).save(any(ItemExchangeHistory.class));
    }

    @Test
    void createRejectsDisconnectedRuleBeforeHistoryAndCacheEviction() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM-10").unit("KG")
                .serialRequired(false).build();
        ItemExchange disconnected = persisted(101L, "CAI", "KH", "2", false);
        stubItemById(10L, item);
        when(exchangeRepo.save(any(ItemExchange.class))).thenReturn(disconnected);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "KG", "KG", "1", true), disconnected));

        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("CAI").toUnit("KH")
                .rate(new BigDecimal("2")).wholeQuantityOnly(true).build();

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
        stubItemById(10L, item);
        when(exchangeRepo.save(any(ItemExchange.class))).thenReturn(created);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "KG", "KG", "1", true),
                persisted(101L, "KH", "KG", "5", false), created));

        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("CAI").toUnit("KH")
                .rate(new BigDecimal("2")).wholeQuantityOnly(true).build();

        assertThat(service.create(context, request)).isSameAs(created);
        verify(historyRepo).save(any(ItemExchangeHistory.class));
    }

    @Test
    void disablingBridgeRuleIsRejectedWhenItDisconnectsAnotherUnit() {
        RequestContext context = RequestContext.of(7L, "api-user");
        ItemExchange bridge = persisted(100L, "KH", "KG", "5", false);
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L))
                .thenReturn(java.util.Optional.of(bridge));
        stubItemById(10L, ItemDTO.builder().id(10L).code("ITEM-10").unit("KG")
                        .serialRequired(false).build());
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
    void rejectsDecimalWholeQuantityOnlyForSerialItemConfiguration() {
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(BigDecimal.TEN).wholeQuantityOnly(false)
                .build();

        assertThatThrownBy(() -> service.normalizeAndValidateRequests(
                List.of(request), true))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo("6527"));
        assertThat(request.getWholeQuantityOnly()).isFalse();
    }

    @Test
    void defaultsMissingWholeQuantityOnlyToTrueForSerialItemConfiguration() {
        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(BigDecimal.TEN)
                .build();

        service.normalizeAndValidateRequests(List.of(request), true);

        assertThat(request.getWholeQuantityOnly()).isTrue();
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
                .wholeQuantityOnly(true).lock(true).status(1).build();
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
            java.util.Iterator<ItemExchange> iterator = exchanges.iterator();
            if (!iterator.hasNext()) {
                return false;
            }
            ItemExchange exchange = iterator.next();
            return !iterator.hasNext()
                    && Boolean.TRUE.equals(exchange.getWholeQuantityOnly());
        }));
        verify(historyRepo, times(1)).saveAll(anyCollection());
    }

    @Test
    void bidirectionalReleaseFlagEnablesReverseForAllConversionEntrypoints() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService, redisLockService, conversionProperties(true, 7L));
        ItemDTO dto = item(false, exchange("BOX", "EA", "10", "1"), exchange("EA", "EA", "1", "0.001"));
        assertThat(service.convertQuantity(10L, "EA", "BOX", BigDecimal.TEN, dto)).isEqualByComparingTo("1");
        assertThat(service.convertQuantities(dto, BigDecimal.TEN).get("BOX")).isEqualByComparingTo("1");
        RequestContext context = RequestContext.of(7L, "tester");
        when(itemRepo.getItemDTOByCodes(7L, java.util.Set.of("ITEM-10")))
                .thenAnswer(call -> java.util.stream.Stream.of(dto));
        when(exchangeRepo.getItemExchangeDTOByIds(7L, java.util.Set.of(10L)))
                .thenAnswer(call -> dto.getExchanges().stream());
        assertThat(service.convertToAllUnits(context, "ITEM-10", BigDecimal.TEN, "EA").get("BOX"))
                .isEqualByComparingTo("1");
    }
    @Test
    void conflictingReverseWriteFailsBeforeHistoryOrCacheEviction() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService, redisLockService, conversionProperties(true, 7L));
        RequestContext context = RequestContext.of(7L, "tester");
        ItemExchange forward = ItemExchange.builder().id(100L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).wholeQuantityOnly(true).status(1).build();
        ItemExchange reverse = ItemExchange.builder().id(101L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("BOX").rate(new BigDecimal("0.2")).wholeQuantityOnly(true).status(1).build();
        stubItemById(10L, item(false));
        when(exchangeRepo.save(any(ItemExchange.class))).thenReturn(reverse);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(forward, reverse));
        ItemExchangeRequest request = ItemExchangeRequest.builder().itemId(10L).fromUnit("EA").toUnit("BOX")
                .rate(new BigDecimal("0.2")).wholeQuantityOnly(true).build();
        assertThatThrownBy(() -> service.create(context, request)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(historyRepo);
        verify(itemClient, never()).removeCache(any(), anySet());
        org.mockito.InOrder order = inOrder(exchangeRepo, redisLockService);
        order.verify(exchangeRepo).findByUnique(7L, 10L, "EA", "BOX");
        order.verify(exchangeRepo).save(any(ItemExchange.class));
    }
    @Test
    void bidirectionalBatchAcquiresRedisOnceAndValidatesPreloadedRowsIncludingNewBase() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService, redisLockService, conversionProperties(true, 7L));
        RequestContext context = RequestContext.of(7L, "tester");
        Item first = Item.builder().id(10L).companyId(7L).code("FIRST").unit("EA").serialRequired(false).build();
        Item second = Item.builder().id(20L).companyId(7L).code("SECOND").unit("EA").serialRequired(true).build();
        ItemExchange base = ItemExchange.builder().id(100L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).wholeQuantityOnly(true)
                .lock(true).status(1).build();
        java.util.Set<Long> ids = java.util.Set.of(10L, 20L);
        when(exchangeRepo.findConfigurationBatch(7L, ids)).thenReturn(List.of(base));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(invocation -> List.copyOf(invocation.getArgument(0)));
        service.ensureBaseExchanges(context, List.of(second, first, first), ItemExchangeHistorySource.ITEM_IMPORT);
        org.mockito.InOrder order = inOrder(exchangeRepo, redisLockService);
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
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService, redisLockService, conversionProperties(true, 7L));
        RequestContext context = RequestContext.of(7L, "tester");
        Item item = Item.builder().id(10L).companyId(7L).unit("EA").serialRequired(false).build();
        ItemExchange base = ItemExchange.builder().id(100L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).wholeQuantityOnly(true)
                .lock(true).status(1).build();
        ItemExchange forward = ItemExchange.builder().id(101L).companyId(7L).itemId(10L)
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).wholeQuantityOnly(true).status(1).build();
        ItemExchange reverse = ItemExchange.builder().id(102L).companyId(7L).itemId(10L)
                .fromUnit("EA").toUnit("BOX").rate(new BigDecimal("0.2")).wholeQuantityOnly(true).status(1).build();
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
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService, redisLockService, conversionProperties(true, 7L));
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
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).wholeQuantityOnly(true).status(1).build();
        when(exchangeRepo.findByCompanyIdAndId(7L, 100L)).thenReturn(java.util.Optional.of(existing));
        stubItemById(10L, ItemDTO.builder().id(10L).code("ITEM-10").unit("EA")
                        .serialRequired(false).build());
        when(exchangeRepo.save(existing)).thenReturn(existing);
        when(exchangeRepo.findByCompanyIdAndItemId(7L, 10L)).thenReturn(List.of(
                persisted(99L, "EA", "EA", "1", true), existing));
        service.changeStatus(context, 100L, 0);
        org.mockito.InOrder order = inOrder(exchangeRepo, redisLockService);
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
    private void stubItemById(Long itemId, ItemDTO dto) {
        when(itemRepo.getItemDTOByIds(7L, java.util.Set.of(itemId)))
                .thenAnswer(call -> java.util.stream.Stream.of(dto));
        when(exchangeRepo.getItemExchangeDTOByIds(7L, java.util.Set.of(itemId)))
                .thenAnswer(call -> dto.getExchanges() == null
                        ? java.util.stream.Stream.empty() : dto.getExchanges().stream());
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
        RequestContext context = RequestContext.of(7L, "tester");
        assertThatThrownBy(() -> service.findConfigurationPage(context, 10L, null, -1, 20)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.findConfigurationPage(context, 10L, null, 0, 101)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.findConfigurationPage(context, 10L, 2, 0, 20)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.searchHistory(context, 100L, org.springframework.data.domain.Pageable.unpaged())).isInstanceOf(BusinessException.class);
        verify(exchangeRepo, never()).findConfigurationPage(anyLong(), anyLong(), any(), any());
        verify(historyRepo, never()).findByCompanyIdAndItemExchangeId(anyLong(), anyLong(), any());
    }
    @Test void historySearchUsesPageableSortWithStableIdAndRejectsUnknownFields() {
        RequestContext context = RequestContext.of(7L, "tester");
        org.springframework.data.domain.PageRequest requested = org.springframework.data.domain.PageRequest.of(2, 10,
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
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService,
                redisLockService, conversionProperties(true, 7L));
        ItemDTO dto = item(false, exchange("BOX", "EA", "10", "1"), exchange("EA", "EA", "1", "1"));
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
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService,
                redisLockService, conversionProperties(true));
        assertThat(service.isBidirectionalEnabled(7L)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void changingBaseInBidirectionalModeDoesNotPersistAnInexactReciprocal(boolean serial) {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService,
                redisLockService, conversionProperties(true, 7L));
        Item original = Item.builder().id(10L).companyId(7L).code("ITEM10")
                .unit("EA").serialRequired(serial).build();
        List<ItemExchangeRequest> requested = List.of(
                ItemExchangeRequest.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE)
                        .wholeQuantityOnly(serial).lock(true).build(),
                ItemExchangeRequest.builder().fromUnit("BOX").toUnit("PACK").rate(new BigDecimal("2"))
                        .wholeQuantityOnly(serial).build(),
                ItemExchangeRequest.builder().fromUnit("PACK").toUnit("EA").rate(new BigDecimal("3"))
                        .wholeQuantityOnly(serial).build());
        RequestContext context = RequestContext.of(7L, "tester");

        List<ItemExchangeRequest> prepared = service.prepareBaseUnitChangeFromPreloadedUnits(
                context, original, "BOX", serial, requested, java.util.Set.of("EA", "BOX", "PACK"));

        assertThat(prepared).hasSize(4);
        assertThat(prepared).noneMatch(rule -> "EA".equals(rule.getFromUnit()) && "BOX".equals(rule.getToUnit()));
        ItemDTO updated = ItemDTO.builder().id(10L).companyId(7L).code("ITEM10").unit("BOX")
                .serialRequired(serial).exchanges(prepared.stream()
                        .map(com.xdp.inv.service.support.ItemBaseUnitChangePlanner::toDto).toList()).build();
        assertThat(service.convertQuantity(context, "ITEM10", "EA", "BOX", new BigDecimal("6"), updated))
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(original.getUnit()).isEqualTo("EA");
        assertThat(requested.getFirst().getLock()).isTrue();
        verifyNoInteractions(exchangeRepo, historyRepo, itemRepo, itemClient, redisLockService);
    }

    private static com.xdp.inv.config.ScmProperties conversionProperties(boolean enabled, Long... companies) {
        com.xdp.inv.config.ScmProperties properties = new com.xdp.inv.config.ScmProperties();
        properties.getItemExchange().setBidirectionalEnabled(enabled);
        properties.getItemExchange().setUseCompanies(new java.util.HashSet<>(List.of(companies)));
        return properties;
    }

    @Test
    void changingBaseOutsideBidirectionalCompanyAllowlistKeepsDirectedValidation() {
        service = new ItemExchangeService(exchangeRepo, historyRepo, itemClient, itemRepo, unitSharedService,
                redisLockService, conversionProperties(true, 7L));
        Item original = Item.builder().id(10L).companyId(8L).code("ITEM10").unit("EA").build();
        List<ItemExchangeRequest> rules = List.of(
                ItemExchangeRequest.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).build(),
                ItemExchangeRequest.builder().fromUnit("BOX").toUnit("EA").rate(new BigDecimal("3")).build());

        assertThatThrownBy(() -> service.prepareBaseUnitChangeFromPreloadedUnits(
                RequestContext.of(8L, "tester"), original, "BOX", false, rules, java.util.Set.of("EA", "BOX")))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo("6523"));
        verifyNoInteractions(exchangeRepo, historyRepo, itemRepo, itemClient, redisLockService);
    }
    private static Propagation transactionPropagation(String method, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ItemExchangeService.class.getMethod(method, parameterTypes)
                .getAnnotation(Transactional.class)
                .propagation();
    }

    private static ItemExchangeDTO exchange(String from, String to, String rate, String policy) {
        return ItemExchangeDTO.builder()
                .id((long) (from + to).hashCode())
                .fromUnit(from)
                .toUnit(to)
                .rate(new BigDecimal(rate))
                .wholeQuantityOnly("1".equals(policy))
                .status(1)
                .build();
    }

    private static ItemExchange persisted(
            Long id, String from, String to, String rate, boolean locked
    ) {
        return ItemExchange.builder()
                .id(id).companyId(7L).itemId(10L)
                .fromUnit(from).toUnit(to).rate(new BigDecimal(rate))
                .wholeQuantityOnly(true).lock(locked).status(1).build();
    }
}
