package com.xdp.inv.service;


import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.CategoryInfo;
import com.xdp.inv.dto.ItemWithCategoryInfo;
import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.inv.dto.projection.ItemLockIdentity;
import com.xdp.inv.dto.request.ItemAttributeRequest;
import com.xdp.inv.dto.request.ItemCostRequest;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.response.CostItemResponse;
import com.xdp.inv.dto.response.ItemWarehouseSuggestResponse;
import com.xdp.inv.dto.search.CostItemSearch;
import com.xdp.inv.model.*;
import com.xdp.inv.observer.event.ItemChangeEvent;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.ItemCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.service.support.ItemExchangeGraphValidator;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants;
import com.xdp.scm_inv.sdk.dto.response.ItemSuggestResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemStockUnitsResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistorySource;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.TextSanitizer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Refactored ItemService using new code generation architecture
 * Clean separation of concerns with improved performance
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Deprecated(forRemoval = true)
public class ItemService {

    private static final Object CATALOG_SYNC_KEY = new Object();

    private static final ThreadLocal<Boolean> COMPLETE_MD_SYNC = new ThreadLocal<>();

    /**
     * Consumer giữ nguồn tới hết commit để bảng con không phát echo về MD lần nữa.
     */
    public static boolean isReceivingMasterData() {
        return Boolean.TRUE.equals(COMPLETE_MD_SYNC.get());
    }

    public static void receiveMasterData(boolean complete, Runnable action) {
        Boolean previous = COMPLETE_MD_SYNC.get();
        COMPLETE_MD_SYNC.set(complete);
        try {
            action.run();
        } finally {
            if (previous == null) {
                COMPLETE_MD_SYNC.remove();
            } else {
                COMPLETE_MD_SYNC.set(previous);
            }
        }
    }

