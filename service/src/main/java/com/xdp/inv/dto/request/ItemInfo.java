package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
public class ItemInfo {
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    private final String code;
    @Schema(description = "Tên đối tượng")
    private final String name;
    @Schema(description = "Unit tên")
    private final String unitName;
    @Schema(description = "Goods nhóm tên")
    private final String goodsGroupName;
    @Schema(description = "Goods loại tên")
    private final String goodsTypeName;
    @Schema(description = "Pricing method")
    private final String pricingMethod;
}
