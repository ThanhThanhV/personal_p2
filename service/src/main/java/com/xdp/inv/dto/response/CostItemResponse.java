package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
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
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "Mã kho hàng")
    private String warehouseCode;
    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    private String pricingMethod;
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    private Double available;
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    private String code;
    @Schema(description = "Đơn vị tính giao dịch")
    private String unit;
    @Schema(description = "Tên đối tượng")
    private String name;

    public static List<CostItemResponse> of(ItemWarehouseResponse item, Map<String,Double> exchanges){
        if (item == null || exchanges == null || exchanges.isEmpty()) {
            return List.of();
        }
        return exchanges.entrySet().stream().map(e -> CostItemResponse.builder()
                        .id(item.getId())
                        .warehouseCode(item.getWarehouseCode())
                        .pricingMethod(item.getPricingMethod())
                        .code(item.getCode())
                        .name(item.getName())
                        .unit(e.getKey())
                        .available(e.getValue())
                        .build())
                .toList();
    }

}
