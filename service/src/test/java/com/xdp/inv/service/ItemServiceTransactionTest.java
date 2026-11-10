package com.xdp.inv.service;

import com.xdp.inv.event.ItemSync;
import com.xdp.inv.event.MDEvent;
import com.xdp.kafka.dto.EventRequest;

import org.mockito.Mockito;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.inv.dto.projection.ItemLockIdentity;
import com.xdp.inv.dto.request.ItemAttributeRequest;
import com.xdp.inv.dto.request.ItemCostRequest;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.inv.model.ItemStandardCostHistory;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.ItemCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.service.support.SupportService;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistorySource;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.aopalliance.intercept.MethodInterceptor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ItemServiceTransactionTest {

    @Test
    void mdEventDispatchesTheCompleteSnapshotAndClearsTheEchoGuardAfterFailure() {
        ItemService receiver = mock(ItemService.class);
        ItemSync itemSync = new ItemSync();
        ReflectionTestUtils.setField(itemSync, "itemService", receiver);
        MDEvent consumer = new MDEvent();
        ReflectionTestUtils.setField(consumer, "processors", List.of(itemSync));
        consumer.init();
        String snapshot = "{\"item\":[{\"id\":101,\"company_id\":137,\"code\":\"ITEM001\"}]}";
        doAnswer(call -> {
            assertThat(ItemService.isReceivingMasterData()).isTrue();
            throw new IllegalStateException("rollback aggregate");
        }).when(receiver).syncMdItem(any(), any(), anySet(), eq(snapshot));
        EventRequest<Map<String, Object>> event = new EventRequest<>();
        event.setCompanyId(137L);
        event.setPayload(Map.of("entity", "item", "data", Map.of("id", 101L, "companyId", 137L, "code", "ITEM001"),
                "catalogSnapshot", snapshot));

        assertThatThrownBy(() -> consumer.process(event)).isInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("rollback aggregate");

        verify(receiver).syncMdItem(argThat(context -> context.getCompanyId().equals(137L)),
                argThat(request -> request.getId().equals(101L)), anySet(), eq(snapshot));
        assertThat(ItemService.isReceivingMasterData()).isFalse();
    }

    @Test
    void mdEventRejectsAnotherCompanyBeforeCallingTheCatalogWriter() {
        ItemService receiver = mock(ItemService.class);
        ItemSync itemSync = new ItemSync();
        ReflectionTestUtils.setField(itemSync, "itemService", receiver);
        MDEvent consumer = new MDEvent();
        ReflectionTestUtils.setField(consumer, "processors", List.of(itemSync));
        consumer.init();
        EventRequest<Map<String, Object>> event = new EventRequest<>();
        event.setCompanyId(137L);
        event.setPayload(Map.of("entity", "item", "data", Map.of("companyId", 999L, "id", 101L, "code", "ITEM001")));

        assertThatThrownBy(() -> consumer.process(event)).isInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("Catalog sync tenant mismatch");

        verifyNoInteractions(receiver);
    }

    private final ItemRepo itemRepo = mock(ItemRepo.class);
    private final ItemStandardCostHistoryRepo itemStandardCostHistoryRepo =
            mock(ItemStandardCostHistoryRepo.class);
    private final ItemExchangeRepo exchangeRepo = mock(ItemExchangeRepo.class);
    private final ItemExchangeRepo itemExchangeRepo = mock(ItemExchangeRepo.class);
    private final ItemAttributeRepo itemAttributeRepo = mock(ItemAttributeRepo.class);
    private final CategoryService categoryService = mock(CategoryService.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final EventPublish kafka = mock(EventPublish.class);
    private final RedisLockService redisLockService = mock(RedisLockService.class);
    private final CommonSyncErrorLogRepo commonSyncErrorLogRepo = mock(CommonSyncErrorLogRepo.class);
    private final ItemExchangeService itemExchangeService = mock(ItemExchangeService.class);
    private final UnitSharedService unitSharedService = mock(UnitSharedService.class);
    private final ItemMutationPolicy itemMutationPolicy = mock(ItemMutationPolicy.class);
    private final ItemService service = new ItemService(
            itemRepo,
            itemStandardCostHistoryRepo,
            commonSyncErrorLogRepo,
            exchangeRepo,
            categoryService,
            mock(com.xdp.inv.repository.CategoryRepo.class),
            mock(CategoryInfoService.class),
            mock(ItemAttributeService.class),
            itemExchangeRepo,
            mock(ItemWarehouseRepo.class),
            itemExchangeService,
            mock(SupportService.class),
            mock(EntityReferenceResolver.class),
            unitSharedService,
            mock(ItemCustomRepo.class),
            mock(ItemSiteCustomRepo.class),
            redisLockService,
            itemAttributeRepo,
            publisher,
            itemMutationPolicy
            , mock(ItemExpiryPolicyService.class), mock(MdInventoryCatalog.class));

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        when(unitSharedService.getUnitByCompany(anyLong())).thenReturn(Map.of(
                "EA", mock(UnitInfo.class),
                "KG", mock(UnitInfo.class),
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
        ordered.verify(redisLockService).acquireItemLocksUntilTransactionCompletion(List.of(
                "lock:item:company:10:code:ITEM-01",
                "lock:item:company:10:id:" + request.getId()));
        ordered.verify(itemRepo).save(any(Item.class));
        verify(itemExchangeService).ensureBaseExchange(
                any(), any(Item.class), eq(ItemExchangeHistorySource.MD_SYNC));
    }

    @Test
    void syncCreateDoesNotReadExchangeRowsForAnInventoryCache() {
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "name", "unit", "status")
        );
        commitRegisteredSynchronizations();
        verifyNoInteractions(itemExchangeRepo);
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
            assertThat(exchange.getWholeQuantityOnly()).isFalse();
            assertThat(exchange.getLock()).isTrue();
        });
        verify(itemExchangeService).replaceForItem(
                any(), any(Item.class), eq(request.getExchanges()),
                eq(ItemExchangeHistorySource.UI_API));
    }

    @ParameterizedTest
    @CsvSource({ "service,", "asset,", "service,'   '", "asset,'   '" })
    void categoryServiceOrAssetAllowsApiCreateWithoutPricingAndKeepsTypeInResponse(String type, String pricing) {
        RequestContext context = RequestContext.of(10L, "api-user");
        ItemRequest request = ItemRequest.builder().code("ITEM-01").name("Item").unit("EA")
                .goodsTypeId(1L).goodsGroupId(2L).itemType("item").pricingMethod(pricing).build();
        when(categoryService.loadMdCategoriesByIds(context, Set.of(1L, 2L))).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(1L).info(CategoryInfoDTO.builder().itemType(type).build()).build(),
                CategoryDetailsDTO.builder().id(2L).code("GROUP").build()));
        when(itemRepo.save(any(Item.class))).thenAnswer(call -> call.getArgument(0));

        Item item = service.create(context, request);
        assertThat(item.getPricingMethod()).isNullOrEmpty();
        assertThat(request.getItemType()).isEqualTo(type);
        commitRegisteredSynchronizations();
    }

    @ParameterizedTest
    @ValueSource(strings = { "item", "raw_material", "semi_finished", "finished_goods", "tools_equipment" })
    void otherCategoryTypesRequirePricingEvenWhenPayloadClaimsService(String type) {
        RequestContext context = RequestContext.of(10L, "api-user");
        ItemRequest request = ItemRequest.builder().code("ITEM-01").name("Item").unit("EA")
                .goodsTypeId(1L).itemType("service").build();
        when(categoryService.loadMdCategoriesByIds(context, Set.of(1L))).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(1L).info(CategoryInfoDTO.builder().itemType(type).build()).build()));
        assertThatThrownBy(() -> service.create(context, request))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getCode()).isEqualTo("6208"));
        verify(itemRepo, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "service", "asset" })
    void importResolvesCategoryTypeBeforeCheckingOptionalPricing(String type) {
        ItemRequest request = ItemRequest.builder().id(100L).code("ITEM-01").name("Item").unit("EA")
                .goodsTypeId(1L).goodsGroupId(2L).itemType("item").build();
        Map<Long, Object> errors = service.validateItems(RequestContext.of(10L, "import"), false, false,
                List.of(request), Map.of(), Map.of(
                        1L, CategoryDetailsDTO.builder().id(1L).info(CategoryInfoDTO.builder().itemType(type).build()).build(),
                        2L, CategoryDetailsDTO.builder().id(2L).build()), Map.of(), Map.of("EA", mock(UnitInfo.class)));
        assertThat(errors).isEmpty();
        assertThat(request.getItemType()).isEqualTo(type);
        assertThat(request.getPricingMethod()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "service", "asset" })
    void mdCreateAllowsCategoryServiceOrAssetWithoutPricing(String type) {
        RequestContext context = RequestContext.of(10L, "md-sync");
        ItemSyncRequest request = newItemRequest();
        request.setGoodsTypeId(1L);
        request.setPricingMethod(null);
        when(categoryService.loadMdCategoriesByIds(context, Set.of(1L))).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(1L).info(CategoryInfoDTO.builder().itemType(type).build()).build()));
        when(itemRepo.save(any(Item.class))).thenAnswer(call -> call.getArgument(0));
        service.syncMdItem(context, request, Set.of("code", "name", "unit", "goodsTypeId", "status"));
        verify(itemRepo).save(argThat(item -> item.getPricingMethod() == null));
    }

    @ParameterizedTest
    @CsvSource({ "service,", "asset,", "service,'   '", "asset,'   '" })
    void mdCanClearSpecialTypePricingWithoutUsage(String type, String pricing) {
        RequestContext context = RequestContext.of(10L, "md-sync");
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").unit("EA")
                .goodsTypeId(1L).pricingMethod("FIFO").build();
        ItemSyncRequest request = ItemSyncRequest.builder().code("ITEM-01").pricingMethod(pricing).build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(categoryService.loadMdCategoriesByIds(context, Set.of(1L))).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(1L).info(CategoryInfoDTO.builder().itemType(type).build()).build()));
        when(itemRepo.save(existing)).thenReturn(existing);
        ItemUnitUsageRepository usage = mock(ItemUnitUsageRepository.class);
        PoItemUsageClient po = mock(PoItemUsageClient.class);
        when(usage.findUsage(10L, Set.of(100L), Set.of())).thenReturn(Map.of(100L,
                new ItemUnitUsageRepository.Usage(null, null, List.of())));
        ReflectionTestUtils.setField(service, "itemMutationPolicy", new ItemMutationPolicy(usage, po, mock(ItemUsageService.class)));

        service.syncMdItem(context, request, Set.of("pricingMethod"));

        assertThat(existing.getPricingMethod()).isEmpty();
        assertThat(existing.getGoodsTypeId()).isEqualTo(1L);
        verify(usage, times(1)).findUsage(10L, Set.of(100L), Set.of());
        verifyNoInteractions(po);
    }

    @ParameterizedTest
    @CsvSource({ "service,1", "service,2", "service,5", "asset,1", "asset,2", "asset,5" })
    void mdCannotClearSpecialTypePricingWhenInventoryUsageExists(String type, int status) {
        RequestContext context = RequestContext.of(10L, "md-sync");
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").unit("EA")
                .goodsTypeId(1L).pricingMethod("FIFO").build();
        ItemSyncRequest request = ItemSyncRequest.builder().code("ITEM-01").pricingMethod(null).build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(categoryService.loadMdCategoriesByIds(context, Set.of(1L))).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(1L).info(CategoryInfoDTO.builder().itemType(type).build()).build()));
        ItemUnitUsageRepository usage = mock(ItemUnitUsageRepository.class);
        PoItemUsageClient po = mock(PoItemUsageClient.class);
        when(usage.findUsage(10L, Set.of(100L), Set.of())).thenReturn(Map.of(100L,
                new ItemUnitUsageRepository.Usage("GR-001", status, List.of())));
        ReflectionTestUtils.setField(service, "itemMutationPolicy", new ItemMutationPolicy(usage, po, mock(ItemUsageService.class)));

        assertThatThrownBy(() -> service.syncMdItem(context, request, Set.of("pricingMethod")))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getCode()).isEqualTo("6411"));
        assertThat(existing.getPricingMethod()).isEqualTo("FIFO");
        verify(itemRepo, never()).save(any(Item.class));
        verifyNoInteractions(po);
    }

    @Test
    void mdChangingToInventoryCategoryRequiresEffectivePricingBeforeUpdatingEntity() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").unit("EA")
                .goodsTypeId(1L).pricingMethod(null).build();
        ItemSyncRequest request = ItemSyncRequest.builder().code("ITEM-01").goodsTypeId(2L).build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(categoryService.loadMdCategoriesByIds(context, Set.of(2L))).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(2L).info(CategoryInfoDTO.builder().itemType("item").build()).build()));

        assertThatThrownBy(() -> service.syncMdItem(context, request, Set.of("goodsTypeId")))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getCode()).isEqualTo("6208"));
        assertThat(existing.getGoodsTypeId()).isEqualTo(1L);
        assertThat(existing.getPricingMethod()).isNull();
        verify(itemRepo, never()).save(any(Item.class));
        verifyNoInteractions(itemMutationPolicy);
    }

    @Test
    void apiCreateForSerialForcesWholeQuantityOnEveryProvidedRule() {
        ItemExchangeRequest box = ItemExchangeRequest.builder()
                .fromUnit(" box ")
                .toUnit(" ea ")
                .rate(new BigDecimal("10"))
                .wholeQuantityOnly(false)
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
        service.create(RequestContext.of(10L, "api-user"), request);

        assertThat(request.getExchanges()).hasSize(2);
        assertThat(request.getExchanges()).filteredOn(exchange ->
                        "BOX".equals(exchange.getFromUnit()))
                .singleElement().satisfies(exchange ->
                        assertThat(exchange.getWholeQuantityOnly()).isTrue());
        assertThat(request.getExchanges()).filteredOn(exchange ->
                        "EA".equals(exchange.getFromUnit()))
                .singleElement().satisfies(exchange ->
                        assertThat(exchange.getWholeQuantityOnly()).isTrue());
    }

    @Test
    void syncCreateDoesNotRegisterAnInventoryCacheCallback() {
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "name", "unit", "status")
        );

        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        rollbackRegisteredSynchronizations();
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
        doThrow(new BusinessException("ITEM_MUTATION_BLOCKED", "Inventory usage"))
                .when(itemMutationPolicy).validateChanges(any(), eq(existing), isNull(), eq("MOVING_AVERAGE"), isNull());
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
                List.of(ItemCostRequest.builder()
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

        commitRegisteredSynchronizations();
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
    }

    @Test
    void apiUpdatePassesLatestSnapshotToExchangeService() {
        Item existing = Item.builder()
                .id(100L).companyId(10L).code("ITEM-01").name("Item")
                .unit("EA").pricingMethod("FIFO").build();
        ItemExchangeRequest box = ItemExchangeRequest.builder()
                .fromUnit("box").toUnit("ea")
                .rate(new BigDecimal("10"))
                .wholeQuantityOnly(true)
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
                        .rate(new BigDecimal("10")).wholeQuantityOnly(true).build()));

        service.update(RequestContext.of(10L, "api-user"), 100L, request);

        assertThat(request.getExchanges()).containsExactly(box);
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
                .wholeQuantityOnly(true)
                .status(0).lock(false).build();
        ItemExchangeRequest imported = ItemExchangeRequest.builder()
                .fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("12"))
                .wholeQuantityOnly(false)
                .build();
        List<ItemExchange> changes = new ArrayList<>();

        service.mergeImportedExchanges(
                context, item, List.of(imported), List.of(existing), changes);

        assertThat(changes).containsExactly(existing);
        assertThat(existing.getRate()).isEqualByComparingTo("12");
        assertThat(existing.getWholeQuantityOnly()).isFalse();
        assertThat(existing.getStatus()).isEqualTo(1);
        verifyNoInteractions(exchangeRepo);
    }

    @Test
    void importValidationChecksAllChangedItemsInOnePolicyCall() {
        Item first = Item.builder().id(100L).code("ITEM-01").unit("EA").pricingMethod("FIFO").build();
        Item second = Item.builder().id(101L).code("ITEM-02").unit("EA").pricingMethod("FIFO").build();
        ItemRequest firstRequest = importBaseChangeRequest();
        ItemRequest secondRequest = ItemRequest.builder().id(101L).code("ITEM-02").name("Second")
                .goodsTypeId(1L).goodsGroupId(2L).unit("KG").pricingMethod("FIFO").build();
        Map<Long, CategoryDetailsDTO> categories = Map.of(
                1L, CategoryDetailsDTO.builder().id(1L).code("TYPE").info(CategoryInfoDTO.builder().itemType("item").build()).build(),
                2L, CategoryDetailsDTO.builder().id(2L).code("GROUP").info(CategoryInfoDTO.builder().itemType("item").build()).build());

        Map<Long, Object> errors = service.validateItems(RequestContext.of(10L, "import-user"), true, false,
                List.of(firstRequest, secondRequest), Map.of("ITEM-01", first, "ITEM-02", second),
                categories, Map.of(), Map.of("KG", mock(UnitInfo.class)));

        assertThat(errors).isEmpty();
        verify(itemMutationPolicy).checkChangesBatch(any(), argThat(changes -> changes.size() == 2));
        verify(itemMutationPolicy, never()).checkChanges(any(), any(), any(), any());
    }

    @Test
    void importBaseChangeReplacesConfigurationInsteadOfMergingOldRules() {
        Item existing = prepareImportUpdate();
        ItemRequest request = importBaseChangeRequest();
        when(itemExchangeService.prepareBaseUnitChangeFromPreloadedUnits(any(), eq(existing), eq("KG"), eq(false), anyList(), anySet()))
                .thenReturn(new ArrayList<>());
        when(itemRepo.saveAll(anyCollection())).thenAnswer(invocation -> List.copyOf(invocation.getArgument(0)));

        Map<String, Object> result = service.importItems(
                RequestContext.of(10L, "import-user"), true, false, List.of(request));

        assertThat(result).isEmpty();
        assertThat(existing.getUnit()).isEqualTo("KG");
        InOrder order = inOrder(itemExchangeService, itemRepo);
        order.verify(itemExchangeService).prepareBaseUnitChangeFromPreloadedUnits(any(), eq(existing), eq("KG"), eq(false), anyList(), anySet());
        order.verify(itemRepo).saveAll(anyCollection());
        order.verify(itemExchangeService).replaceAfterBaseUnitChanges(
                any(), eq(List.of(existing)), eq(Map.of(100L, "EA")), anyMap(), eq(ItemExchangeHistorySource.ITEM_IMPORT));
        verify(exchangeRepo, never()).saveAll(anyCollection());
    }

    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void importUpdateNormalizesProvidedRulesBeforePlanningBaseChanges(boolean serial, boolean changeBase) {
        Item existing = prepareImportUpdate();
        ItemRequest request = importBaseChangeRequest();
        request.setSerialRequired(serial);
        request.setUnit(changeBase ? "KG" : "EA");
        request.setExchanges(List.of(
                ItemExchangeRequest.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE)
                        .wholeQuantityOnly(!serial).lock(true).build(),
                ItemExchangeRequest.builder().fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN)
                        .wholeQuantityOnly(!serial).build()));
        when(itemRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        if (changeBase) {
            ItemExchangeService planner = new ItemExchangeService(null, null, null, null, null,
                    new ScmProperties(), Mockito.mock(MdInventoryCatalog.class));
            when(itemExchangeService.prepareBaseUnitChangeFromPreloadedUnits(any(), eq(existing), eq("KG"),
                    eq(serial), anyList(), anySet())).thenAnswer(call -> {
                List<ItemExchangeRequest> rules = call.getArgument(4);
                assertThat(rules).hasSize(2).allSatisfy(rule -> {
                    assertThat(rule.getWholeQuantityOnly()).isEqualTo(serial);
                    assertThat(rule.getFromUnit()).isNotEqualTo("KG");
                });
                return planner.prepareBaseUnitChangeFromPreloadedUnits(call.getArgument(0), existing,
                        "KG", serial, rules, call.getArgument(5));
            });
        } else {
            when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        }

        assertThat(service.importItems(RequestContext.of(10L, "import-user"), true, false, List.of(request)))
                .isEmpty();
        assertThat(existing.getSerialRequired()).isEqualTo(serial);
        assertThat(request.getExchanges()).hasSize(2).allSatisfy(rule ->
                assertThat(rule.getWholeQuantityOnly()).isEqualTo(serial));
        if (changeBase) {
            assertThat(request.getExchanges()).anySatisfy(rule -> {
                assertThat(rule.getFromUnit()).isEqualTo("BOX");
                assertThat(rule.getToUnit()).isEqualTo("KG");
            });
            verify(itemExchangeService).replaceAfterBaseUnitChanges(any(), eq(List.of(existing)),
                    eq(Map.of(100L, "EA")), anyMap(), eq(ItemExchangeHistorySource.ITEM_IMPORT));
            verify(exchangeRepo, never()).saveAll(anyCollection());
        } else {
            verify(exchangeRepo).saveAll(argThat(rows -> {
                List<ItemExchange> saved = new ArrayList<>();
                rows.forEach(saved::add);
                return saved.size() == 2 && saved.stream().allMatch(row ->
                        Boolean.valueOf(serial).equals(row.getWholeQuantityOnly()));
            }));
        }
    }

    @Test
    void importAttributeErrorAfterItemMutationMarksTransactionForRollback() {
        Item existing = prepareImportUpdate();
        ItemRequest request = importBaseChangeRequest();
        request.setAttributes(List.of(ItemAttributeRequest.builder()
                .id(999L).code("UNKNOWN").value("x").build()));
        when(itemExchangeService.prepareBaseUnitChangeFromPreloadedUnits(any(), eq(existing), eq("KG"), eq(false), anyList(), anySet()))
                .thenReturn(new ArrayList<>());
        SimpleTransactionStatus transaction = new SimpleTransactionStatus();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try (MockedStatic<TransactionAspectSupport> aspect = mockStatic(TransactionAspectSupport.class)) {
            aspect.when(TransactionAspectSupport::currentTransactionStatus).thenReturn(transaction);
            Map<String, Object> result = service.importItems(
                    RequestContext.of(10L, "import-user"), true, false, List.of(request));

            assertThat(result).containsKey("errors");
            // Managed Item đã bị sửa trước khi validate thuộc tính; rollback-only
            // ngăn Hibernate flush thay đổi này khi method trả Map lỗi.
            assertThat(existing.getUnit()).isEqualTo("KG");
            assertThat(transaction.isRollbackOnly()).isTrue();
            verify(itemRepo, never()).saveAll(anyCollection());
            verify(itemExchangeService, never()).replaceAfterBaseUnitChanges(any(), anyCollection(), anyMap(), anyMap(), any());
            verify(exchangeRepo, never()).saveAll(anyCollection());
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }

    private Item prepareImportUpdate() {
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01")
                .unit("EA").pricingMethod("FIFO").build();
        when(categoryService.loadMdCategoriesByIds(any(), anySet())).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(1L).code("TYPE").info(CategoryInfoDTO.builder().itemType("item").build()).build(),
                CategoryDetailsDTO.builder().id(2L).code("GROUP").info(CategoryInfoDTO.builder().itemType("item").build()).build()));
        when(categoryService.loadMdCategoriesByTypeAndCodes(any(), anyString(), anySet())).thenReturn(Map.of());
        when(itemRepo.findLockIdentityByCompanyIdAndCodeIn(10L, Set.of("ITEM-01"))).thenReturn(List.of());
        when(itemRepo.findByCompanyIdAndCodeIn(10L, Set.of("ITEM-01"))).thenReturn(List.of(existing));
        when(itemAttributeRepo.findByItemCodes(10L, Set.of("ITEM-01"))).thenReturn(Stream.empty());
        when(exchangeRepo.findByCompanyIdAndItemIdIn(10L, Set.of(100L))).thenReturn(Stream.empty());
        return existing;
    }

    private ItemRequest importBaseChangeRequest() {
        return ItemRequest.builder().id(100L).code("ITEM-01").name("Item")
                .goodsTypeId(1L).goodsGroupId(2L).unit("KG").pricingMethod("FIFO")
                .serialRequired(false).exchanges(new ArrayList<>()).build();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void importManyItemsWritesExpiryHistoryOnceAfterAllItemSavesAndDoesNotReadAttributesInCallback(
            boolean publishFails) {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        List<ItemRequest> requests = IntStream.range(0, 100)
                .mapToObj(index -> expiryImportRequest(index + 1L, " item-" + index + " ")).toList();
        when(itemRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        EventPublish events = mock(EventPublish.class);
        if (publishFails) {
            doThrow(new IllegalStateException("MD event unavailable"))
                    .when(events).publish(eq("md-service"), eq(10L), any());
        }

        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(EventPublish.class)).thenReturn(events);
            Map<String, Object> result = service.importItems(RequestContext.of(10L, "import"),
                    false, false, requests);

            assertThat(result).isEmpty();
            InOrder order = inOrder(itemRepo, histories);
            order.verify(itemRepo).saveAll(argThat(rows -> {
                assertThat(rows).hasSize(100);
                return true;
            }));
            order.verify(histories).saveAll(argThat(rows -> {
                List<ItemExpiryPolicyHistory> values = new ArrayList<>();
                rows.forEach(values::add);
                return values.size() == 100 && values.stream().allMatch(history ->
                        history.getCompanyId().equals(10L) && history.getPolicyVersion().equals(1L)
                                && history.getExpiryDays().equals(30) && history.getItemId() != null);
            }));
            verify(histories, never()).save(any());
            verify(itemRepo, never()).save(any());
            assertThat(requests.getFirst().getCode()).isEqualTo("ITEM-0");
            verifyNoInteractions(events);
            commitRegisteredSynchronizations();
            verify(events, times(100)).publish(eq("md-service"), eq(10L), any());
            verifyNoInteractions(itemAttributeRepo);
            if (publishFails) {
                verify(commonSyncErrorLogRepo).saveAll(argThat(rows -> {
                    assertThat(rows).hasSize(100);
                    return true;
                }));
                verify(commonSyncErrorLogRepo, never()).save(any());
            } else {
                verifyNoInteractions(commonSyncErrorLogRepo);
            }
        }
    }

    @Test
    void importDuplicateNormalizedCodesStopsBeforeAnyPreloadOrWrite() {
        List<ItemRequest> requests = List.of(expiryImportRequest(1L, " item-01 "),
                expiryImportRequest(2L, "ITEM-01"));

        assertThat(service.importItems(RequestContext.of(10L, "import"), true, false, requests))
                .containsKey("errors");

        verifyNoInteractions(itemRepo, itemAttributeRepo, categoryService, exchangeRepo);
    }

    @Test
    void importInvalidLaterExpiryConfigurationPreventsAllWritesAndEvents() {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        ItemRequest invalid = expiryImportRequest(2L, "ITEM-02");
        invalid.setExpiryDays(0);

        assertThat(service.importItems(RequestContext.of(10L, "import"), false, false,
                List.of(expiryImportRequest(1L, "ITEM-01"), invalid))).containsKey("errors");

        verify(itemRepo, never()).saveAll(anyCollection());
        verifyNoInteractions(histories, publisher);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    @Test
    void importHistoryWriteFailureRollsBackWithoutRegisteringAfterCommit() {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        when(itemRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        when(histories.saveAll(any())).thenThrow(new IllegalStateException("history write failed"));
        TrackingTransactionManager manager = new TrackingTransactionManager();

        assertThatThrownBy(() -> transactionalService(manager).importItems(RequestContext.of(10L, "import"),
                false, false, List.of(expiryImportRequest(1L, "ITEM-01"))))
                .isInstanceOf(IllegalStateException.class).hasMessage("history write failed");

        assertThat(manager.commits).isZero();
        assertThat(manager.rollbacks).isEqualTo(1);
        verify(itemRepo).saveAll(anyCollection());
        verify(histories).saveAll(any());
        verifyNoInteractions(publisher, commonSyncErrorLogRepo);
    }

    private ItemExpiryPolicyHistoryRepo prepareExpiryImport() {
        ItemExpiryPolicyHistoryRepo histories = mock(ItemExpiryPolicyHistoryRepo.class);
        ReflectionTestUtils.setField(service, "expiryPolicy", new ItemExpiryPolicyService(histories));
        when(categoryService.loadMdCategoriesByIds(any(), anySet())).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(1L).code("TYPE").info(CategoryInfoDTO.builder().itemType("item").build()).build(),
                CategoryDetailsDTO.builder().id(2L).code("GROUP").info(CategoryInfoDTO.builder().itemType("item").build()).build()));
        when(categoryService.loadMdCategoriesByTypeAndCodes(any(), anyString(), anySet())).thenReturn(Map.of());
        when(exchangeRepo.findByCompanyIdAndItemIdIn(eq(10L), anySet())).thenAnswer(call -> Stream.empty());
        return histories;
    }

    private ItemRequest expiryImportRequest(Long row, String code) {
        return ItemRequest.builder().id(row).code(code).name("Item " + row)
                .goodsTypeId(1L).goodsGroupId(2L).unit("EA").pricingMethod("FIFO")
                .expiryManaged(true).expiryCalculationMethod(ApplicationConstants.ExpiryCalculationMethod.MANUFACTURE_DATE)
                .expiryDays(30).build();
    }

    @ParameterizedTest
    @CsvSource(value = {"NULL, 2", "7, 8"}, nullValues = "NULL")
    void apiUpdateOfNullVersionContinuesHistoryUnderItemLock(
            Long historyVersion, long expectedVersion) {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        RequestContext context = RequestContext.of(137L, "api-user");
        long itemId = 693674585352448L;
        Item existing = Item.builder().id(itemId).companyId(137L).code("TPS-000390")
                .name("Nho sấy giòn").unit("TA").pricingMethod("FIFO")
                .expiryPolicyVersion(null).version(6L).build();
        if (historyVersion != null) {
            when(histories.findLatestPolicies(137L, Set.of(itemId))).thenReturn(List.of(
                    ItemExpiryPolicyHistory.builder().companyId(137L).itemId(itemId)
                            .policyVersion(historyVersion).expiryManaged(false).build()));
        }
        ItemRequest request = expiryImportRequest(itemId, "TPS-000390");
        request.setUnit("TA");
        request.setName("Nho sấy giòn");
        when(unitSharedService.getUnitByCompany(137L)).thenReturn(Map.of("TA", mock(UnitInfo.class)));
        when(itemRepo.findLockIdentityByCompanyIdAndId(137L, itemId))
                .thenReturn(Optional.of(lockIdentity(itemId, "TPS-000390")));
        when(itemRepo.findByCompanyIdAndId(137L, itemId)).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(137L, Set.of(itemId))).thenReturn(Stream.empty());

        ItemDTO response = service.update(context, itemId, request);

        assertThat(response.getExpiryPolicyVersion()).isEqualTo(expectedVersion);
        assertThat(response.getExpiryManaged()).isTrue();
        assertThat(response.getExpiryCalculationMethod())
                .isEqualTo(ApplicationConstants.ExpiryCalculationMethod.MANUFACTURE_DATE);
        assertThat(response.getExpiryDays()).isEqualTo(30);
        assertThat(existing.getVersion()).isEqualTo(6L);
        InOrder order = inOrder(redisLockService, itemRepo, histories);
        order.verify(redisLockService).acquireItemLocksUntilTransactionCompletion(anyList());
        order.verify(itemRepo).findByCompanyIdAndId(137L, itemId);
        order.verify(histories).findLatestPolicies(137L, Set.of(itemId));
        order.verify(itemRepo).save(existing);
        order.verify(histories).save(argThat(value -> value.getCompanyId().equals(137L)
                && value.getItemId().equals(itemId) && value.getPolicyVersion().equals(expectedVersion)));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void importUpdatesItemsWithOneVersionPreloadWhenNeededAndFinalBatchSaves(boolean missingVersion) {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        List<Item> existing = IntStream.range(0, 100)
                .<Item>mapToObj(index -> Item.builder().id(index + 100L).companyId(10L)
                        .code("ITEM-" + index).unit("EA").pricingMethod("FIFO")
                        .expiryPolicyVersion(missingVersion ? null : 7L).build()).toList();
        if (missingVersion) {
            when(histories.findLatestPolicies(eq(10L), anySet())).thenReturn(existing.stream()
                    .<ItemExpiryPolicyHistory>map(item -> ItemExpiryPolicyHistory.builder().companyId(10L).itemId(item.getId())
                            .policyVersion(7L).expiryManaged(false).build()).toList());
        }
        List<ItemRequest> requests = IntStream.range(0, 100)
                .mapToObj(index -> expiryImportRequest(index + 1L, "ITEM-" + index)).toList();
        when(itemRepo.findLockIdentityByCompanyIdAndCodeIn(eq(10L), anySet()))
                .thenReturn(existing.stream().map(item -> lockIdentity(item.getId(), item.getCode())).toList());
        when(itemRepo.findByCompanyIdAndCodeIn(eq(10L), anySet())).thenReturn(existing);
        when(itemAttributeRepo.findByItemCodes(eq(10L), anySet())).thenReturn(Stream.empty());
        when(itemRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));

        assertThat(service.importItems(RequestContext.of(10L, "import"), true, false, requests)).isEmpty();

        assertThat(existing).allSatisfy(item -> assertThat(item.getExpiryPolicyVersion()).isEqualTo(8L));
        InOrder order = inOrder(redisLockService, histories, itemRepo);
        order.verify(redisLockService).acquireItemLocksUntilTransactionCompletion(anyList());
        if (missingVersion) {
            order.verify(histories).findLatestPolicies(eq(10L), argThat(ids -> ids.size() == 100));
        } else {
            verify(histories, never()).findLatestPolicies(anyLong(), anySet());
        }
        order.verify(itemRepo).saveAll(anyCollection());
        order.verify(histories).saveAll(argThat(rows -> {
            List<ItemExpiryPolicyHistory> values = new ArrayList<>();
            rows.forEach(values::add);
            return values.size() == 100 && values.stream().allMatch(value -> value.getPolicyVersion().equals(8L));
        }));
        verify(histories, never()).findLatestVersions(anyLong(), anySet());
        verify(histories, never()).save(any());
        verify(itemRepo, never()).save(any());
    }

    @Test
    void mdReplayPreservesMigratedVersionAndOwnedExpiryConfiguration() {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").name("Item")
                .unit("EA").pricingMethod("FIFO").expiryManaged(true)
                .expiryCalculationMethod(ApplicationConstants.ExpiryCalculationMethod.TRANSACTION_DATE)
                .expiryDays(60).expiryPolicyVersion(7L).build();
        ItemSyncRequest request = ItemSyncRequest.builder().code("ITEM-01").name("Item").build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenReturn(Stream.empty());

        service.syncMdItem(RequestContext.of(10L, "md-sync"), request, Set.of("code", "name"));

        assertThat(existing.getExpiryPolicyVersion()).isEqualTo(7L);
        assertThat(existing.getExpiryManaged()).isTrue();
        assertThat(existing.getExpiryDays()).isEqualTo(60);
        assertThat(existing.getExpiryCalculationMethod())
                .isEqualTo(ApplicationConstants.ExpiryCalculationMethod.TRANSACTION_DATE);
        verify(itemRepo, never()).save(existing);
        verify(histories, never()).save(any());
        verify(histories, never()).saveAll(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void mdNoOpNormalizesNullVersionAndWritesMissingHistoryOnly(boolean hasHistory) {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").name("Item")
                .unit("EA").pricingMethod("FIFO").expiryManaged(true)
                .expiryCalculationMethod(ApplicationConstants.ExpiryCalculationMethod.TRANSACTION_DATE)
                .expiryDays(60).expiryPolicyVersion(null).build();
        if (hasHistory) {
            when(histories.findLatestPolicies(10L, Set.of(100L))).thenReturn(List.of(
                    ItemExpiryPolicyHistory.builder().companyId(10L).itemId(100L).policyVersion(7L)
                            .expiryManaged(true)
                            .expiryCalculationMethod(ApplicationConstants.ExpiryCalculationMethod.TRANSACTION_DATE)
                            .expiryDays(60).build()));
        }
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenReturn(Stream.empty());

        service.syncMdItem(RequestContext.of(10L, "md-sync"),
                ItemSyncRequest.builder().code("ITEM-01").name("Item").build(), Set.of("code", "name"));

        assertThat(existing.getExpiryPolicyVersion()).isEqualTo(hasHistory ? 7L : 1L);
        assertThat(existing.getExpiryDays()).isEqualTo(60);
        verify(itemRepo).save(existing);
        verify(histories, times(hasHistory ? 0 : 1)).save(any());
    }

    @Test
    void statusUpdateNormalizesNullVersionWithinSameTransaction() {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").unit("EA")
                .expiryPolicyVersion(null).build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenReturn(Stream.empty());

        service.changeStatus(RequestContext.of(10L, "status"), 100L, 0);

        assertThat(existing.getExpiryPolicyVersion()).isEqualTo(1L);
        verify(histories).save(argThat(row -> row.getPolicyVersion().equals(1L)));
        verify(itemRepo).save(existing);
    }

    @ParameterizedTest
    @ValueSource(strings = { "API", "IMPORT", "MD" })
    void unconvertedItemCannotBeUpdatedOrSilentlyDefaultedByAnyWriter(String entry) {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").name("Tên cũ")
                .unit("EA").pricingMethod("FIFO").expiryManaged(null).expiryPolicyVersion(null).build();
        ItemRequest request = expiryImportRequest(1L, "ITEM-01");
        RequestContext context = RequestContext.of(10L, "strict-test");
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findLockIdentityByCompanyIdAndCodeIn(eq(10L), anySet()))
                .thenReturn(List.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndCodeIn(eq(10L), anySet())).thenReturn(List.of(existing));
        when(itemAttributeRepo.findByItemCodes(eq(10L), anySet())).thenReturn(Stream.empty());
        if ("IMPORT".equals(entry)) {
            assertThat(service.importItems(context, true, false, List.of(request))).containsKey("errors");
        } else if ("MD".equals(entry)) {
            assertThatThrownBy(() -> service.syncMdItem(context,
                    ItemSyncRequest.builder().code("ITEM-01").name("Tên mới").build(), Set.of("code", "name")))
                    .isInstanceOf(BusinessException.class);
        } else {
            assertThatThrownBy(() -> service.update(context, 100L, request)).isInstanceOf(BusinessException.class);
        }
        assertThat(existing.getName()).isEqualTo("Tên cũ");
        assertThat(existing.getExpiryManaged()).isNull();
        assertThat(existing.getExpiryPolicyVersion()).isNull();
        verify(itemRepo, never()).save(any());
        verify(itemRepo, never()).saveAll(any());
        verifyNoInteractions(histories);
    }

    @ParameterizedTest
    @CsvSource(value = {"NULL, 1, false", "NULL, 1, true", "7, 7, false", "7, 7, true"}, nullValues = "NULL")
    void ordinaryUpdateOfNullVersionWithoutExpiryPreservesConfiguration(
            Long historyVersion, long expectedVersion, boolean explicitlyDisabled) {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").name("Tên cũ")
                .unit("EA").pricingMethod("FIFO").expiryManaged(false)
                .expiryPolicyVersion(null).shelfLife(7).version(6L).build();
        if (historyVersion != null) {
            when(histories.findLatestPolicies(10L, Set.of(100L))).thenReturn(List.of(
                    ItemExpiryPolicyHistory.builder().companyId(10L).itemId(100L)
                            .policyVersion(historyVersion).expiryManaged(false).build()));
        }
        ItemRequest request = ItemRequest.builder().code("ITEM-01").name("Tên mới")
                .goodsTypeId(1L).goodsGroupId(2L).unit("EA").pricingMethod("FIFO")
                .shelfLife(7).expiryManaged(explicitlyDisabled ? Boolean.FALSE : null).build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenReturn(Stream.empty());

        ItemDTO response = service.update(RequestContext.of(10L, "api-user"), 100L, request);

        assertThat(response.getName()).isEqualTo("Tên mới");
        assertThat(response.getExpiryPolicyVersion()).isEqualTo(expectedVersion);
        assertThat(response.getExpiryManaged()).isFalse();
        assertThat(response.getExpiryCalculationMethod()).isNull();
        assertThat(response.getExpiryDays()).isNull();
        assertThat(existing.getShelfLife()).isEqualTo(7);
        assertThat(existing.getVersion()).isEqualTo(6L);
        verify(itemRepo).save(existing);
        verify(histories, never()).findLatestVersions(anyLong(), anySet());
        verify(histories, times(historyVersion == null ? 1 : 0)).save(any());
        verify(histories, never()).saveAll(any());
    }

    @Test
    void importOrdinaryMigratedItemWithoutExpiryColumnsPreservesDisabledPolicy() {
        ItemExpiryPolicyHistoryRepo histories = prepareExpiryImport();
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").name("Tên cũ")
                .unit("EA").pricingMethod("FIFO").expiryManaged(false)
                .expiryPolicyVersion(1L).shelfLife(7).build();
        ItemRequest request = ItemRequest.builder().id(1L).code("ITEM-01").name("Tên mới")
                .goodsTypeId(1L).goodsGroupId(2L).unit("EA").pricingMethod("FIFO").shelfLife(7).build();
        when(itemRepo.findLockIdentityByCompanyIdAndCodeIn(eq(10L), anySet()))
                .thenReturn(List.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndCodeIn(eq(10L), anySet())).thenReturn(List.of(existing));
        when(itemAttributeRepo.findByItemCodes(eq(10L), anySet())).thenReturn(Stream.empty());
        when(itemRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));

        assertThat(service.importItems(RequestContext.of(10L, "import"), true, false, List.of(request))).isEmpty();

        assertThat(existing.getName()).isEqualTo("Tên mới");
        assertThat(existing.getExpiryPolicyVersion()).isEqualTo(1L);
        assertThat(existing.getExpiryManaged()).isFalse();
        assertThat(existing.getExpiryCalculationMethod()).isNull();
        assertThat(existing.getExpiryDays()).isNull();
        assertThat(existing.getShelfLife()).isEqualTo(7);
        verify(itemRepo).saveAll(anyCollection());
        verify(itemRepo, never()).save(any());
        verify(histories, never()).findLatestVersions(anyLong(), anySet());
        verify(histories, never()).save(any());
        verify(histories, never()).saveAll(any());
    }

    @Test
    void importAutoCodePreservesMdPatternAndUsesPreloadedCategoriesBeforeBatchSave() {
        prepareExpiryImport();
        ReflectionTestUtils.setField(service, "categoryInfoService", new CategoryInfoService(categoryService));
        SupportService support = mock(SupportService.class);
        ReflectionTestUtils.setField(service, "supportService", support);
        when(categoryService.loadMdCategoriesByIds(any(), anySet())).thenReturn(List.of(
                CategoryDetailsDTO.builder().id(1L).code("TYPE").info(CategoryInfoDTO.builder().itemType("item").build()).build(),
                CategoryDetailsDTO.builder().id(2L).code("GROUP").info(CategoryInfoDTO.builder().prefix("HH").itemType("item").build()).build()));
        when(support.generateCode(any(), eq(ApplicationConstants.EntityType.item), isNull(), anyMap()))
                .thenAnswer(call -> {
                    Map<String, Object> params = call.getArgument(3);
                    assertThat(params).containsEntry("PREFIX", "HH").containsEntry("prefix", "HH")
                            .containsEntry("type", "TYPE").containsEntry("group", "GROUP")
                            .containsEntry("origin", "STD");
                    return " hh-01 ";
                });
        when(itemRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));
        ItemRequest request = expiryImportRequest(1L, null);

        assertThat(service.importItems(RequestContext.of(10L, "import"), false, true, List.of(request))).isEmpty();

        assertThat(request.getCode()).isEqualTo("HH-01");
        verify(categoryService, never()).findById(any(), any());
        verify(categoryService, times(1)).loadMdCategoriesByIds(any(), anySet());
        InOrder order = inOrder(redisLockService, itemRepo);
        order.verify(redisLockService).acquireItemLocksUntilTransactionCompletion(
                List.of(RedisLockService.LockKeyBuilder.itemCode(10L, "HH-01")));
        order.verify(itemRepo).findByCompanyIdAndCodeIn(10L, Set.of("HH-01"));
        order.verify(itemRepo).saveAll(anyCollection());
    }

    @Test
    void afterCommitSyncErrorBatchRequiresAnIndependentTransaction() throws Exception {
        Transactional transaction = CommonSyncErrorLogRepo.class.getDeclaredMethod("saveAll", Iterable.class)
                .getAnnotation(Transactional.class);
        assertThat(transaction).isNotNull();
        assertThat(transaction.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
    }

    @ParameterizedTest
    @CsvSource({"false,", "true,", "false,true", "true,false", "false,false", "true,true"})
    void itemImportDerivesPolicyFromSerialEvenWhenPayloadContradictsIt(boolean serial, Boolean payloadPolicy) {
        CategoryDetailsDTO goodsType = CategoryDetailsDTO.builder()
                .id(1L).code("PHONE").name("Phone").info(CategoryInfoDTO.builder().itemType("item").build()).build();
        CategoryDetailsDTO goodsGroup = CategoryDetailsDTO.builder()
                .id(2L).code("DEVICE").name("Device").info(CategoryInfoDTO.builder().itemType("item").build()).build();
        ItemRequest request = ItemRequest.builder()
                .id(1L)
                .code("PHONE-01")
                .name("Phone")
                .goodsTypeId(1L)
                .goodsGroupId(2L)
                .unit(" ea ")
                .pricingMethod("FIFO")
                .serialRequired(serial)
                .build();
        if (payloadPolicy != null) {
            request.setExchanges(List.of(ItemExchangeRequest.builder().fromUnit("EA").toUnit("EA")
                    .rate(BigDecimal.ONE).wholeQuantityOnly(payloadPolicy).build()));
        }
        when(categoryService.loadMdCategoriesByIds(any(RequestContext.class), anySet()))
                .thenReturn(List.of(goodsType, goodsGroup));
        when(categoryService.loadMdCategoriesByTypeAndCodes(any(), anyString(), anySet()))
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
            Iterator<ItemExchange> iterator = exchanges.iterator();
            if (!iterator.hasNext()) {
                return false;
            }
            ItemExchange base = iterator.next();
            return !iterator.hasNext()
                    && "EA".equals(base.getFromUnit())
                    && "EA".equals(base.getToUnit())
                    && base.getRate().compareTo(BigDecimal.ONE) == 0
                    && Boolean.valueOf(serial).equals(base.getWholeQuantityOnly())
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

        when(itemMutationPolicy.checkChangesBatch(any(), anyCollection()))
                .thenReturn(Map.of(100L, Map.of("pricingMethod", "Inventory usage")));
        Map<Long, Object> errors = service.validateItems(
                RequestContext.of(10L, "import-user"),
                true,
                false,
                List.of(request),
                Map.of("ITEM-01", existing),
                Map.of(),
                Map.of(),
                Map.of("EA", mock(UnitInfo.class))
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

        doThrow(new BusinessException("ITEM_MUTATION_BLOCKED", "Inventory usage"))
                .when(itemMutationPolicy).validateChanges(any(), eq(existing), eq("EA"), eq("MOVING_AVERAGE"), eq(1));
        assertThatThrownBy(() -> service.update(
                RequestContext.of(10L, "api-user"), 100L, request))
                .isInstanceOf(BusinessException.class);

        verify(itemRepo, never()).save(any(Item.class));
    }

    @Test
    void regularUpdateAllowsValidatedUnitAndPricingChanges() {
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01")
                .name("Item").unit("EA").pricingMethod("FIFO").build();
        ItemRequest request = ItemRequest.builder().code("ITEM-01").name("Item")
                .unit("KG").itemType("item").pricingMethod("MOVING_AVERAGE")
                .exchanges(new ArrayList<>()).build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenReturn(Stream.empty());
        when(itemAttributeRepo.findByCompanyIdAndItemId(10L, 100L)).thenReturn(Stream.empty());

        service.update(RequestContext.of(10L, "api-user"), 100L, request);

        assertThat(existing.getUnit()).isEqualTo("KG");
        assertThat(existing.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
        InOrder order = inOrder(itemMutationPolicy, itemExchangeService, itemRepo);
        order.verify(itemMutationPolicy).validateChanges(any(), eq(existing), eq("KG"), eq("MOVING_AVERAGE"), eq(1));
        order.verify(itemExchangeService).prepareBaseUnitChange(any(), eq(existing), eq("KG"), eq(false), anyList());
        order.verify(itemRepo).save(existing);
        order.verify(itemExchangeService).replaceAfterBaseUnitChange(any(), eq(existing), eq("EA"), anyList(), eq(ItemExchangeHistorySource.UI_API));
    }

    @Test
    void putTpsItemChangesBaseAndReturnsCurrentStatusWithRealExchangeReplacement() {
        long itemId = 692382142928896L;
        RequestContext context = RequestContext.of(137L, "tester");
        Item existing = Item.builder().id(itemId).companyId(137L).code("TPS-000389")
                .name("TPS-000389").unit("ML").pricingMethod("FIFO").status(1).build();
        ItemExchange oldIdentity = ItemExchange.builder().id(101L).companyId(137L).itemId(itemId)
                .fromUnit("ML").toUnit("ML").rate(BigDecimal.ONE).wholeQuantityOnly(false)
                .lock(true).status(1).build();
        ItemExchangeRequest originalRule = ItemExchangeRequest.builder().fromUnit("ML").toUnit("ML")
                .rate(BigDecimal.ONE).wholeQuantityOnly(false).lock(true).build();
        ItemRequest request = ItemRequest.builder().code(existing.getCode()).name(existing.getName())
                .unit("BINH").itemType("item").pricingMethod("FIFO").status(1)
                .exchanges(List.of(originalRule)).build();
        ItemExchangeHistoryRepo historyRepo = mock(ItemExchangeHistoryRepo.class);
        ItemExchangeService exchanges = new ItemExchangeService(exchangeRepo, historyRepo, itemRepo,
                unitSharedService, redisLockService, new ScmProperties(), Mockito.mock(MdInventoryCatalog.class));
        ReflectionTestUtils.setField(service, "itemExchangeService", exchanges);
        when(unitSharedService.getUnitByCompany(137L)).thenReturn(Map.of(
                "ML", mock(UnitInfo.class), "BINH", mock(UnitInfo.class)));
        when(itemRepo.findLockIdentityByCompanyIdAndId(137L, itemId))
                .thenReturn(Optional.of(lockIdentity(itemId, existing.getCode())));
        when(itemRepo.findByCompanyIdAndId(137L, itemId)).thenReturn(Optional.of(existing));
        when(exchangeRepo.findItemLockIdentities(137L, Set.of(itemId)))
                .thenReturn(List.of(lockIdentity(itemId, existing.getCode())));
        when(exchangeRepo.findConfigurationBatch(137L, Set.of(itemId))).thenReturn(List.of(oldIdentity));
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> List.copyOf(call.getArgument(0)));

        ItemDTO result = service.update(context, itemId, request);

        assertThat(result.getStatus()).isEqualTo(1);
        assertThat(result.getUnit()).isEqualTo("BINH");
        assertThat(result.getExchanges()).singleElement().satisfies(rule -> {
            assertThat(rule.getFromUnit()).isEqualTo("BINH");
            assertThat(rule.getToUnit()).isEqualTo("BINH");
            assertThat(rule.getRate()).isEqualByComparingTo("1");
            assertThat(rule.getLock()).isTrue();
        });
        verify(exchangeRepo).removeConfigurationByIds(137L, Set.of(itemId), Set.of(oldIdentity.getId()));
        assertThat(originalRule.getFromUnit()).isEqualTo("ML");
        verify(historyRepo).saveAll(anyCollection());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void putTps390ReconcilesLatestPayloadWithDatabaseAndRebuildsBase(boolean changeBase) throws Exception {
        long itemId = 693674585352448L;
        RequestContext context = RequestContext.of(137L, "tester");
        ItemRequest request = new com.fasterxml.jackson.databind.ObjectMapper().readValue("""
                {
                  "status": 1, "_id": "693674585352448", "accountId": "156",
                  "code": "TPS-000390", "cogsAccount": "632", "companyId": 137,
                  "createBy": "e958cb45-5433-49f2-b7e6-b7f343ec4351",
                  "createDate": "2026-10-13T09:49:06+07:00",
                  "exchanges": [
                    {"id": 693687281600768, "itemId": 693674585352448,
                     "fromUnit": "TA", "toUnit": "TA", "rate": 1,
                     "wholeQuantityOnly": true, "lock": true},
                    {"id": 693687281600769, "itemId": 693674585352448,
                     "fromUnit": "THUNG", "toUnit": "TA", "rate": 10,
                     "wholeQuantityOnly": true, "lock": false}
                  ],
                  "goodsGroupCode": "20005002", "goodsGroupId": 666913493999616,
                  "goodsTypeId": 657235093527296, "id": 693674585352448,
                  "isNew": false, "itemType": "item", "lotManaged": true,
                  "modifiedDate": "2026-10-13T13:53:27+07:00", "name": "Nho sấy giòn",
                  "new": false, "pricingMethod": "FIFO", "revenueAccount": "511",
                  "serialRequired": false, "serialSupplierRequired": false,
                  "sku": "TPS-000390", "stock": true, "unit": "TA",
                  "updateBy": "d5ef284b-0b3d-40ff-9891-755c87e2a5d3", "useManualLot": false,
                  "version": 3, "pickingMethod": "FIFO", "standardCost": null,
                  "supplierSerialRequired": false
                }
                """, ItemRequest.class);
        String targetUnit = changeBase ? "CAI" : "TA";
        request.setUnit(targetUnit);
        Item existing = Item.builder().id(itemId).companyId(137L).code("TPS-000390")
                .name(request.getName()).unit("TA").pricingMethod("FIFO").status(1).build();
        ItemExchange base = ItemExchange.builder().id(693687281600768L).companyId(137L).itemId(itemId)
                .fromUnit("TA").toUnit("TA").rate(BigDecimal.ONE).wholeQuantityOnly(true).lock(true).status(1).build();
        ItemExchange thung = ItemExchange.builder().id(693687281600769L).companyId(137L).itemId(itemId)
                .fromUnit("THUNG").toUnit("TA").rate(new BigDecimal("5"))
                .wholeQuantityOnly(true).lock(false).status(1).build();
        ItemExchange omitted = ItemExchange.builder().id(103L).companyId(137L).itemId(itemId)
                .fromUnit("BOX").toUnit("TA").rate(new BigDecimal("20"))
                .wholeQuantityOnly(true).lock(true).status(1).build();
        List<ItemExchange> database = new ArrayList<>(List.of(base, thung, omitted));
        var historyRepo = mock(ItemExchangeHistoryRepo.class);
        ReflectionTestUtils.setField(service, "itemExchangeService", new ItemExchangeService(
                exchangeRepo, historyRepo, itemRepo, unitSharedService, redisLockService, new ScmProperties(), Mockito.mock(MdInventoryCatalog.class)));
        when(categoryService.loadMdCategoriesByIds(context, Set.of(request.getGoodsGroupId(), request.getGoodsTypeId())))
                .thenReturn(List.of(CategoryDetailsDTO.builder().id(request.getGoodsTypeId()).info(CategoryInfoDTO.builder().itemType("item").build()).build(),
                        CategoryDetailsDTO.builder().id(request.getGoodsGroupId()).build()));
        when(unitSharedService.getUnitByCompany(137L)).thenReturn(Map.of(
                "TA", mock(UnitInfo.class), "THUNG", mock(UnitInfo.class), "CAI", mock(UnitInfo.class)));
        when(itemRepo.findLockIdentityByCompanyIdAndId(137L, itemId))
                .thenReturn(Optional.of(lockIdentity(itemId, existing.getCode())));
        when(itemRepo.findByCompanyIdAndId(137L, itemId)).thenReturn(Optional.of(existing));
        when(exchangeRepo.findItemLockIdentities(137L, Set.of(itemId)))
                .thenReturn(List.of(lockIdentity(itemId, existing.getCode())));
        when(exchangeRepo.findConfigurationBatch(137L, Set.of(itemId))).thenReturn(database);
        doAnswer(call -> {
            Set<Long> ids = call.getArgument(2);
            database.removeIf(row -> ids.contains(row.getId()));
            return null;
        }).when(exchangeRepo).removeConfigurationByIds(eq(137L), eq(Set.of(itemId)), anySet());
        when(exchangeRepo.saveAll(anyCollection())).thenAnswer(call -> {
            List<ItemExchange> changes = List.copyOf(call.getArgument(0));
            for (ItemExchange row : changes) {
                if (database.stream().noneMatch(current -> current.getId().equals(row.getId()))) {
                    database.add(row);
                }
            }
            return changes;
        });

        ItemDTO result = service.update(context, itemId, request);

        assertThat(result.getUnit()).isEqualTo(targetUnit);
        assertThat(database).hasSize(2).doesNotContain(omitted);
        assertThat(result.getExchanges()).hasSize(2).allSatisfy(rule -> {
            assertThat(rule.getToUnit()).isEqualTo(targetUnit);
            assertThat(rule.getStatus()).isEqualTo(1);
        });
        assertThat(result.getExchanges()).anySatisfy(rule -> {
            assertThat(rule.getFromUnit()).isEqualTo("THUNG");
            assertThat(rule.getRate()).isEqualByComparingTo("10");
            if (!changeBase) {
                assertThat(rule.getId()).isEqualTo(thung.getId());
            }
        });
        verify(exchangeRepo, times(1)).findConfigurationBatch(137L, Set.of(itemId));
        verify(exchangeRepo, times(1)).removeConfigurationByIds(eq(137L), eq(Set.of(itemId)), anySet());
        verify(exchangeRepo, times(1)).saveAll(anyCollection());
        verify(historyRepo, times(1)).saveAll(anyCollection());
    }

    @Test
    void syncRejectsInvalidConversionBeforeMutatingItem() {
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01")
                .name("Item").unit("EA").pricingMethod("FIFO").build();
        ItemSyncRequest request = newItemRequest();
        request.setUnit("KG");
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenReturn(Stream.empty());
        when(itemExchangeService.prepareSyncedBaseUnitChange(any(), eq(existing), eq("KG"), eq(false)))
                .thenThrow(new BusinessException("6528", "Invalid conversion"));

        assertThatThrownBy(() -> service.syncMdItem(
                RequestContext.of(10L, "md-sync"), request, Set.of("unit")))
                .isInstanceOf(BusinessException.class);

        assertThat(existing.getUnit()).isEqualTo("EA");
        verify(itemMutationPolicy).validateChanges(any(), eq(existing), eq("KG"), isNull(), isNull());
        verify(itemRepo, never()).save(any());
        verify(itemExchangeService).prepareSyncedBaseUnitChange(any(), eq(existing), eq("KG"), eq(false));
        verify(itemExchangeService, never()).replaceAfterBaseUnitChange(any(), any(), any(), any(), any());
    }

    @Test
    void syncRebasesConversionsAtomicallyAndPreservesExistingSerialPolicy() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01")
                .name("Item").unit("EA").pricingMethod("FIFO").serialRequired(true).build();
        ItemSyncRequest request = newItemRequest();
        request.setUnit("KG");
        List<ItemExchangeRequest> rules = List.of(ItemExchangeRequest.builder()
                .fromUnit("KG").toUnit("KG").rate(BigDecimal.ONE).wholeQuantityOnly(true).build());
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenReturn(Stream.empty());
        when(itemExchangeService.prepareSyncedBaseUnitChange(context, existing, "KG", true)).thenReturn(rules);

        service.syncMdItem(context, request, Set.of("unit"));

        assertThat(existing.getUnit()).isEqualTo("KG");
        assertThat(existing.getSerialRequired()).isTrue();
        InOrder order = inOrder(itemMutationPolicy, itemExchangeService, itemRepo);
        order.verify(itemMutationPolicy).validateChanges(context, existing, "KG", null, null);
        order.verify(itemExchangeService).prepareSyncedBaseUnitChange(context, existing, "KG", true);
        order.verify(itemRepo).save(existing);
        order.verify(itemExchangeService).replaceAfterBaseUnitChange(context, existing, "EA", rules,
                ItemExchangeHistorySource.MD_SYNC);
        verify(itemExchangeService, never()).ensureBaseExchange(any(), any(), any());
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

        Assertions.assertThat(transactional).isNotNull();
        Assertions.assertThat(transactional.propagation())
                .isEqualTo(Propagation.REQUIRES_NEW);
    }

    @Test
    void detailByIdReadsInactiveEntityAndCodeReadsActiveDatabaseStatusWithoutCache() {
        ItemDTO dto = ItemDTO.builder()
                .id(100L).code("ITEM-01").unit("EA").status(1).build();
        Item entity = Item.builder().id(100L).code("ITEM-01").unit("EA").status(0)
                .tagType("CUSTOM").tags(List.of("persisted-tag")).build();
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(entity));
        when(itemRepo.getItemDTOByCodes(10L, Set.of("ITEM-01"))).thenAnswer(call -> Stream.of(dto));
        ItemExchangeDTO activeRule = ItemExchangeDTO.builder()
                .id(501L).itemId(100L).fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).status(1).build();
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenAnswer(call -> Stream.of(activeRule));
        when(itemExchangeRepo.getItemExchangeDTOByCodes(10L, Set.of("ITEM-01"))).thenAnswer(call -> Stream.empty());
        RequestContext context = RequestContext.of(10L, "api-user");
        when(itemRepo.findTagInfoByIds(10L, Set.of(100L))).thenReturn(List.of(
                Item.builder().id(100L).tagType("CUSTOM").tags(List.of("persisted-tag")).build()));

        ItemDTO detail = service.getById(context, 100L);
        assertThat(detail.getStatus()).isZero();
        assertThat(detail.getTags()).containsExactly("persisted-tag");
        assertThat(detail.getExchanges()).containsExactly(activeRule);
        verify(itemExchangeRepo, never()).findByCompanyIdAndItemId(anyLong(), anyLong());
        assertThat(service.getByCode(context, "ITEM-01").getStatus()).isEqualTo(1);
        assertThat(dto.getTags()).containsExactly("persisted-tag");
        verify(itemRepo).findTagInfoByIds(10L, Set.of(100L));
    }

    @Test
    void missingDetailByIdRaisesErrorAndMissingCodeReturnsNull() {
        RequestContext context = RequestContext.of(10L, "api-user");
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.getItemDTOByCodes(10L, Set.of("ITEM-01"))).thenAnswer(call -> Stream.empty());
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L))).thenAnswer(call -> Stream.empty());
        when(itemExchangeRepo.getItemExchangeDTOByCodes(10L, Set.of("ITEM-01"))).thenAnswer(call -> Stream.empty());

        assertThatThrownBy(() -> service.getById(context, 100L)).isInstanceOf(BusinessException.class);
        assertThat(service.getByCode(context, "ITEM-01")).isNull();
        verify(itemRepo).findByCompanyIdAndId(10L, 100L);
        verify(itemRepo).getItemDTOByCodes(10L, Set.of("ITEM-01"));
        verifyNoMoreInteractions(itemRepo);
    }

    @Test
    void validationBatchReadersPreserveInactiveAndActiveDatabaseStatusWithoutCache() {
        RequestContext context = RequestContext.of(10L, "api-user");
        Set<Long> ids = Set.of(100L, 101L, 102L);
        Set<String> codes = Set.of("ITEM-01", "ITEM-02", "MISSING");
        ItemDTO inactive = ItemDTO.builder().id(100L).code("ITEM-01").unit("EA").status(0).build();
        ItemDTO active = ItemDTO.builder().id(101L).code("ITEM-02").unit("EA").status(1).build();
        when(itemRepo.findItemDTOByIds(10L, ids)).thenAnswer(call -> Stream.of(inactive, active));
        when(itemRepo.findItemDTOByCodes(10L, codes)).thenAnswer(call -> Stream.of(inactive, active));
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, ids)).thenAnswer(call -> Stream.empty());
        when(itemExchangeRepo.getItemExchangeDTOByCodes(10L, codes)).thenAnswer(call -> Stream.empty());

        Map<Long, ItemDTO> byIds = service.loadInventoryItemsByIds(context, ids);
        assertThat(byIds).containsOnlyKeys(100L, 101L);
        assertThat(byIds.get(100L).getStatus()).isZero();
        assertThat(byIds.get(101L).getStatus()).isEqualTo(1);
        assertThat(service.findDTOByIds(context, ids)).containsExactly(inactive, active);
        assertThat(service.findByCodes(context, codes)).containsExactly(inactive, active);
        verify(itemRepo, times(2)).findItemDTOByIds(10L, ids);
        verify(itemRepo).findItemDTOByCodes(10L, codes);
        verify(itemExchangeRepo, times(2)).getItemExchangeDTOByIds(10L, ids);
        verify(itemExchangeRepo).getItemExchangeDTOByCodes(10L, codes);
        verifyNoMoreInteractions(itemRepo, itemExchangeRepo);
    }

    @Test
    void disableStopsBeforeChangingItemSavingOrPublishingWhenStockGuardRejects() {
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").unit("EA").status(1).build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        doThrow(new BusinessException("6404", "Remaining stock"))
                .when(itemMutationPolicy).validateStatus(any(), eq(existing), eq(0));

        assertThatThrownBy(() -> service.disable(RequestContext.of(10L, "api-user"), 100L))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo("6404"));
        assertThat(existing.getStatus()).isEqualTo(1);
        verify(itemRepo, never()).save(any());
        verifyNoInteractions(publisher, itemExchangeService);
    }

    @Test
    void updateStopsBeforeMutatingManagedItemWhenStockGuardRejects() {
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").name("Item")
                .unit("EA").pricingMethod("FIFO").status(1).build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        doThrow(new BusinessException("6404", "Remaining stock"))
                .when(itemMutationPolicy).validateChanges(any(), eq(existing), eq("EA"), eq("FIFO"), eq(0));
        ItemRequest request = ItemRequest.builder().code("ITEM-01").name("Changed")
                .unit("EA").itemType("item").pricingMethod("FIFO").status(0).build();

        assertThatThrownBy(() -> service.update(RequestContext.of(10L, "api-user"), 100L, request))
                .isInstanceOf(BusinessException.class);
        assertThat(existing.getStatus()).isEqualTo(1);
        assertThat(existing.getName()).isEqualTo("Item");
        verify(itemRepo, never()).save(any());
        verifyNoInteractions(publisher, itemExchangeService);
    }

    @Test
    void mdSyncStopsBeforeMutatingManagedItemWhenStockGuardRejects() {
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01").unit("EA").status(1).build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        doThrow(new BusinessException("6404", "Remaining stock"))
                .when(itemMutationPolicy).validateChanges(any(), eq(existing), isNull(), isNull(), eq(0));
        ItemSyncRequest request = newItemRequest();
        request.setStatus(0);

        assertThatThrownBy(() -> service.syncMdItem(RequestContext.of(10L, "md-user"), request, Set.of("status")))
                .isInstanceOf(BusinessException.class);
        assertThat(existing.getStatus()).isEqualTo(1);
        verify(itemRepo, never()).save(any());
        verifyNoInteractions(publisher, itemExchangeService);
    }

    private static ItemSyncRequest newItemRequest() {
        return ItemSyncRequest.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .pricingMethod("LIFO")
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

    @Test
    void mdCreateDoesNotOverwriteAnotherItemWhenSourceIdIsAlreadyOccupied() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        ItemSyncRequest request = newItemRequest();
        Item other = Item.builder().id(100L).companyId(10L).code("OTHER")
                .name("Other item").unit("EA").pricingMethod("FIFO").build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(other));
        when(itemRepo.save(any(Item.class))).thenAnswer(call -> call.getArgument(0));

        service.syncMdItem(context, request, Set.of("id", "code", "name", "unit", "pricingMethod", "status"));

        verify(itemRepo, never()).findByCompanyIdAndId(anyLong(), anyLong());
        verify(itemRepo, never()).existsById(anyLong());
        verify(itemRepo).save(argThat(saved -> saved.getCompanyId().equals(10L)
                && saved.getCode().equals("ITEM-01") && !saved.getId().equals(100L)));
        assertThat(other.getCode()).isEqualTo("OTHER");
        assertThat(other.getName()).isEqualTo("Other item");
    }

    @Test
    void kafkaLegacyItemCreateKeepsMdIdAndReturnsTheCompleteInventoryAggregate() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        ItemSyncRequest request = newItemRequest();
        Item saved = Item.of(context, request);
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01"))
                .thenReturn(Optional.empty(), Optional.of(saved));
        when(itemRepo.save(any(Item.class))).thenAnswer(call -> call.getArgument(0));

        transactionalService(new TrackingTransactionManager()).syncMdItem(context, request,
                Set.of("id", "code", "name", "unit", "pricingMethod", "status"), null);

        verify(itemRepo).save(argThat(row -> row.getId().equals(100L) && row.getCompanyId().equals(10L)));
        verify(itemExchangeService).ensureBaseExchange(any(), any(), eq(ItemExchangeHistorySource.MD_SYNC));
        verify(kafka).publish(eq("md-service"), eq(10L), argThat(event ->
                event.getPayload() instanceof Map<?, ?> payload && payload.containsKey("catalogSnapshot")));
    }

    @Test
    void kafkaItemCannotCreateUsingAnOccupiedMdId() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        Item other = Item.builder().id(100L).companyId(20L).code("OTHER").build();
        when(itemRepo.findById(100L)).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> service.syncMdItem(context, newItemRequest(),
                Set.of("id", "code", "name", "unit", "pricingMethod", "status"), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("occupied");

        verify(itemRepo, never()).save(any());
        verifyNoInteractions(publisher);
    }

    @Test
    void repeatedMdCreateResolvesCompanyAndCodeWithoutReplacingOwnerId() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        ItemSyncRequest request = newItemRequest();
        Item existing = Item.builder().id(999L).companyId(10L).code("ITEM-01")
                .name(request.getName()).unit(request.getUnit()).pricingMethod("FIFO").status(1).build();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.of(existing));
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(999L))).thenReturn(Stream.empty());

        service.syncMdItem(context, request, Set.of("id", "code", "unit"));

        verify(itemRepo, never()).existsById(anyLong());
        verify(itemRepo, never()).save(any());
        assertThat(existing.getId()).isEqualTo(999L);
        verify(itemExchangeService, never()).ensureBaseExchange(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "create", "update", "status", "cost" })
    void legacyMasterWritePublishesToMdAfterCommitWithoutInventoryCache(String operation) {
        RequestContext context = RequestContext.of(10L, "api-user");
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01")
                .name("Item").unit("EA").pricingMethod("FIFO").status(1).build();
        ItemRequest request = ItemRequest.builder().code("ITEM-01").name("Item")
                .unit("EA").pricingMethod("FIFO").itemType("item").build();
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(itemRepo.findLockIdentityByCompanyIdAndCodeIn(10L, Set.of("ITEM-01")))
                .thenReturn(List.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndCodeIn(10L, Set.of("ITEM-01"))).thenReturn(List.of(existing));
        when(itemRepo.save(any(Item.class))).thenAnswer(call -> {
            Item saved = call.getArgument(0);
            saved.setId(100L);
            return saved;
        });
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L)))
                .thenAnswer(call -> Stream.empty());
        when(itemAttributeRepo.findByCompanyIdAndItemId(10L, 100L)).thenAnswer(call -> Stream.empty());
        EventPublish eventPublish = mock(EventPublish.class);

        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(EventPublish.class))
                    .thenReturn(eventPublish);
            switch (operation) {
                case "create" -> service.create(context, request);
                case "update" -> service.update(context, 100L, request);
                case "status" -> service.changeStatus(context, 100L, 0);
                case "cost" -> {
                    existing.setPricingMethod("STANDARD_COST");
                    existing.setStandardCost(new BigDecimal("80"));
                    service.updateItemCost(context, List.of(ItemCostRequest.builder()
                            .itemCode("ITEM-01").standardCost(new BigDecimal("95")).build()));
                }
                default -> throw new IllegalArgumentException(operation);
            }
            verifyNoInteractions(eventPublish);
            commitRegisteredSynchronizations();
            verify(eventPublish).publish(eq("md-service"), eq(10L), any());
        }
    }

    @Test
    void springRollsBackSyncedItemWhenExchangePersistenceFailsAndNeverCachesIt() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        ItemSyncRequest request = prepareUnitSyncTransaction(context);
        doThrow(new IllegalStateException("exchange history write failed"))
                .when(itemExchangeService).replaceAfterBaseUnitChange(
                        eq(context), any(), eq("EA"), anyList(), eq(ItemExchangeHistorySource.MD_SYNC));
        TrackingTransactionManager manager = new TrackingTransactionManager();

        assertThatThrownBy(() -> transactionalService(manager).syncMdItem(context, request, Set.of("unit")))
                .isInstanceOf(IllegalStateException.class);

        assertThat(manager.commits).isZero();
        assertThat(manager.rollbacks).isEqualTo(1);
        verify(itemRepo).save(any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void springCommitsDeletionWithHistoryOrRollsBackWhenHistoryFails(boolean historyFails) {
        RequestContext context = RequestContext.of(10L, "api-user");
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01")
                .name("Item").unit("EA").pricingMethod("FIFO").status(1).build();
        ItemExchange base = ItemExchange.builder().id(501L).companyId(10L).itemId(100L)
                .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE)
                .wholeQuantityOnly(true).lock(true).status(1).build();
        ItemExchange omitted = ItemExchange.builder().id(502L).companyId(10L).itemId(100L)
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN)
                .wholeQuantityOnly(true).lock(true).status(1).build();
        var historyRepo = mock(ItemExchangeHistoryRepo.class);
        ReflectionTestUtils.setField(service, "itemExchangeService", new ItemExchangeService(
                exchangeRepo, historyRepo, itemRepo, unitSharedService, redisLockService, new ScmProperties(), Mockito.mock(MdInventoryCatalog.class)));
        when(itemRepo.findLockIdentityByCompanyIdAndId(10L, 100L))
                .thenReturn(Optional.of(lockIdentity(100L, "ITEM-01")));
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.of(existing));
        when(exchangeRepo.findItemLockIdentities(10L, Set.of(100L)))
                .thenReturn(List.of(lockIdentity(100L, "ITEM-01")));
        when(exchangeRepo.findConfigurationBatch(10L, Set.of(100L))).thenReturn(List.of(base, omitted));
        if (historyFails) {
            doThrow(new IllegalStateException("deletion history failed")).when(historyRepo).saveAll(anyCollection());
        }
        ItemRequest request = ItemRequest.builder().code("ITEM-01").name("Item")
                .unit("EA").pricingMethod("FIFO").itemType("item").exchanges(List.of()).build();
        TrackingTransactionManager manager = new TrackingTransactionManager();

        if (historyFails) {
            assertThatThrownBy(() -> transactionalService(manager).update(context, 100L, request))
                    .isInstanceOf(IllegalStateException.class).hasMessage("deletion history failed");
            assertThat(manager.commits).isZero();
            assertThat(manager.rollbacks).isEqualTo(1);
            verifyNoInteractions(publisher);
        } else {
            transactionalService(manager).update(context, 100L, request);
            assertThat(manager.commits).isEqualTo(1);
            assertThat(manager.rollbacks).isZero();
        }
        verify(exchangeRepo).removeConfigurationByIds(10L, Set.of(100L), Set.of(502L));
        verify(exchangeRepo, never()).saveAll(anyCollection());
        verify(historyRepo).saveAll(argThat(rows -> {
            List<ItemExchangeHistory> histories = java.util.stream.StreamSupport.stream(rows.spliterator(), false).toList();
            assertThat(histories).singleElement().satisfies(history -> {
                assertThat(history.getItemExchangeId()).isEqualTo(502L);
                assertThat(history.getAction()).isEqualTo(
                        com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistoryAction.DELETE.name());
            });
            return true;
        }));
    }

    @Test
    void springCommitFailureRollsBackTheUnitChange() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        ItemSyncRequest request = prepareUnitSyncTransaction(context);
        TrackingTransactionManager manager = new TrackingTransactionManager();
        manager.failCommit = true;
        manager.setRollbackOnCommitFailure(true);

        assertThatThrownBy(() -> transactionalService(manager).syncMdItem(context, request, Set.of("unit")))
                .isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(manager.rollbacks).isEqualTo(1);
    }

    @Test
    void springCommitsItemAndConversionsAndReplayDoesNotRewriteConversions() {
        RequestContext context = RequestContext.of(10L, "md-sync");
        ItemSyncRequest request = prepareUnitSyncTransaction(context);
        when(itemRepo.save(any())).thenAnswer(call -> {
            return call.getArgument(0);
        });
        TrackingTransactionManager manager = new TrackingTransactionManager();
        ItemService transactional = transactionalService(manager);

        transactional.syncMdItem(context, request, Set.of("unit"));
        transactional.syncMdItem(context, request, Set.of("unit"));

        assertThat(manager.commits).isEqualTo(2);
        assertThat(manager.rollbacks).isZero();
        verify(itemRepo, times(1)).save(any());
        verify(itemExchangeService, times(1)).prepareSyncedBaseUnitChange(eq(context), any(), eq("KG"), eq(false));
        verify(itemExchangeService, times(1)).replaceAfterBaseUnitChange(
                eq(context), any(), eq("EA"), anyList(), eq(ItemExchangeHistorySource.MD_SYNC));
    }

    private ItemSyncRequest prepareUnitSyncTransaction(RequestContext context) {
        Item existing = Item.builder().id(100L).companyId(10L).code("ITEM-01")
                .name("Item").unit("EA").pricingMethod("FIFO").build();
        ItemSyncRequest request = newItemRequest();
        request.setUnit("KG");
        when(itemRepo.findByCompanyIdAndCode(context.getCompanyId(), "ITEM-01"))
                .thenReturn(Optional.of(existing));
        when(itemRepo.save(existing)).thenReturn(existing);
        when(itemExchangeRepo.getItemExchangeDTOByIds(10L, Set.of(100L)))
                .thenAnswer(call -> Stream.empty());
        when(itemExchangeService.prepareSyncedBaseUnitChange(context, existing, "KG", false))
                .thenReturn(List.of(ItemExchangeRequest.builder()
                        .fromUnit("KG").toUnit("KG").rate(BigDecimal.ONE).build()));
        return request;
    }

    private ItemService transactionalService(TrackingTransactionManager manager) {
        // Bo synchronization thu cong cua fixture de TransactionInterceptor tao lifecycle that.
        TransactionSynchronizationManager.clearSynchronization();
        ProxyFactory proxy = new ProxyFactory(service);
        proxy.setProxyTargetClass(true);
        // Fixture transaction có publisher đọc cùng connection JPA; không khởi động DB hoặc Kafka thật.
        proxy.addAdvice((MethodInterceptor) invocation -> {
            EntityManagerFactory factory = mock(EntityManagerFactory.class);
            EntityManager entityManager = mock(EntityManager.class);
            EntityManagerHolder holder = new EntityManagerHolder(entityManager);
            holder.setSynchronizedWithTransaction(true);
            ItemCustomRepo snapshots = (ItemCustomRepo) ReflectionTestUtils.getField(service, "itemCustomRepo");
            when(snapshots.catalogSnapshots(anyLong(), anySet())).thenAnswer(call -> {
                Long company = call.getArgument(0);
                Set<Long> ids = call.getArgument(1);
                return ids.stream().collect(Collectors.toMap(Function.identity(),
                        id -> "{\"item\":[{\"id\":" + id + ",\"company_id\":" + company + ",\"code\":\"ITEM-01\"}]}"));
            });
            doCallRealMethod().when(snapshots).readCatalogSnapshot(anyString());
            TransactionSynchronizationManager.bindResource(factory, holder);
            try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
                beans.when(() -> StaticContextAccessor.getBean(EntityManagerFactory.class)).thenReturn(factory);
                beans.when(() -> StaticContextAccessor.getBean(ItemCustomRepo.class)).thenReturn(snapshots);
                beans.when(() -> StaticContextAccessor.getBean(EventPublish.class)).thenReturn(kafka);
                return invocation.proceed();
            } finally {
                TransactionSynchronizationManager.unbindResourceIfPossible(factory);
            }
        });
        proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        return (ItemService) proxy.getProxy();
    }

    /** Kiem tra transaction Spring va callback, khong thay cho kiem thu SQL tren PostgreSQL. */
    private static class TrackingTransactionManager extends AbstractPlatformTransactionManager {
        int commits;
        int rollbacks;
        boolean failCommit;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            if (failCommit) {
                throw new OptimisticLockingFailureException("Concurrent Item update");
            }
            commits++;
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rollbacks++;
        }
    }
}
