package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CostItemResponse {
    private Long id;
    private Long warehouseId;
    private String pricingMethod;
    private Double available;
    private String code;
    private String unit;
    private String name;

    public static List<CostItemResponse> of(ItemWarehouseResponse item, Map<String,Double> exchanges){
        if (item == null || exchanges == null || exchanges.isEmpty()) {
            return List.of();
        }
        return exchanges.entrySet().stream().map(e -> CostItemResponse.builder()
                        .id(item.getId())
                        .warehouseId(item.getWarehouseId())
                        .pricingMethod(item.getPricingMethod())
                        .code(item.getCode())
                        .name(item.getName())
                        .unit(e.getKey())
                        .available(e.getValue())
                        .build())
                .toList();
    }

}
