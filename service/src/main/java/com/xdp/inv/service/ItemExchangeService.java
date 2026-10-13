package com.xdp.inv.service;

import com.xdp.inv.dto.projection.ItemLockIdentity;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.dto.response.ItemExchangeHistoryResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.inv.repository.ItemExchangeHistoryRepo;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.service.support.ItemExchangeBidirectionalGraph;
import com.xdp.inv.service.support.ItemExchangeConversionEngine;
import com.xdp.inv.service.support.ItemExchangeGraphValidator;
import com.xdp.inv.service.support.ItemBaseUnitChangePlanner;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistorySource;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistoryAction;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.config.ItemExchangeProperties;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class ItemExchangeService {

    public static final boolean DEFAULT_WHOLE_QUANTITY_ONLY = false;

    private final ItemExchangeRepo itemExchangeRepo;
    private final ItemExchangeHistoryRepo itemExchangeHistoryRepo;
    private final ItemClient itemClient;
    private final ItemRepo itemRepo;
    private final UnitSharedService unitSharedService;
    private final RedisLockService redisLockService;

    // Cờ hai chiều chỉ có hiệu lực cho company trong nspace.item-exchange.use-companies.
    // Danh sách rỗng không bật cho toàn hệ thống; mọi điểm chuyển đổi/writer phải kiểm tra company.
    private final ItemExchangeProperties itemExchangeProperties;

    public ItemExchangeService(
            ItemExchangeRepo itemExchangeRepo,
            ItemExchangeHistoryRepo itemExchangeHistoryRepo,
            ItemClient itemClient,
            ItemRepo itemRepo,
            UnitSharedService unitSharedService,
            RedisLockService redisLockService,
            ScmProperties scmProperties
    ) {
        this.itemExchangeRepo = itemExchangeRepo;
        this.itemExchangeHistoryRepo = itemExchangeHistoryRepo;
        this.itemClient = itemClient;
        this.itemRepo = itemRepo;
        this.unitSharedService = unitSharedService;
        this.redisLockService = redisLockService;
        this.itemExchangeProperties = scmProperties.getItemExchange();
    }

    // =============== Lenh cap nhat ===============

    @Transactional
    public ItemExchange create(RequestContext context, ItemExchangeRequest request) {
        ItemDTO itemDTO = resolveItem(context, request)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        lockConfiguration(context, itemDTO.getId());
        normalizeAndValidateRequest(request, Boolean.TRUE.equals(itemDTO.getSerialRequired()));
        validateKnownUnits(context, List.of(request));
        validateUnique(context, itemDTO.getId(), request);
        Item tempItem = new Item();
        tempItem.setId(itemDTO.getId());
        ItemExchange entity = ItemExchange.of(context, tempItem, request);

        ItemExchange saved = itemExchangeRepo.save(entity);
        validatePersistedGraph(context, itemDTO);
        saveHistory(context, saved, ItemExchangeHistorySource.UI_API);
        evictItemCacheAfterCommit(context, saved.getItemId());
        return saved;
    }

    @Transactional
    public ItemExchange update(RequestContext context, Long id, ItemExchangeRequest request) {
        Long itemId = itemExchangeRepo.findItemIdByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemExchange.class, id));
        lockConfiguration(context, itemId);
        ItemExchange existing = findByIdAfterRedisLock(context, id);
        // Neu thay doi bo khoa duy nhat thi phai kiem tra trung lap
        ItemDTO itemDTO = resolveItem(context, request)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        normalizeAndValidateRequest(request, Boolean.TRUE.equals(itemDTO.getSerialRequired()));
        validateKnownUnits(context, List.of(request));
        if (!Objects.equals(existing.getItemId(), itemDTO.getId())) {
            throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_item_immutable);
        }
        protectLockedExchange(existing, itemDTO.getId(), request);
        if (!existing.getItemId().equals(itemDTO.getId()) ||
                !existing.getFromUnit().equals(request.getFromUnit()) ||
                !existing.getToUnit().equals(request.getToUnit())) {
            validateUnique(context, itemDTO.getId(), request);
        }
        boolean changed = !sameConfiguration(existing, request);
        if (!changed) {
            return existing;
        }
        existing.setItemId(itemDTO.getId());
        existing.updateFrom(context, request);
        existing.setLock(Boolean.TRUE.equals(request.getLock()));
        ItemExchange saved = itemExchangeRepo.save(existing);
        validatePersistedGraph(context, itemDTO);
        saveHistory(context, saved, ItemExchangeHistorySource.UI_API);
        evictItemCacheAfterCommit(context, saved.getItemId());
        return saved;
    }

    @Transactional
    public ItemExchange changeStatus(RequestContext context, Long id, Integer status) {
        Long itemId = itemExchangeRepo.findItemIdByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemExchange.class, id));
        lockConfiguration(context, itemId);
        ItemExchange existing = findByIdAfterRedisLock(context, id);
        ItemDTO itemDTO = getItemWithExchanges(context, itemId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        if (Boolean.TRUE.equals(existing.getLock())
                && !Objects.equals(status, ApplicationConstants.ENTITY_ACTIVE)) {
            throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_locked_disable);
        }
        if (Objects.equals(existing.getStatus(), status)) {
            return existing;
        }
        existing.changeStatus(context, status);
        ItemExchange saved = itemExchangeRepo.save(existing);
        validatePersistedGraph(context, itemDTO);
        saveHistory(context, saved, ItemExchangeHistorySource.UI_API);
        evictItemCacheAfterCommit(context, saved.getItemId());
        return saved;
    }

    // =============== Truy van va tai du lieu theo lo ===============

    @Transactional(readOnly = true)
    public ItemExchange findById(RequestContext context, Long id) {
        return itemExchangeRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemExchange.class, id));
    }

    private ItemExchange findByIdAfterRedisLock(RequestContext context, Long id) {
        return itemExchangeRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemExchange.class, id));
    }

    @Transactional(readOnly = true)
    public List<ItemExchange> listActiveByItem(RequestContext context, String itemCode) {
        Optional<ItemDTO> item = getItemWithExchanges(context, itemCode);
        return item.map(itemDTO -> itemExchangeRepo.findByCompanyIdAndItemId(
                context.getCompanyId(), itemDTO.getId())).orElseGet(List::of);
    }

    @Transactional(readOnly = true)
    public List<ItemExchangeDTO> findByItemIds(RequestContext context, Set<Long> itemIds) {
        if (ObjectUtils.isEmpty(itemIds)) {
            return Collections.emptyList();
        }
        try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByIds(context.getCompanyId(), itemIds)) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public Map<Long, List<ItemExchangeDTO>> findMapByItemIds(RequestContext context, Set<Long> itemIds) {
        if (ObjectUtils.isEmpty(itemIds)) {
            return Collections.emptyMap();
        }
        try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByIds(context.getCompanyId(), itemIds)) {
            return stream.collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));
        }
    }

    /**
     * Tai theo lo Item kem cau hinh quy doi de cac nghiep vu nhieu dong khong
     * phai goi master-data theo tung dong.
     */
    @Transactional(readOnly = true)
    public Map<Long, ItemDTO> getItemMapWithExchanges(
            RequestContext context,
            Set<Long> itemIds
    ) {
        if (ObjectUtils.isEmpty(itemIds)) {
            return Collections.emptyMap();
        }

        Map<Long, ItemDTO> itemsById;
        // ItemService uses this service for exchange writes; read the repository here
        // to keep DB metadata current without a circular service dependency.
        try (Stream<ItemDTO> stream = itemRepo.getItemDTOByIds(context.getCompanyId(), itemIds)) {
            itemsById = stream.collect(Collectors.toMap(
                    ItemDTO::getId, java.util.function.Function.identity(), (first, ignored) -> first));
        }

        Map<Long, List<ItemExchangeDTO>> exchangesByItemId = findMapByItemIds(
                context,
                itemIds
        );
        itemsById.values().forEach(item -> item.setExchanges(
                exchangesByItemId.getOrDefault(item.getId(), List.of())
        ));

        return itemsById;
    }

    @Transactional(readOnly = true)
    public List<ItemExchangeDTO> findByItemCodes(RequestContext context, Set<String> itemCodes) {
        if (ObjectUtils.isEmpty(itemCodes)) {
            return Collections.emptyList();
        }
        try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByCodes(context.getCompanyId(), itemCodes)) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public Map<String, List<ItemExchangeDTO>> findMapByItemCodes(RequestContext context, Set<String> itemCodes) {
        if (ObjectUtils.isEmpty(itemCodes)) {
            return Collections.emptyMap();
        }
        try (Stream<ItemExchangeDTO> stream = itemExchangeRepo.getItemExchangeDTOByCodes(context.getCompanyId(), itemCodes)) {
            return stream.collect(Collectors.groupingBy(ItemExchangeDTO::getItemCode));
        }
    }

    /**
     * Lay Item kem cau hinh quy doi truc tiep tu DB.
     */
    @Transactional(readOnly = true)
    public Optional<ItemDTO> getItemWithExchanges(RequestContext context, Long itemId) {
        if (itemId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(getItemMapWithExchanges(context, Set.of(itemId)).get(itemId));
    }

    private Optional<ItemDTO> resolveItem(
            RequestContext context,
            ItemExchangeRequest request
    ) {
        if (ObjectUtils.isNotEmpty(request.getItemId())) {
            return getItemWithExchanges(context, request.getItemId());
        }
        if (ObjectUtils.isNotEmpty(request.getItemCode())) {
            return getItemWithExchanges(context, request.getItemCode());
        }
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public Optional<ItemDTO> getItemWithExchanges(RequestContext context, String itemCode) {
        if (ObjectUtils.isEmpty(itemCode)) {
            return Optional.empty();
        }
        try (Stream<ItemDTO> stream = itemRepo.getItemDTOByCodes(context.getCompanyId(), Set.of(itemCode))) {
            Optional<ItemDTO> item = stream.findFirst();
            item.ifPresent(dto -> dto.setExchanges(findByItemIds(context, Set.of(dto.getId()))));
            return item;
        }
    }

    @Transactional(readOnly = true)
    public List<ItemExchangeHistoryResponse> findHistory(RequestContext context, Long itemExchangeId) {
        return itemExchangeHistoryRepo
                .findAllByCompanyIdAndItemExchangeIdOrderByCreateDateDescIdDesc(
                        context.getCompanyId(), itemExchangeId)
                .stream()
                .map(ItemExchangeHistoryResponse::of)
                .toList();
    }

    public boolean isBidirectionalEnabled(Long companyId) {
        return itemExchangeProperties.isBidirectionalEnabledForCompany(companyId);
    }

    @Transactional(readOnly = true)
    public Page<ItemExchangeDTO> findConfigurationPage(
            RequestContext context, Long itemId, Integer status, int page, int size) {
        if (status != null && status != 0 && status != 1) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        return itemExchangeRepo.findConfigurationPage(context.getCompanyId(), itemId, status,
                boundedPage(page, size, "id")).map(ItemExchange::toItemExchangeDTO);
    }

    @Transactional(readOnly = true)
    public Page<ItemExchangeHistoryResponse> searchHistory(
            RequestContext context, Long itemExchangeId, Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_paging_invalid);
        }
        Pageable bounds = boundedPage(pageable.getPageNumber(), pageable.getPageSize(), "createDate", "id");
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : bounds.getSort();
        // Chi cho sort cac cot lich su da cong bo; them id de thu tu on dinh khi cung timestamp.
        for (Sort.Order order : sort) {
            if (!Set.of("createDate", "id").contains(order.getProperty())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_sort_invalid);
            }
        }
        if (sort.getOrderFor("id") == null) {
            sort = sort.and(Sort.by(Sort.Direction.DESC, "id"));
        }
        return itemExchangeHistoryRepo.findByCompanyIdAndItemExchangeId(context.getCompanyId(),
                        itemExchangeId, org.springframework.data.domain.PageRequest.of(bounds.getPageNumber(), bounds.getPageSize(), sort))
                .map(ItemExchangeHistoryResponse::of);
    }

    private Pageable boundedPage(int page, int size, String... sortFields) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_paging_invalid);
        }
        return PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, sortFields));
    }

    // =============== Dieu phoi quy doi ===============


    /**
     * Tinh toan so luong theo don vi goc cua Item.
     */
    @Transactional(readOnly = true)
    public BigDecimal calculateBaseQuantity(RequestContext context, InvTransaction invTransaction) {
        try {
            // Lay thong tin Item de xac dinh don vi goc
            Optional<ItemDTO> itemOpt = getItemWithExchanges(context, invTransaction.getItemId());
            if (itemOpt.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }

            ItemDTO itemDTO = itemOpt.get();
            String baseUnit = itemDTO.getUnit();
            String transactionUnit = invTransaction.getUnit();

            // Neu don vi giao dich khac don vi goc thi can quy doi
            if (!Objects.equals(transactionUnit, baseUnit)) {
                BigDecimal convertedQuantity = convertQuantity(
                        context,
                        itemDTO.getCode(),
                        transactionUnit,
                        baseUnit,
                        invTransaction.getQuantity(),
                        itemDTO
                );

                if (convertedQuantity == null || convertedQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
                }

                log.debug("Converted quantity: {} {} -> {} {}",
                        invTransaction.getQuantity(), transactionUnit, convertedQuantity, baseUnit);
                return convertedQuantity;
            }

            return invTransaction.getQuantity();

        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error calculating base quantity for itemId {}: {}", invTransaction.getItemId(), e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context, String itemCode, String fromUnit, BigDecimal quantity) {
        Optional<ItemDTO> itemOpt = getItemWithExchanges(context, itemCode);
        if (itemOpt.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        }

        ItemDTO itemDTO = itemOpt.get();
        return convertQuantity(context, itemCode, fromUnit, quantity, itemDTO);
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context, String itemCode, String fromUnit, BigDecimal quantity, ItemDTO itemDTO) {
        if (itemDTO == null) {
            throw exchangeError(
                    ApplicationConstants.ValidationCode.item_exchange_item_config_missing, itemCode);
        }

        String baseUnit = itemDTO.getUnit();

        if (baseUnit == null || baseUnit.isEmpty()) {
            throw exchangeError(
                    ApplicationConstants.ValidationCode.item_exchange_base_unit_missing, itemCode);
        }

        return convertQuantity(context, itemCode, fromUnit, baseUnit, quantity, itemDTO);
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context, String itemCode, String fromUnit, String toUnit, BigDecimal quantity) {
        Optional<ItemDTO> itemOpt = getItemWithExchanges(context, itemCode);
        if (itemOpt.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        }

        ItemDTO itemDTO = itemOpt.get();
        return convertQuantity(context, itemCode, fromUnit, toUnit, quantity, itemDTO);
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context, Long itemId, String fromUnit, String toUnit, BigDecimal quantity) {
        ItemDTO itemDTO = getItemWithExchanges(context, itemId)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        return convertQuantityCore(context.getCompanyId(), itemId, fromUnit, toUnit, quantity, itemDTO);
    }

    public BigDecimal convertQuantity(
            Long itemId,
            String fromUnit,
            String toUnit,
            BigDecimal quantity,
            ItemDTO itemDTO
    ) {
        return convertQuantityCore(itemDTO == null ? null : itemDTO.getCompanyId(), itemId, fromUnit, toUnit, quantity, itemDTO);
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context,
                                      String itemCode,
                                      String fromUnit,
                                      String toUnit,
                                      BigDecimal quantity,
                                      ItemDTO itemDTO) {
        return convertQuantityCore(context.getCompanyId(), itemCode, fromUnit, toUnit, quantity, itemDTO);
    }

    private BigDecimal convertQuantityCore(
            Long companyId,
            Object itemReference,
            String fromUnit,
            String toUnit,
            BigDecimal quantity,
            ItemDTO itemDTO) {
        // Chỉ tự suy cạnh ngược khi cờ bật VÀ company thuộc use-companies; còn lại giữ một chiều.
        if (isBidirectionalEnabled(companyId)) {
            return ItemExchangeBidirectionalGraph.compile(itemDTO).convert(fromUnit, toUnit, quantity);
        }
        // Che do mot chieu phase 1 van duoc giu de co the trien khai theo release gate.
        return ItemExchangeConversionEngine.convert(
                itemReference, fromUnit, toUnit, quantity, itemDTO);
    }

    /**
     * Lay cac don vi co the su dung cua Item, bao gom don vi goc va don vi quy doi.
     *
     * @param context ngu canh yeu cau
     * @param itemId  ID Item
     * @return danh sach don vi co the su dung
     */
    @Transactional(readOnly = true)
    public List<String> getAvailableUnits(RequestContext context, Long itemId) {
        Optional<ItemDTO> itemOpt = getItemWithExchanges(context, itemId);
        if (itemOpt.isEmpty()) {
            return List.of();
        }

        ItemDTO itemDTO = itemOpt.get();
        List<String> units = itemDTO.getExchanges().stream()
                .flatMap(req -> Stream.of(req.getFromUnit(), req.getToUnit()))
                .distinct()
                .sorted()
                .toList();

        // Add base unit if not already included
        String baseUnit = itemDTO.getUnit();
        if (baseUnit != null && !units.contains(baseUnit)) {
            units = new ArrayList<>(units);
            units.add(baseUnit);
            units.sort(String::compareTo);
        }

        return units;
    }

    private void validateUnique(RequestContext context, Long itemId, ItemExchangeRequest request) {
        itemExchangeRepo.findByUnique(context.getCompanyId(), itemId,
                        request.getFromUnit(), request.getToUnit())
                .ifPresent(e -> {
                    throw exchangeError(
                            ApplicationConstants.ValidationCode.item_exchange_duplicate,
                            exchangeKey(request.getFromUnit(), request.getToUnit()));
                });
    }

    /**
     * Quy doi mot so luong sang tat ca don vi co the di toi tu cau hinh hien co.
     * Neu fromUnit rong thi dung don vi goc cua Item.
     * Ket qua gom don vi nguon va cac don vi dich co the di toi.
     */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> convertToAllUnits(
            RequestContext context,
            String itemCode,
            BigDecimal quantity,
            String fromUnit
    ) {
        Optional<ItemDTO> itemOpt = getItemWithExchanges(context, itemCode);
        if (itemOpt.isEmpty()) {
            return Map.of();
        }
        ItemDTO item = itemOpt.get();
        if (isBidirectionalEnabled(context.getCompanyId())) {
            String source = fromUnit == null || fromUnit.isBlank() ? item.getUnit() : fromUnit;
            return ItemExchangeBidirectionalGraph.compile(item).convertToAll(source, quantity);
        }
        return ItemExchangeConversionEngine.convertToAll(
                item, quantity, fromUnit);
    }

    @Transactional(readOnly = true)
    public Map<String, BigDecimal> convertToAllUnits(RequestContext context, String itemCode, BigDecimal quantity) {
        return convertToAllUnits(context, itemCode, quantity, null);
    }

    public Map<String, BigDecimal> convertQuantities(ItemDTO dto, BigDecimal quantity) {
        if (isBidirectionalEnabled(dto == null ? null : dto.getCompanyId())) {
            return ItemExchangeBidirectionalGraph.compile(dto).convertToAll(dto.getUnit(), quantity);
        }
        return ItemExchangeConversionEngine.convertDirectFromBase(dto, quantity);
    }

    /** Lưu cả đồ thị một lần: chỉ kiểm tra tính nhất quán sau khi mọi cạnh đã được cập nhật. */
    @Transactional
    public List<ItemExchangeDTO> replaceConfiguration(
            RequestContext context, Long itemId, List<ItemExchangeRequest> requests) {
        if (requests == null || requests.size() > 2000) {
            throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_request_required);
        }
        // Đợi writer Item trước khi đọc metadata, tránh dùng đơn vị gốc/serial từ cache cũ.
        lockConfiguration(context, itemId);
        ItemDTO dto = getItemWithExchanges(context, itemId)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        for (ItemExchangeRequest request : requests) {
            if (request == null) throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_request_required);
            if ((request.getItemId() != null && !itemId.equals(request.getItemId()))
                    || (request.getItemCode() != null && !request.getItemCode().equalsIgnoreCase(dto.getCode()))) {
                throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_item_immutable);
            }
        }
        Item item = Item.builder().id(itemId).companyId(context.getCompanyId()).code(dto.getCode())
                .unit(dto.getUnit()).serialRequired(dto.getSerialRequired()).build();
        List<ItemExchangeDTO> result = replaceForItem(context, item, requests, ItemExchangeHistorySource.UI_API)
                .stream().map(ItemExchange::toItemExchangeDTO).toList();
        evictItemCacheAfterCommit(context, itemId);
        return result;
    }

    // =============== Bat bien Item va xu ly theo lo ===============

    /**
     * Kiểm tra cấu hình đích trước khi Item bị sửa. Caller đã kiểm tra usage và
     * giữ khóa Item; ở đây chỉ đọc dữ liệu tenant và lập đồ thị, chưa ghi history.
     * Nhờ vậy thiếu tỷ lệ, trùng cạnh hoặc đồ thị rời rạc dừng trước mọi thay đổi.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ItemExchangeRequest> prepareBaseUnitChange(
            RequestContext context,
            Item item,
            String newUnit,
            boolean serialRequired,
            List<ItemExchangeRequest> requestedRules
    ) {
        lockConfiguration(context, item.getId());
        Map<String, ?> units = unitSharedService.getUnitByCompany(context.getCompanyId());
        return prepareBaseUnitChangeFromPreloadedUnits(context, item, newUnit, serialRequired, requestedRules,
                units == null ? Set.of() : units.keySet());
    }

    /**
     * MD chi gui Item, khong gui exchanges: nap cac canh active de lap bo quy doi moi.
     * Caller da kiem tra usage va giu khoa Item; khoa cau hinh truoc khi doc quy doi.
     * Chi chuan bi cau hinh, chua ghi Item, quy doi hoac history.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ItemExchangeRequest> prepareSyncedBaseUnitChange(
            RequestContext context,
            Item item,
            String newUnit,
            boolean serialRequired
    ) {
        lockConfiguration(context, item.getId());
        return previewSyncedBaseUnitChange(context, item, newUnit, serialRequired);
    }

    /**
     * Preflight chi doc cac canh active cua Item trong company va dung planner chung.
     * Khong khoa hoac ghi du lieu; consumer MD phai kiem tra lai duoi khoa truoc khi luu.
     * Loi duong quy doi, ty le hoac policy serial duoc tra truoc khi sua Item.
     */
    @Transactional(readOnly = true)
    public List<ItemExchangeRequest> previewSyncedBaseUnitChange(
            RequestContext context,
            Item item,
            String newUnit,
            boolean serialRequired
    ) {
        List<ItemExchangeRequest> rules = itemExchangeRepo.findByCompanyIdAndItemId(
                        context.getCompanyId(), item.getId()).stream()
                .filter(row -> Objects.equals(row.getStatus(), ApplicationConstants.ENTITY_ACTIVE))
                .map(row -> ItemExchangeRequest.builder()
                        .fromUnit(row.getFromUnit())
                        .toUnit(row.getToUnit())
                        .rate(row.getRate())
                        .wholeQuantityOnly(row.getWholeQuantityOnly())
                        .lock(row.getLock())
                        .build())
                .toList();
        Map<String, ?> units = unitSharedService.getUnitByCompany(context.getCompanyId());
        return prepareBaseUnitChangeFromPreloadedUnits(context, item, newUnit, serialRequired, rules,
                units == null ? Set.of() : units.keySet());
    }

    /** Import đã khóa Item và nạp danh mục đơn vị; method này không có DB/HTTP I/O. */
    public List<ItemExchangeRequest> prepareBaseUnitChangeFromPreloadedUnits(
            RequestContext context,
            Item item,
            String newUnit,
            boolean serialRequired,
            List<ItemExchangeRequest> requestedRules,
            Set<String> knownUnits
    ) {
        boolean bidirectional = isBidirectionalEnabled(context.getCompanyId());
        List<ItemExchangeRequest> rules = ItemBaseUnitChangePlanner.prepare(
                item, newUnit, requestedRules, bidirectional);
        String normalizedNewUnit = CodeValidator.validateAndNormalizeUnit(newUnit);
        if (rules.stream().noneMatch(rule -> normalizedNewUnit.equals(rule.getFromUnit())
                && normalizedNewUnit.equals(rule.getToUnit()))) {
            boolean baseWholeQuantityOnly = serialRequired || rules.stream()
                    .filter(rule -> normalizedNewUnit.equals(rule.getFromUnit()))
                    .findFirst()
                    .map(rule -> Boolean.TRUE.equals(rule.getWholeQuantityOnly()))
                    .orElse(false);
            rules.add(ItemExchangeRequest.builder()
                    .itemId(item.getId())
                    .itemCode(item.getCode())
                    .fromUnit(normalizedNewUnit)
                    .toUnit(normalizedNewUnit)
                    .rate(BigDecimal.ONE)
                    .wholeQuantityOnly(baseWholeQuantityOnly)
                    .lock(true)
                    .build());
        }
        normalizeAndValidateRequests(rules, serialRequired);
        validateKnownUnits(rules, knownUnits);
        Set<String> keys = new HashSet<>();
        for (ItemExchangeRequest rule : rules) {
            String key = exchangeKey(rule.getFromUnit(), rule.getToUnit());
            if (!keys.add(key)) {
                throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_duplicate, key);
            }
            BigDecimal rate = rule.getRate().stripTrailingZeros();
            // NUMERIC(38,12) không được âm thầm làm tròn payload hoặc tỷ lệ mới.
            if (rate.scale() > 12 || rate.precision() - rate.scale() > 26) {
                throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_precision_exceeded,
                        rule.getRate().toPlainString());
            }
        }
        ItemExchangeGraphValidator.validate(ItemDTO.builder()
                .id(item.getId())
                .code(item.getCode())
                .unit(normalizedNewUnit)
                .serialRequired(serialRequired)
                .exchanges(rules.stream().map(ItemBaseUnitChangePlanner::toDto).toList())
                .build(),
                bidirectional);
        return rules;
    }

    /** Toàn bộ Item/quy đổi/history cùng transaction; không đọc/ghi DB trong loop. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ItemExchange> replaceAfterBaseUnitChange(
            RequestContext context, Item item, String oldUnit,
            List<ItemExchangeRequest> rules, ItemExchangeHistorySource source
    ) {
        return replaceAfterBaseUnitChanges(context, List.of(item), Collections.singletonMap(item.getId(), oldUnit),
                Map.of(item.getId(), rules), source).get(item.getId());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, List<ItemExchange>> replaceAfterBaseUnitChanges(
            RequestContext context,
            Collection<Item> items,
            Map<Long, String> oldUnits,
            Map<Long, List<ItemExchangeRequest>> rulesByItem,
            ItemExchangeHistorySource source
    ) {
        return replaceConfigurations(context, items, oldUnits, rulesByItem, source, true);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<ItemExchange> replaceForItem(
            RequestContext context, Item item, List<ItemExchangeRequest> requests,
            ItemExchangeHistorySource source
    ) {
        return replaceConfigurations(context, List.of(item), Map.of(),
                Map.of(item.getId(), requests == null ? List.of() : requests), source, false).get(item.getId());
    }

    private Map<Long, List<ItemExchange>> replaceConfigurations(
            RequestContext context,
            Collection<Item> items,
            Map<Long, String> oldUnits,
            Map<Long, List<ItemExchangeRequest>> rulesByItem,
            ItemExchangeHistorySource source,
            boolean baseChanged
    ) {
        if (items.isEmpty()) {
            return Map.of();
        }
        Map<Long, Item> itemById = items.stream().collect(Collectors.toMap(Item::getId, item -> item));
        lockConfigurations(context, itemById.keySet());
        Map<Long, List<ItemExchange>> existingByItem = itemExchangeRepo
                .findConfigurationBatch(context.getCompanyId(), itemById.keySet()).stream()
                .collect(Collectors.groupingBy(ItemExchange::getItemId));
        Map<String, ?> unitMap = Optional.ofNullable(unitSharedService.getUnitByCompany(context.getCompanyId()))
                .orElseGet(Map::of);
        Set<String> knownUnits = unitMap.keySet().stream().map(CodeValidator::normalizeUnit).collect(Collectors.toSet());
        Map<Long, ItemExchange> changes = new LinkedHashMap<>();
        Set<Long> removedIds = new LinkedHashSet<>();
        List<ItemExchangeHistory> histories = new ArrayList<>();
        Map<Long, List<ItemExchange>> result = new LinkedHashMap<>();
        for (Item item : items) {
            List<ItemExchangeRequest> rules = rulesByItem.getOrDefault(item.getId(), List.of()).stream()
                    .map(this::copyExchangeRequest)
                    .collect(Collectors.toCollection(ArrayList::new));
            normalizeAndValidateRequests(rules, Boolean.TRUE.equals(item.getSerialRequired()));
            String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
            if (rules.stream().noneMatch(rule -> baseUnit.equals(rule.getFromUnit()) && baseUnit.equals(rule.getToUnit()))) {
                // Identity tu sinh dung policy cua don vi nguon; neu khong gui thi giu policy goc trong DB.
                boolean baseWholeQuantityOnly = Boolean.TRUE.equals(item.getSerialRequired()) || rules.stream()
                        .filter(rule -> baseUnit.equals(rule.getFromUnit()))
                        .findFirst().map(rule -> Boolean.TRUE.equals(rule.getWholeQuantityOnly()))
                        .orElseGet(() -> existingByItem.getOrDefault(item.getId(), List.of()).stream()
                                .filter(row -> baseUnit.equals(normalizeUnit(row.getFromUnit()))
                                        && baseUnit.equals(normalizeUnit(row.getToUnit())))
                                .findFirst().map(row -> Boolean.TRUE.equals(row.getWholeQuantityOnly())).orElse(false));
                rules.add(ItemExchangeRequest.builder().fromUnit(baseUnit).toUnit(baseUnit)
                        .rate(BigDecimal.ONE).wholeQuantityOnly(baseWholeQuantityOnly)
                        .lock(true).build());
            }
            validateKnownUnits(rules, knownUnits);
            Map<String, ItemExchange> existingByKey = new LinkedHashMap<>();
            for (ItemExchange row : existingByItem.getOrDefault(item.getId(), List.of())) {
                String key = exchangeKey(row.getFromUnit(), row.getToUnit());
                if (existingByKey.putIfAbsent(key, row) != null) {
                    throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_persisted_duplicate, key);
                }
            }
            Set<String> requestedKeys = new HashSet<>();
            List<ItemExchange> activeRows = new ArrayList<>();
            for (ItemExchangeRequest rule : rules) {
                if (rule.getItemId() != null && !Objects.equals(rule.getItemId(), item.getId())) {
                    throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_item_immutable);
                }
                String key = exchangeKey(rule.getFromUnit(), rule.getToUnit());
                if (!requestedKeys.add(key)) {
                    throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_duplicate, key);
                }
                if (baseUnit.equals(rule.getFromUnit()) && baseUnit.equals(rule.getToUnit())) {
                    rule.setLock(true);
                } else if (baseChanged && Objects.equals(normalizeUnit(oldUnits.get(item.getId())), rule.getFromUnit())
                        && Objects.equals(rule.getFromUnit(), rule.getToUnit())) {
                    rule.setLock(false);
                }
                ItemExchange row = existingByKey.remove(key);
                if (row == null) {
                    row = ItemExchange.of(context, item, rule);
                    changes.put(row.getId(), row);
                } else if (!sameConfiguration(row, rule)
                        || !Objects.equals(row.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                    row.updateFrom(context, rule);
                    row.setLock(Boolean.TRUE.equals(rule.getLock()));
                    row.setStatus(ApplicationConstants.ENTITY_ACTIVE);
                    changes.put(row.getId(), row);
                }
                activeRows.add(row);
            }
            for (ItemExchange omitted : existingByKey.values()) {
                // Payload la snapshot cuoi: bo ca dong inactive/locked, khong can co delete.
                // Chi sua snapshot history, tranh dirty-check ghi lai entity se bi xoa bulk.
                removedIds.add(omitted.getId());
                ItemExchangeHistory history = ItemExchangeHistory.snapshot(context, omitted, source);
                history.setAction(ItemExchangeHistoryAction.DELETE.name());
                history.setStatus(ApplicationConstants.ENTITY_INACTIVE);
                history.setLock(false);
                histories.add(history);
            }
            // Validate bo cuoi trong bo nho truoc moi delete/save, khong doc DB trong loop.
            validateConfigurationGraph(context, item.toItemDto(), activeRows);
            existingByItem.put(item.getId(), activeRows);
            result.put(item.getId(), activeRows);
        }
        if (!removedIds.isEmpty()) {
            itemExchangeRepo.removeConfigurationByIds(context.getCompanyId(), itemById.keySet(), removedIds);
        }
        if (!changes.isEmpty()) {
            List<ItemExchange> saved = itemExchangeRepo.saveAll(changes.values());
            validatePreloadedGraphs(context.getCompanyId(), itemById, existingByItem, saved);
            saved.forEach(row -> histories.add(ItemExchangeHistory.snapshot(context, row, source)));
        }
        if (!histories.isEmpty()) {
            itemExchangeHistoryRepo.saveAll(histories);
        }
        return result;
    }

    private ItemExchangeRequest copyExchangeRequest(ItemExchangeRequest request) {
        if (request == null) {
            throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_request_required);
        }
        return ItemExchangeRequest.builder()
                .itemId(request.getItemId())
                .itemCode(request.getItemCode())
                .fromUnit(request.getFromUnit())
                .toUnit(request.getToUnit())
                .rate(request.getRate())
                .wholeQuantityOnly(request.getWholeQuantityOnly())
                .lock(request.getLock())
                .build();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ItemExchange ensureBaseExchange(
            RequestContext context,
            Item item,
            ItemExchangeHistorySource source
    ) {
        lockConfiguration(context, item.getId());
        String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        List<ItemExchange> exchanges = itemExchangeRepo.findByCompanyIdAndItemId(
                context.getCompanyId(), item.getId());
        List<ItemExchange> graphRows = new ArrayList<>(exchanges);
        List<ItemExchange> baseRows = exchanges.stream()
                .filter(exchange -> baseUnit.equals(normalizeUnit(exchange.getFromUnit()))
                        && baseUnit.equals(normalizeUnit(exchange.getToUnit())))
                .toList();
        if (baseRows.size() > 1) {
            throw exchangeError(
                    ApplicationConstants.ValidationCode.item_exchange_multiple_base, item.getCode());
        }

        boolean requiredWholeQuantity = Boolean.TRUE.equals(item.getSerialRequired());
        ItemExchange base;
        if (baseRows.isEmpty()) {
            ItemExchangeRequest request = ItemExchangeRequest.builder()
                    .itemId(item.getId())
                    .itemCode(item.getCode())
                    .fromUnit(baseUnit)
                    .toUnit(baseUnit)
                    .rate(BigDecimal.ONE)
                    .wholeQuantityOnly(requiredWholeQuantity)
                    .lock(true)
                    .build();
            base = itemExchangeRepo.save(ItemExchange.of(context, item, request));
            graphRows.add(base);
            saveHistory(context, base, source);
        } else {
            base = baseRows.getFirst();
            if (base.getRate() == null || base.getRate().compareTo(BigDecimal.ONE) != 0) {
                throw exchangeError(
                        ApplicationConstants.ValidationCode.item_exchange_base_rate_invalid, item.getCode());
            }
            boolean changed = !Boolean.TRUE.equals(base.getLock())
                    || !Objects.equals(base.getStatus(), ApplicationConstants.ENTITY_ACTIVE)
                    || base.getWholeQuantityOnly() == null
                    || (requiredWholeQuantity && !Boolean.TRUE.equals(base.getWholeQuantityOnly()));
            if (changed) {
                base.setLock(true);
                base.setStatus(ApplicationConstants.ENTITY_ACTIVE);
                if (base.getWholeQuantityOnly() == null || Boolean.TRUE.equals(item.getSerialRequired())) {
                    base.setWholeQuantityOnly(requiredWholeQuantity);
                }
                base.setUpdateBy(context.getRequester());
                base.setModifiedDate(context.getRequestTime());
                base = itemExchangeRepo.save(base);
                saveHistory(context, base, source);
            }
        }

        List<ItemExchange> serialChanges = new ArrayList<>();
        if (Boolean.TRUE.equals(item.getSerialRequired())) {
            for (ItemExchange exchange : exchanges) {
                if (!Boolean.TRUE.equals(exchange.getWholeQuantityOnly())) {
                    exchange.setWholeQuantityOnly(true);
                    exchange.setUpdateBy(context.getRequester());
                    exchange.setModifiedDate(context.getRequestTime());
                    serialChanges.add(exchange);
                }
            }
        }
        if (!serialChanges.isEmpty()) {
            List<ItemExchange> savedSerialChanges = itemExchangeRepo.saveAll(serialChanges);
            recordHistory(context, savedSerialChanges, source);
        }
        validateConfigurationGraph(context, ItemDTO.builder()
                .id(item.getId()).code(item.getCode()).unit(item.getUnit())
                .serialRequired(item.getSerialRequired()).build(), graphRows);
        return base;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void ensureBaseExchanges(
            RequestContext context,
            Collection<Item> items,
            ItemExchangeHistorySource source
    ) {
        if (items == null || items.isEmpty()) {
            return;
        }

        Map<Long, Item> itemById = items.stream()
                .filter(Objects::nonNull)
                .filter(item -> item.getId() != null)
                .collect(Collectors.toMap(Item::getId, item -> item, (left, right) -> left));
        if (itemById.isEmpty()) {
            return;
        }

        lockConfigurations(context, itemById.keySet());
        // Nap ca tap exchange mot lan sau khi da co Redis lock. Cac vong lap ben duoi chi xu ly trong bo nho.
        Map<Long, List<ItemExchange>> exchangesByItem = itemExchangeRepo
                .findConfigurationBatch(context.getCompanyId(), itemById.keySet())
                .stream()
                .collect(Collectors.groupingBy(ItemExchange::getItemId));

        Map<Long, ItemExchange> changedById = new LinkedHashMap<>();
        for (Item item : itemById.values()) {
            String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());

            List<ItemExchange> exchanges = exchangesByItem.getOrDefault(item.getId(), List.of());
            List<ItemExchange> baseRows = exchanges.stream()
                    .filter(exchange -> baseUnit.equals(normalizeUnit(exchange.getFromUnit()))
                            && baseUnit.equals(normalizeUnit(exchange.getToUnit())))
                    .toList();
            if (baseRows.size() > 1) {
                throw exchangeError(
                        ApplicationConstants.ValidationCode.item_exchange_multiple_base, item.getCode());
            }

            boolean requiredWholeQuantity = Boolean.TRUE.equals(item.getSerialRequired());
            if (baseRows.isEmpty()) {
                ItemExchangeRequest request = ItemExchangeRequest.builder()
                        .itemId(item.getId())
                        .itemCode(item.getCode())
                        .fromUnit(baseUnit)
                        .toUnit(baseUnit)
                        .rate(BigDecimal.ONE)
                        .wholeQuantityOnly(requiredWholeQuantity)
                        .lock(true)
                        .build();
                ItemExchange created = ItemExchange.of(context, item, request);
                changedById.put(created.getId(), created);
            } else {
                ItemExchange base = baseRows.getFirst();
                if (base.getRate() == null || base.getRate().compareTo(BigDecimal.ONE) != 0) {
                    throw exchangeError(
                            ApplicationConstants.ValidationCode.item_exchange_base_rate_invalid, item.getCode());
                }
                if (!Boolean.TRUE.equals(base.getLock())
                        || !Objects.equals(base.getStatus(), ApplicationConstants.ENTITY_ACTIVE)
                        || base.getWholeQuantityOnly() == null
                        || (requiredWholeQuantity && !Boolean.TRUE.equals(base.getWholeQuantityOnly()))) {
                    base.setLock(true);
                    base.setStatus(ApplicationConstants.ENTITY_ACTIVE);
                    if (base.getWholeQuantityOnly() == null || Boolean.TRUE.equals(item.getSerialRequired())) {
                        base.setWholeQuantityOnly(requiredWholeQuantity);
                    }
                    base.setUpdateBy(context.getRequester());
                    base.setModifiedDate(context.getRequestTime());
                    changedById.put(base.getId(), base);
                }
            }

            if (Boolean.TRUE.equals(item.getSerialRequired())) {
                for (ItemExchange exchange : exchanges) {
                    if (!Boolean.TRUE.equals(exchange.getWholeQuantityOnly())) {
                        exchange.setWholeQuantityOnly(true);
                        exchange.setUpdateBy(context.getRequester());
                        exchange.setModifiedDate(context.getRequestTime());
                        changedById.put(exchange.getId(), exchange);
                    }
                }
            }
        }

        // Ke ca khong can sua base rule, cau hinh cu van phai noi duoc ve don vi goc.
        if (changedById.isEmpty()) {
            validatePreloadedGraphs(context.getCompanyId(), itemById, exchangesByItem, List.of());
            return;
        }
        List<ItemExchange> saved = itemExchangeRepo.saveAll(changedById.values());
        validatePreloadedGraphs(context.getCompanyId(), itemById, exchangesByItem, saved);
        itemExchangeHistoryRepo.saveAll(saved.stream()
                .map(exchange -> ItemExchangeHistory.snapshot(context, exchange, source))
                .toList());
    }

    /**
     * Dau kiem tra dung chung cho import va cac luong ghi theo lo da nap san
     * toan bo cau hinh quy doi vao bo nho.
     */
    public void normalizeAndValidateRequests(
            Collection<ItemExchangeRequest> requests,
            boolean serialRequired
    ) {
        if (requests == null) {
            return;
        }
        requests.forEach(request -> normalizeAndValidateRequest(request, serialRequired));
    }

    public void validateKnownUnits(
            RequestContext context,
            Collection<ItemExchangeRequest> requests
    ) {
        if (requests == null || requests.isEmpty()) {
            return;
        }
        Map<String, ?> unitMap = Optional.ofNullable(
                        unitSharedService.getUnitByCompany(context.getCompanyId()))
                .orElseGet(Map::of);
        Set<String> knownUnits = unitMap
                .keySet()
                .stream()
                .map(CodeValidator::normalizeUnit)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        validateKnownUnits(requests, knownUnits);
    }

    private void validateKnownUnits(Collection<ItemExchangeRequest> requests, Set<String> knownUnits) {
        requests.stream()
                .flatMap(request -> Stream.of(request.getFromUnit(), request.getToUnit()))
                .map(CodeValidator::validateAndNormalizeUnit)
                .filter(unit -> !knownUnits.contains(unit))
                .findFirst()
                .ifPresent(unit -> {
                    throw exchangeError(
                            ApplicationConstants.ValidationCode.item_validate_not_found_unit,
                            unit);
                });
    }

    // =============== Kiem tra noi bo, lich su va bo nho dem ===============

    private void lockConfiguration(RequestContext context, Long itemId) {
        lockConfigurations(context, Set.of(itemId));
    }

    private void lockConfigurations(RequestContext context, Set<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return;
        }
        // Mọi writer Item/quy đổi dùng cùng Redis namespace ID/code. Sau khi lấy
        // khóa, repository chỉ đọc thông thường và không giữ DB row lock.
        List<ItemLockIdentity> identities = itemExchangeRepo
                .findItemLockIdentities(context.getCompanyId(), itemIds);
        Set<Long> found = identities.stream().map(ItemLockIdentity::getId)
                .collect(Collectors.toSet());
        if (!found.containsAll(itemIds)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        }
        List<String> keys = new ArrayList<>();
        for (ItemLockIdentity identity : identities) {
            keys.add(RedisLockService.LockKeyBuilder.itemId(context.getCompanyId(), identity.getId()));
            if (identity.getCode() != null && !identity.getCode().isBlank()) {
                keys.add(RedisLockService.LockKeyBuilder.itemCode(context.getCompanyId(),
                        identity.getCode().trim().toUpperCase(Locale.ROOT)));
            }
        }
        // Goi co che hien huu mot lan cho ca tap key. Redisson watchdog gia han khoa;
        // callback afterCompletion moi nha khoa, khong nha khi method nay return.
        redisLockService.acquireItemLocksUntilTransactionCompletion(keys.stream().distinct().sorted().toList());
        // Redisson watchdog giữ khóa đến callback afterCompletion của transaction.
    }

    /** Gop cac dong vua luu vao snapshot da khoa, khong doc repository theo tung Item. */
    private void validatePreloadedGraphs(
            Long companyId,
            Map<Long, Item> items,
            Map<Long, List<ItemExchange>> exchangesByItem,
            Collection<ItemExchange> saved
    ) {
        // Gop base row vua save voi snapshot da preload; tranh doc lai tung Item (N+1).
        Map<Long, Map<Long, ItemExchange>> rowsByItem = new HashMap<>();
        exchangesByItem.forEach((itemId, rows) -> {
            Map<Long, ItemExchange> byId = new LinkedHashMap<>();
            rows.forEach(row -> byId.put(row.getId(), row));
            rowsByItem.put(itemId, byId);
        });
        saved.forEach(row -> rowsByItem.computeIfAbsent(row.getItemId(), ignored -> new LinkedHashMap<>())
                .put(row.getId(), row));
        for (Item item : items.values()) {
            List<ItemExchangeDTO> rules = rowsByItem.getOrDefault(item.getId(), Map.of()).values()
                    .stream().map(ItemExchange::toItemExchangeDTO).toList();
            ItemExchangeGraphValidator.validate(ItemDTO.builder().id(item.getId()).code(item.getCode())
                            .unit(item.getUnit()).serialRequired(item.getSerialRequired()).exchanges(rules).build(),
                    isBidirectionalEnabled(companyId));
        }
    }

    private void validatePersistedGraph(RequestContext context, ItemDTO item) {
        validateConfigurationGraph(context, item, itemExchangeRepo.findByCompanyIdAndItemId(
                context.getCompanyId(), item.getId()));
    }

    private void validateConfigurationGraph(
            RequestContext context,
            ItemDTO item,
            Collection<ItemExchange> rows
    ) {
        List<ItemExchangeDTO> exchanges = rows.stream()
                .map(ItemExchange::toItemExchangeDTO).toList();
        ItemExchangeGraphValidator.validate(ItemDTO.builder()
                        .id(item.getId()).code(item.getCode()).unit(item.getUnit())
                        .serialRequired(item.getSerialRequired()).exchanges(exchanges).build(),
                isBidirectionalEnabled(context.getCompanyId()));
    }

    private void normalizeAndValidateRequest(ItemExchangeRequest request, boolean serialRequired) {
        if (request == null) {
            throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_request_required);
        }
        request.setFromUnit(CodeValidator.validateAndNormalizeUnit(request.getFromUnit()));
        request.setToUnit(CodeValidator.validateAndNormalizeUnit(request.getToUnit()));
        if (request.getRate() == null || request.getRate().compareTo(BigDecimal.ZERO) <= 0) {
            throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_rate_positive);
        }
        if (request.getFromUnit().equals(request.getToUnit())
                && request.getRate().compareTo(BigDecimal.ONE) != 0) {
            throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_identity_rate_invalid);
        }
        if (serialRequired && Boolean.FALSE.equals(request.getWholeQuantityOnly())) {
            throw exchangeError(
                    ApplicationConstants.ValidationCode.item_exchange_serial_decimal_invalid);
        }
        request.setWholeQuantityOnly(serialRequired
                || Boolean.TRUE.equals(request.getWholeQuantityOnly()));
    }

    private void protectLockedExchange(ItemExchange existing, Long requestedItemId, ItemExchangeRequest request) {
        if (!Boolean.TRUE.equals(existing.getLock())) {
            return;
        }
        if (!Objects.equals(existing.getItemId(), requestedItemId)
                || !exchangeKey(existing.getFromUnit(), existing.getToUnit())
                .equals(exchangeKey(request.getFromUnit(), request.getToUnit()))
                || request.getRate().compareTo(BigDecimal.ONE) != 0) {
            throw exchangeError(ApplicationConstants.ValidationCode.item_exchange_locked_immutable);
        }
        request.setLock(true);
    }

    private boolean sameConfiguration(ItemExchange exchange, ItemExchangeRequest request) {
        return exchangeKey(exchange.getFromUnit(), exchange.getToUnit())
                .equals(exchangeKey(request.getFromUnit(), request.getToUnit()))
                && exchange.getRate() != null
                && exchange.getRate().compareTo(request.getRate()) == 0
                && Objects.equals(Boolean.TRUE.equals(exchange.getWholeQuantityOnly()),
                Boolean.TRUE.equals(request.getWholeQuantityOnly()))
                && Objects.equals(Boolean.TRUE.equals(exchange.getLock()), Boolean.TRUE.equals(request.getLock()));
    }

    private void saveHistory(RequestContext context, ItemExchange exchange, ItemExchangeHistorySource source) {
        itemExchangeHistoryRepo.save(ItemExchangeHistory.snapshot(context, exchange, source));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordHistory(
            RequestContext context,
            Collection<ItemExchange> exchanges,
            ItemExchangeHistorySource source
    ) {
        if (exchanges == null || exchanges.isEmpty()) {
            return;
        }
        itemExchangeHistoryRepo.saveAll(exchanges.stream()
                .map(exchange -> ItemExchangeHistory.snapshot(context, exchange, source))
                .toList());
    }

    private String exchangeKey(String fromUnit, String toUnit) {
        return normalizeUnit(fromUnit) + "->" + normalizeUnit(toUnit);
    }

    private String normalizeUnit(String unit) {
        if (unit == null || unit.isBlank()) {
            return null;
        }
        return unit.trim().toUpperCase(Locale.ROOT);
    }

    private BusinessException exchangeError(
            ApplicationConstants.ValidationCode code,
            Object... args
    ) {
        log.warn("Item exchange validation failed: code={}, args={}", code, args);
        return new BusinessException(code, args);
    }

    private void evictItemCacheAfterCommit(RequestContext context, Long itemId) {
        // Chi xoa cache sau commit; transaction rollback phai giu snapshot cache dang hop le.
        Runnable evict = () -> itemClient.removeCache(context, Set.of(itemId));
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            evict.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                evict.run();
            }
        });
    }

}
