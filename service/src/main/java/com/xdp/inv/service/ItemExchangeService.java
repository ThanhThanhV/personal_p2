package com.xdp.inv.service;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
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

import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ItemExchangeService {

    private final ItemExchangeRepo itemExchangeRepo;
    private final ItemClient itemClient;

    @Transactional
    public ItemExchange create(RequestContext context, ItemExchangeRequest request) {
        validateUnique(context, request);
        // Create a temporary Item object for the factory method
        Item tempItem = new Item();
        tempItem.setCode(request.getItemCode());
        ItemExchange entity = ItemExchange.of(context, tempItem, request);
        ItemExchange saved = itemExchangeRepo.save(entity);

        return saved;
    }

    @Transactional
    public ItemExchange update(RequestContext context, Long id, ItemExchangeRequest request) {
        ItemExchange existing = findById(context, id);
        // If changing unique tuple, ensure uniqueness
        if (!existing.getItemCode().equals(request.getItemCode()) ||
                !existing.getFromUnit().equals(request.getFromUnit()) ||
                !existing.getToUnit().equals(request.getToUnit())) {
            validateUnique(context, request);
        }
        existing.updateFrom(context, request);
        ItemExchange saved = itemExchangeRepo.save(existing);
        return saved;
    }

    @Transactional
    public ItemExchange changeStatus(RequestContext context, Long id, Integer status) {
        ItemExchange existing = findById(context, id);
        existing.changeStatus(context, status);
        ItemExchange saved = itemExchangeRepo.save(existing);

        return saved;
    }

    @Transactional(readOnly = true)
    public ItemExchange findById(RequestContext context, Long id) {
        return itemExchangeRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemExchange.class, id));
    }

    @Transactional(readOnly = true)
    public List<ItemExchange> listActiveByItem(RequestContext context, String itemCode) {
        return itemExchangeRepo.findActiveByItem(context.getCompanyId(), itemCode);
    }

    /**
     * Get Item with exchanges using cache
     */
    @Transactional(readOnly = true)
    public Optional<ItemDTO> getItemWithExchanges(RequestContext context, Long itemId) {
        return itemClient.getById(context, itemId);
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
    public Double calculateBaseQuantity(RequestContext context, InvTransaction invTransaction) {
        try {
            // Lấy thông tin item để xác định đơn vị cơ sở
            Optional<ItemDTO> itemResponseOpt = getItemWithExchanges(context, invTransaction.getItemCode());
            if (itemResponseOpt.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }

            ItemDTO itemResponse = itemResponseOpt.get();
            String baseUnit = itemResponse.getUnit();
            String transactionUnit = invTransaction.getUnit();

            // Nếu đơn vị giao dịch khác đơn vị cơ sở, cần chuyển đổi
            if (!Objects.equals(transactionUnit, baseUnit)) {
                Double convertedQuantity = convertQuantity(
                        context,
                        invTransaction.getItemCode(),
                        transactionUnit,
                        baseUnit,
                        invTransaction.getQuantity()
                );

                if (convertedQuantity == null || convertedQuantity <= 0) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                            "Failed to convert quantity from " + transactionUnit + " to base unit " + baseUnit);
                }

                log.debug("Converted quantity: {} {} -> {} {}",
                        invTransaction.getQuantity(), transactionUnit, convertedQuantity, baseUnit);
                return convertedQuantity;
            }

            return invTransaction.getQuantity();

        } catch (Exception e) {
            log.error("Error calculating base quantity for item {}: {}", invTransaction.getItemCode(), e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                    "Failed to calculate base quantity: " + e.getMessage());
        }
    }


    /**
     * Convert quantity from fromUnit to base unit of the item
     *
     * @param context  Request context
     * @param itemId   Item ID
     * @param fromUnit Source unit
     * @param quantity Quantity to convert
     * @return Converted quantity in base unit
     */
    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, Long itemId, String fromUnit, Double quantity) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        // Get item with exchanges from cache
        Optional<ItemDTO> itemResponseOpt = itemClient.getById(context, itemId);
        if (itemResponseOpt.isEmpty()) {
            log.warn("Item not found for conversion: {}:{}", context.getCompanyId(), itemId);
            return quantity;
        }

        ItemDTO itemResponse = itemResponseOpt.get();
        return convertQuantity(context, itemId, fromUnit, quantity, itemResponse);
    }

    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, String itemCode, String fromUnit, Double quantity) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        Optional<ItemDTO> itemResponseOpt = getItemWithExchanges(context, itemCode);
        if (itemResponseOpt.isEmpty()) {
            log.warn("Item not found for conversion: {}:{}", context.getCompanyId(), itemCode);
            return quantity;
        }

        ItemDTO itemResponse = itemResponseOpt.get();
        return convertQuantity(context, itemCode, fromUnit, quantity, itemResponse);
    }

    /**
     * Convert quantity from fromUnit to base unit of the item (optimized version with pre-loaded ItemResponse)
     *
     * @param context      Request context
     * @param itemId       Item ID
     * @param fromUnit     Source unit
     * @param quantity     Quantity to convert
     * @param itemResponse Pre-loaded item response to avoid cache calls
     * @return Converted quantity in base unit
     */
    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, Long itemId, String fromUnit, Double quantity, ItemDTO itemResponse) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        if (itemResponse == null) {
            log.warn("ItemResponse is null for item: {}", itemId);
            return quantity;
        }

        String baseUnit = itemResponse.getUnit();

        if (baseUnit == null || baseUnit.isEmpty()) {
            log.warn("Base unit not found for item: {}", itemId);
            return quantity;
        }

        // If already in base unit, return as is
        if (fromUnit.equals(baseUnit)) {
            return quantity;
        }

        // Convert to base unit using pre-loaded itemResponse
        return convertQuantity(context, itemId, fromUnit, baseUnit, quantity, itemResponse);
    }

    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, String itemCode, String fromUnit, Double quantity, ItemDTO itemResponse) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        if (itemResponse == null) {
            log.warn("ItemResponse is null for item: {}", itemCode);
            return quantity;
        }

        String baseUnit = itemResponse.getUnit();

        if (baseUnit == null || baseUnit.isEmpty()) {
            log.warn("Base unit not found for item: {}", itemCode);
            return quantity;
        }

        if (fromUnit.equals(baseUnit)) {
            return quantity;
        }

        return convertQuantity(context, itemCode, fromUnit, baseUnit, quantity, itemResponse);
    }

    /**
     * Convert quantity from one unit to another using exchange rates with cache
     *
     * @param context  Request context
     * @param itemId   Item ID
     * @param fromUnit Source unit
     * @param toUnit   Target unit
     * @param quantity Quantity to convert
     * @return Converted quantity
     */
    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, Long itemId, String fromUnit, String toUnit, Double quantity) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        // If same unit, return as is
        if (fromUnit.equals(toUnit)) {
            return quantity;
        }

        // Get item with exchanges from cache
        Optional<ItemDTO> itemResponseOpt = itemClient.getById(context, itemId);
        if (itemResponseOpt.isEmpty()) {
            log.warn("Item not found for conversion: {}:{}", context.getCompanyId(), itemId);
            return quantity;
        }

        ItemDTO itemResponse = itemResponseOpt.get();
        return convertQuantity(context, itemId, fromUnit, toUnit, quantity, itemResponse);
    }

    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, String itemCode, String fromUnit, String toUnit, Double quantity) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        if (fromUnit.equals(toUnit)) {
            return quantity;
        }

        Optional<ItemDTO> itemResponseOpt = getItemWithExchanges(context, itemCode);
        if (itemResponseOpt.isEmpty()) {
            log.warn("Item not found for conversion: {}:{}", context.getCompanyId(), itemCode);
            return quantity;
        }

        ItemDTO itemResponse = itemResponseOpt.get();
        return convertQuantity(context, itemCode, fromUnit, toUnit, quantity, itemResponse);
    }

    /**
     * Convert quantity from one unit to another using exchange rates (optimized version with pre-loaded ItemResponse)
     *
     * @param context      Request context
     * @param itemId       Item ID
     * @param fromUnit     Source unit
     * @param toUnit       Target unit
     * @param quantity     Quantity to convert
     * @param itemResponse Pre-loaded item response to avoid cache calls
     * @return Converted quantity
     */
    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, Long itemId, String fromUnit, String toUnit, Double quantity, ItemDTO itemResponse) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        // If same unit, return as is
        if (fromUnit.equals(toUnit)) {
            return quantity;
        }

        if (itemResponse == null) {
            log.warn("ItemResponse is null for item: {}", itemId);
            return quantity;
        }
        List<ItemExchange> itemExchanges = itemResponse.getExchanges().stream()
                .map(req -> {
                    ItemExchange exchange = new ItemExchange();
                    exchange.setFromUnit(req.getFromUnit());
                    exchange.setToUnit(req.getToUnit());
                    exchange.setRate(req.getRate());
                    return exchange;
                })
                .toList();

        // Find direct conversion rate
        Optional<ItemExchange> directExchange = itemExchanges.stream()
                .filter(ex -> fromUnit.equals(ex.getFromUnit()) && toUnit.equals(ex.getToUnit()))
                .findFirst();

        if (directExchange.isPresent()) {
            Double rate = directExchange.get().getRate();
            if (rate != null && rate > 0) {
                return quantity * rate;
            }
        }

        // Find reverse conversion rate (toUnit -> fromUnit)
        Optional<ItemExchange> reverseExchange = itemExchanges.stream()
                .filter(ex -> toUnit.equals(ex.getFromUnit()) && fromUnit.equals(ex.getToUnit()))
                .findFirst();

        if (reverseExchange.isPresent()) {
            Double rate = reverseExchange.get().getRate();
            if (rate != null && rate > 0) {
                return quantity / rate;
            }
        }

        // Try to find path: fromUnit -> intermediate -> toUnit
        for (ItemExchange exchange : itemExchanges) {
            if (fromUnit.equals(exchange.getFromUnit())) {
                // Found fromUnit -> someUnit, try to find someUnit -> toUnit
                Optional<ItemExchange> secondExchange = itemExchanges.stream()
                        .filter(ex -> exchange.getToUnit().equals(ex.getFromUnit()) && toUnit.equals(ex.getToUnit()))
                        .findFirst();

                if (secondExchange.isPresent()) {
                    Double firstRate = exchange.getRate();
                    Double secondRate = secondExchange.get().getRate();
                    if (firstRate != null && firstRate > 0 && secondRate != null && secondRate > 0) {
                        return quantity * firstRate * secondRate;
                    }
                }
            }
        }

        // Try reverse path: fromUnit -> intermediate <- toUnit
        for (ItemExchange exchange : itemExchanges) {
            if (toUnit.equals(exchange.getFromUnit())) {
                // Found toUnit -> someUnit, try to find fromUnit -> someUnit
                Optional<ItemExchange> secondExchange = itemExchanges.stream()
                        .filter(ex -> fromUnit.equals(ex.getFromUnit()) && exchange.getToUnit().equals(ex.getToUnit()))
                        .findFirst();

                if (secondExchange.isPresent()) {
                    Double firstRate = secondExchange.get().getRate();
                    Double secondRate = exchange.getRate();
                    if (firstRate != null && firstRate > 0 && secondRate != null && secondRate > 0) {
                        return quantity * firstRate / secondRate;
                    }
                }
            }
        }

        log.warn("No conversion rate found for item {} from {} to {}", itemId, fromUnit, toUnit);
        return quantity; // Return original quantity if no conversion found
    }

    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, String itemCode, String fromUnit, String toUnit, Double quantity, ItemDTO itemResponse) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        if (fromUnit.equals(toUnit)) {
            return quantity;
        }

        if (itemResponse == null) {
            log.warn("ItemResponse is null for item: {}", itemCode);
            return quantity;
        }
        List<ItemExchange> itemExchanges = itemResponse.getExchanges().stream()
                .map(req -> {
                    ItemExchange exchange = new ItemExchange();
                    exchange.setFromUnit(req.getFromUnit());
                    exchange.setToUnit(req.getToUnit());
                    exchange.setRate(req.getRate());
                    return exchange;
                })
                .toList();

        Optional<ItemExchange> directExchange = itemExchanges.stream()
                .filter(ex -> fromUnit.equals(ex.getFromUnit()) && toUnit.equals(ex.getToUnit()))
                .findFirst();

        if (directExchange.isPresent()) {
            Double rate = directExchange.get().getRate();
            if (rate != null && rate > 0) {
                return quantity * rate;
            }
        }

        Optional<ItemExchange> reverseExchange = itemExchanges.stream()
                .filter(ex -> toUnit.equals(ex.getFromUnit()) && fromUnit.equals(ex.getToUnit()))
                .findFirst();

        if (reverseExchange.isPresent()) {
            Double rate = reverseExchange.get().getRate();
            if (rate != null && rate > 0) {
                return quantity / rate;
            }
        }

        for (ItemExchange exchange : itemExchanges) {
            if (fromUnit.equals(exchange.getFromUnit())) {
                Optional<ItemExchange> secondExchange = itemExchanges.stream()
                        .filter(ex -> exchange.getToUnit().equals(ex.getFromUnit()) && toUnit.equals(ex.getToUnit()))
                        .findFirst();

                if (secondExchange.isPresent()) {
                    Double firstRate = exchange.getRate();
                    Double secondRate = secondExchange.get().getRate();
                    if (firstRate != null && firstRate > 0 && secondRate != null && secondRate > 0) {
                        return quantity * firstRate * secondRate;
                    }
                }
            }
        }

        for (ItemExchange exchange : itemExchanges) {
            if (toUnit.equals(exchange.getFromUnit())) {
                Optional<ItemExchange> secondExchange = itemExchanges.stream()
                        .filter(ex -> fromUnit.equals(ex.getFromUnit()) && exchange.getToUnit().equals(ex.getToUnit()))
                        .findFirst();

                if (secondExchange.isPresent()) {
                    Double firstRate = secondExchange.get().getRate();
                    Double secondRate = exchange.getRate();
                    if (firstRate != null && firstRate > 0 && secondRate != null && secondRate > 0) {
                        return quantity * firstRate / secondRate;
                    }
                }
            }
        }

        log.warn("No conversion rate found for item {} from {} to {}", itemCode, fromUnit, toUnit);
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
        Optional<ItemDTO> itemResponseOpt = itemClient.getById(context, itemId);
        if (itemResponseOpt.isEmpty()) {
            return List.of();
        }

        ItemDTO itemResponse = itemResponseOpt.get();
        List<String> units = itemResponse.getExchanges().stream()
                .flatMap(req -> List.of(req.getFromUnit(), req.getToUnit()).stream())
                .distinct()
                .sorted()
                .toList();

        // Add base unit if not already included
        String baseUnit = itemResponse.getUnit();
        if (baseUnit != null && !units.contains(baseUnit)) {
            units = new ArrayList<>(units);
            units.add(baseUnit);
            units.sort(String::compareTo);
        }

        return units;
    }

    private void validateUnique(RequestContext context, ItemExchangeRequest request) {
        itemExchangeRepo.findByUnique(context.getCompanyId(), request.getItemCode(),
                        request.getFromUnit(), request.getToUnit())
                .ifPresent(e -> {
                    throw new RuntimeException("Item exchange already exists for item, fromUnit and toUnit");
                });
    }

    @Transactional(readOnly = true)
    public Map<String, Double> convertToAllUnits(RequestContext context, ItemWarehouseResponse itemWareHouse) {
        return convertToAllUnits(context, itemWareHouse.getId(), itemWareHouse.getAvailable(), itemWareHouse.getUnit());
    }


    /**
     * Convert a given quantity for an item into ALL available units using cached exchanges.
     * If fromUnit is null, defaults to the item's base unit.
     * Returns a map of unit -> convertedQuantity (including the source unit itself).
     */
    @Transactional(readOnly = true)
    public Map<String, Double> convertToAllUnits(RequestContext context, Long itemId, Double quantity, String fromUnit) {
        // Nếu quantity null hoặc <= 0 thì toàn bộ đơn vị tính đều là 0

        Optional<ItemDTO> itemResponseOpt = itemClient.getById(context, itemId);
        if (itemResponseOpt.isEmpty()) {
            return Map.of();
        }
        ItemDTO itemResponse = itemResponseOpt.get();

        String baseUnit = itemResponse.getUnit();
        String sourceUnit = (fromUnit == null || fromUnit.isBlank()) ? baseUnit : fromUnit;
        //Nếu quantity =0 thì toàn bộ các đơn vị tính đều là 0
        if (quantity == null || quantity <= 0) {
            Map<String, Double> result = new HashMap<>();
            result.put(sourceUnit, 0.0);
            // Thêm base unit nếu khác source unit
            if (baseUnit != null && !baseUnit.equals(sourceUnit)) {
                result.put(baseUnit, 0.0);
            }
            // Thêm tất cả các đơn vị từ exchanges
            for (var req : itemResponse.getExchanges()) {
                if (req.getFromUnit() != null) {
                    result.put(req.getFromUnit(), 0.0);
                }
                if (req.getToUnit() != null) {
                    result.put(req.getToUnit(), 0.0);
                }
            }
            return result;
        }
        // Build bidirectional graph of unit conversions
        Map<String, Map<String, Double>> graph = new HashMap<>();
        // Ensure nodes exist
        if (baseUnit != null) {
            graph.putIfAbsent(baseUnit, new HashMap<>());
        }

        List<ItemExchangeDTO> itemExchangeDTOs = Optional.ofNullable(itemResponse.getExchanges()).orElse(Collections.emptyList());
        for (var req : itemExchangeDTOs) {
            if (req.getFromUnit() == null || req.getToUnit() == null || req.getRate() == null || req.getRate() <= 0) {
                continue;
            }
            graph.putIfAbsent(req.getFromUnit(), new HashMap<>());
            graph.putIfAbsent(req.getToUnit(), new HashMap<>());
            // from -> to with rate
            graph.get(req.getFromUnit()).put(req.getToUnit(), req.getRate());
            // to -> from with inverse rate
            graph.get(req.getToUnit()).put(req.getFromUnit(), 1.0 / req.getRate());
        }

        if (!graph.containsKey(sourceUnit)) {
            // If source unit not present in graph, consider only the source itself
            return Map.of(sourceUnit, quantity);
        }

        // BFS to compute multiplicative factor from source to all reachable units
        Map<String, Double> unitFactor = new HashMap<>();
        Set<String> visited = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        unitFactor.put(sourceUnit, 1.0);
        visited.add(sourceUnit);
        queue.add(sourceUnit);
        while (!queue.isEmpty()) {
            String u = queue.poll();
            double factorU = unitFactor.get(u);
            Map<String, Double> neighbors = graph.getOrDefault(u, Map.of());
            for (Map.Entry<String, Double> e : neighbors.entrySet()) {
                String v = e.getKey();
                double w = e.getValue();
                if (!visited.contains(v)) {
                    unitFactor.put(v, factorU * w);
                    visited.add(v);
                    queue.add(v);
                }
            }
        }

        // Build result: unit -> converted quantity (rounded to 6 decimals)
        Map<String, Double> result = new HashMap<>();
        for (Map.Entry<String, Double> e : unitFactor.entrySet()) {
            result.put(e.getKey(), round(e.getValue() * quantity, 6));
        }
        // Ensure base unit and source unit present
        if (baseUnit != null && !result.containsKey(baseUnit) && sourceUnit.equals(baseUnit)) {
            result.put(baseUnit, round(quantity, 6));
        }
        if (!result.containsKey(sourceUnit)) {
            result.put(sourceUnit, round(quantity, 6));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Double> convertToAllUnits(RequestContext context, Long itemId, Double quantity) {
        return convertToAllUnits(context, itemId, quantity, null);
    }

    private double round(double value, int scale) {
        double p = Math.pow(10, scale);
        return Math.round(value * p) / p;
    }

    public Map<String, Double> convertQuantities(com.xdp.scm_inv.sdk.dto.ItemDTO dto, double quantity) {
        Map<String, Double> result = new LinkedHashMap<>();

        result.put(dto.getUnit(), quantity);

        if (ObjectUtils.isEmpty(dto.getExchanges())) {
            return result;
        }

        for (ItemExchangeDTO itemExchangeDTO : dto.getExchanges()) {
            // Nếu quy đổi từ đơn vị gốc → đơn vị đích
            if (itemExchangeDTO.getFromUnit().equalsIgnoreCase(itemExchangeDTO.getToUnit())) {
                double converted = quantity * itemExchangeDTO.getRate();
                result.put(itemExchangeDTO.getToUnit(), converted);
            }
            // Nếu quy đổi ngược (ví dụ dữ liệu có fromUnit là "HOP", toUnit là "CHIEC")
            else if (itemExchangeDTO.getToUnit().equalsIgnoreCase(itemExchangeDTO.getFromUnit())) {
                double converted = quantity / itemExchangeDTO.getRate();
                result.put(itemExchangeDTO.getFromUnit(), converted);
            }
        }

        return result;
    }

}
