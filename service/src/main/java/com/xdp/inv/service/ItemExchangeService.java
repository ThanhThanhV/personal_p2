package com.xdp.inv.service;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class ItemExchangeService {

    private static final int DIVIDE_SCALE = 10;
    private static final RoundingMode ROUNDING_MODE = RoundingMode.HALF_UP;

    private final ItemExchangeRepo itemExchangeRepo;
    private final ItemClient itemClient;

    @Transactional
    public ItemExchange create(RequestContext context, ItemExchangeRequest request) {
        ItemDTO itemDTO = resolveItem(context, request)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        validateUnique(context, itemDTO.getId(), request);
        Item tempItem = new Item();
        tempItem.setId(itemDTO.getId());
        ItemExchange entity = ItemExchange.of(context, tempItem, request);

        return itemExchangeRepo.save(entity);
    }

    @Transactional
    public ItemExchange update(RequestContext context, Long id, ItemExchangeRequest request) {
        ItemExchange existing = findById(context, id);
        // If changing unique tuple, ensure uniqueness
        ItemDTO itemDTO = resolveItem(context, request)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        if (!existing.getItemId().equals(itemDTO.getId()) ||
                !existing.getFromUnit().equals(request.getFromUnit()) ||
                !existing.getToUnit().equals(request.getToUnit())) {
            validateUnique(context, itemDTO.getId(), request);
        }
        existing.setItemId(itemDTO.getId());
        existing.updateFrom(context, request);
        return itemExchangeRepo.save(existing);
    }

    @Transactional
    public ItemExchange changeStatus(RequestContext context, Long id, Integer status) {
        ItemExchange existing = findById(context, id);
        existing.changeStatus(context, status);

        return itemExchangeRepo.save(existing);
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
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }

        Optional<ItemDTO> itemOpt = getItemWithExchanges(context, itemCode);
        if (itemOpt.isEmpty()) {
            log.warn("Item not found for conversion: {}:{}", context.getCompanyId(), itemCode);
            return quantity;
        }

        ItemDTO itemDTO = itemOpt.get();
        return convertQuantity(context, itemCode, fromUnit, quantity, itemDTO);
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context, String itemCode, String fromUnit, BigDecimal quantity, ItemDTO itemDTO) {
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }

        if (itemDTO == null) {
            log.warn("itemDTO is null for item: {}", itemCode);
            return quantity;
        }

        String baseUnit = itemDTO.getUnit();

        if (baseUnit == null || baseUnit.isEmpty()) {
            log.warn("Base unit not found for item: {}", itemCode);
            return quantity;
        }

        if (isSameUnit(fromUnit, baseUnit)) {
            return quantity;
        }

        return convertQuantity(context, itemCode, fromUnit, baseUnit, quantity, itemDTO);
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context, String itemCode, String fromUnit, String toUnit, BigDecimal quantity) {
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }

        if (isSameUnit(fromUnit, toUnit)) {
            return quantity;
        }

        Optional<ItemDTO> itemOpt = getItemWithExchanges(context, itemCode);
        if (itemOpt.isEmpty()) {
            log.warn("Item not found for conversion: {}:{}", context.getCompanyId(), itemCode);
            return quantity;
        }

        ItemDTO itemDTO = itemOpt.get();
        return convertQuantity(context, itemCode, fromUnit, toUnit, quantity, itemDTO);
    }

    @Transactional(readOnly = true)
    public BigDecimal convertQuantity(RequestContext context, Long itemId, String fromUnit, String toUnit, BigDecimal quantity) {
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0 || isSameUnit(fromUnit, toUnit)) {
            return quantity == null ? BigDecimal.ZERO : quantity;
        }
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
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }

        if (fromUnit == null || toUnit == null || fromUnit.equalsIgnoreCase(toUnit)) {
            return quantity;
        }

        if (itemDTO == null || itemDTO.getExchanges() == null) {
            log.warn("itemDTO/exchanges is null for item: {}", itemReference);
            return quantity;
        }

        List<ItemExchangeDTO> exchanges = itemDTO.getExchanges().stream()
                .filter(ex -> ex.getFromUnit() != null
                        && ex.getToUnit() != null
                        && ex.getRate() != null
                        && ex.getRate().compareTo(BigDecimal.ZERO) > 0)
                .toList();

        Optional<ItemExchangeDTO> directExchange = exchanges.stream()
                .filter(ex -> fromUnit.equalsIgnoreCase(ex.getFromUnit())
                        && toUnit.equalsIgnoreCase(ex.getToUnit()))
                .findFirst();

        if (directExchange.isPresent()) {
            return quantity.multiply(directExchange.get().getRate());
        }

        Optional<ItemExchangeDTO> reverseExchange = exchanges.stream()
                .filter(ex -> toUnit.equalsIgnoreCase(ex.getFromUnit())
                        && fromUnit.equalsIgnoreCase(ex.getToUnit()))
                .findFirst();

        if (reverseExchange.isPresent()) {
            return quantity.divide(
                    reverseExchange.get().getRate(),
                    DIVIDE_SCALE,
                    ROUNDING_MODE
            );
        }

        for (ItemExchangeDTO exchange : exchanges) {
            if (fromUnit.equalsIgnoreCase(exchange.getFromUnit())) {
                Optional<ItemExchangeDTO> secondExchange = exchanges.stream()
                        .filter(ex -> exchange.getToUnit().equalsIgnoreCase(ex.getFromUnit())
                                && toUnit.equalsIgnoreCase(ex.getToUnit()))
                        .findFirst();

                if (secondExchange.isPresent()) {
                    return quantity
                            .multiply(exchange.getRate())
                            .multiply(secondExchange.get().getRate());
                }
            }
        }

        for (ItemExchangeDTO exchange : exchanges) {
            if (toUnit.equalsIgnoreCase(exchange.getFromUnit())) {
                Optional<ItemExchangeDTO> secondExchange = exchanges.stream()
                        .filter(ex -> fromUnit.equalsIgnoreCase(ex.getFromUnit())
                                && exchange.getToUnit().equalsIgnoreCase(ex.getToUnit()))
                        .findFirst();

                if (secondExchange.isPresent()) {
                    return quantity
                            .multiply(secondExchange.get().getRate())
                            .divide(exchange.getRate(), DIVIDE_SCALE, ROUNDING_MODE);
                }
            }
        }

        log.warn("No conversion rate found for item {} from {} to {}", itemReference, fromUnit, toUnit);
        return quantity;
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

            graph.get(exchange.getToUnit())
                    .put(exchange.getFromUnit(),
                            BigDecimal.ONE.divide(rate, 10, RoundingMode.HALF_UP));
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
                    entry.getValue()
                            .multiply(quantity)
                            .setScale(6, RoundingMode.HALF_UP)
            );
        }

        if (baseUnit != null && !result.containsKey(baseUnit) && sourceUnit.equals(baseUnit)) {
            result.put(baseUnit, quantity.setScale(6, RoundingMode.HALF_UP));
        }

        if (!result.containsKey(sourceUnit)) {
            result.put(sourceUnit, quantity.setScale(6, RoundingMode.HALF_UP));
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
            } else if (dto.getUnit().equalsIgnoreCase(exchange.getToUnit())) {
                BigDecimal converted = qty.divide(exchange.getRate(), 10, RoundingMode.HALF_UP);
                result.put(exchange.getFromUnit(), converted);
            }
        }

        return result;
    }

}
