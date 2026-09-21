package com.xdp.inv.service;

import com.xdp.inv.dto.projection.ItemLockIdentity;
import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.inv.model.ItemStandardCostHistory;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.ItemCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.CategoryDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistorySource;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.math.BigDecimal;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ItemServiceTransactionTest {

    private final ItemRepo itemRepo = mock(ItemRepo.class);
    private final ItemStandardCostHistoryRepo itemStandardCostHistoryRepo =
            mock(ItemStandardCostHistoryRepo.class);
    private final ItemExchangeRepo exchangeRepo = mock(ItemExchangeRepo.class);
    private final ItemExchangeRepo itemExchangeRepo = mock(ItemExchangeRepo.class);
    private final ItemAttributeRepo itemAttributeRepo = mock(ItemAttributeRepo.class);
    private final CategoryService categoryService = mock(CategoryService.class);
    private final ItemClient itemClient = mock(ItemClient.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final RedisLockService redisLockService = mock(RedisLockService.class);
    private final CommonSyncErrorLogRepo commonSyncErrorLogRepo = mock(CommonSyncErrorLogRepo.class);
    private final ItemExchangeService itemExchangeService = mock(ItemExchangeService.class);
    private final UnitSharedService unitSharedService = mock(UnitSharedService.class);
    private final ItemService service = new ItemService(
            itemRepo,
            itemStandardCostHistoryRepo,
            commonSyncErrorLogRepo,
            exchangeRepo,
            categoryService,
            mock(CategoryInfoService.class),
            mock(CodeGeneratorService.class),
            mock(ItemAttributeService.class),
            itemExchangeRepo,
            mock(ItemWarehouseRepo.class),
            itemExchangeService,
            mock(SupportService.class),
            mock(EntityReferenceResolver.class),
            unitSharedService,
            itemClient,
            mock(ItemCustomRepo.class),
            mock(ItemSiteCustomRepo.class),
            redisLockService,
            itemAttributeRepo,
            publisher
    );

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        when(unitSharedService.getUnitByCompany(anyLong())).thenReturn(Map.of(
                "EA", mock(UnitInfo.class),
                "BOX", mock(UnitInfo.class)));
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void createLocksNaturalKeyAndIdBeforeCheckingOrSaving() {
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "name", "unit", "status")
        );

        InOrder ordered = inOrder(redisLockService, itemRepo);
        ordered.verify(redisLockService).acquireItemLocksUntilTransactionCompletion(List.of(
                "lock:item:company:10:code:ITEM-01",
                "lock:item:company:10:id:100"));
        ordered.verify(itemRepo).findByCompanyIdAndCode(10L, "ITEM-01");
        ordered.verify(itemRepo).findByCompanyIdAndId(10L, 100L);
        ordered.verify(itemRepo).save(any(Item.class));
        verify(itemExchangeService).ensureBaseExchange(
                any(), any(Item.class), eq(ItemExchangeHistorySource.MD_SYNC));
        verifyNoInteractions(itemClient);
    }

    @Test
    void cachePutOnlyRunsAfterCommit() {
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "name", "unit", "status")
        );

        verifyNoInteractions(itemClient);
        commitRegisteredSynchronizations();
        verify(itemClient).putCache(any(), any(List.class));
    }

    @Test
    void apiCreateAlwaysAddsLockedBaseExchange() {
        ItemRequest request = ItemRequest.builder()
                .code("ITEM-01")
                .name("Item")
                .unit(" ea ")
                .itemType("item")
                .pricingMethod("FIFO")
                .build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.create(RequestContext.of(10L, "api-user"), request);

        assertThat(request.getExchanges()).singleElement().satisfies(exchange -> {
            assertThat(exchange.getFromUnit()).isEqualTo("EA");
            assertThat(exchange.getToUnit()).isEqualTo("EA");
            assertThat(exchange.getRate()).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(exchange.getQuantityStep())
                    .isEqualByComparingTo(ItemExchangeService.DEFAULT_DECIMAL_STEP);
            assertThat(exchange.getLock()).isTrue();
        });
        verify(itemExchangeService).replaceForItem(
                any(), any(Item.class), eq(request.getExchanges()),
                eq(ItemExchangeHistorySource.UI_API));
    }

    @Test
    void apiCreateForSerialDoesNotSilentlyCorrectExplicitInvalidStep() {
        ItemExchangeRequest box = ItemExchangeRequest.builder()
                .fromUnit(" box ")
                .toUnit(" ea ")
                .rate(new BigDecimal("10"))
                .quantityStep(new BigDecimal("0.5"))
                .build();
        ItemRequest request = ItemRequest.builder()
                .code("PHONE")
                .name("Phone")
                .unit("EA")
                .itemType("item")
                .pricingMethod("FIFO")
                .serialRequired(true)
                .exchanges(List.of(box))
                .build();
        when(itemRepo.findByCompanyIdAndCode(10L, "PHONE")).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new BusinessException(
                com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode
                        .item_exchange_serial_step_invalid, "0.5"))
                .when(itemExchangeService).replaceForItem(
                        any(), any(Item.class), anyList(),
                        eq(ItemExchangeHistorySource.UI_API));

        assertThatThrownBy(() -> service.create(
                RequestContext.of(10L, "api-user"), request))
                .isInstanceOf(BusinessException.class);

        assertThat(request.getExchanges()).hasSize(2);
        assertThat(request.getExchanges()).filteredOn(exchange ->
                        "BOX".equals(exchange.getFromUnit()))
                .singleElement().satisfies(exchange ->
                        assertThat(exchange.getQuantityStep()).isEqualByComparingTo("0.5"));
        assertThat(request.getExchanges()).filteredOn(exchange ->
                        "EA".equals(exchange.getFromUnit()))
                .singleElement().satisfies(exchange ->
                        assertThat(exchange.getQuantityStep()).isEqualByComparingTo(BigDecimal.ONE));
    }

    @Test
    void rollbackDoesNotPutCache() {
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "name", "unit", "status")
        );

        rollbackRegisteredSynchronizations();
        verifyNoInteractions(itemClient);
    }

    @Test
    void syncRejectsPricingMethodChangeBeforeSavingItem() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .pricingMethod("FIFO")
                .build();
        ItemSyncRequest request = newItemRequest();
        request.setPricingMethod("MOVING_AVERAGE");

        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01"))
                .thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("pricingMethod")
        )).isInstanceOf(BusinessException.class);

        verify(itemRepo, never()).save(any(Item.class));
    }

    @Test
    void syncRejectsSupplierSerialForItemThatDoesNotManageSerial() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .serialRequired(false)
                .serialSupplierRequired(false)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .code("ITEM-01")
                .serialSupplierRequired(true)
                .build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01"))
                .thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.syncMdItem(
                RequestContext.of(10L, "md-sync"), request,
                Set.of("serialSupplierRequired")))
                .isInstanceOf(BusinessException.class);

        verify(itemRepo, never()).save(any(Item.class));
    }

    @Test
    void syncDisablingSerialAlsoClearsSupplierRequirement() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .serialRequired(true)
                .serialSupplierRequired(true)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .id(100L)
                .serialRequired(false)
                .build();
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"), request,
                Set.of("serialRequired"));

        assertThat(existing.getSerialRequired()).isFalse();
        assertThat(existing.getSerialSupplierRequired()).isFalse();
        verify(itemRepo).save(existing);
        verifyNoInteractions(itemExchangeService);
    }

    @Test
    void mdReplayOfExistingItemNeverCreatesOrUpdatesExchange() {
        Item existing = Item.builder()
                .id(100L).companyId(10L).code("ITEM-01").name("Item")
                .unit("EA").status(1).build();
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01"))
                .thenReturn(Optional.of(existing));
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L)))
                .thenReturn(Stream.empty());
        when(itemAttributeRepo.findByCompanyIdAndItemId(10L, 100L))
                .thenReturn(Stream.empty());

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"), request,
                Set.of("id", "code", "name", "unit", "status"));

        verify(itemRepo, never()).save(any(Item.class));
        verifyNoInteractions(itemExchangeService);
    }

    @Test
    void syncAcceptsLegacySupplierFieldNameDuringMdRollout() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .serialRequired(true)
                .serialSupplierRequired(false)
                .build();
        ItemSyncRequest request = ItemSyncRequest.builder()
                .code("ITEM-01")
                .serialSupplierRequired(true)
                .build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01"))
                .thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"), request,
                Set.of("supplierSerialRequired"));

        assertThat(existing.getSerialSupplierRequired()).isTrue();
        verify(itemRepo).save(existing);
    }

    @Test
    void syncWritesStandardCostHistoryWithOldAndNewSnapshot() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .pricingMethod("STANDARD_COST")
                .standardCost(new BigDecimal("80.000000"))
                .build();
        ItemSyncRequest request = newItemRequest();
        request.setStandardCost(new BigDecimal("90"));

        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01"))
                .thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"), request, Set.of("standardCost"));

        verify(itemStandardCostHistoryRepo).save(argThat(history ->
                history.getItemId().equals(100L)
                        && history.getOldStandardCost().compareTo(new BigDecimal("80")) == 0
                        && history.getNewStandardCost().compareTo(new BigDecimal("90")) == 0
                        && history.getPricingMethod().equals("STANDARD_COST")
                        && history.getSource() == ItemStandardCostHistory.Source.MD_SYNC_UPDATE
                        && history.getCreateBy().equals("md-sync")));
    }

    @Test
    void syncDoesNotWriteHistoryWhenOnlyDecimalScaleChanges() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .pricingMethod("STANDARD_COST")
                .standardCost(new BigDecimal("80.0"))
                .build();
        ItemSyncRequest request = newItemRequest();
        request.setStandardCost(new BigDecimal("80.000000"));

        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01"))
                .thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"), request, Set.of("standardCost"));

        verify(itemStandardCostHistoryRepo, never()).save(any(ItemStandardCostHistory.class));
    }

    @Test
    void costImportUpdatesOnlyItemAndWritesHistoryInTheSameLockedFlow() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .pricingMethod("STANDARD_COST")
                .standardCost(new BigDecimal("80"))
                .build();
        when(itemRepo.findLockIdentityByCompanyIdAndCodeIn(10L, Set.of("ITEM-01")))
                .thenReturn(List.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndCodeIn(10L, Set.of("ITEM-01")))
                .thenReturn(List.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);

        service.updateItemCost(
                RequestContext.of(10L, "cost-import"),
                List.of(com.xdp.inv.dto.request.ItemCostRequest.builder()
                        .itemCode("ITEM-01")
                        .standardCost(new BigDecimal("95"))
                        .build()));

        verify(redisLockService).acquireItemLocksUntilTransactionCompletion(List.of(
                "lock:item:company:10:code:ITEM-01",
                "lock:item:company:10:id:100"));
        verify(itemStandardCostHistoryRepo).save(argThat(history ->
                history.getOldStandardCost().compareTo(new BigDecimal("80")) == 0
                        && history.getNewStandardCost().compareTo(new BigDecimal("95")) == 0
                        && history.getSource() == ItemStandardCostHistory.Source.COST_IMPORT_UPDATE));
        assertThat(existing.getStandardCost()).isEqualByComparingTo("95");
        verifyNoInteractions(itemClient);

        commitRegisteredSynchronizations();
        verify(itemClient).putCache(any(), any(List.class));
    }

    @Test
    void apiUpdateLocksItemAndWritesStandardCostHistory() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .pricingMethod("STANDARD_COST")
                .standardCost(new BigDecimal("80"))
                .build();
        ItemRequest request = ItemRequest.builder()
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .itemType("item")
                .pricingMethod("STANDARD_COST")
                .standardCost(new BigDecimal("90"))
                .build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L)))
                .thenReturn(Stream.empty());
        when(itemAttributeRepo.findByCompanyIdAndItemId(10L, 100L))
                .thenReturn(Stream.empty());

        service.update(RequestContext.of(10L, "api-user"), 100L, request);

        verify(redisLockService).acquireItemLocksUntilTransactionCompletion(List.of(
                "lock:item:company:10:code:ITEM-01",
                "lock:item:company:10:id:100"));
        verify(itemStandardCostHistoryRepo).save(argThat(history ->
                history.getOldStandardCost().compareTo(new BigDecimal("80")) == 0
                        && history.getNewStandardCost().compareTo(new BigDecimal("90")) == 0
                        && history.getSource() == ItemStandardCostHistory.Source.API_UPDATE));
        verify(itemExchangeService).ensureBaseExchange(
                any(), eq(existing), eq(ItemExchangeHistorySource.UI_API));
        verifyNoInteractions(itemClient);
    }

    @Test
    void apiUpdateWithExchangesAddsBaseAndReplacesConfiguration() {
        Item existing = Item.builder()
                .id(100L).companyId(10L).code("ITEM-01").name("Item")
                .unit("EA").pricingMethod("FIFO").build();
        ItemExchangeRequest box = ItemExchangeRequest.builder()
                .fromUnit("box").toUnit("ea")
                .rate(new BigDecimal("10"))
                .quantityStep(BigDecimal.ONE)
                .build();
        ItemRequest request = ItemRequest.builder()
                .code("ITEM-01").name("Item").unit("EA")
                .itemType("item").pricingMethod("FIFO")
                .exchanges(List.of(box)).build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeService.replaceForItem(any(), eq(existing), anyList(), any()))
                .thenReturn(List.of(ItemExchange.builder()
                        .id(501L).itemId(100L).fromUnit("BOX").toUnit("EA")
                        .rate(new BigDecimal("10")).quantityStep(BigDecimal.ONE).build()));

        service.update(RequestContext.of(10L, "api-user"), 100L, request);

        assertThat(request.getExchanges()).hasSize(2);
        assertThat(request.getExchanges()).anySatisfy(base -> {
            assertThat(base.getFromUnit()).isEqualTo("EA");
            assertThat(base.getToUnit()).isEqualTo("EA");
            assertThat(base.getRate()).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(base.getLock()).isTrue();
        });
        verify(itemExchangeService).replaceForItem(
                any(), eq(existing), eq(request.getExchanges()),
                eq(ItemExchangeHistorySource.UI_API));
        verify(itemExchangeService, never()).ensureBaseExchange(any(), any(), any());
    }

    @Test
    void itemImportMergeUpdatesExistingExchangeWithoutRepositoryLookupPerRow() {
        RequestContext context = RequestContext.of(10L, "import-user");
        Item item = Item.builder()
                .id(100L).companyId(10L).code("ITEM-01").unit("EA").build();
        ItemExchange existing = ItemExchange.builder()
                .id(501L).companyId(10L).itemId(100L)
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("10"))
                .quantityStep(BigDecimal.ONE)
                .status(0).lock(false).build();
        ItemExchangeRequest imported = ItemExchangeRequest.builder()
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("12"))
                .quantityStep(new BigDecimal("0.5"))
                .build();
        List<ItemExchange> changes = new ArrayList<>();

        service.mergeImportedExchanges(
                context, item, List.of(imported), List.of(existing), changes);

        assertThat(changes).containsExactly(existing);
        assertThat(existing.getRate()).isEqualByComparingTo("12");
        assertThat(existing.getQuantityStep()).isEqualByComparingTo("0.5");
        assertThat(existing.getStatus()).isEqualTo(1);
        verifyNoInteractions(exchangeRepo);
    }

    @Test
    void itemImportAlwaysPersistsDefaultSerialBaseExchange() {
        CategoryDTO goodsType = CategoryDTO.builder()
                .id(1L).code("PHONE").name("Phone").itemType("item").build();
        CategoryDTO goodsGroup = CategoryDTO.builder()
                .id(2L).code("DEVICE").name("Device").itemType("item").build();
        ItemRequest request = ItemRequest.builder()
                .id(1L)
                .code("PHONE-01")
                .name("Phone")
                .goodsTypeId(1L)
                .goodsGroupId(2L)
                .unit(" ea ")
                .pricingMethod("FIFO")
                .serialRequired(true)
                .build();
        when(categoryService.getByIds(any(RequestContext.class), anySet()))
                .thenReturn(List.of(goodsType, goodsGroup));
        when(categoryService.getTypeAndCodesByMap(any(), anyString(), anySet()))
                .thenReturn(Map.of());
        when(unitSharedService.getUnitByCompany(10L))
                .thenReturn(Map.of("EA", mock(UnitInfo.class)));
        when(itemRepo.findLockIdentityByCompanyIdAndCodeIn(10L, Set.of("PHONE-01")))
                .thenReturn(List.of());
        when(itemRepo.findByCompanyIdAndCodeIn(10L, Set.of("PHONE-01")))
                .thenReturn(List.of());
        when(exchangeRepo.findByCompanyIdAndItemIdIn(10L, Set.of()))
                .thenReturn(Stream.empty());
        when(itemRepo.saveAll(anyCollection()))
                .thenAnswer(invocation -> List.copyOf(invocation.getArgument(0)));
        when(exchangeRepo.saveAll(anyCollection()))
                .thenAnswer(invocation -> List.copyOf(invocation.getArgument(0)));

        Map<String, Object> result = service.importItems(
                RequestContext.of(10L, "import-user"), false, false, List.of(request));

        assertThat(result).isEmpty();
        verify(exchangeRepo).saveAll(argThat(exchanges -> {
            var iterator = exchanges.iterator();
            if (!iterator.hasNext()) {
                return false;
            }
            ItemExchange base = iterator.next();
            return !iterator.hasNext()
                    && "EA".equals(base.getFromUnit())
                    && "EA".equals(base.getToUnit())
                    && base.getRate().compareTo(BigDecimal.ONE) == 0
                    && base.getQuantityStep().compareTo(BigDecimal.ONE) == 0
                    && Boolean.TRUE.equals(base.getLock());
        }));
        verify(itemExchangeService).ensureBaseExchanges(
                any(), anyCollection(), eq(ItemExchangeHistorySource.ITEM_IMPORT));
        verify(itemExchangeService).recordHistory(
                any(), anyCollection(), eq(ItemExchangeHistorySource.ITEM_IMPORT));
    }

    @Test
    void importUpdateReturnsFieldErrorWhenPricingMethodChanges() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .pricingMethod("FIFO")
                .build();
        ItemRequest request = ItemRequest.builder()
                        .id(100L)
                        .code("ITEM-01")
                        .name("Item")
                        .unit("EA")
                        .pricingMethod("MOVING_AVERAGE")
                        .build();

        Map<Long, Object> errors = service.validateItems(
                RequestContext.of(10L, "import-user"),
                true,
                false,
                List.of(request),
                Map.of("ITEM-01", existing),
                Map.of(),
                Map.of(),
                Map.of()
        );

        assertThat(errors.get(100L).toString())
                .contains("pricingMethod");
    }

    @Test
    void regularUpdateKeepsCurrentPricingMethodWhenRequestOmitsIt() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .name("Old name")
                .unit("EA")
                .pricingMethod("MOVING_AVERAGE")
                .build();
        ItemRequest request = ItemRequest.builder()
                .code("ITEM-01")
                .name("New name")
                .unit("EA")
                .itemType("item")
                .build();

        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L)))
                .thenReturn(Stream.empty());
        when(itemAttributeRepo.findByCompanyIdAndItemId(10L, 100L))
                .thenReturn(Stream.empty());

        service.update(RequestContext.of(10L, "api-user"), 100L, request);

        assertThat(request.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
        assertThat(existing.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
    }

    @Test
    void regularUpdateAllowsAverageToMovingAverage() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .pricingMethod("MOVING_AVERAGE")
                .build();
        ItemRequest request = ItemRequest.builder()
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .itemType("item")
                .pricingMethod("moving_average")
                .build();

        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L)))
                .thenReturn(Stream.empty());
        when(itemAttributeRepo.findByCompanyIdAndItemId(10L, 100L))
                .thenReturn(Stream.empty());

        service.update(RequestContext.of(10L, "api-user"), 100L, request);

        assertThat(request.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
        assertThat(existing.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
        verify(itemRepo).save(existing);
    }

    @Test
    void regularUpdateRejectsPricingMethodChangeBeforeSavingItem() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .pricingMethod("FIFO")
                .build();
        ItemRequest request = ItemRequest.builder()
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .itemType("item")
                .pricingMethod("MOVING_AVERAGE")
                .build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.update(
                RequestContext.of(10L, "api-user"), 100L, request))
                .isInstanceOf(BusinessException.class);

        verify(itemRepo, never()).save(any(Item.class));
    }

    @Test
    void regularUpdateRejectsSupplierSerialForItemThatDoesNotManageSerial() {
        Item existing = Item.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .pricingMethod("FIFO")
                .build();
        ItemRequest request = ItemRequest.builder()
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .itemType("item")
                .pricingMethod("FIFO")
                .serialRequired(false)
                .serialSupplierRequired(true)
                .build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.update(
                RequestContext.of(10L, "api-user"), 100L, request))
                .isInstanceOf(BusinessException.class);

        verify(itemRepo, never()).save(any(Item.class));
    }

    @Test
    void categoryReferenceWorkUsesIndependentTransactionAfterCommit() throws Exception {
        Transactional transactional = ItemService.class
                .getMethod("updateCategoryReferencesAfterCommit", RequestContext.class, Category.class)
                .getAnnotation(Transactional.class);

        org.assertj.core.api.Assertions.assertThat(transactional).isNotNull();
        org.assertj.core.api.Assertions.assertThat(transactional.propagation())
                .isEqualTo(Propagation.REQUIRES_NEW);
    }

    private static ItemSyncRequest newItemRequest() {
        return ItemSyncRequest.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .status(1)
                .build();
    }

    private static ItemLockIdentity lockIdentity(Long id, String code) {
        return new ItemLockIdentity() {
            @Override
            public Long getId() {
                return id;
            }

            @Override
            public String getCode() {
                return code;
            }
        };
    }

    private static void commitRegisteredSynchronizations() {
        List<TransactionSynchronization> synchronizations =
                TransactionSynchronizationManager.getSynchronizations();
        synchronizations.forEach(sync -> sync.beforeCommit(false));
        synchronizations.forEach(TransactionSynchronization::beforeCompletion);
        synchronizations.forEach(TransactionSynchronization::afterCommit);
        synchronizations.forEach(sync ->
                sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
    }

    private static void rollbackRegisteredSynchronizations() {
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> {
            sync.beforeCompletion();
            sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        });
    }
}
