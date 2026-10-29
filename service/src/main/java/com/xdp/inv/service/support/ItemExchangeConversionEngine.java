package com.xdp.inv.service.support;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Xu ly quy doi don vi thuan tuy. Tach thuat toan duyet do thi tai day de khong
 * tron logic tinh toan voi luu tru, lich su va bo nho dem.
 */
public final class ItemExchangeConversionEngine {

    private ItemExchangeConversionEngine() {
    }

    /** Kiểm cờ của đơn vị nhập trên cấu hình đã nạp; không tính lại snapshot hoặc truy cập DB. */
    public static void validateQuantityPolicy(ItemDTO item, String unit, BigDecimal quantity) {
        if (item == null || quantity == null || !hasFraction(quantity)) {
            return;
        }
        String source = normalizeUnit(unit == null ? item.getUnit() : unit);
        boolean wholeQuantityOnly = item.getExchanges() != null && item.getExchanges().stream()
                .filter(ItemExchangeConversionEngine::isUsable)
                .anyMatch(exchange -> Objects.equals(source, normalizeUnit(exchange.getFromUnit()))
                        && Boolean.TRUE.equals(exchange.getWholeQuantityOnly()));
        validateWholeQuantity(quantity, wholeQuantityOnly, Boolean.TRUE.equals(item.getSerialRequired()));
    }