    /**
     * Gom Item/child trong transaction hiện hữu; chụp cả lô trước commit, Kafka gửi sau commit.
     */
    public static void queueCatalogSync(RequestContext context, Set<Long> itemIds) {
        if (Boolean.TRUE.equals(COMPLETE_MD_SYNC.get()) || itemIds.isEmpty()
                || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        @SuppressWarnings("unchecked")
        Map<Long, Set<Long>> pending =
                (Map<Long, Set<Long>>) TransactionSynchronizationManager.getResource(CATALOG_SYNC_KEY);
        if (pending == null) {
            pending = new LinkedHashMap<>();
            TransactionSynchronizationManager.bindResource(CATALOG_SYNC_KEY, pending);
            Map<Long, Set<Long>> registered = pending;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                private final List<EventRequest<Map<String, Object>>> snapshots = new ArrayList<>();

                @Override
                public void suspend() {
                    TransactionSynchronizationManager.unbindResourceIfPossible(CATALOG_SYNC_KEY);
                }

                @Override
                public void resume() {
                    TransactionSynchronizationManager.bindResource(CATALOG_SYNC_KEY, registered);
                }

                @Override
                public void beforeCommit(boolean readOnly) {
                    EntityManagerFactory factory = StaticContextAccessor.getBean(EntityManagerFactory.class);
                    EntityManager manager = EntityManagerFactoryUtils.getTransactionalEntityManager(factory);
                    if (manager == null) {
                        throw new IllegalStateException("Item sync requires the writer transaction");
                    }
                    manager.flush();
                    ItemCustomRepo repository = StaticContextAccessor.getBean(ItemCustomRepo.class);
                    for (Map.Entry<Long, Set<Long>> company : registered.entrySet()) {
                        Map<Long, String> rows = repository.catalogSnapshots(company.getKey(), company.getValue());
                        if (!rows.keySet().containsAll(company.getValue())) {
                            throw new IllegalStateException("Missing Item sync source");
                        }
                        for (Long itemId : company.getValue()) {
                            String snapshot = rows.get(itemId);
                            Map<String, Object> parent =
                                    repository.readCatalogSnapshot(snapshot).get("item").getFirst();
                            Map<String, Object> payload = new LinkedHashMap<>();
                            payload.put("entity", "item");
                            payload.put("action", "update");
                            payload.put("uid", Objects.toString(parent.get("update_by"), "system"));
                            payload.put("item", parent);
                            payload.put("catalogSnapshot", snapshot);
                            EventRequest<Map<String, Object>> event = new EventRequest<>();
                            event.setCompanyId(company.getKey());
                            event.setEvent("sync-entity");
                            event.setPayload(payload);
                            snapshots.add(event);
                        }
                    }
                }

                @Override
                public void afterCommit() {
                    EventPublish events = StaticContextAccessor.getBean(EventPublish.class);
                    for (EventRequest<Map<String, Object>> event : snapshots) {
                        events.publish("md-service", event.getCompanyId(), event);
                    }
                }

                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(CATALOG_SYNC_KEY);
                }
            });
        }
        pending.computeIfAbsent(context.getCompanyId(), ignored -> new LinkedHashSet<>()).addAll(itemIds);
    }

    private final ItemRepo itemRepo;
    private final ItemStandardCostHistoryRepo itemStandardCostHistoryRepo;
    private final CommonSyncErrorLogRepo commonSyncErrorLogRepo;
    private final ItemExchangeRepo exchangeRepo;
    private final CategoryService categoryService;
    private final CategoryRepo categoryRepo;
    private final CategoryInfoService categoryInfoService;
    // private final CodeGeneratorService codeGeneratorService;
    private final ItemAttributeService itemAttributeService;
    private final ItemExchangeRepo itemExchangeRepo;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final ItemExchangeService itemExchangeService;
    private final SupportService supportService;
    private final EntityReferenceResolver entityReferenceResolver;
    private final UnitSharedService unitSharedService;
    private final ItemCustomRepo itemCustomRepo;
    private final ItemSiteCustomRepo itemSiteCustomRepo;
    private final RedisLockService redisLockService;
    private final ItemAttributeRepo itemAttributeRepo;
    private final ApplicationEventPublisher publisher;
    private final ItemMutationPolicy itemMutationPolicy;
    private final ItemExpiryPolicyService expiryPolicy;
    private final MdInventoryCatalog mdCatalog;
    // private final SyncCouchDB itemSyncCouchDB;

    BiFunction<ValidationCode, Object[], String> message = (c, args) -> MessageContext.getMessage(c.getMsg(), args);

    // =============== CRUD Operations ===============

    @Transactional
    @Deprecated(forRemoval = true)
    public Item create(RequestContext context, ItemRequest request) {
        validate(context, request, null);
        // Generate code using new architecture
        String code =
                ObjectUtils.isNotEmpty(request.getCode()) ? request.getCode() : generateItemCode(context, request);

        // Validate Code format
        CodeValidator.validateCatalogCode(code, null);
        code = CodeValidator.validateAndNormalize(code);
        code = TextSanitizer.clean(code);

        request.setCode(code);
        acquireItemMutationLocks(context, null, code);
        setItemExchange(request);
        // Check code uniqueness after generation
        checkCodeExists(context, request);
        // Create and save item
        Item item = Item.of(context, request);
        expiryPolicy.apply(item, request, true);
        Item savedItem = itemRepo.save(item);
        queueCatalogSync(context, Set.of(savedItem.getId()));
        expiryPolicy.record(context, savedItem, "API");
        saveStandardCostHistory(
                context, savedItem, null, ItemStandardCostHistory.Source.API_CREATE);
        // Process ItemAttribute
        itemAttributeService.processCreate(context, savedItem.getId(), request.getGoodsGroupId(),
                request.getAttributes());
        if (request.getExchanges() != null) {
            request.setExchanges(prepareNewItemExchanges(savedItem, request.getExchanges()));
            createExchange(context, savedItem, request.getExchanges());
        }

        log.info("Created item: {} with code: {}", savedItem.getId(), code);
        afterCommit(() -> {
            sendItemEvent(context, savedItem, ApplicationConstants.CMD_CREATE);
        });
        publisher.publishEvent(new ItemChangeEvent(this, item));
        return savedItem;
    }

    private List<ItemExchangeRequest> prepareNewItemExchanges(Item item, List<ItemExchangeRequest> requests) {
        Set<String> conversionUnits = requests.stream()
                .filter(exchange -> !Objects.equals(exchange.getFromUnit(), exchange.getToUnit()))
                .flatMap(exchange -> Stream.of(exchange.getFromUnit(), exchange.getToUnit()))
                .collect(Collectors.toSet());
        return requests.stream()
                .filter(exchange -> {
                    // FE clone co the giu identity bi khoa cua don vi goc cu.
                    // Chi bo dong rate=1 dung rieng le; canh quy doi that van phai noi ve goc moi.
                    boolean unusedOldIdentity = !Objects.equals(item.getUnit(), exchange.getFromUnit())
                            && Objects.equals(exchange.getFromUnit(), exchange.getToUnit())
                            && Boolean.TRUE.equals(exchange.getLock())
                            && exchange.getRate() != null && exchange.getRate().compareTo(BigDecimal.ONE) == 0
                            && !conversionUnits.contains(exchange.getFromUnit());
                    return !unusedOldIdentity;
                })
                // Quy doi cua Item tao moi khong duoc mang dinh danh hang nguon.
                .map(exchange -> ItemExchangeRequest.builder()
                        .itemId(item.getId())
                        .itemCode(item.getCode())
                        .fromUnit(exchange.getFromUnit())
                        .toUnit(exchange.getToUnit())
                        .rate(exchange.getRate())
                        .wholeQuantityOnly(exchange.getWholeQuantityOnly())
                        .lock(exchange.getLock())
                        .build())
                .toList();
    }

    public List<ItemExchange> createExchange(RequestContext context, Item item, List<ItemExchangeRequest> exchanges) {
        return itemExchangeService.replaceForItem(
                context, item, exchanges, ItemExchangeHistorySource.UI_API);
    }

    private void setItemExchange(ItemRequest request) {
        if (request == null || StringUtils.isEmpty(request.getUnit())) {
            return;
        }

        List<ItemExchangeRequest> exchanges = request.getExchanges();
        if (exchanges == null) {
            exchanges = new ArrayList<>();
            request.setExchanges(exchanges);
        } else {
            exchanges = new ArrayList<>(exchanges);
            request.setExchanges(exchanges);
        }

        String unit = CodeValidator.validateAndNormalizeUnit(request.getUnit());
        request.setUnit(unit);
        String itemCode = request.getCode() != null ? request.getCode().trim() : null;
        boolean serialRequired = Boolean.TRUE.equals(request.getSerialRequired());

        normalizeItemExchangePolicies(exchanges, serialRequired);

        // Check xem đã tồn tại conversion unit -> unit chưa
        boolean exists = exchanges.stream().anyMatch(ex ->
                unit.equalsIgnoreCase(ex.getFromUnit()) && unit.equalsIgnoreCase(ex.getToUnit()));

        if (!exists) {
            exchanges.add(ItemExchangeRequest.builder()
                    .itemCode(itemCode)
                    .fromUnit(unit)
                    .toUnit(unit)
                    .rate(BigDecimal.ONE)
                    .wholeQuantityOnly(serialRequired)
                    .lock(true)
                    .build());
        } else {
            exchanges.stream()
                    .filter(ex -> unit.equalsIgnoreCase(ex.getFromUnit())
                            && unit.equalsIgnoreCase(ex.getToUnit()))
                    .forEach(ex -> {
                        ex.setRate(BigDecimal.ONE);
                        ex.setLock(true);
                    });
        }
    }

    private void normalizeItemExchangePolicies(List<ItemExchangeRequest> exchanges, boolean serialRequired) {
        if (exchanges == null) {
            return;
        }
        // Tạo/import lấy policy từ cờ serial, kể cả payload sao chép mang cấu hình trái ngược.
        // API cấu hình quy đổi riêng và cập nhật Item không đi qua bước khởi tạo này.
        exchanges.forEach(exchange -> {
            exchange.setFromUnit(CodeValidator.validateAndNormalizeUnit(exchange.getFromUnit()));
            exchange.setToUnit(CodeValidator.validateAndNormalizeUnit(exchange.getToUnit()));
            exchange.setWholeQuantityOnly(serialRequired);
        });
    }

    @Transactional
    @Deprecated(forRemoval = true)
    public ItemDTO update(RequestContext context, Long id, ItemRequest request) {
        ItemLockIdentity identity = itemRepo.findLockIdentityByCompanyIdAndId(
                        context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
        acquireItemMutationLocks(context, identity.getId(), identity.getCode());
        Item existingItem = itemRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
        CodeValidator.validateCatalogCode(request.getCode() == null ? existingItem.getCode() : request.getCode(),
                existingItem.getCode());
        BigDecimal oldStandardCost = existingItem.getStandardCost();
        validate(context, request, existingItem);
        String oldUnit = existingItem.getUnit();
        boolean baseUnitChanged = !Objects.equals(CodeValidator.normalizeUnit(oldUnit), request.getUnit());
        if (baseUnitChanged) {
            // Kiểm tra toàn bộ cấu hình thay thế trước khi sửa managed entity;
            // giữ đơn vị cũ để ngừng dùng identity cũ và ghi lịch sử chính xác.
            request.setExchanges(itemExchangeService.prepareBaseUnitChange(
                    context, existingItem, request.getUnit(),
                    Boolean.TRUE.equals(request.getSerialRequired()),
                    request.getExchanges()));
        }
        // Update item properties
        Set<Long> restoredExpiryHistories = expiryPolicy.restoreMissingVersions(context, List.of(existingItem));
        boolean expiryChanged = expiryPolicy.apply(existingItem, request, false);
        existingItem.update(context, request);
        itemRepo.save(existingItem);
        queueCatalogSync(context, Set.of(existingItem.getId()));
        if (expiryChanged || restoredExpiryHistories.contains(existingItem.getId())) {
            expiryPolicy.record(context, existingItem, "API");
        }
        saveStandardCostHistory(
                context, existingItem, oldStandardCost, ItemStandardCostHistory.Source.API_UPDATE);

        List<ItemExchange> itemExchanges = null;
        if (baseUnitChanged) {
            itemExchanges = itemExchangeService.replaceAfterBaseUnitChange(
                    context, existingItem, oldUnit, request.getExchanges(), ItemExchangeHistorySource.UI_API);
        } else if (request.getExchanges() != null) {
            // Bo gui len la snapshot moi nhat; service doi chieu DB va tu dam bao identity.
            itemExchanges = createExchange(context, existingItem, request.getExchanges());
        } else {
            itemExchangeService.ensureBaseExchange(
                    context, existingItem, ItemExchangeHistorySource.UI_API);
        }

        ItemDTO itemDTO;
        if (itemExchanges != null && !itemExchanges.isEmpty()) {
            itemDTO = existingItem.toItemDto(itemExchanges);
        } else {
            itemDTO = getExchange(context, existingItem);
            if (itemDTO == null) {
                itemDTO = existingItem.toItemDto();
            }
        }

        // Gan du lieu cho DTO
        itemDTO.setItemType(request.getItemType());
        itemDTO.setGoodsGroupCode(request.getGoodsGroupCode());
        itemDTO.setAccountId(request.getAccountId());
        itemDTO.setRevenueAccount(request.getRevenueAccount());
        itemDTO.setCogsAccount(request.getCogsAccount());

        log.info("Updated item: {}", id);
        afterCommit(() -> {
            sendItemEvent(context, existingItem, ApplicationConstants.CMD_UPDATE);
        });
        publisher.publishEvent(new ItemChangeEvent(this, existingItem));
        return itemDTO;
    }

    @Transactional
    @Deprecated(forRemoval = true)
    public Item changeStatus(RequestContext context, Long id, Integer status) {
        ItemLockIdentity identity = itemRepo.findLockIdentityByCompanyIdAndId(
                        context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
        acquireItemMutationLocks(context, identity.getId(), identity.getCode());
        Item item = itemRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
        itemMutationPolicy.validateStatus(context, item, status);
        ItemExpiryPolicyService.validateEffective(item);
        Set<Long> restoredExpiryHistories = expiryPolicy.restoreMissingVersions(context, List.of(item));
        item.changeStatus(context, status);
        Item updatedItem = itemRepo.save(item);
        queueCatalogSync(context, Set.of(updatedItem.getId()));
        if (restoredExpiryHistories.contains(item.getId())) {
            expiryPolicy.record(context, updatedItem, "API");
        }
        itemExchangeService.ensureBaseExchange(
                context, updatedItem, ItemExchangeHistorySource.UI_API);
        log.info("Changed status for item: {} to status: {}", id, status);
        afterCommit(() -> {
            sendItemEvent(context, updatedItem, ApplicationConstants.CMD_UPDATE);
        });
        publisher.publishEvent(new ItemChangeEvent(this, updatedItem));
        return updatedItem;
    }

    public ItemDTO getExchange(RequestContext context, Item item) {
        if (item == null || item.getId() == null) {
            return null;
        }
        try (Stream<ItemExchangeDTO> exchanges = itemExchangeRepo.getItemExchangeDTOByIds(context.getCompanyId(),
                Set.of(item.getId()))) {
            return item.fromExchangeDTO(exchanges.toList());
        }
    }

    @Transactional
    @Deprecated(forRemoval = true)
    public Item enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional
    @Deprecated(forRemoval = true)
    public Item disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public Item findById(RequestContext context, Long id) {
        return itemRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public ItemDTO getById(RequestContext context, Long id) {
        log.info("Get item by id: {}", id);
        if (id == null) {
            return null;
        }

        Item item = itemRepo.findByCompanyIdAndId(context.getCompanyId(), id).orElse(null);
        if (item == null) {
            throw new BusinessException("item not found");
        }

        ItemDTO itemDTO = item.toItemDto();

        // Detail chi tra snapshot active tu DB, tranh gui lai canh da tat trong lan PUT tiep theo.
        try (Stream<ItemExchangeDTO> exchanges = itemExchangeRepo.getItemExchangeDTOByIds(
                context.getCompanyId(), Set.of(item.getId()))) {
            itemDTO.setExchanges(exchanges.toList());
        }

        Set<Long> categoryIds = Stream.of(item.getGoodsTypeId(), item.getGoodsGroupId())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (!categoryIds.isEmpty()) {
            try (Stream<Category> categoryStream = categoryRepo.findByCompanyIdAndIdIn(context.getCompanyId(),
                    categoryIds)) {
                Map<Long, Category> categoryMap = categoryStream.collect(Collectors.toMap(
                        Category::getId,
                        Function.identity(),
                        (existing, replacementVal) -> existing
                ));

                Category goodsType = item.getGoodsTypeId() == null ? null : categoryMap.get(item.getGoodsTypeId());
                if (goodsType != null) {
                    itemDTO.setItemType(goodsType.getItemType());
                }

                Category goodsGroup = item.getGoodsGroupId() == null ? null : categoryMap.get(item.getGoodsGroupId());
                if (goodsGroup != null) {
                    itemDTO.setGoodsGroupCode(goodsGroup.getCode());
                    if (itemDTO.getAccountId() == null) {
                        itemDTO.setAccountId(goodsGroup.getAccountId());
                    }
                    itemDTO.setRevenueAccount(goodsGroup.getRevenueAccount());
                    itemDTO.setCogsAccount(goodsGroup.getCogsAccount());
                }
            }
        }

        return itemDTO;
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public List<ItemDTO> getByIds(RequestContext context, Set<Long> ids) {
        return getListByIds(context, ids);
    }

    @Transactional(readOnly = true)
    public List<ItemDTO> getListByIds(RequestContext context, Set<Long> ids) {
        return new ArrayList<>(getMapByIds(context, ids).values());
    }

    @Transactional(readOnly = true)
    public Map<Long, ItemDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        Map<Long, ItemDTO> results = new ConcurrentHashMap<>();
        if (ids == null || ids.isEmpty()) {
            return results;
        }

        Set<Long> finds = new HashSet<>(ids);

        Map<String, List<ItemExchangeDTO>> exchangeByItemCode;
        try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByIds(context.getCompanyId(), finds)) {
            exchangeByItemCode = stream.collect(Collectors.groupingBy(ItemExchangeDTO::getItemCode));
        }

        Map<Long, ItemDTO> miss;
        try (Stream<ItemDTO> stream = itemRepo.getItemDTOByIds(context.getCompanyId(), finds)) {
            miss = stream.collect(
                    Collectors.toMap(ItemDTO::getId, Function.identity(), (existing, replacement) -> existing));
        }

        if (miss.isEmpty()) {
            return results;
        }

        enrichItemDTOs(context, miss.values(), exchangeByItemCode);
        enrichTagInfo(context, miss);

        results.putAll(miss);

        return results;
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public List<ItemDTO> findByCodes(RequestContext context, Set<String> codes) {
        if (ObjectUtils.isEmpty(codes)) {
            return Collections.emptyList();
        }
        try (Stream<ItemDTO> stream = itemRepo.findItemDTOByCodes(context.getCompanyId(), codes)) {
            List<ItemDTO> items = stream.toList();
            enrichItemDTOsByCodes(context, items, codes);
            return items;
        }
    }

    /**
     * @deprecated Dùng {@link #loadMdItemsByCodes(RequestContext, Set)}.
     */
    @Deprecated(forRemoval = true)
    public Map<String, ItemDTO> findMapByCodes(RequestContext context, Set<String> codes) {
        return loadMdItemsByCodes(context, codes);
    }

    @Deprecated(forRemoval = true)
    public Map<String, ItemDTO> loadMdItemsByCodes(RequestContext context, Set<String> codes) {
        return mdCatalog.transactionItemsByCodes(context, codes);
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public List<ItemDTO> findDTOByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            return Collections.emptyList();
        }
        try (Stream<ItemDTO> stream = itemRepo.findItemDTOByIds(context.getCompanyId(), ids)) {
            List<ItemDTO> items = stream.toList();
            enrichItemDTOsByIds(context, items, ids);
            return items;
        }
    }

    /**
     * @deprecated Dùng {@link #loadMdItemsByIds(RequestContext, Set)}.
     */
    @Deprecated(forRemoval = true)
    public Map<Long, ItemDTO> findMapByIds(RequestContext context, Set<Long> ids) {
        return loadMdItemsByIds(context, ids);
    }

    @Deprecated(forRemoval = true)
    public Map<Long, ItemDTO> loadMdItemsByIds(RequestContext context, Set<Long> ids) {
        return mdCatalog.transactionItemsByIds(context, ids);
    }

    /**
     * Tương thích code cũ; các luồng tính giá hiện dùng {@link #loadMdItemsByIds(RequestContext, Set)}.
     */
    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public Map<Long, ItemDTO> loadInventoryItemsByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            return Collections.emptyMap();
        }
        try (Stream<ItemDTO> stream = itemRepo.findItemDTOByIds(context.getCompanyId(), ids)) {
            Map<Long, ItemDTO> items = stream.collect(Collectors.toMap(
                    ItemDTO::getId,
                    Function.identity(),
                    (existing, replacement) -> existing
            ));
            enrichItemDTOsByIds(context, items.values(), ids);
            return items;
        }
    }

    /**
     * Kiểm tra trạng thái và cờ lưu kho hiện hành trên MD theo lô.
     */
    @Transactional(readOnly = true, noRollbackFor = BusinessException.class)
    public void validateActiveItems(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isNotEmpty(ids)) {
            ValidateUtils.requireActiveInventoryItems(ids, mdCatalog.validationItemsByIds(context, ids));
        }
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public Stream<Item> findItemByCodes(RequestContext context, Set<String> codes) {
        if (ObjectUtils.isEmpty(codes)) {
            return Stream.empty();
        }
        return itemRepo.findItemByCodes(context.getCompanyId(), codes);
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public ItemDTO getByCode(RequestContext context, String code) {
        List<ItemDTO> items = getByCodes(context, Set.of(code));
        if (ObjectUtils.isEmpty(items)) {
            return null;
        }
        return items.getFirst();
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public List<ItemDTO> getByCodes(RequestContext context, Set<String> codes) {
        List<ItemDTO> results = new ArrayList<>();
        if (codes == null || codes.isEmpty()) {
            return results;
        }

        Set<String> finds = new HashSet<>(codes);

        Map<String, List<ItemExchangeDTO>> exchangeByItemCode;
        try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByCodes(context.getCompanyId(),
                finds)) {
            exchangeByItemCode = stream.collect(Collectors.groupingBy(ItemExchangeDTO::getItemCode));
        }

        Map<Long, ItemDTO> miss;
        try (Stream<ItemDTO> stream = itemRepo.getItemDTOByCodes(context.getCompanyId(), finds)) {
            miss = stream.collect(Collectors.toMap(ItemDTO::getId, Function.identity(),
                    (existing, replacement) -> existing));
        }

        if (miss.isEmpty()) {
            return results;
        }

        enrichItemDTOs(context, miss.values(), exchangeByItemCode);
        enrichTagInfo(context, miss);

        results.addAll(miss.values());
        return results;
    }

    private void enrichItemDTOs(
            RequestContext context,
            Collection<ItemDTO> items,
            Map<String, List<ItemExchangeDTO>> exchangeMap
    ) {
        if (items.isEmpty()) {
            return;
        }

        Set<Long> categoryIds = items.stream()
                .flatMap(dto -> Stream.of(dto.getGoodsTypeId(), dto.getGoodsGroupId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, CategoryDetailsDTO> categoryMap;
        if (categoryIds.isEmpty()) {
            categoryMap = Map.of();
        } else {
            try (Stream<CategoryDetailsDTO> categoryStream = categoryService.findByIds(context, categoryIds)) {
                categoryMap = categoryStream.collect(Collectors.toMap(
                        CategoryDetailsDTO::getId,
                        Function.identity()
                ));
            }
        }

        items.forEach(dto -> {
            List<ItemExchangeDTO> exchanges = exchangeMap.getOrDefault(
                    dto.getCode(),
                    Collections.emptyList()
            );
            dto.setExchanges(exchanges);

            if (ObjectUtils.isEmpty(exchanges)) {
                log.warn(
                        "[ItemExchange] No active unit conversion found: companyId={}, itemId={}, "
                                + "itemCode={}, baseUnit={}",
                        context.getCompanyId(),
                        dto.getId(),
                        dto.getCode(),
                        dto.getUnit()
                );
            }

            CategoryDetailsDTO goodsType = dto.getGoodsTypeId() == null ? null : categoryMap.get(dto.getGoodsTypeId());
            if (goodsType != null && goodsType.getInfo() != null) {
                dto.setItemType(goodsType.getInfo().getItemType());
            }

            CategoryDetailsDTO goodsGroup =
                    dto.getGoodsGroupId() == null ? null : categoryMap.get(dto.getGoodsGroupId());
            if (goodsGroup != null) {
                dto.setGoodsGroupCode(goodsGroup.getCode());
                CategoryInfoDTO info = goodsGroup.getInfo();
                dto.setAccountId(info == null ? null : info.getAccountId());
                dto.setRevenueAccount(info == null ? null : info.getRevenueAccount());
                dto.setCogsAccount(info == null ? null : info.getCogsAccount());
            }
        });
    }

    // Post-process: tagType + tags không thể select trong JPQL constructor projection
    // vì tags là List<String>. Query entity riêng để set trên DTO.
    private void enrichTagInfo(RequestContext context, Map<Long, ItemDTO> dtoMap) {
        if (dtoMap == null || dtoMap.isEmpty()) {
            return;
        }
        List<Item> entities = itemRepo.findTagInfoByIds(context.getCompanyId(), dtoMap.keySet());
        entities.forEach(entity -> {
            ItemDTO dto = dtoMap.get(entity.getId());
            if (dto != null) {
                dto.setTagType(entity.getTagType());
                dto.setTags(entity.getTags());
                dto.setLotManaged(Boolean.TRUE.equals(entity.getLotManaged()));
                dto.setUseManualLot(Boolean.TRUE.equals(entity.getUseManualLot()));
                dto.setSerialRequired(Boolean.TRUE.equals(entity.getSerialRequired()));
                dto.setSerialSupplierRequired(Boolean.TRUE.equals(entity.getSerialSupplierRequired()));
            }
        });
    }

    private void enrichItemDTOsByIds(RequestContext context, Collection<ItemDTO> items, Set<Long> itemIds) {
        Map<String, List<ItemExchangeDTO>> exchangeByItemCode;
        try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByIds(
                context.getCompanyId(), itemIds)) {
            exchangeByItemCode = stream.collect(Collectors.groupingBy(ItemExchangeDTO::getItemCode));
        }
        enrichItemDTOs(context, items, exchangeByItemCode);
    }

    private void enrichItemDTOsByCodes(RequestContext context, Collection<ItemDTO> items, Set<String> itemCodes) {
        Map<String, List<ItemExchangeDTO>> exchangeByItemCode;
        try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByCodes(
                context.getCompanyId(), itemCodes)) {
            exchangeByItemCode = stream.collect(Collectors.groupingBy(ItemExchangeDTO::getItemCode));
        }
        enrichItemDTOs(context, items, exchangeByItemCode);
    }

    /**
     * Dong bo thong tin Item tu MD, kiem tra usage truoc khi sua don vi hoac phuong phap tinh gia.
     * MD khong gui exchanges; neu doi don vi thi kho tu lap va luu bo quy doi trong cung transaction.
     */
    @Transactional
    public void syncMdItem(
            RequestContext context,
            ItemSyncRequest itemSyncRequest,
            Set<String> providedFields
    ) {
        applyMdItem(context, itemSyncRequest, providedFields, false);
    }

    private void applyMdItem(RequestContext context, ItemSyncRequest itemSyncRequest,
                             Set<String> providedFields, boolean preserveSourceId) {
        Set<String> syncFields = new HashSet<>(providedFields);
        // Tương thích sự kiện MD cũ trong thời gian rollout. Entity, database và
        // response chỉ dùng tên chuẩn serialSupplierRequired.
        if (syncFields.remove("supplierSerialRequired")) {
            syncFields.add("serialSupplierRequired");
        }
        normalizeSyncCode(itemSyncRequest);
        acquireItemMutationLocks(context, itemSyncRequest.getId(), itemSyncRequest.getCode());

        Optional<Item> item = Optional.empty();
        if (StringUtils.isNotBlank(itemSyncRequest.getCode())) {
            item = itemRepo.findByCompanyIdAndCode(
                    context.getCompanyId(), itemSyncRequest.getCode());
        }
        if (item.isEmpty() && StringUtils.isBlank(itemSyncRequest.getCode()) && itemSyncRequest.getId() != null) {
            item = itemRepo.findByCompanyIdAndId(
                    context.getCompanyId(), itemSyncRequest.getId());
        }

        if (preserveSourceId && item.isPresent() && !Objects.equals(item.get().getId(), itemSyncRequest.getId())) {
            throw new IllegalArgumentException("Master data Item ID mismatch");
        }

        boolean changed;
        boolean existing = item.isPresent();
        Set<Long> restoredExpiryHistories = Set.of();
        boolean unitChanged = false;
        String oldUnit = item.map(Item::getUnit).orElse(null);
        List<ItemExchangeRequest> syncedRules = null;
        BigDecimal oldStandardCost = item.map(Item::getStandardCost).orElse(null);
        if (item.isPresent()) {
            if (syncFields.contains("unit")) {
                itemSyncRequest.setUnit(
                        CodeValidator.validateAndNormalizeUnit(itemSyncRequest.getUnit()));
                unitChanged = !Objects.equals(CodeValidator.normalizeUnit(item.get().getUnit()),
                        itemSyncRequest.getUnit());
            }
            if (syncFields.contains("pricingMethod") || syncFields.contains("goodsTypeId")
                    || syncFields.contains("goodsGroupId")) {
                if (!syncFields.contains("goodsTypeId")) {
                    itemSyncRequest.setGoodsTypeId(item.get().getGoodsTypeId());
                }
                String itemType = validateCategories(context, itemSyncRequest);
                String pricingMethod = syncFields.contains("pricingMethod")
                        ? itemSyncRequest.getPricingMethod() : item.get().getPricingMethod();
                if (!ApplicationConstants.ItemType.isNonInventory(itemType) && StringUtils.isBlank(pricingMethod)) {
                    throw new BusinessException(ValidationCode.item_validate_required_pricing_method);
                }
                if (syncFields.contains("pricingMethod")) {
                    itemSyncRequest.setPricingMethod(StringUtils.isBlank(pricingMethod) ? ""
                            : CodeValidator.validateAndNormalizePricingMethod(pricingMethod));
                }
                if (syncFields.contains("goodsTypeId")) {
                    syncFields.add("stock");
                }
            }
            itemMutationPolicy.validateChanges(context, item.get(),
                    syncFields.contains("unit") ? itemSyncRequest.getUnit() : null,
                    syncFields.contains("pricingMethod") ? itemSyncRequest.getPricingMethod() : null,
                    syncFields.contains("status") ? itemSyncRequest.getStatus() : null);
            // MD sync có thể gửi patch từng trường. Giá không được gửi thì giữ cấu hình hiện tại,
            // nhưng giá sau khi merge vẫn phải hợp lệ đối với STANDARD_COST.
            String resolvedPricingMethod = syncFields.contains("pricingMethod")
                    ? itemSyncRequest.getPricingMethod()
                    : item.get().getPricingMethod();
            BigDecimal resolvedStandardCost = syncFields.contains("standardCost")
                    ? itemSyncRequest.getStandardCost()
                    : item.get().getStandardCost();
            validateRequiredStandardCost(resolvedPricingMethod, resolvedStandardCost);
            normalizeAndValidateSyncSerialPolicy(item.get(), itemSyncRequest, syncFields);
            if (unitChanged && !Boolean.TRUE.equals(COMPLETE_MD_SYNC.get())) {
                syncedRules = itemExchangeService.prepareSyncedBaseUnitChange(
                        context,
                        item.get(),
                        itemSyncRequest.getUnit(),
                        syncFields.contains("serialRequired")
                                ? Boolean.TRUE.equals(itemSyncRequest.getSerialRequired())
                                : Boolean.TRUE.equals(item.get().getSerialRequired()));
            }
            if (!Boolean.TRUE.equals(COMPLETE_MD_SYNC.get())) {
                ItemExpiryPolicyService.validateEffective(item.get());
            }
            boolean missingExpiryVersion = item.get().getExpiryPolicyVersion() == null;
            restoredExpiryHistories = Boolean.TRUE.equals(COMPLETE_MD_SYNC.get()) ? Set.of()
                    : expiryPolicy.restoreMissingVersions(context, List.of(item.get()));
            changed = item.get().updateFrom(context, itemSyncRequest, syncFields) || missingExpiryVersion;
        } else {
            String itemType = validateCategories(context, itemSyncRequest);
            validateSyncCreate(context, itemSyncRequest, itemType);
            // Consumer mới giữ ID chung để snapshot phản hồi khớp bảng chuẩn MD.
            // Nhánh tương thích gọi trực tiếp vẫn giữ cách cấp ID trước đây.
            if (!preserveSourceId) {
                itemSyncRequest.setId(SnowflakeId.getInstance().nextId());
            } else if (itemSyncRequest.getId() == null || itemRepo.findById(itemSyncRequest.getId()).isPresent()) {
                throw new IllegalArgumentException("Item sync ID is missing or already occupied");
            }
            acquireItemMutationLocks(context, itemSyncRequest.getId(), itemSyncRequest.getCode());
            item = Optional.of(Item.of(context, itemSyncRequest));
            if (!Boolean.TRUE.equals(COMPLETE_MD_SYNC.get())) {
                expiryPolicy.apply(item.get(), new ItemRequest(), true);
            }
            changed = true;
        }
        if (!changed && !Boolean.TRUE.equals(COMPLETE_MD_SYNC.get())) {
            return;
        }

        Item savedItem = itemRepo.save(item.get());

        if (!Boolean.TRUE.equals(COMPLETE_MD_SYNC.get()) &&
                (!existing || restoredExpiryHistories.contains(savedItem.getId()))) {
            expiryPolicy.record(context, savedItem, "SYNC");
        }
        // Chi thay bo quy doi khi doi goc. Replay/cap nhat truong khac giu nguyen cau hinh.
        if (unitChanged && !Boolean.TRUE.equals(COMPLETE_MD_SYNC.get())) {
            itemExchangeService.replaceAfterBaseUnitChange(context, savedItem, oldUnit, syncedRules,
                    ItemExchangeHistorySource.MD_SYNC);
        } else if (!existing && !Boolean.TRUE.equals(COMPLETE_MD_SYNC.get())) {
            itemExchangeService.ensureBaseExchange(
                    context, savedItem, ItemExchangeHistorySource.MD_SYNC);
        }
        if (!Boolean.TRUE.equals(COMPLETE_MD_SYNC.get())) {
            saveStandardCostHistory(
                    context,
                    savedItem,
                    oldStandardCost,
                    existing
                            ? ItemStandardCostHistory.Source.MD_SYNC_UPDATE
                            : ItemStandardCostHistory.Source.MD_SYNC_CREATE);
        }
    }

    /**
     * Snapshot MD mới có đủ cấu hình; API MD cũ tiếp tục dùng nhánh patch và nhận một phản hồi đầy đủ.
     */
    @Transactional
    public void syncMdItem(RequestContext context, ItemSyncRequest request, Set<String> fields, String snapshot) {
        if (snapshot == null) {
            applyMdItem(context, request, fields, true);
            Item source = itemRepo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode())
                    .orElseThrow(() -> new IllegalArgumentException("Missing synced Item"));
            queueCatalogSync(context, Set.of(source.getId()));
            return;
        }
        ItemDTO data = itemCustomRepo.snapshotItem(snapshot);
        if (!context.getCompanyId().equals(data.getCompanyId()) || !Objects.equals(request.getCode(), data.getCode())
                || !Objects.equals(request.getId(), data.getId())) {
            throw new IllegalArgumentException("Master data Item snapshot scope mismatch");
        }
        data.setExchanges(itemCustomRepo.snapshotExchanges(snapshot));
        itemCustomRepo.validateSnapshotPolicy(snapshot);
        ItemExchangeGraphValidator.validate(data, itemExchangeService.isBidirectionalEnabled(context.getCompanyId()));
        ItemExpiryPolicyService.validateEffective(data.getExpiryManaged(), data.getExpiryCalculationMethod(),
                data.getExpiryDays(), data.getExpiryPolicyVersion(), data.getCode());
        applyMdItem(context, request, fields, true);
        Item target = itemRepo.findByCompanyIdAndCode(context.getCompanyId(), data.getCode())
                .orElseThrow(() -> new IllegalArgumentException("Missing synced Item"));
        if (!data.getId().equals(target.getId())) {
            throw new IllegalArgumentException("Master data Item ID mismatch");
        }
        EntityManagerFactory factory = StaticContextAccessor.getBean(EntityManagerFactory.class);
        EntityManager manager = EntityManagerFactoryUtils.getTransactionalEntityManager(factory);
        if (manager == null) {
            throw new IllegalStateException("Item sync requires a writer transaction");
        }
        manager.flush();
        itemCustomRepo.applyCatalogSnapshot(context.getCompanyId(), target.getId(), snapshot, true);
        manager.detach(target);
    }

    private void normalizeSyncCode(ItemSyncRequest request) {
        if (StringUtils.isBlank(request.getCode())) {
            return;
        }

        String code = CodeValidator.validateAndNormalize(request.getCode());
        request.setCode(TextSanitizer.clean(code));
    }

    private void acquireItemMutationLocks(RequestContext context, Long itemId, String itemCode) {
        List<String> lockKeys = new ArrayList<>();
        if (itemId != null) {
            lockKeys.add(RedisLockService.LockKeyBuilder.itemId(context.getCompanyId(), itemId));
        }
        if (StringUtils.isNotBlank(itemCode)) {
            lockKeys.add(RedisLockService.LockKeyBuilder.itemCode(
                    context.getCompanyId(), itemCode.trim().toUpperCase(Locale.ROOT)));
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(
                lockKeys.stream().distinct().sorted().toList());
    }

    private void acquireItemMutationLocks(
            RequestContext context,
            Collection<ItemLockIdentity> items
    ) {
        acquireItemMutationLocks(context, items, List.of());
    }

    private void acquireItemMutationLocks(
            RequestContext context,
            Collection<ItemLockIdentity> items,
            Collection<String> itemCodes
    ) {
        List<String> lockKeys = new ArrayList<>();
        for (ItemLockIdentity item : items) {
            if (item.getId() != null) {
                lockKeys.add(RedisLockService.LockKeyBuilder.itemId(
                        context.getCompanyId(), item.getId()));
            }
            if (StringUtils.isNotBlank(item.getCode())) {
                lockKeys.add(RedisLockService.LockKeyBuilder.itemCode(
                        context.getCompanyId(), item.getCode()));
            }
        }
        for (String itemCode : itemCodes) {
            if (StringUtils.isNotBlank(itemCode)) {
                lockKeys.add(RedisLockService.LockKeyBuilder.itemCode(
                        context.getCompanyId(), itemCode.trim().toUpperCase(Locale.ROOT)));
            }
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(
                lockKeys.stream().distinct().sorted().toList());
    }

    private void validateSyncCreate(RequestContext context, ItemSyncRequest request, String itemType) {
        if (StringUtils.isBlank(request.getCode())) {
            throw new BusinessException(ValidationCode.item_code_required);
        }
        if (StringUtils.isBlank(request.getName())) {
            throw new BusinessException(ValidationCode.item_name_required);
        }
        if (StringUtils.isBlank(request.getUnit())) {
            throw new BusinessException(ValidationCode.item_unit_required);
        }
        request.setUnit(CodeValidator.validateAndNormalizeUnit(request.getUnit()));
        validateKnownUnit(context, request.getUnit());
        if (!ApplicationConstants.ItemType.isNonInventory(itemType) &&
                StringUtils.isBlank(request.getPricingMethod())) {
            throw new BusinessException(ValidationCode.item_validate_required_pricing_method);
        }
        if (!StringUtils.isBlank(request.getPricingMethod())) {
            request.setPricingMethod(CodeValidator.validateAndNormalizePricingMethod(request.getPricingMethod()));
        }
        validateRequiredStandardCost(request.getPricingMethod(), request.getStandardCost());
        validateSerialPolicy(request.getSerialRequired(), request.getSerialSupplierRequired());
    }

    /**
     * MD gửi patch theo field. Khi chỉ tắt serialRequired, supplier flag được hạ
     * cùng để giữ invariant. Nếu MD chủ động gửi serialSupplierRequired=true trong
     * khi trạng thái sau merge không quản lý serial, payload bị từ chối rõ ràng.
     */
    private void normalizeAndValidateSyncSerialPolicy(
            Item current,
            ItemSyncRequest request,
            Set<String> syncFields
    ) {
        boolean serialProvided = syncFields.contains("serialRequired");
        boolean supplierProvided = syncFields.contains("serialSupplierRequired");
        boolean serialRequired = serialProvided
                ? Boolean.TRUE.equals(request.getSerialRequired())
                : Boolean.TRUE.equals(current.getSerialRequired());
        boolean serialSupplierRequired = supplierProvided
                ? Boolean.TRUE.equals(request.getSerialSupplierRequired())
                : Boolean.TRUE.equals(current.getSerialSupplierRequired());

        if (!serialRequired && serialSupplierRequired && serialProvided && !supplierProvided) {
            request.setSerialSupplierRequired(false);
            syncFields.add("serialSupplierRequired");
            serialSupplierRequired = false;
        }
        validateSerialPolicy(serialRequired, serialSupplierRequired);
    }


    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateCategoryReferencesAfterCommit(RequestContext context, Category category) {
        updateStockByGoodsType(context, category);
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }


    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public Stream<Item> findByIds(RequestContext context, Set<Long> ids) {
        return itemRepo.findByCompanyIdAndIds(context.getCompanyId(), ids);
    }

    @Transactional(readOnly = true)
    public Item findItemGoodsIssues(RequestContext context, Long id) {
        //todo xử lý join lot và item site để ra giá cho item, check available trong item warehouse
        return itemRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
    }

    @Transactional(readOnly = true)
    public Map<Long, ItemSuggestResponse> getIdActiveByIds(RequestContext context, Set<Long> ids) {
        try (Stream<ItemSuggestResponse> stream = itemRepo.getIdActiveByIds(context.getCompanyId(), ids)) {
            return stream.collect(Collectors.toMap(ItemSuggestResponse::getId, item -> item));
        }
    }

    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> getSuggestions(RequestContext context, BasicSearch search, Pageable pageable) {
        Set<Long> itemIds = new HashSet<>();
        if (!org.springframework.util.ObjectUtils.isEmpty(search.getIds()) && !search.getIds().contains(-1L)) {
            itemIds.addAll(search.getIds());
        }
        if (!org.springframework.util.ObjectUtils.isEmpty(search.getItemIds()) && !search.getItemIds().contains(-1L)) {
            itemIds.addAll(search.getItemIds());
        }
        if (itemIds.isEmpty()) {
            itemIds.add(-1L);
        }
        return itemRepo.getSuggest(context.getCompanyId(), search.getKeyword(), search.getItemTypes(),
                search.getIgnoreItemTypes(), itemIds, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemDTO> search(RequestContext context, ItemSearch search, Pageable pageable) {
        return itemCustomRepo.search(context, search, pageable);
    }

    /**
     * Tìm kiếm item phân trang theo mảng mã hàng hóa (keyWord/codes) hoặc mảng IDs.
     */
    @Transactional(readOnly = true)
    public Page<ItemDTO> searchByCodesOrIds(RequestContext context, BasicSearch request, Pageable pageable) {
        // Lọc các mã hàng hóa hợp lệ (loại bỏ null, rỗng và sentinel "#")
        Set<String> validCodes = Collections.emptySet();
        if (request != null && ObjectUtils.isNotEmpty(request.getKeyWord())) {
            validCodes = request.getKeyWord().stream()
                    .filter(c -> StringUtils.isNotBlank(c) && !"#".equals(c.trim()))
                    .map(String::trim)
                    .collect(Collectors.toSet());
        }

        // Lọc các ID hợp lệ (loại bỏ null và sentinel <= 0 / -1L)
        Set<Long> validIds = Collections.emptySet();
        if (request != null && ObjectUtils.isNotEmpty(request.getIds())) {
            validIds = request.getIds().stream()
                    .filter(id -> id != null && id > 0)
                    .collect(Collectors.toSet());
        }
        // Gán sentinel values cho SQL query nếu tập hợp rỗng
        Set<String> codes = validCodes.isEmpty() ? Set.of("#") : validCodes;
        Set<Long> ids = validIds.isEmpty() ? Set.of(-1L) : validIds;

        Integer status =
                (request != null && request.getStatus() != null && request.getStatus() != -1) ? request.getStatus() : 1;

        Page<ItemDTO> page = itemRepo.searchByCodesOrIds(context.getCompanyId(), codes, ids, status, pageable);
        if (page.hasContent()) {
            Set<String> resultCodes = page.getContent().stream()
                    .map(ItemDTO::getCode)
                    .filter(StringUtils::isNotBlank)
                    .collect(Collectors.toSet());

            Map<String, List<ItemExchangeDTO>> exchangeByItemCode;
            try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByCodes(context.getCompanyId(),
                    resultCodes)) {
                exchangeByItemCode = stream.collect(Collectors.groupingBy(ItemExchangeDTO::getItemCode));
            }
            enrichItemDTOs(context, page.getContent(), exchangeByItemCode);

            Map<Long, ItemDTO> dtoMap = page.getContent().stream()
                    .collect(Collectors.toMap(ItemDTO::getId, Function.identity(), (a, b) -> a));
            enrichTagInfo(context, dtoMap);
        }
        return page;
    }

    @Transactional(readOnly = true)
    public Page<ItemDTO> findSearch(RequestContext context, ItemSearch search, Pageable pageable) {
        return itemRepo.findSearch(
                context.getCompanyId(), search.getKeyword(), search.getGoodsTypeIds(),
                search.getGoodsGroupIds(), search.getGoodsOriginIds(), search.getGoodsPropertyIds(),
                search.getPricingMethods(), search.getUnits(), search.getAccountIds(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> getSuggest(RequestContext context, BasicSearch search, Pageable pageable) {
        return getSuggestions(context, search, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> getSuggestAll(RequestContext context, BasicSearch search, Pageable pageable) {
        return getSuggestions(context, search, PageRequest.of(0, Integer.MAX_VALUE));
    }

    @Transactional(readOnly = true)
    public Page<ItemWarehouseSuggestResponse> getSiteSuggest(RequestContext context, BasicSearch search,
                                                             Pageable pageable) {
        entityReferenceResolver.resolve(context, search);
        return itemRepo.getItemSiteSuggest(context.getCompanyId(), search.getSiteId(), search.getWarehouseId(),
                search.getLocationId(), search.getItemIds(), search.getItemCode(), search.getKeyword(), pageable);
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseSuggestResponse> getItemSiteSuggestByCodes(RequestContext context, ItemSearch search) {
        Set<String> itemCodes = ObjectUtils.isEmpty(search.getItemCodes()) ? Set.of("#") : search.getItemCodes();
        Set<String> siteCodes = ObjectUtils.isEmpty(search.getSiteCodes()) ? Set.of("#") : search.getSiteCodes();
        Set<String> warehouseCodes =
                ObjectUtils.isEmpty(search.getWarehouseCodes()) ? Set.of("#") : search.getWarehouseCodes();

        try (Stream<ItemWarehouseSuggestResponse> stream = itemRepo.getItemSiteSuggestByCodes(
                context.getCompanyId(), siteCodes, warehouseCodes, itemCodes)) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseSuggestResponse> getItemSiteSuggestByIds(RequestContext context, ItemSearch search) {
        Set<Long> itemIds = ObjectUtils.isEmpty(search.getItemIds()) ? Set.of(-1L) : search.getItemIds();
        Set<Long> siteIds = ObjectUtils.isEmpty(search.getSiteIds()) ? Set.of(-1L) : search.getSiteIds();
        Set<Long> warehouseIds = ObjectUtils.isEmpty(search.getWarehouseIds()) ? Set.of(-1L) : search.getWarehouseIds();

        try (Stream<ItemWarehouseSuggestResponse> stream = itemRepo.getItemSiteSuggestByIds(
                context.getCompanyId(), siteIds, warehouseIds, itemIds)) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public Page<ItemWarehouseSuggestResponse> getByWarehouseSuggest(RequestContext context, BasicSearch search,
                                                                    Pageable pageable) {
        entityReferenceResolver.resolve(context, search);
        return itemRepo.getByWarehouseSuggest(context.getCompanyId(), search.getSiteId(), search.getWarehouseId(),
                search.getIds(), search.getKeyword(), pageable);
    }

    @Transactional(readOnly = true)
    public List<ItemSuggestResponse> getAll(RequestContext context, BasicSearch search) {
        try (Stream<ItemSuggestResponse> stream = itemRepo.getAll(context.getCompanyId(), search.getKeyword())) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> searchItemWarehouse(RequestContext context, String warehouseCode,
                                                         BasicSearch search, Pageable pageable) {
        Long warehouseId = entityReferenceResolver.resolveWarehouseId(context, warehouseCode);
        return itemRepo.searchItemWarehouse(context.getCompanyId(), warehouseId, search.getKeyword(), pageable);
    }

    @Transactional(readOnly = true)
    public List<ItemSuggestResponse> searchItemWarehouseNoPage(RequestContext context, String warehouseCode,
                                                               BasicSearch search) {
        Long warehouseId = entityReferenceResolver.resolveWarehouseId(context, warehouseCode);
        return itemRepo.searchItemWarehouseNoPage(context.getCompanyId(), warehouseId, search.getKeyword());
    }

    /*@Transactional(readOnly = true)
    public Page<CostItemResponse> getItemStatistic(RequestContext context, String warehouseCode, CostItemSearch search, Pageable pageable) {
        ItemWarehouseResponse itemWarehouse = itemWarehouseRepo.getItemWareHouseBy(context.getCompanyId(), warehouseCode, search.getItemCode()).orElse(null);
        if (ObjectUtils.isEmpty(itemWarehouse)) {
            return new PageImpl<>(Collections.emptyList(), pageable, 0L);
        }
        BigDecimal pickQuantity = BigDecimal.ZERO;
        if (search.getTransactionId() != null) {
            pickQuantity = getLotTransactionService().getPickQuantity(context, search.getTransactionId());
        }
        BigDecimal quantity = itemWarehouse.getAvailable().multiply(pickQuantity);
        Map<String, Double> exchanges = itemExchangeService.convertToAllUnits(context, itemWarehouse.getId(), quantity, itemWarehouse.getUnit());
        List<CostItemResponse> items = CostItemResponse.of(itemWarehouse, exchanges);
        return new PageImpl<>(items, Pageable.ofSize(items.size()), items.size());
    }*/

    @Transactional(readOnly = true)
    public Page<CostItemResponse> getCostByLocation(
            RequestContext context, String locationCode,
            CostItemSearch search, Pageable pageable
    ) {
        ItemDTO item = mdCatalog.itemsByCodes(context, Set.of(search.getItemCode())).get(search.getItemCode());
        WarehouseLocationDTO location =
                mdCatalog.physicalLocationsByCodes(context, Set.of(locationCode)).get(locationCode);
        ItemWarehouseDTO itemWarehouse = null;
        if (item != null && location != null) {
            ItemWarehouseResponse raw = itemWarehouseRepo.findAggregateByItemAndLocationId(
                    context.getCompanyId(), item.getId(), location.getId()).orElse(null);
            if (raw != null) {
                itemWarehouse = MapperUtils.copy(raw, new ItemWarehouseDTO());
                mdCatalog.enrichCatalogRows(context, List.of(itemWarehouse));
                itemWarehouse.setCode(item.getCode());
                itemWarehouse.setName(item.getName());
                itemWarehouse.setUnit(item.getUnit());
            }
        }

        if (ObjectUtils.isEmpty(itemWarehouse)) {
            return new PageImpl<>(Collections.emptyList(), pageable, 0L);
        }
        BigDecimal pickQuantity = BigDecimal.ZERO;
        if (search.getTransactionId() != null) {
            pickQuantity = getLotTransactionService().getPickQuantity(context, search.getTransactionId());
        }
        BigDecimal quantity = itemWarehouse.getAvailable().add(pickQuantity);
        Map<String, BigDecimal> exchanges =
                itemExchangeService.convertToAllUnits(context, itemWarehouse.getItemCode(), quantity,
                        itemWarehouse.getUnit());
        List<CostItemResponse> items = CostItemResponse.of(itemWarehouse, exchanges);
        return new PageImpl<>(items, Pageable.ofSize(items.size()), items.size());
    }

    @Transactional(readOnly = true)
    public List<ItemStockUnitsResponse> getItemWithInfoExchanges(
            RequestContext context,
            ItemSearch search
    ) {
        try (Stream<ItemSuggestResponse> stream =
                     itemRepo.getItemWithInfoExchanges(
                             context.getCompanyId(), search.getItemIds())) {
            return stream.map(ItemStockUnitsResponse::from).toList();
        }
    }

    // =============== Code Generation ===============

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateItemCode(RequestContext context, ItemRequest request) {
        try {
            // Create CategoryInfo with proper fallbacks
            CategoryInfo categoryInfo = categoryInfoService.createCategoryInfo(context, request);
            // Create dynamic key from category info
            // String dynamicKey = categoryInfo.createDynamicKey();
            // Create parameters for pattern replacement
            Map<String, Object> params = categoryInfo.createPatternParams();
            Category category = categoryService.findById(context, request.getGoodsGroupId());
            if (category == null || StringUtils.isBlank(category.getPrefix())) {
                throw new BusinessException("Cannot found prefix");
            }
            params.put("PREFIX", category.getPrefix());
            params.put("prefix", category.getPrefix());
            // Add item-specific parameters
            // params.put("name", request.getName());
            // params.put("unit", request.getUnit());
            // Direct call to CodeGeneratorService
            return supportService.generateCode(context, ApplicationConstants.EntityType.item, null, params);
            // return codeGeneratorService.generateCode(context, "Item", dynamicKey, params);
        } catch (Exception e) {
            log.error("Failed to generate item code for: {}", request.getName(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }

    public String generateItemCode(RequestContext context, Item item, Map<Long, CategoryDetailsDTO> categoryMap) {
        try {
            CategoryInfo categoryInfo = categoryInfoService.buildCategoryInfo(item, categoryMap);
            Map<String, Object> params = categoryInfo.createPatternParams();
            return supportService.generateCode(context, ApplicationConstants.EntityType.item, null, params);
        } catch (Exception e) {
            log.error("---> Failed to generate item code for: {}", item.getName(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }

    /**
     * Generate codes for batch of items using CategoryInfo for clear handling
     */
    /*public void generateItemCodes(RequestContext context, Map<Long, CategoryDetailsDTO> categoryMap, List<ItemRequest> items,
                                  Map<String, Object> globalParams) {
        if (items == null || items.isEmpty()) {
            return;
        }

        try {
            // Group items by CategoryInfo dynamic key
            Map<String, List<ItemWithCategoryInfo<?>>> itemsByDynamicKey = categoryInfoService.groupItemsByCategoryInfo(items, categoryMap);
            // Generate codes for each group
            itemsByDynamicKey.forEach((dynamicKey, groupItems) -> {
                generateCodesForCategoryGroup(context, "Item", dynamicKey, groupItems);
            });

            log.info("Generated {} item codes in {} category groups", items.size(), itemsByDynamicKey.size());

        } catch (Exception e) {
            log.error("Failed to generate batch item codes", e);
            throw new RuntimeException("Failed to generate batch item codes: " + e.getMessage(), e);
        }
    }*/

    /**
     * Generate codes for a group of items with same CategoryInfo
     */
    /*private void generateCodesForCategoryGroup(RequestContext context, String entity, String dynamicKey,
                                               List<ItemWithCategoryInfo<?>> groupItems) {

        // Generate codes for this group using direct CodeGeneratorService call
        CodeGenerator baseGenerator = codeGeneratorService.getOrCreateBaseGenerator(context, entity);
        List<String> codes = codeGeneratorService.generateCodes(context, baseGenerator, dynamicKey, groupItems, new HashMap<>());
        for (int i = 0; i < groupItems.size() && i < codes.size(); i++) {
            ItemWithCategoryInfo<ItemRequest> itemWithCategoryInfo = (ItemWithCategoryInfo<ItemRequest>) groupItems.get(i);
            itemWithCategoryInfo.getItem().setCode(itemWithCategoryInfo.getCode());
        }
    }*/

    /**
     * Import Item trong một transaction: nạp/khóa trước, validate và tạo thay đổi
     * trong bộ nhớ, rồi ghi Item/quy đổi/thuộc tính/lịch sử HSD ở cuối.
     * Event chỉ phát sau commit, dùng dữ liệu thuộc tính đã nạp của batch.
     */
    @Transactional
    @Deprecated(forRemoval = true)
    public Map<String, Object> importItems(RequestContext context, boolean update, boolean autoCode,
                                           List<ItemRequest> items) {
        if (ObjectUtils.isEmpty(items)) {
            return Map.of();
        }

        List<Item> insertList = new ArrayList<>();
        List<Item> updateList = new ArrayList<>();
        Map<Long, BigDecimal> oldStandardCosts = new HashMap<>();
        List<ItemExpiryPolicyHistory> expiryHistories = new ArrayList<>();
        Map<Long, Object> codeErrors = normalizeImportItemCodes(items);
        if (!codeErrors.isEmpty()) {
            return importErrors(codeErrors);
        }

        // Preload Data
        Set<Long> categoryIds = new HashSet<>();
        Set<String> attributeCodes = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();

        for (ItemRequest item : items) {
            if (ObjectUtils.isNotEmpty(item.getGoodsTypeId())) {
                categoryIds.add(item.getGoodsTypeId());
            }
            if (ObjectUtils.isNotEmpty(item.getGoodsGroupId())) {
                categoryIds.add(item.getGoodsGroupId());
            }
            if (ObjectUtils.isNotEmpty(item.getGoodsOriginId())) {
                categoryIds.add(item.getGoodsOriginId());
            }
            if (ObjectUtils.isNotEmpty(item.getCode())) {
                itemCodes.add(item.getCode());
            }

            if (ObjectUtils.isNotEmpty(item.getAttributes())) {
                for (ItemAttributeRequest attr : item.getAttributes()) {
                    if (ObjectUtils.isNotEmpty(attr.getCode())) {
                        attributeCodes.add(attr.getCode());
                    }
                }
            }
        }

        // Danh muc tim qua Ids
        Map<Long, CategoryDetailsDTO> categoryMap = categoryService.loadMdCategoriesByIds(context, categoryIds)
                .stream().collect(Collectors.toMap(CategoryDetailsDTO::getId, Function.identity()));

        // Danh muc tim qua Codes
        Map<String, CategoryDetailsDTO> attributeCategoryMap =
                categoryService.loadMdCategoriesByTypeAndCodes(
                        context, ApplicationConstants.CategoryType.attribute.name(), attributeCodes
                );

        Map<String, UnitInfo> unitMap = unitSharedService.getUnitByCompany(context.getCompanyId());

        Map<String, Item> existItems;
        if (itemCodes.isEmpty()) {
            existItems = new HashMap<>();
        } else {
            List<ItemLockIdentity> identities = itemRepo.findLockIdentityByCompanyIdAndCodeIn(
                    context.getCompanyId(), itemCodes);
            acquireItemMutationLocks(context, identities, itemCodes);
            existItems = itemRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), itemCodes)
                    .stream()
                    .collect(Collectors.toMap(
                            Item::getCode, Function.identity(), (existing, replacement) -> existing));
        }

        Map<String, List<ItemExchange>> existExchangesMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(itemCodes)) {
            Map<Long, String> itemCodeById = existItems.values().stream()
                    .collect(Collectors.toMap(Item::getId, Item::getCode));
            try (Stream<ItemExchange> stream = exchangeRepo.findByCompanyIdAndItemIdIn(
                    context.getCompanyId(), itemCodeById.keySet())) {
                existExchangesMap = stream.collect(Collectors.groupingBy(
                        exchange -> itemCodeById.get(exchange.getItemId())));
            }
        }

        // Đọc thuộc tính sau khóa Item, tránh dựng event từ snapshot cũ khi import đồng thời.
        Map<Long, List<ItemAttribute>> existAttrMap = new HashMap<>();
        if (update && !itemCodes.isEmpty()) {
            try (Stream<ItemAttribute> rows = itemAttributeRepo.findByItemCodes(context.getCompanyId(), itemCodes)) {
                existAttrMap = rows.collect(Collectors.groupingBy(ItemAttribute::getItemId));
            }
        }

        // Validate
        Map<Long, Object> errors = validateItems(
                context, update, autoCode,
                items, existItems, categoryMap,
                attributeCategoryMap, unitMap
        );

        if (ObjectUtils.isNotEmpty(errors)) {
            return importErrors(errors);
        }

        // Sinh mã giữ nguyên pattern MD, dùng danh mục đã preload thay vì query lại từng dòng.
        Set<String> generatedCodes = new HashSet<>();
        for (ItemRequest request : items) {
            if (StringUtils.isBlank(request.getCode()) && autoCode) {
                CategoryInfo info = categoryInfoService.buildCategoryInfo(Item.builder()
                        .goodsTypeId(request.getGoodsTypeId()).goodsGroupId(request.getGoodsGroupId())
                        .goodsOriginId(request.getGoodsOriginId()).build(), categoryMap);
                CategoryDetailsDTO group = categoryMap.get(request.getGoodsGroupId());
                String prefix = group == null || group.getInfo() == null ? null : group.getInfo().getPrefix();
                if (StringUtils.isBlank(prefix)) {
                    throw new BusinessException("Cannot found prefix");
                }
                Map<String, Object> params = info.createPatternParams();
                params.put("PREFIX", prefix);
                params.put("prefix", prefix);
                request.setCode(CodeValidator.validateAndNormalize(supportService.generateCode(
                        context, ApplicationConstants.EntityType.item, null, params)));
                CodeValidator.validateCatalogCode(request.getCode(), null);
                generatedCodes.add(request.getCode());
            }
        }
        errors = normalizeImportItemCodes(items);
        if (!errors.isEmpty()) {
            return importErrors(errors);
        }
        if (!generatedCodes.isEmpty()) {
            // Khóa cả tập mã trước lần đọc kiểm tra trùng; không khóa/query theo từng Item.
            acquireItemMutationLocks(context, List.of(), generatedCodes);
            List<Item> collisions = itemRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), generatedCodes);
            if (!collisions.isEmpty()) {
                Set<String> collisionCodes = collisions.stream().map(Item::getCode).collect(Collectors.toSet());
                for (ItemRequest request : items) {
                    if (collisionCodes.contains(request.getCode())) {
                        errors.put(request.getId(), Map.of("code", getMessage(ValidationCode.item_code_exists)));
                    }
                }
                return importErrors(errors);
            }
        }

        List<ItemAttribute> attributeList = new ArrayList<>();
        List<ItemExchange> exchangeList = new ArrayList<>();
        Map<Long, String> previousBaseUnits = new HashMap<>();
        Map<Long, List<ItemExchangeRequest>> changedBaseRules = new HashMap<>();

        Set<Long> restoredExpiryHistories = expiryPolicy.restoreMissingVersions(context, existItems.values());
        for (ItemRequest req : items) {
            String code = req.getCode();

            String errorMsg = CodeValidator.isValidCatalogCode(code,
                    update && existItems.containsKey(code) ? existItems.get(code).getCode() : null)
                    ? null : getMessage(ValidationCode.invalid_catalog_code);

            if (ObjectUtils.isNotEmpty(errorMsg)) {
                errors.put(req.getId(), Map.of("code", errorMsg));
                continue;
            }

            // clean + normalize
            code = TextSanitizer.clean(code);
            req.setCode(code);

            Item item = existItems.get(code);
            boolean baseUnitChanged = item != null
                    && !Objects.equals(CodeValidator.normalizeUnit(item.getUnit()), req.getUnit());
            if (baseUnitChanged) {
                previousBaseUnits.put(item.getId(), item.getUnit());
                // Planner kiểm graph/serial trước setItemExchange; chuẩn hóa cờ trước khi gọi,
                // chưa thêm identity để giữ đúng nhánh đổi tên đơn vị gốc của planner.
                normalizeItemExchangePolicies(req.getExchanges(), Boolean.TRUE.equals(req.getSerialRequired()));
                req.setExchanges(itemExchangeService.prepareBaseUnitChangeFromPreloadedUnits(
                        context, item, req.getUnit(), Boolean.TRUE.equals(req.getSerialRequired()),
                        req.getExchanges(), unitMap.keySet()));
                changedBaseRules.put(item.getId(), req.getExchanges());
            }
            setItemExchange(req);
            itemExchangeService.normalizeAndValidateRequests(
                    req.getExchanges(), Boolean.TRUE.equals(req.getSerialRequired()));

            if (ObjectUtils.isNotEmpty(item)) {
                oldStandardCosts.put(item.getId(), item.getStandardCost());
                boolean expiryChanged = expiryPolicy.apply(item, req, false);
                item.update(context, req);
                if (expiryChanged || restoredExpiryHistories.contains(item.getId())) {
                    expiryHistories.add(expiryPolicy.snapshot(context, item, "IMPORT"));
                }
                updateList.add(item);
            } else {
                item = Item.of(context, req);
                expiryPolicy.apply(item, req, true);
                expiryHistories.add(expiryPolicy.snapshot(context, item, "IMPORT"));
                item.setDescription("IMPORT FROM FUNCTION");
                insertList.add(item);
            }

            // Build attributes
            Map<Long, Map<String, String>> attrErrors = new HashMap<>();
            Map<String, List<Object>> groupedAttrs =
                    processAndValidateAttributes(req, attributeCategoryMap, attrErrors);

            if (ObjectUtils.isNotEmpty(attrErrors)) {
                errors.putAll(attrErrors);
            }

            if (ObjectUtils.isNotEmpty(errors)) {
                return importErrors(errors);
            }

            // Xu ly attributes cho item
            processItemAttributes(
                    context, item, groupedAttrs, existAttrMap,
                    attributeCategoryMap, update, attributeList
            );

            // Xu ly ItemExchange cho item
            if (!baseUnitChanged && ObjectUtils.isNotEmpty(req.getExchanges())) {
                List<ItemExchange> currentExchanges = existExchangesMap.getOrDefault(code, Collections.emptyList());
                mergeImportedExchanges(context, item, req.getExchanges(), currentExchanges, exchangeList);
            }
        }

        // Update Data
        if (ObjectUtils.isNotEmpty(updateList)) {
            List<Item> savedItems = itemRepo.saveAll(updateList);
            queueCatalogSync(context, updateList.stream().map(Item::getId).collect(Collectors.toSet()));
            // Đổi gốc là replace toàn bộ cấu hình đã validate, không merge theo
            // từng cạnh: merge sẽ giữ các cạnh cũ bị loại bỏ trong payload mới.
            List<Item> changedBaseItems = savedItems.stream()
                    .filter(item -> changedBaseRules.containsKey(item.getId())).toList();
            if (!changedBaseItems.isEmpty()) {
                itemExchangeService.replaceAfterBaseUnitChanges(context, changedBaseItems,
                        previousBaseUnits, changedBaseRules, ItemExchangeHistorySource.ITEM_IMPORT);
            }
            saveStandardCostHistories(context, savedItems, oldStandardCosts,
                    ItemStandardCostHistory.Source.IMPORT_UPDATE);
        }
        // Insert Data
        if (ObjectUtils.isNotEmpty(insertList)) {
            List<Item> savedItems = itemRepo.saveAll(insertList);
            queueCatalogSync(context, insertList.stream().map(Item::getId).collect(Collectors.toSet()));
            saveStandardCostHistories(context, savedItems, Map.of(), ItemStandardCostHistory.Source.IMPORT_CREATE);
        }

        // Insert/Update ItemExchange
        if (ObjectUtils.isNotEmpty(exchangeList)) {
            List<ItemExchange> savedExchanges = exchangeRepo.saveAll(exchangeList);
            itemExchangeService.recordHistory(
                    context, savedExchanges, ItemExchangeHistorySource.ITEM_IMPORT);
        }
        itemExchangeService.ensureBaseExchanges(
                context,
                Stream.concat(insertList.stream(), updateList.stream()).toList(),
                ItemExchangeHistorySource.ITEM_IMPORT);
        // Insert/Update ItemAttribute
        if (ObjectUtils.isNotEmpty(attributeList)) {
            itemAttributeRepo.saveAll(attributeList);
        }

        expiryPolicy.recordAll(expiryHistories);
        Map<Long, Map<Long, ItemAttribute>> attributesByItem = new HashMap<>();
        Stream.concat(existAttrMap.values().stream().flatMap(List::stream), attributeList.stream())
                .forEach(attribute -> attributesByItem.computeIfAbsent(attribute.getItemId(),
                                key -> new LinkedHashMap<>())
                        .put(attribute.getId(), attribute));
        registerAfterCommit(context, insertList, updateList, attributesByItem);

        return Map.of();
    }

    /**
     * Import trả lỗi theo dòng thay vì ném exception. Các Item đã preload là
     * managed entity, nên chỉ trả Map lỗi vẫn có thể khiến Hibernate flush các
     * dòng đã sửa trước đó. Đánh dấu rollback để Item và quy đổi cùng nguyên tử.
     */
    private Map<String, Object> importErrors(Map<Long, Object> errors) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        return Map.of("errors", errors);
    }

    /**
     * Chuẩn hóa mã trước preload/lock và chặn trùng trong file, tránh ghi hai version cho cùng Item.
     */
    private Map<Long, Object> normalizeImportItemCodes(List<ItemRequest> items) {
        Map<Long, Object> errors = new HashMap<>();
        Map<String, Long> firstRows = new HashMap<>();
        for (ItemRequest request : items) {
            if (request == null) {
                throw new BusinessException(ValidationCode.invalid_request);
            }
            if (StringUtils.isBlank(request.getCode())) {
                continue;
            }
            String error = CodeValidator.checkValidate(request.getCode());
            if (error != null) {
                errors.put(request.getId(), Map.of("code", error));
                continue;
            }
            String code = TextSanitizer.clean(CodeValidator.normalizeCode(request.getCode()));
            request.setCode(code);
            if (firstRows.containsKey(code)) {
                Map<String, String> duplicate = Map.of("code", getMessage(ValidationCode.item_code_exists));
                errors.put(firstRows.get(code), duplicate);
                errors.put(request.getId(), duplicate);
            } else {
                firstRows.put(code, request.getId());
            }
        }
        return errors;
    }

    /**
     * Doi chieu quy doi cua mot dong import voi du lieu da nap san cua Item.
     * Khong truy van repository tai day de tranh truy van theo tung dong.
     */
    void mergeImportedExchanges(
            RequestContext context,
            Item item,
            List<ItemExchangeRequest> requests,
            List<ItemExchange> currentExchanges,
            List<ItemExchange> changes
    ) {
        Map<String, ItemExchange> currentByKey = new HashMap<>();
        for (ItemExchange exchange : currentExchanges) {
            String key = importedExchangeKey(exchange.getFromUnit(), exchange.getToUnit());
            if (currentByKey.putIfAbsent(key, exchange) != null) {
                throw new BusinessException(
                        ValidationCode.item_exchange_persisted_duplicate, key);
            }
        }

        Set<String> requestKeys = new HashSet<>();
        for (ItemExchangeRequest request : requests) {
            String key = importedExchangeKey(request.getFromUnit(), request.getToUnit());
            if (!requestKeys.add(key)) {
                throw new BusinessException(ValidationCode.item_exchange_duplicate, key);
            }

            ItemExchange exchange = currentByKey.get(key);
            if (exchange == null) {
                changes.add(ItemExchange.of(context, item, request));
                continue;
            }

            boolean changed = exchange.getRate() == null
                    || exchange.getRate().compareTo(request.getRate()) != 0
                    || !Objects.equals(Boolean.TRUE.equals(exchange.getWholeQuantityOnly()),
                    Boolean.TRUE.equals(request.getWholeQuantityOnly()))
                    || !Objects.equals(exchange.getStatus(), ApplicationConstants.ENTITY_ACTIVE)
                    || (Boolean.TRUE.equals(request.getLock()) && !Boolean.TRUE.equals(exchange.getLock()));
            if (!changed) {
                continue;
            }

            exchange.updateFrom(context, request);
            exchange.setStatus(ApplicationConstants.ENTITY_ACTIVE);
            if (Boolean.TRUE.equals(request.getLock())) {
                exchange.setLock(true);
            }
            changes.add(exchange);
        }
    }

    private String importedExchangeKey(String fromUnit, String toUnit) {
        return CodeValidator.validateAndNormalizeUnit(fromUnit)
                + "->" + CodeValidator.validateAndNormalizeUnit(toUnit);
    }

    private void registerAfterCommit(
            RequestContext context,
            List<Item> insertList,
            List<Item> updateList,
            Map<Long, Map<Long, ItemAttribute>> attributesByItem
    ) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        List<CommonSyncErrorLog> failures = new ArrayList<>();
                        if (ObjectUtils.isNotEmpty(insertList)) {
                            insertList.forEach(i ->
                                    sendItemEvent(context, i, ApplicationConstants.CMD_CREATE,
                                            new ArrayList<>(
                                                    attributesByItem.getOrDefault(i.getId(), Map.of()).values()),
                                            failures)
                            );
                        }

                        if (ObjectUtils.isNotEmpty(updateList)) {

                            updateList.forEach(i ->
                                    sendItemEvent(context, i, ApplicationConstants.CMD_UPDATE,
                                            new ArrayList<>(
                                                    attributesByItem.getOrDefault(i.getId(), Map.of()).values()),
                                            failures)
                            );
                        }
                        if (!failures.isEmpty()) {
                            commonSyncErrorLogRepo.saveAll(failures);
                        }
                    }
                }
        );
    }

    public Map<Long, Object> validateItems(
            RequestContext context,
            boolean update,
            boolean autoCode,
            List<ItemRequest> items,
            Map<String, Item> existItems,
            Map<Long, CategoryDetailsDTO> categoryMap,
            Map<String, CategoryDetailsDTO> attributeCategoryMap,
            Map<String, UnitInfo> unitMap
    ) {
        Map<Long, Object> errors = new HashMap<>();
        Map<Long, Map<String, Object>> errorsByRow = new LinkedHashMap<>();
        List<ItemMutationPolicy.Change> changes = new ArrayList<>();

        for (ItemRequest item : items) {
            Map<String, Object> error = validateItem(
                    context, update, autoCode, item,
                    existItems, categoryMap,
                    attributeCategoryMap,
                    unitMap
            );
            errorsByRow.put(item.getId(), error);
            Item existingItem = existItems.get(StringUtils.trimToNull(item.getCode()));
            if (update && existingItem != null) {
                changes.add(new ItemMutationPolicy.Change(existingItem,
                        error.containsKey("unit") ? null : item.getUnit(),
                        error.containsKey("pricingMethod") ? null : item.getPricingMethod(),
                        item.getStatus() == null ? ApplicationConstants.ENTITY_INACTIVE : item.getStatus()));
            }
        }
        // Toàn bộ check DB/PO nằm ngoài loop validate từng dòng.
        Map<Long, Map<String, String>> usageErrors = itemMutationPolicy.checkChangesBatch(context, changes);
        for (ItemRequest item : items) {
            Map<String, Object> error = errorsByRow.get(item.getId());
            Item existingItem = existItems.get(StringUtils.trimToNull(item.getCode()));
            if (existingItem != null) {
                usageErrors.getOrDefault(existingItem.getId(), Map.of()).forEach(error::putIfAbsent);
            }
            if (!error.isEmpty()) {
                errors.put(item.getId(), error);
            }
        }
        return errors;
    }

    private Map<String, Object> validateItem(
            RequestContext context,
            boolean update,
            boolean autoCode,
            ItemRequest item,
            Map<String, Item> existItems,
            Map<Long, CategoryDetailsDTO> categoryMap,
            Map<String, CategoryDetailsDTO> attributeCategoryMap,
            Map<String, UnitInfo> unitMap
    ) {
        Map<String, Object> error = new HashMap<>();

        validateBasic(item, update, autoCode, existItems, error);

        validateCategory(item, categoryMap, error);

        String code = StringUtils.trimToNull(item.getCode());
        Item existingItem = code == null ? null : existItems.get(code);
        try {
            Item candidate = existingItem == null ? new Item()
                    : MapperUtils.copy(existingItem, new Item());
            expiryPolicy.apply(candidate, item, existingItem == null);
        } catch (BusinessException exception) {
            error.put("expiryManaged", exception.getMessage());
        }
        if (update && existingItem != null && item.getPricingMethod() == null) {
            item.setPricingMethod(existingItem.getPricingMethod());
        }
        validateBusiness(item, error);
        validateUnit(item, unitMap, error);

        return error;
    }

    private void validateBasic(
            ItemRequest item,
            boolean update,
            boolean autoCode,
            Map<String, Item> existItems,
            Map<String, Object> error
    ) {
        String code = StringUtils.trimToNull(item.getCode());

        if (!autoCode && code == null) {
            error.put("code", getMessage(ValidationCode.item_validate_required_code));
        }

        if (code != null && !CodeValidator.isValidCatalogCode(code,
                update && existItems.containsKey(code) ? existItems.get(code).getCode() : null)) {
            error.put("code", getMessage(ValidationCode.invalid_catalog_code));
        }

        if (!update && code != null && existItems.containsKey(code)) {
            error.put("code", getMessage(ValidationCode.item_code_exists));
        }

        String name = item.getName();
        if (ObjectUtils.isEmpty(name)) {
            error.put("name", getMessage(ValidationCode.item_validate_required_name));
        } else {
            name = TextSanitizer.clean(name);
            item.setName(name);
        }
    }

    private void validateCategory(
            ItemRequest item,
            Map<Long, CategoryDetailsDTO> categoryMap,
            Map<String, Object> error
    ) {
        validateRequiredCategory(error, item.getGoodsGroupId(), "goodsGroup",
                ValidationCode.item_validate_required_group,
                ValidationCode.item_validate_not_found_group,
                categoryMap);

        validateRequiredCategory(error, item.getGoodsTypeId(), "goodsType",
                ValidationCode.item_validate_required_type,
                ValidationCode.item_validate_not_found_type,
                categoryMap);

        validateOptionalCategory(error, item.getGoodsOriginId(),
                "goodsOrigin", ValidationCode.item_validate_not_found_origin,
                categoryMap);

        validateOptionalCategory(error, item.getGoodsPropertyId(),
                "goodsProperty", ValidationCode.item_validate_not_found_property,
                categoryMap);
        CategoryDetailsDTO goodsType = item.getGoodsTypeId() == null ? null : categoryMap.get(item.getGoodsTypeId());
        // Loai hang lay tu danh muc, khong tin itemType gui tu client/import.
        item.setItemType(goodsType == null || goodsType.getInfo() == null ? null : goodsType.getInfo().getItemType());
        // Stock là dữ liệu suy ra từ loại hàng, không lấy mặc định/payload của từng dòng import.
        item.setStock(ApplicationConstants.ItemType.isStock(item.getItemType()));
    }

    private void validateBusiness(ItemRequest item, Map<String, Object> error) {
        String pricingMethodMessage = null;
        if (StringUtils.isBlank(item.getPricingMethod())) {
            if (!ApplicationConstants.ItemType.isNonInventory(item.getItemType())) {
                pricingMethodMessage = getMessage(ValidationCode.item_validate_required_pricing_method);
            }
        } else {
            pricingMethodMessage = CodeValidator.checkValidatePricingMethod(item.getPricingMethod());
        }
        if (pricingMethodMessage != null) {
            error.put("pricingMethod", pricingMethodMessage);
        } else {
            // Giu blank de usage guard nhan ra yeu cau xoa phuong phap hien co.
            if (!StringUtils.isBlank(item.getPricingMethod())) {
                item.setPricingMethod(CodeValidator.normalizePricingMethod(item.getPricingMethod()));
            }
        }

        if (ApplicationConstants.PricingMethod.isStandardCost(item.getPricingMethod())
                && (item.getStandardCost() == null || item.getStandardCost().compareTo(BigDecimal.ZERO) <= 0)) {
            error.put("standardCost", getMessage(ValidationCode.item_validate_required_standard_cost));
        }

        if (item.getMinOnHand() != null
                && item.getMaxOnHand() != null
                && item.getMinOnHand() > item.getMaxOnHand()) {
            error.put("minOnHand", getMessage(ValidationCode.item_validate_equals_min_max_on_hand));
        }

        if (!Boolean.TRUE.equals(item.getSerialRequired())
                && Boolean.TRUE.equals(item.getSerialSupplierRequired())) {
            error.put("serialSupplierRequired",
                    getMessage(ValidationCode.item_validate_serial_supplier_requires_serial));
        }
    }

    private void validateUnit(
            ItemRequest item,
            Map<String, UnitInfo> unitMap,
            Map<String, Object> error
    ) {
        String unit = StringUtils.trimToNull(item.getUnit());

        if (unit == null) {
            error.put("unit", getMessage(ValidationCode.item_validate_required_unit));
            return;
        }
        String formatError = CodeValidator.checkValidateUnit(unit);
        if (formatError != null) {
            error.put("unit", formatError);
            return;
        }
        String normalizedUnit = CodeValidator.normalizeUnit(unit);
        item.setUnit(normalizedUnit);
        if (!unitMap.containsKey(normalizedUnit)) {
            error.put("unit", getMessage(ValidationCode.item_validate_not_found_unit));
        }
        if (item.getExchanges() != null) {
            item.getExchanges().stream()
                    .flatMap(exchange -> Stream.of(exchange.getFromUnit(), exchange.getToUnit()))
                    .map(CodeValidator::validateAndNormalizeUnit)
                    .filter(exchangeUnit -> !unitMap.containsKey(exchangeUnit))
                    .findFirst()
                    .ifPresent(exchangeUnit -> error.put(
                            "exchanges",
                            getMessage(ValidationCode.item_validate_not_found_unit, exchangeUnit)));
        }
    }

    private void validateKnownUnits(RequestContext context, ItemRequest request) {
        Map<String, UnitInfo> unitMap = Optional.ofNullable(
                        unitSharedService.getUnitByCompany(context.getCompanyId()))
                .orElseGet(Map::of);
        Set<String> knownUnits = unitMap
                .keySet()
                .stream()
                .map(CodeValidator::normalizeUnit)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        String baseUnit = CodeValidator.validateAndNormalizeUnit(request.getUnit());
        if (!knownUnits.contains(baseUnit)) {
            throw new BusinessException(ValidationCode.item_validate_not_found_unit, baseUnit);
        }
        if (request.getExchanges() == null) {
            return;
        }
        request.getExchanges().stream()
                .flatMap(exchange -> Stream.of(exchange.getFromUnit(), exchange.getToUnit()))
                .map(CodeValidator::validateAndNormalizeUnit)
                .filter(unit -> !knownUnits.contains(unit))
                .findFirst()
                .ifPresent(unit -> {
                    throw new BusinessException(ValidationCode.item_validate_not_found_unit, unit);
                });
    }

    private void validateKnownUnit(RequestContext context, String unit) {
        String normalized = CodeValidator.validateAndNormalizeUnit(unit);
        Map<String, UnitInfo> unitMap = Optional.ofNullable(
                        unitSharedService.getUnitByCompany(context.getCompanyId()))
                .orElseGet(Map::of);
        boolean exists = unitMap
                .keySet()
                .stream()
                .map(CodeValidator::normalizeUnit)
                .anyMatch(normalized::equals);
        if (!exists) {
            throw new BusinessException(ValidationCode.item_validate_not_found_unit, normalized);
        }
    }

    private void validateRequiredCategory(
            Map<String, Object> error,
            Long id,
            String field,
            ValidationCode required,
            ValidationCode notFound,
            Map<Long, CategoryDetailsDTO> categoryMap
    ) {
        if (id == null) {
            error.put(field, getMessage(required));
        } else if (!categoryMap.containsKey(id)) {
            error.put(field, getMessage(notFound));
        }
    }

    private void validateOptionalCategory(
            Map<String, Object> error,
            Long id,
            String field,
            ValidationCode notFound,
            Map<Long, CategoryDetailsDTO> categoryMap
    ) {
        if (id != null && !categoryMap.containsKey(id)) {
            error.put(field, getMessage(notFound));
        }
    }

    private Map<String, List<Object>> processAndValidateAttributes(
            ItemRequest item,
            Map<String, CategoryDetailsDTO> attributeCategoryMap,
            Map<Long, Map<String, String>> attrErrors
    ) {
        Map<String, List<Object>> groupedAttrs = new HashMap<>();
        if (ObjectUtils.isEmpty(item.getAttributes())) {
            return groupedAttrs;
        }

        for (ItemAttributeRequest attr : item.getAttributes()) {
            Long attrId = attr.getId();
            if (attrId == null) {
                attrId = SnowflakeId.getInstance().nextId();
                attr.setId(attrId);
            }

            // Validate code
            String code = StringUtils.trimToNull(attr.getCode());
            if (code == null) {
                addAttrError(attrErrors, attrId, "attributeCode",
                        getMessage(ValidationCode.item_validate_required_attribute));
                continue;
            }

            CategoryDetailsDTO category = attributeCategoryMap.get(code);
            if (category == null) {
                addAttrError(attrErrors, attrId, "attributeCode",
                        getMessage(ValidationCode.item_validate_not_found_attribute));
                continue;
            }

            // Validate value
            String rawValue = StringUtils.trimToNull(attr.getValue());
            if (rawValue == null) {
                continue;
            }

            String dataType = getDataType(category);
            String[] parts = rawValue.split(ApplicationConstants.Symbol.SEMICOLON.getValue());

            List<Object> values = new ArrayList<>();

            for (String part : parts) {
                if (part == null) {
                    continue;
                }

                String v = part.trim();
                if (v.isEmpty()) {
                    continue;
                }

                try {
                    if (ApplicationConstants.DataType.NUMBER.name().equalsIgnoreCase(dataType)) {
                        values.add(new BigDecimal(v));
                    } else {
                        values.add(v);
                    }
                } catch (Exception e) {
                    addAttrError(attrErrors, attrId, "attributeValue",
                            getMessage(ValidationCode.invalid_data_type, dataType));
                }
            }

            if (!values.isEmpty()) {
                groupedAttrs.put(code, values);
            }
        }

        return groupedAttrs;
    }

    private void processItemAttributes(
            RequestContext context,
            Item item,
            Map<String, List<Object>> groupedAttrs,
            Map<Long, List<ItemAttribute>> existAttrMap,
            Map<String, CategoryDetailsDTO> attributeCategoryMap,
            boolean update,
            List<ItemAttribute> attributeList
    ) {
        List<ItemAttribute> existingAttrs = existAttrMap.getOrDefault(item.getId(), Collections.emptyList());

        Map<String, ItemAttribute> existAttrByCode = new HashMap<>();
        for (ItemAttribute attr : existingAttrs) {
            if (attr.getCode() != null) {
                existAttrByCode.put(attr.getCode().toUpperCase(), attr);
            }
        }

        for (Map.Entry<String, List<Object>> entry : groupedAttrs.entrySet()) {
            String code = entry.getKey();
            List<Object> values = entry.getValue();

            CategoryDetailsDTO category = attributeCategoryMap.get(code);
            String dataType = getDataType(category);

            ItemAttribute existAttr = existAttrByCode.get(code);

            // Update va merge
            if (update && existAttr != null) {

                List<Object> oldValues = Optional.ofNullable(existAttr.getValues())
                        .orElse(new ArrayList<>());

                Set<Object> merged = new LinkedHashSet<>();

                // old
                for (Object v : oldValues) {
                    merged.add(normalizeValue(v, dataType));
                }

                // new
                for (Object v : values) {
                    merged.add(normalizeValue(v, dataType));
                }

                existAttr.setValues(new ArrayList<>(merged));
                existAttr.setDataType(ConditionConstants.DataType.valueOf(dataType));
                existAttr.setModifiedDate(context.getRequestTime());
                existAttr.setUpdateBy(context.getRequester());

                attributeList.add(existAttr);
            } else {
                // Insert moi
                attributeList.add(ItemAttribute.builder()
                        .id(SnowflakeId.getInstance().nextId())
                        .itemId(item.getId())
                        .code(code)
                        .name(category.getName())
                        .dataType(ConditionConstants.DataType.valueOf(dataType))
                        .values(values)
                        .companyId(context.getCompanyId())
                        .createBy(context.getRequester())
                        .createDate(context.getRequestTime())
                        .updateBy(context.getRequester())
                        .modifiedDate(context.getRequestTime())
                        .status(ApplicationConstants.STATUS_ACTIVE)
                        .build());
            }
        }
    }

    private Object normalizeValue(Object value, String dataType) {
        if (value == null) {
            return null;
        }

        if (ApplicationConstants.DataType.NUMBER.name().equalsIgnoreCase(dataType)) {
            return new BigDecimal(value.toString());
        }

        return value.toString().trim();
    }

    private String getDataType(CategoryDetailsDTO category) {
        if (category.getProps() == null) {
            return ApplicationConstants.DataType.STRING.name();
        }
        Object dt = category.getProps().get("dataType");
        return dt == null ? ApplicationConstants.DataType.STRING.name() : dt.toString();
    }

    private void addAttrError(
            Map<Long, Map<String, String>> attrErrors,
            Long attrId,
            String field,
            String message
    ) {
        attrErrors
                .computeIfAbsent(attrId, k -> new HashMap<>())
                .put(field, message);
    }

    private String getMessage(ValidationCode code, Object... args) {
        return MessageContext.getMessage(code.getMsg(), args);
    }

    private void validate(RequestContext context, ItemRequest request, Item entity) {
        // Không gửi pricingMethod nghĩa là giữ nguyên, không phải tự chuyển về phương pháp mặc định.
        if (entity != null && request.getPricingMethod() == null) {
            request.setPricingMethod(entity.getPricingMethod());
        }
        if (entity != null && request.getStandardCost() == null) {
            request.setStandardCost(entity.getStandardCost());
        }

        validateCategories(context, request);
        validateBase(request);
        validateKnownUnits(context, request);
        validateRequiredStandardCost(request.getPricingMethod(), request.getStandardCost());
        validateSerialPolicy(request.getSerialRequired(), request.getSerialSupplierRequired());

        if (ObjectUtils.isNotEmpty(entity)) {
            if (!Objects.equals(entity.getCode(), request.getCode())) {
                throw new BusinessException(ValidationCode.item_validate_not_change_code);
            }
            itemMutationPolicy.validateChanges(context, entity, request.getUnit(), request.getPricingMethod(),
                    request.getStatus() == null ? ApplicationConstants.ENTITY_INACTIVE : request.getStatus());
        }
    }

    private void validateRequiredStandardCost(String pricingMethod, BigDecimal standardCost) {
        if (ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)
                && (standardCost == null || standardCost.compareTo(BigDecimal.ZERO) <= 0)) {
            throw new BusinessException(ValidationCode.item_validate_required_standard_cost);
        }
    }

    private void validateSerialPolicy(Boolean serialRequired, Boolean serialSupplierRequired) {
        if (!Boolean.TRUE.equals(serialRequired) && Boolean.TRUE.equals(serialSupplierRequired)) {
            throw new BusinessException(ValidationCode.item_validate_serial_supplier_requires_serial);
        }
    }

    private void validateBase(ItemRequest request) {
        boolean isAsset = ApplicationConstants.ItemType.isNonInventory(request.getItemType());

        String name = request.getName();
        if (StringUtils.isEmpty(name)) {
            throw new BusinessException(ValidationCode.item_name_required);
        } else {
            name = TextSanitizer.clean(name);
            request.setName(name);
        }

        if (StringUtils.isEmpty(request.getUnit())) {
            throw new BusinessException(ValidationCode.item_unit_required);
        }
        request.setUnit(CodeValidator.validateAndNormalizeUnit(request.getUnit()));
        /*if (ObjectUtils.isEmpty(request.getAccountId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_required_account_id);
        }*/

        if (!isAsset) {
            /*if (ObjectUtils.isEmpty(request.getShelfLife())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_required_shelf_life);
            }*/
            /*if (ObjectUtils.isEmpty(request.getMinOnHand()) || request.getMinOnHand() < 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_required_min_on_hand);
            }*/
            /*if (ObjectUtils.isEmpty(request.getMaxOnHand()) || request.getMaxOnHand() < 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_required_max_on_hand);
            }*/
            if (ObjectUtils.isNotEmpty(request.getMinOnHand())
                    && ObjectUtils.isNotEmpty(request.getMaxOnHand())
                    && (request.getMinOnHand() > request.getMaxOnHand())) {
                throw new BusinessException(ValidationCode.item_validate_equals_min_max_on_hand);
            }
        }

        if (!isAsset && StringUtils.isBlank(request.getPricingMethod())) {
            throw new BusinessException(ValidationCode.item_validate_required_pricing_method);
        }
        if (!StringUtils.isBlank(request.getPricingMethod())) {
            request.setPricingMethod(
                    CodeValidator.validateAndNormalizePricingMethod(request.getPricingMethod())
            );
        }
    }

    private void validateCategories(RequestContext context, ItemRequest request) {
        request.setItemType(null);
        request.setStock(false);
        // Validate that referenced categories exist and are active
        Set<Long> categoryIds = Stream.of(
                request.getGoodsTypeId(),
                request.getGoodsGroupId(),
                request.getGoodsOriginId(),
                request.getGoodsPropertyId()
        ).filter(Objects::nonNull).collect(Collectors.toSet());

        if (ObjectUtils.isNotEmpty(categoryIds)) {
            List<CategoryDetailsDTO> categories = categoryService.loadMdCategoriesByIds(context, categoryIds);
            Map<Long, CategoryDetailsDTO> found =
                    categories.stream().collect(Collectors.toMap(CategoryDetailsDTO::getId, c -> c));
            if (found.containsKey(request.getGoodsTypeId())) {
                CategoryDetailsDTO category = found.get(request.getGoodsTypeId());
                String itemType = category.getInfo() == null ? null : category.getInfo().getItemType();
                boolean stock = ApplicationConstants.ItemType.isStock(itemType);
                request.setStock(stock);
                request.setItemType(itemType);
            }
            if (found.containsKey(request.getGoodsGroupId())) {
                CategoryDetailsDTO category = found.get(request.getGoodsGroupId());
                request.setGoodsGroupCode(category.getCode());
                CategoryInfoDTO info = category.getInfo();
                request.setAccountId(info == null ? null : info.getAccountId());
                request.setRevenueAccount(info == null ? null : info.getRevenueAccount());
                request.setCogsAccount(info == null ? null : info.getCogsAccount());
            }
            categoryIds.removeAll(found.keySet());

            if (ObjectUtils.isNotEmpty(categoryIds)) {
                log.warn("Referenced categories not found: {}", categoryIds);
                throw new BusinessException(ValidationCode.category_type_required);
            }
        }
    }

    public String validateCategories(RequestContext context, ItemSyncRequest request) {
        request.setStock(false);
        // Validate that referenced categories exist and are active
        Set<Long> categoryIds = Stream.of(
                request.getGoodsTypeId(),
                request.getGoodsGroupId()
        ).filter(Objects::nonNull).collect(Collectors.toSet());

        String itemType = null;
        if (!categoryIds.isEmpty()) {
            List<CategoryDetailsDTO> categories = categoryService.loadMdCategoriesByIds(context, categoryIds);
            Map<Long, CategoryDetailsDTO> found =
                    categories.stream().collect(Collectors.toMap(CategoryDetailsDTO::getId, c -> c));
            if (found.containsKey(request.getGoodsTypeId())) {
                CategoryDetailsDTO category = found.get(request.getGoodsTypeId());
                itemType = category.getInfo() == null ? null : category.getInfo().getItemType();
                request.setStock(ApplicationConstants.ItemType.isStock(itemType));
            }
            categoryIds.removeAll(found.keySet());
            if (!categoryIds.isEmpty()) {
                log.warn("Referenced categories not found: {}", categoryIds);
                throw new BusinessException(ValidationCode.category_type_required);
            }
        }
        return itemType;
    }

    private void checkCodeExists(RequestContext context, ItemRequest request) {
        itemRepo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode())
                .ifPresent(item -> {
                    throw new BusinessException(ValidationCode.item_code_exists);
                });
    }

    /**
     * Ghi lịch sử trong cùng transaction lưu Item; nếu lưu history lỗi thì thay đổi Item cũng rollback.
     * So sánh bằng compareTo để không sinh bản ghi giả chỉ vì khác scale (10.0 và 10.000000).
     */
    private void saveStandardCostHistory(
            RequestContext context,
            Item item,
            BigDecimal oldStandardCost,
            ItemStandardCostHistory.Source source
    ) {
        BigDecimal newStandardCost = item.getStandardCost();
        if (sameCost(oldStandardCost, newStandardCost)) {
            return;
        }
        itemStandardCostHistoryRepo.save(
                ItemStandardCostHistory.of(context, item, oldStandardCost, source));
    }

    private void saveStandardCostHistories(
            RequestContext context, Collection<Item> items,
            Map<Long, BigDecimal> oldCosts, ItemStandardCostHistory.Source source
    ) {
        List<ItemStandardCostHistory> histories = items.stream()
                .filter(item -> !sameCost(oldCosts.get(item.getId()), item.getStandardCost()))
                .map(item -> ItemStandardCostHistory.of(context, item, oldCosts.get(item.getId()), source))
                .toList();
        if (!histories.isEmpty()) {
            itemStandardCostHistoryRepo.saveAll(histories);
        }
    }

    private boolean sameCost(BigDecimal oldCost, BigDecimal newCost) {
        if (oldCost == null || newCost == null) {
            return oldCost == newCost;
        }
        return oldCost.compareTo(newCost) == 0;
    }

    @Transactional
    public void updateStockByGoodsType(RequestContext context,
                                       Category category) {
        if (ObjectUtils.isEmpty(category)) {
            return;
        }

        // Chi xu ly cho goods-type + item
        if (!"goods-type".equalsIgnoreCase(category.getType())) {
            return;
        }

        /*boolean stock = Optional.ofNullable(category.getProps())
                .map(p -> p.get("stock"))
                .filter(Boolean.class::isInstance)
                .map(Boolean.class::cast)
                .orElse(false);*/

        // Khong phai item → luon false
        boolean stock = ApplicationConstants.ItemType.isStock(category.getItemType());

        List<ItemLockIdentity> identities =
                itemRepo.findLockIdentityByCompanyIdAndGoodsTypeId(
                        context.getCompanyId(), category.getId());
        if (ObjectUtils.isEmpty(identities)) {
            return;
        }

        acquireItemMutationLocks(context, identities);
        List<Item> items;
        try (Stream<Item> stream =
                     itemRepo.findItemByGoodsTypeId(context.getCompanyId(), category.getId())) {
            items = stream.toList();
        }
        items.forEach(item -> {
            item.setStock(stock);
            item.setUpdateBy(context.getRequester());
            item.setModifiedDate(Instant.now());
        });

        if (ObjectUtils.isEmpty(items)) {
            return;
        }

        itemRepo.saveAll(items);

        queueCatalogSync(context, items.stream().map(Item::getId).collect(Collectors.toSet()));
    }


// =============== Event Publishing ===============

    /**
     * Đường Item đơn lẻ đọc thuộc tính một lần, dùng cùng publisher với import batch.
     */
    private void sendItemEvent(RequestContext context, Item item, String action) {
        if (TransactionSynchronizationManager.hasResource(CATALOG_SYNC_KEY)) {
            return;
        }

        List<CommonSyncErrorLog> failures = new ArrayList<>();
        List<ItemAttribute> attributes = List.of();
        try (Stream<ItemAttribute> rows = itemAttributeRepo.findByCompanyIdAndItemId(
                context.getCompanyId(), item.getId())) {
            attributes = rows.toList();
        } catch (Exception error) {
            log.warn("sendItemEvent: enrich attributes lỗi item {}: {}", item.getId(), error.getMessage());
            failures.add(syncError(item, action, "sendItemEvent: enrich attributes lỗi item", error));
        }
        sendItemEvent(context, item, action, attributes, failures);
        if (!failures.isEmpty()) {
            commonSyncErrorLogRepo.saveAll(failures);
        }
    }

    /**
     * Chỉ tạo payload/phát event; import truyền thuộc tính đã nạp và gom lỗi để lưu cuối batch.
     */
    private void sendItemEvent(RequestContext context, Item item, String action,
                               List<ItemAttribute> attributes, List<CommonSyncErrorLog> failures) {
        if (TransactionSynchronizationManager.hasResource(CATALOG_SYNC_KEY)) {
            return;
        }
        try {
            Map<String, Object> itemInfo = MapUtils.toMap(item);
            itemInfo.remove("itemNameXML");
            itemInfo.remove("item_name_xml");
            Map<String, Object> attrMap = new LinkedHashMap<>();
            for (ItemAttribute attribute : attributes) {
                List<Object> values = attribute.getValues();
                Object value = values == null || values.isEmpty() ? null
                        : (values.size() == 1 ? values.getFirst() : values);
                String key = attribute.getName() != null ? attribute.getName() : attribute.getCode();
                if (key != null) {
                    attrMap.put(key, value);
                }
            }
            if (!attrMap.isEmpty()) {
                itemInfo.put("attributes", attrMap);
            }
            Map<String, Object> payload = new HashMap<>();
            payload.put("item", itemInfo);
            payload.put("action", action);
            payload.put("entity", "item");
            payload.put("uid", item.getCreateBy() != null ? item.getCreateBy() : "system");
            EventRequest<Map<String, Object>> event = new EventRequest<>();
            event.setPayload(payload);
            event.setCompanyId(context.getCompanyId());
            event.setEvent("sync-entity");
            StaticContextAccessor.getBean(EventPublish.class).publish("md-service", context.getCompanyId(), event);
            log.debug("Published item event: {} for item: {}", action, item.getId());
        } catch (Exception error) {
            log.error("Failed to send item event for item: {}", item.getId(), error);
            failures.add(syncError(item, action, "Failed to send item event for item", error));
        }
    }

    private CommonSyncErrorLog syncError(Item item, String action, String description, Exception error) {
        return CommonSyncErrorLog.builder().syncType(action).referenceId(String.valueOf(item.getId()))
                .referenceCode(item.getCode()).description(description).errorMessage(error.getMessage())
                .stackTrace(getStackTrace(error)).build();
    }

    /**
     * Import giá cấu hình của Item. ItemSite và ItemSiteHistory chỉ được thay đổi bởi
     * luồng tồn kho đi qua InvTransaction, không đồng bộ trực tiếp tại đây.
     */
    @Transactional
    public void updateItemCost(RequestContext context, List<ItemCostRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }

        Map<String, BigDecimal> requestedCostByCode = new LinkedHashMap<>();
        for (ItemCostRequest request : requests) {
            if (request == null || StringUtils.isBlank(request.getItemCode())) {
                throw new BusinessException(ValidationCode.item_validate_not_found_detail, "");
            }
            String itemCode = request.getItemCode().trim().toUpperCase(Locale.ROOT);
            if (requestedCostByCode.containsKey(itemCode)) {
                throw new BusinessException(ValidationCode.item_code_exists, itemCode);
            }
            requestedCostByCode.put(itemCode, request.getStandardCost());
        }

        List<ItemLockIdentity> identities = itemRepo.findLockIdentityByCompanyIdAndCodeIn(
                context.getCompanyId(), requestedCostByCode.keySet());
        acquireItemMutationLocks(context, identities, requestedCostByCode.keySet());
        List<Item> items = itemRepo.findByCompanyIdAndCodeIn(
                context.getCompanyId(), requestedCostByCode.keySet());
        Map<String, Item> itemByCode = items.stream()
                .collect(Collectors.toMap(Item::getCode, Function.identity()));
        for (String itemCode : requestedCostByCode.keySet()) {
            if (!itemByCode.containsKey(itemCode)) {
                throw new BusinessException(ValidationCode.item_validate_not_found_detail, itemCode);
            }
        }

        List<Item> changedItems = new ArrayList<>();
        for (Item item : items) {
            BigDecimal oldStandardCost = item.getStandardCost();
            BigDecimal newStandardCost = requestedCostByCode.get(item.getCode());
            validateRequiredStandardCost(item.getPricingMethod(), newStandardCost);
            if (sameCost(oldStandardCost, newStandardCost)) {
                continue;
            }

            item.setStandardCost(newStandardCost);
            item.setUpdateBy(context.getRequester());
            item.setModifiedDate(context.getRequestTime());
            itemRepo.save(item);
            queueCatalogSync(context, Set.of(item.getId()));
            saveStandardCostHistory(
                    context,
                    item,
                    oldStandardCost,
                    ItemStandardCostHistory.Source.COST_IMPORT_UPDATE);
            changedItems.add(item);
            publisher.publishEvent(new ItemChangeEvent(this, item));
        }

        if (!changedItems.isEmpty()) {
            afterCommit(() -> {
                changedItems.forEach(item ->
                        sendItemEvent(context, item, ApplicationConstants.CMD_UPDATE));
            });
        }
    }

    /**
     * Legacy method for backward compatibility
     *
     * @deprecated Use generateItemCode instead
     */
    @Deprecated
    public String generateItemCodeWithCategories(RequestContext context, ItemRequest request) {
        log.warn("Using deprecated method generateItemCodeWithCategories, consider upgrading to new API");
        return generateItemCode(context, request);
    }

    public LotTransactionService getLotTransactionService() {
        return StaticContextAccessor.getBean(LotTransactionService.class);
    }


    public List<ItemDTO> getListBaseItem(RequestContext context, Map<String, Object> params) {
        return itemRepo.getListBaseItem(context.getCompanyId());
    }

    /**
     * Lấy item theo mã nhóm hàng hóa (goodsGroupCode, join sang Category qua goodsGroupId),
     * kèm lọc thêm theo loại hàng hóa (goodsTypeId), phương pháp tính giá (pricingMethod), đơn vị tính (unit).
     * goodsTypeId = -1, pricingMethod/unit = "#": bỏ qua filter tương ứng.
     * status = -1: lấy cả active + inactive.
     */
    @Transactional(readOnly = true)
    public Page<ItemDTO> findByGoodsGroupCode(RequestContext context, String goodsGroupCode,
                                               Long goodsTypeId, String pricingMethod, String unit,
                                               Integer status, String keyword, Pageable pageable) {
        return itemRepo.findByCompanyIdAndGoodsGroupCode(context.getCompanyId(), goodsGroupCode,
                        goodsTypeId, pricingMethod, unit, status, keyword, pageable)
                .map(Item::toItemDto);
    }

    @Transactional
    public long syncCouchDB(Long cid) {
        // return itemSyncCouchDB.streamSyncFromDatabase(() -> itemRepo.streamAllByCompanyIdForSyncCouchDB(cid), Item.class.getSimpleName(), 100);
        return 0L;
    }

    public List<Item> findByWarehouseCodeIn(RequestContext context, List<String> warehouseCodes) {
        Set<Long> warehouseIds = mdCatalog.warehousesByCodes(context, new HashSet<>(warehouseCodes)).values().stream()
                .map(WarehouseDTO::getId).collect(Collectors.toSet());
        if (warehouseIds.isEmpty()) {
            return List.of();
        }
        List<ItemWarehouse> itemWarehouses;
        try (Stream<ItemWarehouse> stream = itemWarehouseRepo.streamEntitiesByCatalogIds(context.getCompanyId(),
                Set.of(-1L), warehouseIds, Set.of(-1L), 1)) {
            itemWarehouses = stream.toList();
        }
        if (itemWarehouses.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> itemIds = itemWarehouses.stream().map(ItemWarehouse::getItemId).collect(Collectors.toSet());

        return itemRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), itemIds);
    }

    private String getStackTrace(Exception e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

}
