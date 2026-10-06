package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InputWarehouseResponse {
    @Schema(description = "ID kho hàng")
    private Long warehouseId;
    @Schema(description = "Kho mã")
    private String warehouseCode;
    @Schema(description = "Kho tên")
    private String warehouseName;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Input items")
    private List<InputItemsResponse> inputItems;
}
