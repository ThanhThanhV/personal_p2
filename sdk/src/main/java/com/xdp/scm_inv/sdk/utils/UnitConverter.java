package com.xdp.scm_inv.sdk.utils;

import com.xdp.scm_inv.sdk.dto.ItemBaseDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.apache.commons.lang3.ObjectUtils;

import java.util.*;

public class UnitConverter {

    public static Map<String, Double> convertToBaseQuantity(
            Map<String, Double> quantityByRefCode,
            Map<String, ItemBaseDTO> itemBaseDTOByMap,
            Map<Long, ItemDTO> itemDTOByMap) {

        Map<String, Double> convertedMap = new HashMap<>(quantityByRefCode.size());

        quantityByRefCode.forEach((refCode, value) -> {
            ItemBaseDTO itemBaseDTO = itemBaseDTOByMap.getOrDefault(refCode, new ItemBaseDTO());
            if (itemBaseDTO == null) return;

            ItemDTO itemDTO = itemDTOByMap.get(itemBaseDTO.getItemId());
            if (itemDTO == null) return;

            Map<String, Double> itemExchangeByMap = UnitConverter.convertAll(itemDTO, itemBaseDTO.getUnit(), itemBaseDTO.getQuantity());
            double baseQuantity = itemExchangeByMap.getOrDefault(itemDTO.getUnit(), 0.0);

            convertedMap.put(refCode, baseQuantity);
        });

        return convertedMap;
    }

    /**
     * Quy đổi từ một đơn vị bất kỳ sang tất cả đơn vị khác (theo quan hệ trong exchangeRates)
     */
    public static Map<String, Double> convertAll(ItemDTO itemDTO, String unitBase, double baseQuantity) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (unitBase == null || itemDTO == null || itemDTO.getItemExchangeDTOs() == null) {
            return result;
        }

        List<ItemExchangeDTO> itemExchangeDTOs = itemDTO.getItemExchangeDTOs();
        if (ObjectUtils.isEmpty(itemExchangeDTOs)) {
            result.put(unitBase, baseQuantity);
            return result;
        }

        // Xây đồ thị 2 chiều giữa các đơn vị
        Map<String, List<ConversionEdge>> graph = buildGraph(itemExchangeDTOs);

        // BFS tìm tất cả quy đổi từ unitBase
        result.put(unitBase, baseQuantity);
        Queue<String> queue = new LinkedList<>();
        queue.add(unitBase);

        while (!queue.isEmpty()) {
            String current = queue.poll();
            double qty = result.get(current);
            List<ConversionEdge> edges = graph.getOrDefault(current, List.of());
            for (ConversionEdge edge : edges) {
                double converted = qty * edge.rate;
                if (!result.containsKey(edge.to)) {
                    result.put(edge.to, converted);
                    queue.add(edge.to);
                }
            }
        }

        return result;
    }

    private static Map<String, List<ConversionEdge>> buildGraph(List<ItemExchangeDTO> itemExchangeDTOs) {
        Map<String, List<ConversionEdge>> graph = new HashMap<>();
        for (ItemExchangeDTO itemExchangeDTO : itemExchangeDTOs) {
            // forward: fromUnit → toUnit
            graph.computeIfAbsent(itemExchangeDTO.getFromUnit(), k -> new ArrayList<>())
                    .add(new ConversionEdge(itemExchangeDTO.getToUnit(), itemExchangeDTO.getRate()));
            // reverse: toUnit → fromUnit
            graph.computeIfAbsent(itemExchangeDTO.getToUnit(), k -> new ArrayList<>())
                    .add(new ConversionEdge(itemExchangeDTO.getFromUnit(), 1.0 / itemExchangeDTO.getRate()));
        }
        return graph;
    }

    private record ConversionEdge(String to, double rate) {
    }

}
