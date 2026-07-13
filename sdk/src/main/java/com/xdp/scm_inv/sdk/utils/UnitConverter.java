package com.xdp.scm_inv.sdk.utils;

import com.xdp.scm_inv.sdk.dto.ItemBaseDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.*;

public class UnitConverter {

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

            Map<String, BigDecimal> itemExchangeByMap = UnitConverter.convertAll(itemDTO, itemBaseDTO.getUnit(), itemBaseDTO.getQuantity());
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

        List<ItemExchangeDTO> itemExchangeDTOs = itemDTO.getExchanges();
        if (ObjectUtils.isEmpty(itemExchangeDTOs)) {
            result.put(unitBase, baseQuantity);
            return result;
        }

        // Do thi 2 chieu giua cac don vi
        Map<String, List<ConversionEdge>> graph = buildGraph(itemExchangeDTOs);

        // Tim tat ca cac quy doi tu unitBase
        result.put(unitBase, baseQuantity);
        Queue<String> queue = new LinkedList<>();
        queue.add(unitBase);

        while (!queue.isEmpty()) {
            String current = queue.poll();
            BigDecimal qty = result.get(current);
            List<ConversionEdge> edges = graph.getOrDefault(current, List.of());
            for (ConversionEdge edge : edges) {
                BigDecimal converted = qty.multiply(edge.rate);
                if (!result.containsKey(edge.to)) {
                    result.put(edge.to, converted);
                    queue.add(edge.to);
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
            addEdge(graph, exchange.getFromUnit(), exchange.getToUnit(), exchange.getRate());
            addEdge(graph, exchange.getToUnit(), exchange.getFromUnit(),
                    BigDecimal.ONE.divide(exchange.getRate(), 12, java.math.RoundingMode.HALF_UP));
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
