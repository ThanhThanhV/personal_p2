package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CostItemResponse {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    BigDecimal available;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Tên đối tượng")
    String name;

    public static List<CostItemResponse> of(ItemWarehouseResponse item, Map<String, BigDecimal> exchanges) {
        return of(ItemWarehouseDTO.toDTO(item), exchanges);
    }

    public static List<CostItemResponse> of(ItemWarehouseDTO item, Map<String, BigDecimal> exchanges) {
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
