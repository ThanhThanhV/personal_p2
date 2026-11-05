package com.xdp.inv.service.support;

import com.xdp.scm_inv.sdk.dto.ItemBaseDTO;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;

public class MdUnitConverter {

    public static Map<String, BigDecimal> convertToBaseQuantity(
            Map<String, Double> quantityByRefCode,
            Map<String, ItemBaseDTO> itemBaseDTOByMap,
            Map<String, ItemDTO> itemDTOByMap) {

        Map<String, BigDecimal> convertedMap = new HashMap<>(quantityByRefCode.size());

        quantityByRefCode.forEach((refCode, value) -> {
            ItemBaseDTO itemBaseDTO = itemBaseDTOByMap.getOrDefault(refCode, new ItemBaseDTO());
            if (itemBaseDTO == null) return;

            ItemDTO itemDTO = itemDTOByMap.get(itemBaseDTO.getItemCode());
            if (itemDTO == null) return;

            Map<String, BigDecimal> itemExchangeByMap = MdUnitConverter.convertAll(itemDTO, itemBaseDTO.getUnit(), itemBaseDTO.getQuantity());
            BigDecimal baseQuantity = itemExchangeByMap.getOrDefault(itemDTO.getUnit(), BigDecimal.ZERO);

            convertedMap.put(refCode, baseQuantity);
        });

        return convertedMap;
    }

    /**
     * Quy doi tu 1 don vi bat ky sang tat ca cac don vi khac (Theo quan he trong exchangeRates)
     */
    public static Map<String, BigDecimal> convertAll(ItemDTO itemDTO, String unitBase, BigDecimal baseQuantity) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        if (unitBase == null || itemDTO == null || itemDTO.getExchanges() == null) {
            return result;
        }
        String normalizedBaseUnit = CodeValidator.validateAndNormalizeUnit(unitBase);

        List<ItemExchangeDTO> itemExchangeDTOs = itemDTO.getExchanges();
        if (ObjectUtils.isEmpty(itemExchangeDTOs)) {
            result.put(normalizedBaseUnit, baseQuantity);
            return result;
        }

        // Giai doan 1 chi di theo chieu cau hinh fromUnit -> toUnit.
        Map<String, List<ConversionEdge>> graph = buildGraph(itemExchangeDTOs);

        // Tim tat ca cac quy doi tu unitBase
        result.put(normalizedBaseUnit, baseQuantity);
        Map<String, Integer> depth = new HashMap<>();
        depth.put(normalizedBaseUnit, 0);
        Queue<String> queue = new ArrayDeque<>();
        queue.add(normalizedBaseUnit);

        while (!queue.isEmpty()) {
            String current = queue.poll();
            BigDecimal qty = result.get(current);
            List<ConversionEdge> edges = graph.getOrDefault(current, List.of());
            for (ConversionEdge edge : edges) {
                BigDecimal converted = qty.multiply(edge.rate);
                if (!result.containsKey(edge.to)) {
                    result.put(edge.to, converted);
                    depth.put(edge.to, depth.get(current) + 1);
                    queue.add(edge.to);
                } else if (Objects.equals(depth.get(edge.to), depth.get(current) + 1)
                        && result.get(edge.to).compareTo(converted) != 0) {
                    throw new IllegalArgumentException(
                            "Ambiguous shortest conversion paths from " + normalizedBaseUnit + " to " + edge.to);
                }
            }
        }

        return result;
    }

    private static Map<String, List<ConversionEdge>> buildGraph(List<ItemExchangeDTO> exchanges) {
        Map<String, List<ConversionEdge>> graph = new HashMap<>();

        for (ItemExchangeDTO exchange : exchanges) {
            if (exchange.getFromUnit() == null || exchange.getToUnit() == null || 
                exchange.getRate() == null || exchange.getRate().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            addEdge(
                    graph,
                    CodeValidator.validateAndNormalizeUnit(exchange.getFromUnit()),
                    CodeValidator.validateAndNormalizeUnit(exchange.getToUnit()),
                    exchange.getRate());
        }

        return graph;
    }

    private static void addEdge(Map<String, List<ConversionEdge>> graph,
                                String from,
                                String to,
                                BigDecimal rate) {
        graph.computeIfAbsent(from, k -> new ArrayList<>())
                .add(new ConversionEdge(to, rate));
    }

    private record ConversionEdge(String to, BigDecimal rate) {
    }

}