    public static BigDecimal convert(
            Object itemReference,
            String fromUnit,
            String toUnit,
            BigDecimal quantity,
            ItemDTO item
    ) {
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_quantity_not_positive);
        }
        if (item == null || item.getExchanges() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
        }

        String source = CodeValidator.validateAndNormalizeUnit(fromUnit);
        String target = CodeValidator.validateAndNormalizeUnit(toUnit);
        List<ItemExchangeDTO> exchanges = item.getExchanges().stream()
                .filter(ItemExchangeConversionEngine::isUsable)
                .sorted(Comparator.comparing((ItemExchangeDTO exchange) -> normalizeUnit(exchange.getFromUnit()))
                        .thenComparing(exchange -> normalizeUnit(exchange.getToUnit()))
                        .thenComparing(ItemExchangeDTO::getId, Comparator.nullsLast(Long::compareTo)))
                .toList();

        if (Boolean.TRUE.equals(item.getSerialRequired()) && hasFraction(quantity)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.serial_validate_invalid_quantity_integer);
        }

        ConversionPath path = findShortestDirectedPath(
                item.getCode() != null && !item.getCode().isBlank() ? item.getCode() : Objects.toString(itemReference, null),
                source, target, exchanges);
        validateWholeQuantity(
                quantity,
                Boolean.TRUE.equals(path.firstEdge().getWholeQuantityOnly()),
                Boolean.TRUE.equals(item.getSerialRequired()));

        BigDecimal converted = quantity.multiply(path.factor());
        if (Boolean.TRUE.equals(item.getSerialRequired()) && hasFraction(converted)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.serial_validate_invalid_quantity_integer);
        }
        return converted;
    }

    public static Map<String, BigDecimal> convertToAll(
            ItemDTO item,
            BigDecimal quantity,
            String requestedSourceUnit
    ) {
        if (item == null || item.getExchanges() == null) {
            throw missingExchange();
        }
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_quantity_not_positive);
        }
        String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        String sourceUnit = requestedSourceUnit == null || requestedSourceUnit.isBlank()
                ? baseUnit : CodeValidator.validateAndNormalizeUnit(requestedSourceUnit);
        List<ItemExchangeDTO> exchanges = item.getExchanges().stream()
                .filter(ItemExchangeConversionEngine::isUsable)
                .sorted(Comparator.comparing((ItemExchangeDTO exchange) -> normalizeUnit(exchange.getFromUnit()))
                        .thenComparing(exchange -> normalizeUnit(exchange.getToUnit()))
                        .thenComparing(ItemExchangeDTO::getId, Comparator.nullsLast(Long::compareTo)))
                .toList();
        List<ItemExchangeDTO> sourceEdges = exchanges.stream()
                .filter(exchange -> sourceUnit.equals(normalizeUnit(exchange.getFromUnit())))
                .toList();
        if (sourceEdges.isEmpty()) {
            throw missingExchange();
        }
        if (Boolean.TRUE.equals(item.getSerialRequired()) && hasFraction(quantity)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.serial_validate_invalid_quantity_integer);
        }
        ItemExchangeDTO identity = sourceEdges.stream()
                .filter(edge -> sourceUnit.equals(normalizeUnit(edge.getToUnit())))
                .findFirst()
                .orElse(null);
        if (identity != null) {
            validateWholeQuantity(
                    quantity,
                    Boolean.TRUE.equals(identity.getWholeQuantityOnly()),
                    Boolean.TRUE.equals(item.getSerialRequired()));
        }

        Set<String> targets = exchanges.stream()
                .flatMap(exchange -> java.util.stream.Stream.of(
                        normalizeUnit(exchange.getFromUnit()),
                        normalizeUnit(exchange.getToUnit())))
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(java.util.TreeSet::new));
        targets.add(baseUnit);

        Map<String, BigDecimal> result = new LinkedHashMap<>();
        result.put(sourceUnit, quantity);
        for (String target : targets) {
            if (sourceUnit.equals(target)) {
                continue;
            }
            try {
                ConversionPath path = findShortestDirectedPath(
                        item.getCode() != null && !item.getCode().isBlank() ? item.getCode() : Objects.toString(item.getId(), null),
                        sourceUnit,
                        target,
                        exchanges);
                validateWholeQuantity(
                        quantity,
                        Boolean.TRUE.equals(path.firstEdge().getWholeQuantityOnly()),
                        Boolean.TRUE.equals(item.getSerialRequired()));
                result.put(target, quantity.multiply(path.factor()));
            } catch (BusinessException exception) {
                if (Objects.equals(
                        exception.getCode(),
                        ApplicationConstants.ValidationCode
                                .transaction_validate_not_found_quantity_exchange.getCode())) {
                    continue;
                }
                throw exception;
            }
        }
        return result;
    }

    public static Map<String, BigDecimal> convertDirectFromBase(
            ItemDTO item,
            BigDecimal quantity
    ) {
        return convertToAll(item, quantity, item.getUnit());
    }

    private static ConversionPath findShortestDirectedPath(
            Object itemReference,
            String source,
            String target,
            List<ItemExchangeDTO> exchanges
    ) {
        Map<String, List<ItemExchangeDTO>> graph = exchanges.stream()
                .collect(Collectors.groupingBy(
                        exchange -> normalizeUnit(exchange.getFromUnit()),
                        LinkedHashMap::new,
                        Collectors.toList()));

        if (source.equals(target)) {
            ItemExchangeDTO identity = graph.getOrDefault(source, List.of()).stream()
                    .filter(exchange -> target.equals(normalizeUnit(exchange.getToUnit())))
                    .findFirst()
                    .orElseThrow(ItemExchangeConversionEngine::missingExchange);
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
            throw missingExchange();
        }
        BigDecimal expectedFactor = candidates.getFirst().factor();
        if (candidates.stream().anyMatch(path -> path.factor().compareTo(expectedFactor) != 0)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_exchange_path_ambiguous,
                    itemReference, source, target);
        }
        return candidates.getFirst();
    }

    private static boolean isUsable(ItemExchangeDTO exchange) {
        return exchange != null
                && exchange.getFromUnit() != null
                && exchange.getToUnit() != null
                && exchange.getRate() != null
                && exchange.getRate().compareTo(BigDecimal.ZERO) > 0
                && Objects.equals(exchange.getStatus(), ApplicationConstants.ENTITY_ACTIVE);
    }

    private static void validateWholeQuantity(
            BigDecimal quantity,
            boolean wholeQuantityOnly,
            boolean serialRequired
    ) {
        if (!hasFraction(quantity)) {
            return;
        }
        if (serialRequired) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.serial_validate_invalid_quantity_integer);
        }
        if (wholeQuantityOnly) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_exchange_whole_quantity_required,
                    quantity.toPlainString());
        }
    }

    private static boolean hasFraction(BigDecimal quantity) {
        return quantity.stripTrailingZeros().scale() > 0;
    }

    private static String normalizeUnit(String unit) {
        return unit == null ? null : unit.trim().toUpperCase(Locale.ROOT);
    }

    private static BusinessException missingExchange() {
        return new BusinessException(
                ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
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
}
