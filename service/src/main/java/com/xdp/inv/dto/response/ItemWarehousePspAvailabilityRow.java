package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Data
@Schema(description = "Tồn chính thức một hàng hóa tại một nhà máy và đơn vị cơ sở, đã cộng các kho/vị trí")
public class ItemWarehousePspAvailabilityRow {

    @Schema(description = "ID hàng hóa tại Inventory")
    private Long itemId;

    @Schema(description = "Mã hàng hóa")
    private String itemCode;

    @Schema(description = "Tên hàng hóa hiện tại tại Inventory")
    private String itemName;

    @Schema(description = "ID nhà máy tại Inventory")
    private Long siteId;

    @Schema(description = "Mã nhà máy")
    private String siteCode;

    @Schema(description = "Tên nhà máy hiện tại tại Inventory")
    private String siteName;

    @Schema(description = "Đơn vị cơ sở của số lượng; các đơn vị khác nhau được giữ riêng")
    private String unit;

    @Schema(description = "Tồn hiện tại nếu không truyền ngày; tồn lũy kế trước toDate nếu có ngày")
    private BigDecimal onHand;

    @Schema(description = "Tổng giữ hiện tại của các bucket chính thức thuộc nhà máy và hàng hóa")
    private BigDecimal allocated;

    @Schema(description = "Khả dụng = onHand - allocated, không ép số âm về 0")
    private BigDecimal available;
}
