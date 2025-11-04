package com.xdp.inv.utils;

import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.apache.commons.lang3.ObjectUtils;

import java.util.*;

public class UnitConverter {

    /**
     * Tìm tất cả quy đổi từ một đơn vị gốc sang các đơn vị khác (dù nhiều tầng)
     */
    public static Map<String, Double> convertAll(ItemDTO itemDTO, double baseQuantity) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (itemDTO.getUnit() == null) return result;

        String baseUnit = itemDTO.getUnit();
        List<ItemExchangeDTO> exchangeDTOs = itemDTO.getItemExchangeDTOs();
        if (ObjectUtils.isEmpty(exchangeDTOs)) {
            result.put(baseUnit, baseQuantity);
            return result;
        }

        // Đồ thị quy đổi 2 chiều
        Map<String, List<ConversionEdge>> graph = buildGraph(exchangeDTOs);

        // BFS quy đổi
        result.put(baseUnit, baseQuantity);
        Queue<String> queue = new LinkedList<>();
        queue.add(baseUnit);

        while (!queue.isEmpty()) {
            String currentUnit = queue.poll();
            double currentQuantity = result.get(currentUnit);

            List<ConversionEdge> edges = graph.getOrDefault(currentUnit, List.of());
            for (ConversionEdge edge : edges) {
                double convertedQty = currentQuantity * edge.rate;
                if (!result.containsKey(edge.to)) {
                    result.put(edge.to, convertedQty);
                    queue.add(edge.to);
                }
            }
        }

        return result;
    }

    private static Map<String, List<ConversionEdge>> buildGraph(List<ItemExchangeDTO> exchangeDTOs) {
        Map<String, List<ConversionEdge>> graph = new HashMap<>();
        for (ItemExchangeDTO exchangeDTO : exchangeDTOs) {
            graph.computeIfAbsent(exchangeDTO.getFromUnit(), k -> new ArrayList<>())
                    .add(new ConversionEdge(exchangeDTO.getToUnit(), exchangeDTO.getRate()));

            // thêm chiều ngược lại
            graph.computeIfAbsent(exchangeDTO.getToUnit(), k -> new ArrayList<>())
                    .add(new ConversionEdge(exchangeDTO.getFromUnit(), 1.0 / exchangeDTO.getRate()));
        }
        return graph;
    }

    private record ConversionEdge(String to, double rate) {
    }

}
