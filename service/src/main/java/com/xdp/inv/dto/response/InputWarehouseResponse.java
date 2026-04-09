package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InputWarehouseResponse {
    private Long warehouseId;
    private String warehouseCode;
    private String warehouseName;
    private String itemCode;
    private List<InputItemsResponse> inputItems;
}
