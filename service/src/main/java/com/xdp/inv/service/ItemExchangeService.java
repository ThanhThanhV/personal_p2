package com.xdp.inv.service;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.dto.response.ItemExchangeHistoryResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.inv.repository.ItemExchangeHistoryRepo;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class ItemExchangeService {

    public static final BigDecimal DEFAULT_DECIMAL_STEP = new BigDecimal("0.000000000001");

    private final ItemExchangeRepo itemExchangeRepo;
    private final ItemExchangeHistoryRepo itemExchangeHistoryRepo;
    private final ItemClient itemClient;

    @Transactional
    public ItemExchange create(RequestContext context, ItemExchangeRequest request) {
        ItemDTO itemDTO = resolveItem(context, request)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        normalizeAndValidateRequest(request, Boolean.TRUE.equals(itemDTO.getSerialRequired()));
        validateUnique(context, itemDTO.getId(), request);
        Item tempItem = new Item();
        tempItem.setId(itemDTO.getId());
        ItemExchange entity = ItemExchange.of(context, tempItem, request);

        ItemExchange saved = itemExchangeRepo.save(entity);
        saveHistory(context, saved, ItemExchangeHistory.Source.UI_API);
        evictItemCacheAfterCommit(context, saved.getItemId());
        return saved;
    }

    @Transactional
    public ItemExchange update(RequestContext context, Long id, ItemExchangeRequest request) {
        ItemExchange existing = findById(context, id);
        // If changing unique tuple, ensure uniqueness
        ItemDTO itemDTO = resolveItem(context, request)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        normalizeAndValidateRequest(request, Boolean.TRUE.equals(itemDTO.getSerialRequired()));
        protectLockedExchange(existing, itemDTO.getId(), request);
        if (!existing.getItemId().equals(itemDTO.getId()) ||
                !existing.getFromUnit().equals(request.getFromUnit()) ||
                !existing.getToUnit().equals(request.getToUnit())) {
            validateUnique(context, itemDTO.getId(), request);
        }
        boolean changed = !sameConfiguration(existing, request);
        existing.setItemId(itemDTO.getId());
        existing.updateFrom(context, request);
        ItemExchange saved = itemExchangeRepo.save(existing);
        if (changed) {
            saveHistory(context, saved, ItemExchangeHistory.Source.UI_API);
            evictItemCacheAfterCommit(context, saved.getItemId());
        }
        return saved;
    }

    @Transactional
    public ItemExchange changeStatus(RequestContext context, Long id, Integer status) {
        ItemExchange existing = findById(context, id);
        if (Boolean.TRUE.equals(existing.getLock())
                && !Objects.equals(status, ApplicationConstants.ENTITY_ACTIVE)) {
            throw invalidExchange("The locked base exchange cannot be disabled");
        }
        if (Objects.equals(existing.getStatus(), status)) {
            return existing;
        }
        existing.changeStatus(context, status);
        ItemExchange saved = itemExchangeRepo.save(existing);
        saveHistory(context, saved, ItemExchangeHistory.Source.UI_API);
        evictItemCacheAfterCommit(context, saved.getItemId());
        return saved;
    }

    @Transactional(readOnly = true)
    public ItemExchange findById(RequestContext context, Long id) {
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
     * Tải batch hàng hóa kèm cấu hình quy đổi để các nghiệp vụ nhiều dòng không
     * phải gọi master-data theo từng dòng.
     */
    @Transactional(readOnly = true)
    public Map<Long, ItemDTO> getItemMapWithExchanges(
            RequestContext context,
            Set<Long> itemIds
    ) {
        if (ObjectUtils.isEmpty(itemIds)) {
            return Collections.emptyMap();
        }

        Map<Long, ItemDTO> itemsById = itemClient.getMapByIds(context, itemIds)
                .values()
                .stream()
                .filter(item -> item.getId() != null)
                .collect(Collectors.toMap(
                        ItemDTO::getId,
                        java.util.function.Function.identity(),
                        (first, ignored) -> first
                ));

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
     * Get Item with exchanges using cache
     */
    @Transactional(readOnly = true)
    public Optional<ItemDTO> getItemWithExchanges(RequestContext context, Long itemId) {
        return itemClient.getById(context, itemId);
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
        List<ItemDTO> list = itemClient.getByCode(context, Set.of(itemCode));
        return list.isEmpty() ? Optional.empty() : Optional.of(list.getFirst());
    }


    /**
     * Tính toán số lượng theo đơn vị cơ sở của item
     */
    @Transactional(readOnly = true)
    public BigDecimal calculateBaseQuantity(RequestContext context, InvTransaction invTransaction) {
        try {
            // Lấy thông tin item để xác định đơn vị cơ sở
            Optional<ItemDTO> itemOpt = getItemWithExchanges(context, invTransaction.getItemId());
            if (itemOpt.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }

            ItemDTO itemDTO = itemOpt.get();
            String baseUnit = itemDTO.getUnit();
            String transactionUnit = invTransaction.getUnit();

            // Nếu đơn vị giao dịch khác đơn vị cơ sở, cần chuyển đổi
            if (!Objects.equals(transactionUnit, baseUnit)) {
                BigDecimal convertedQuantity = convertQuantity(
                        context,
                        itemDTO.getCode(),
                        transactionUnit,
                        baseUnit,
                        invTransaction.getQuantity()
                );

                if (convertedQuantity == null || convertedQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                            "Failed to convert quantity from " + transactionUnit + " to base unit " + baseUnit);
                }

                log.debug("Converted quantity: {} {} -> {} {}",
                        invTransaction.getQuantity(), transactionUnit, convertedQuantity, baseUnit);
                return convertedQuantity;
            }

            return invTransaction.getQuantity();

        } catch (Exception e) {
            log.error("Error calculating base quantity for itemId {}: {}", invTransaction.getItemId(), e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                    "Failed to calculate base quantity: " + e.getMessage());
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
            throw invalidExchange("Missing item configuration for item " + itemCode);
        }

        String baseUnit = itemDTO.getUnit();

        if (baseUnit == null || baseUnit.isEmpty()) {
            throw invalidExchange("Missing base unit for item " + itemCode);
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
        return convertQuantityCore(itemId, fromUnit, toUnit, quantity, itemDTO);
    }

    public BigDecimal convertQuantity(
            Long itemId,
            String fromUnit,
            String toUnit,
            BigDecimal quantity,
            ItemDTO itemDTO
    ) {
        return convertQuantityCore(itemId, fromUnit, toUnit, quantity, itemDTO);
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context,
                                      String itemCode,
                                      String fromUnit,
                                      String toUnit,
                                      BigDecimal quantity,
                                      ItemDTO itemDTO) {
        return convertQuantityCore(itemCode, fromUnit, toUnit, quantity, itemDTO);
    }

    private BigDecimal convertQuantityCore(
            Object itemReference,
            String fromUnit,
            String toUnit,
            BigDecimal quantity,
            ItemDTO itemDTO) {
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) == 0) {
            throw invalidExchange("Quantity must be different from zero");
        }
        if (itemDTO == null || itemDTO.getExchanges() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
        }

        String source = CodeValidator.validateAndNormalizeUnit(fromUnit);
        String target = CodeValidator.validateAndNormalizeUnit(toUnit);

        List<ItemExchangeDTO> exchanges = itemDTO.getExchanges().stream()
                .filter(this::isUsableExchange)
                .sorted(Comparator.comparing((ItemExchangeDTO ex) -> normalizeUnit(ex.getFromUnit()))
                        .thenComparing(ex -> normalizeUnit(ex.getToUnit()))
                        .thenComparing(ItemExchangeDTO::getId, Comparator.nullsLast(Long::compareTo)))
                .toList();

        if (Boolean.TRUE.equals(itemDTO.getSerialRequired())
                && quantity.stripTrailingZeros().scale() > 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.serial_validate_invalid_quantity_integer);
        }

        ConversionPath path = findShortestDirectedPath(itemReference, source, target, exchanges);
        BigDecimal step = Boolean.TRUE.equals(itemDTO.getSerialRequired())
                ? BigDecimal.ONE
                : path.firstEdge().getQuantityStep();
        validateQuantityStep(quantity, step, source);

        BigDecimal converted = quantity.multiply(path.factor());
        if (Boolean.TRUE.equals(itemDTO.getSerialRequired())
                && converted.stripTrailingZeros().scale() > 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.serial_validate_invalid_quantity_integer);
        }
        return converted;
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

    private ConversionPath findShortestDirectedPath(
            Object itemReference,
            String source,
            String target,
            List<ItemExchangeDTO> exchanges
    ) {
        Map<String, List<ItemExchangeDTO>> graph = exchanges.stream()
                .collect(Collectors.groupingBy(ex -> normalizeUnit(ex.getFromUnit()), LinkedHashMap::new, Collectors.toList()));

        if (source.equals(target)) {
            ItemExchangeDTO identity = graph.getOrDefault(source, List.of()).stream()
                    .filter(ex -> target.equals(normalizeUnit(ex.getToUnit())))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange));
            return new ConversionPath(BigDecimal.ONE, List.of(identity));
        }

        Deque<PathState> queue = new ArrayDeque<>();
        queue.add(new PathState(source, BigDecimal.ONE, List.of(), Set.of(source)));
        Map<String, Integer> bestDepth = new HashMap<>();
        bestDepth.put(source, 0);
        int targetDepth = Integer.MAX_VALUE;
        List<ConversionPath> candidates = new ArrayList<>();

        while (!queue.isEmpty()) {
            PathState state = queue.removeFirst();
            if (state.edges().size() >= targetDepth) {
                continue;
            }
            for (ItemExchangeDTO edge : graph.getOrDefault(state.unit(), List.of())) {
                String next = normalizeUnit(edge.getToUnit());
                if (state.visited().contains(next)) {
                    continue;
                }
                int nextDepth = state.edges().size() + 1;
                if (nextDepth > bestDepth.getOrDefault(next, Integer.MAX_VALUE)) {
                    continue;
                }
                BigDecimal factor = state.factor().multiply(edge.getRate());
                List<ItemExchangeDTO> pathEdges = new ArrayList<>(state.edges());
                pathEdges.add(edge);
                if (next.equals(target)) {
                    targetDepth = nextDepth;
                    candidates.add(new ConversionPath(factor, List.copyOf(pathEdges)));
                    continue;
                }
                bestDepth.put(next, nextDepth);
                Set<String> visited = new HashSet<>(state.visited());
                visited.add(next);
                queue.addLast(new PathState(next, factor, List.copyOf(pathEdges), Set.copyOf(visited)));
            }
        }

        if (candidates.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
        }

        BigDecimal expectedFactor = candidates.getFirst().factor();
        boolean ambiguous = candidates.stream()
                .anyMatch(path -> path.factor().compareTo(expectedFactor) != 0);
        if (ambiguous) {
            throw invalidExchange("Ambiguous shortest conversion paths for item " + itemReference
                    + " from " + source + " to " + target);
        }
        return candidates.getFirst();
    }

    private boolean isUsableExchange(ItemExchangeDTO exchange) {
        return exchange != null
                && exchange.getFromUnit() != null
                && exchange.getToUnit() != null
                && exchange.getRate() != null
                && exchange.getRate().compareTo(BigDecimal.ZERO) > 0
                && (exchange.getStatus() == null
                || Objects.equals(exchange.getStatus(), ApplicationConstants.ENTITY_ACTIVE));
    }

    private void validateQuantityStep(BigDecimal quantity, BigDecimal configuredStep, String unit) {
        BigDecimal step = configuredStep == null ? DEFAULT_DECIMAL_STEP : configuredStep;
        if (step.compareTo(BigDecimal.ZERO) <= 0 || quantity.remainder(step).compareTo(BigDecimal.ZERO) != 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_invalid_decimal);
        }
    }

    private record PathState(
            String unit,
            BigDecimal factor,
            List<ItemExchangeDTO> edges,
            Set<String> visited
    ) {
    }

    private record ConversionPath(BigDecimal factor, List<ItemExchangeDTO> edges) {
        ItemExchangeDTO firstEdge() {
            return edges.getFirst();
        }
    }

    /**
     * Get all possible units for an item (including base unit and exchange units) using cache
     *
     * @param context Request context
     * @param itemId  Item ID
     * @return List of available units
     */
    @Transactional(readOnly = true)
    public List<String> getAvailableUnits(RequestContext context, Long itemId) {
        Optional<ItemDTO> itemOpt = itemClient.getById(context, itemId);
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
                    throw new RuntimeException("Item exchange already exists for item, fromUnit and toUnit");
                });
    }

    /**
     * Convert a given quantity for an item into ALL available units using cached exchanges.
     * If fromUnit is null, defaults to the item's base unit.
     * Returns a map of unit -> convertedQuantity (including the source unit itself).
     */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> convertToAllUnits(
            RequestContext context,
            String itemCode,
            BigDecimal quantity,
            String fromUnit
    ) {
        List<ItemDTO> itemDTOs = itemClient.getByCode(context, itemCode);
        if (ObjectUtils.isEmpty(itemDTOs)) {
            return Map.of();
        }

        ItemDTO itemDTO = itemDTOs.getFirst();

        String baseUnit = itemDTO.getUnit();
        String sourceUnit = (fromUnit == null || fromUnit.isBlank()) ? baseUnit : fromUnit;

        List<ItemExchangeDTO> exchanges = Optional.ofNullable(itemDTO.getExchanges())
                .orElse(Collections.emptyList());

        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            Map<String, BigDecimal> result = new HashMap<>();
            result.put(sourceUnit, BigDecimal.ZERO);

            if (baseUnit != null && !baseUnit.equals(sourceUnit)) {
                result.put(baseUnit, BigDecimal.ZERO);
            }

            for (ItemExchangeDTO exchange : exchanges) {
                if (exchange.getFromUnit() != null) {
                    result.put(exchange.getFromUnit(), BigDecimal.ZERO);
                }
                if (exchange.getToUnit() != null) {
                    result.put(exchange.getToUnit(), BigDecimal.ZERO);
                }
            }

            return result;
        }

        Map<String, Map<String, BigDecimal>> graph = new HashMap<>();

        if (baseUnit != null) {
            graph.putIfAbsent(baseUnit, new HashMap<>());
        }

        for (ItemExchangeDTO exchange : exchanges) {
            BigDecimal rate = exchange.getRate();

            if (exchange.getFromUnit() == null
                    || exchange.getToUnit() == null
                    || rate == null
                    || rate.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            graph.putIfAbsent(exchange.getFromUnit(), new HashMap<>());
            graph.putIfAbsent(exchange.getToUnit(), new HashMap<>());

            graph.get(exchange.getFromUnit())
                    .put(exchange.getToUnit(), rate);
        }

        if (!graph.containsKey(sourceUnit)) {
            return Map.of(sourceUnit, quantity);
        }

        Map<String, BigDecimal> unitFactor = new HashMap<>();
        Set<String> visited = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();

        unitFactor.put(sourceUnit, BigDecimal.ONE);
        visited.add(sourceUnit);
        queue.add(sourceUnit);

        while (!queue.isEmpty()) {
            String u = queue.poll();
            BigDecimal factorU = unitFactor.get(u);

            Map<String, BigDecimal> neighbors = graph.getOrDefault(u, Map.of());

            for (Map.Entry<String, BigDecimal> entry : neighbors.entrySet()) {
                String v = entry.getKey();
                BigDecimal w = entry.getValue();

                if (!visited.contains(v)) {
                    unitFactor.put(v, factorU.multiply(w));
                    visited.add(v);
                    queue.add(v);
                }
            }
        }

        Map<String, BigDecimal> result = new HashMap<>();

        for (Map.Entry<String, BigDecimal> entry : unitFactor.entrySet()) {
            result.put(
                    entry.getKey(),
                    entry.getValue().multiply(quantity)
            );
        }

        if (baseUnit != null && !result.containsKey(baseUnit) && sourceUnit.equals(baseUnit)) {
            result.put(baseUnit, quantity);
        }

        if (!result.containsKey(sourceUnit)) {
            result.put(sourceUnit, quantity);
        }

        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, BigDecimal> convertToAllUnits(RequestContext context, String itemCode, BigDecimal quantity) {
        return convertToAllUnits(context, itemCode, quantity, null);
    }

    private boolean isSameUnit(String u1, String u2) {
        if (u1 == null || u2 == null) {
            return false;
        }
        return u1.strip().equalsIgnoreCase(u2.strip());
    }

    public Map<String, BigDecimal> convertQuantities(ItemDTO dto, BigDecimal quantity) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();

        BigDecimal qty = quantity != null ? quantity : BigDecimal.ZERO;
        result.put(dto.getUnit(), qty);

        if (ObjectUtils.isEmpty(dto.getExchanges())) {
            return result;
        }

        for (ItemExchangeDTO exchange : dto.getExchanges()) {
            if (exchange.getFromUnit() == null
                    || exchange.getToUnit() == null
                    || exchange.getRate() == null
                    || exchange.getRate().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            if (dto.getUnit().equalsIgnoreCase(exchange.getFromUnit())) {
                BigDecimal converted = qty.multiply(exchange.getRate());
                result.put(exchange.getToUnit(), converted);
            }
        }

        return result;
    }

    @Transactional
    public List<ItemExchange> replaceForItem(
            RequestContext context,
            Item item,
            List<ItemExchangeRequest> requests,
            ItemExchangeHistory.Source source
    ) {
        List<ItemExchangeRequest> normalizedRequests = Optional.ofNullable(requests)
                .orElseGet(ArrayList::new)
                .stream()
                .map(request -> {
                    normalizeAndValidateRequest(request, Boolean.TRUE.equals(item.getSerialRequired()));
                    return request;
                })
                .toList();

        Map<String, ItemExchangeRequest> requestByKey = new LinkedHashMap<>();
        for (ItemExchangeRequest request : normalizedRequests) {
            String key = exchangeKey(request.getFromUnit(), request.getToUnit());
            if (requestByKey.putIfAbsent(key, request) != null) {
                throw invalidExchange("Duplicate item exchange " + key);
            }
        }

        List<ItemExchange> existing = itemExchangeRepo.findByCompanyIdAndItemId(
                context.getCompanyId(), item.getId());
        Map<String, ItemExchange> existingByKey = new LinkedHashMap<>();
        for (ItemExchange exchange : existing) {
            String key = exchangeKey(exchange.getFromUnit(), exchange.getToUnit());
            if (existingByKey.putIfAbsent(key, exchange) != null) {
                throw invalidExchange("Duplicate persisted item exchange " + key);
            }
        }

        List<ItemExchange> result = new ArrayList<>();
        for (ItemExchangeRequest request : normalizedRequests) {
            String key = exchangeKey(request.getFromUnit(), request.getToUnit());
            ItemExchange exchange = existingByKey.remove(key);
            if (exchange == null) {
                exchange = ItemExchange.of(context, item, request);
                exchange = itemExchangeRepo.save(exchange);
                saveHistory(context, exchange, source);
            } else {
                boolean changed = !sameConfiguration(exchange, request)
                        || !Objects.equals(exchange.getStatus(), ApplicationConstants.ENTITY_ACTIVE);
                exchange.updateFrom(context, request);
                exchange.setLock(Boolean.TRUE.equals(request.getLock()));
                exchange.setStatus(ApplicationConstants.ENTITY_ACTIVE);
                exchange = itemExchangeRepo.save(exchange);
                if (changed) {
                    saveHistory(context, exchange, source);
                }
            }
            result.add(exchange);
        }

        for (ItemExchange omitted : existingByKey.values()) {
            if (Boolean.TRUE.equals(omitted.getLock())) {
                continue;
            }
            if (!Objects.equals(omitted.getStatus(), ApplicationConstants.ENTITY_INACTIVE)) {
                omitted.changeStatus(context, ApplicationConstants.ENTITY_INACTIVE);
                ItemExchange saved = itemExchangeRepo.save(omitted);
                saveHistory(context, saved, source);
            }
        }

        ItemExchange base = ensureBaseExchange(context, item, source);
        if (result.stream().noneMatch(exchange -> Objects.equals(exchange.getId(), base.getId()))) {
            result.add(base);
        }
        return result;
    }

    @Transactional
    public ItemExchange ensureBaseExchange(
            RequestContext context,
            Item item,
            ItemExchangeHistory.Source source
    ) {
        String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        List<ItemExchange> exchanges = itemExchangeRepo.findByCompanyIdAndItemId(
                context.getCompanyId(), item.getId());
        List<ItemExchange> baseRows = exchanges.stream()
                .filter(exchange -> baseUnit.equals(normalizeUnit(exchange.getFromUnit()))
                        && baseUnit.equals(normalizeUnit(exchange.getToUnit())))
                .toList();
        if (baseRows.size() > 1) {
            throw invalidExchange("Multiple base exchanges exist for item " + item.getCode());
        }

        BigDecimal requiredStep = Boolean.TRUE.equals(item.getSerialRequired())
                ? BigDecimal.ONE : DEFAULT_DECIMAL_STEP;
        ItemExchange base;
        if (baseRows.isEmpty()) {
            ItemExchangeRequest request = ItemExchangeRequest.builder()
                    .itemId(item.getId())
                    .itemCode(item.getCode())
                    .fromUnit(baseUnit)
                    .toUnit(baseUnit)
                    .rate(BigDecimal.ONE)
                    .quantityStep(requiredStep)
                    .lock(true)
                    .build();
            base = itemExchangeRepo.save(ItemExchange.of(context, item, request));
            saveHistory(context, base, source);
        } else {
            base = baseRows.getFirst();
            if (base.getRate() == null || base.getRate().compareTo(BigDecimal.ONE) != 0) {
                throw invalidExchange("Base exchange rate must be 1 for item " + item.getCode());
            }
            boolean changed = !Boolean.TRUE.equals(base.getLock())
                    || !Objects.equals(base.getStatus(), ApplicationConstants.ENTITY_ACTIVE)
                    || base.getQuantityStep() == null
                    || (Boolean.TRUE.equals(item.getSerialRequired())
                    && base.getQuantityStep().compareTo(BigDecimal.ONE) != 0);
            if (changed) {
                base.setLock(true);
                base.setStatus(ApplicationConstants.ENTITY_ACTIVE);
                if (base.getQuantityStep() == null || Boolean.TRUE.equals(item.getSerialRequired())) {
                    base.setQuantityStep(requiredStep);
                }
                base.setUpdateBy(context.getRequester());
                base.setModifiedDate(context.getRequestTime());
                base = itemExchangeRepo.save(base);
                saveHistory(context, base, source);
            }
        }

        if (Boolean.TRUE.equals(item.getSerialRequired())) {
            for (ItemExchange exchange : exchanges) {
                if (exchange.getQuantityStep() == null
                        || exchange.getQuantityStep().compareTo(BigDecimal.ONE) != 0) {
                    exchange.setQuantityStep(BigDecimal.ONE);
                    exchange.setUpdateBy(context.getRequester());
                    exchange.setModifiedDate(context.getRequestTime());
                    ItemExchange saved = itemExchangeRepo.save(exchange);
                    saveHistory(context, saved, source);
                }
            }
        }
        return base;
    }

    @Transactional
    public void ensureBaseExchanges(
            RequestContext context,
            Collection<Item> items,
            ItemExchangeHistory.Source source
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

        Map<Long, List<ItemExchange>> exchangesByItem;
        try (Stream<ItemExchange> stream = itemExchangeRepo.findByCompanyIdAndItemIdIn(
                context.getCompanyId(), itemById.keySet())) {
            exchangesByItem = stream.collect(Collectors.groupingBy(ItemExchange::getItemId));
        }

        Map<Long, ItemExchange> changedById = new LinkedHashMap<>();
        for (Item item : itemById.values()) {
            String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());

            List<ItemExchange> exchanges = exchangesByItem.getOrDefault(item.getId(), List.of());
            List<ItemExchange> baseRows = exchanges.stream()
                    .filter(exchange -> baseUnit.equals(normalizeUnit(exchange.getFromUnit()))
                            && baseUnit.equals(normalizeUnit(exchange.getToUnit())))
                    .toList();
            if (baseRows.size() > 1) {
                throw invalidExchange("Multiple base exchanges exist for item " + item.getCode());
            }

            BigDecimal requiredStep = Boolean.TRUE.equals(item.getSerialRequired())
                    ? BigDecimal.ONE : DEFAULT_DECIMAL_STEP;
            if (baseRows.isEmpty()) {
                ItemExchangeRequest request = ItemExchangeRequest.builder()
                        .itemId(item.getId())
                        .itemCode(item.getCode())
                        .fromUnit(baseUnit)
                        .toUnit(baseUnit)
                        .rate(BigDecimal.ONE)
                        .quantityStep(requiredStep)
                        .lock(true)
                        .build();
                ItemExchange created = ItemExchange.of(context, item, request);
                changedById.put(created.getId(), created);
            } else {
                ItemExchange base = baseRows.getFirst();
                if (base.getRate() == null || base.getRate().compareTo(BigDecimal.ONE) != 0) {
                    throw invalidExchange("Base exchange rate must be 1 for item " + item.getCode());
                }
                if (!Boolean.TRUE.equals(base.getLock())
                        || !Objects.equals(base.getStatus(), ApplicationConstants.ENTITY_ACTIVE)
                        || base.getQuantityStep() == null
                        || (Boolean.TRUE.equals(item.getSerialRequired())
                        && base.getQuantityStep().compareTo(BigDecimal.ONE) != 0)) {
                    base.setLock(true);
                    base.setStatus(ApplicationConstants.ENTITY_ACTIVE);
                    if (base.getQuantityStep() == null || Boolean.TRUE.equals(item.getSerialRequired())) {
                        base.setQuantityStep(requiredStep);
                    }
                    base.setUpdateBy(context.getRequester());
                    base.setModifiedDate(context.getRequestTime());
                    changedById.put(base.getId(), base);
                }
            }

            if (Boolean.TRUE.equals(item.getSerialRequired())) {
                for (ItemExchange exchange : exchanges) {
                    if (exchange.getQuantityStep() == null
                            || exchange.getQuantityStep().compareTo(BigDecimal.ONE) != 0) {
                        exchange.setQuantityStep(BigDecimal.ONE);
                        exchange.setUpdateBy(context.getRequester());
                        exchange.setModifiedDate(context.getRequestTime());
                        changedById.put(exchange.getId(), exchange);
                    }
                }
            }
        }

        if (changedById.isEmpty()) {
            return;
        }
        List<ItemExchange> saved = itemExchangeRepo.saveAll(changedById.values());
        itemExchangeHistoryRepo.saveAll(saved.stream()
                .map(exchange -> ItemExchangeHistory.snapshot(context, exchange, source))
                .toList());
    }

    private void normalizeAndValidateRequest(ItemExchangeRequest request, boolean serialRequired) {
        if (request == null) {
            throw invalidExchange("Item exchange request is required");
        }
        request.setFromUnit(CodeValidator.validateAndNormalizeUnit(request.getFromUnit()));
        request.setToUnit(CodeValidator.validateAndNormalizeUnit(request.getToUnit()));
        if (request.getRate() == null || request.getRate().compareTo(BigDecimal.ZERO) <= 0) {
            throw invalidExchange("Exchange rate must be greater than zero");
        }
        if (request.getFromUnit().equals(request.getToUnit())
                && request.getRate().compareTo(BigDecimal.ONE) != 0) {
            throw invalidExchange("Same-unit exchange rate must be 1");
        }
        BigDecimal step = serialRequired ? BigDecimal.ONE
                : Optional.ofNullable(request.getQuantityStep()).orElse(DEFAULT_DECIMAL_STEP);
        if (step.compareTo(BigDecimal.ZERO) <= 0) {
            throw invalidExchange("Quantity step must be greater than zero");
        }
        request.setQuantityStep(step);
    }

    private void protectLockedExchange(ItemExchange existing, Long requestedItemId, ItemExchangeRequest request) {
        if (!Boolean.TRUE.equals(existing.getLock())) {
            return;
        }
        if (!Objects.equals(existing.getItemId(), requestedItemId)
                || !exchangeKey(existing.getFromUnit(), existing.getToUnit())
                .equals(exchangeKey(request.getFromUnit(), request.getToUnit()))
                || request.getRate().compareTo(BigDecimal.ONE) != 0) {
            throw invalidExchange("The locked base exchange cannot be reassigned or changed");
        }
        request.setLock(true);
    }

    private boolean sameConfiguration(ItemExchange exchange, ItemExchangeRequest request) {
        return exchangeKey(exchange.getFromUnit(), exchange.getToUnit())
                .equals(exchangeKey(request.getFromUnit(), request.getToUnit()))
                && exchange.getRate() != null
                && exchange.getRate().compareTo(request.getRate()) == 0
                && exchange.getQuantityStep() != null
                && exchange.getQuantityStep().compareTo(request.getQuantityStep()) == 0
                && Objects.equals(Boolean.TRUE.equals(exchange.getLock()), Boolean.TRUE.equals(request.getLock()));
    }

    private void saveHistory(RequestContext context, ItemExchange exchange, ItemExchangeHistory.Source source) {
        itemExchangeHistoryRepo.save(ItemExchangeHistory.snapshot(context, exchange, source));
    }

    @Transactional
    public void recordCreatedHistory(
            RequestContext context,
            Collection<ItemExchange> exchanges,
            ItemExchangeHistory.Source source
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

    private BusinessException invalidExchange(String detail) {
        log.warn("Invalid item exchange configuration: {}", detail);
        return new BusinessException(ApplicationConstants.ValidationCode.request_invalid, detail);
    }

    private void evictItemCacheAfterCommit(RequestContext context, Long itemId) {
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
