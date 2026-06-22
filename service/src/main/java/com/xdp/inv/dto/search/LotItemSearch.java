package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LotItemSearch {
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;
    @Schema(description = "ID kho hàng")
    Long warehouseId;
    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    public String getUnit() {
        if (unit == null) {
            unit = "#";
        }
        return unit;
    }

}
