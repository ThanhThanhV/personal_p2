package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Tổng tồn theo nhóm được chọn và đơn vị")
public class ItemWarehouseAvailabilitySummary {

    @Schema(description = "ID nhà máy tại Inventory")
    private Long siteId;

    @Schema(description = "Mã nhà máy")
    private String siteCode;

    @Schema(description = "Tên nhà máy hiện tại tại Inventory")
    private String siteName;

    @Schema(description = "ID hàng hóa khi nhóm theo hàng hóa")
    private Long itemId;

    @Schema(description = "Mã hàng hóa")
    private String itemCode;

    @Schema(description = "Tên hàng hóa")
    private String itemName;

    @Schema(description = "ID kho khi nhóm theo kho")
    private Long warehouseId;

    @Schema(description = "Mã kho")
    private String warehouseCode;

    @Schema(description = "Tên kho")
    private String warehouseName;

    @Schema(description = "Đơn vị cơ sở của tổng")
    private String unit;

    @Schema(description = "Tổng tồn các hàng hóa khớp bộ lọc trong nhóm và đơn vị này")
    private BigDecimal onHand;

    @Schema(description = "Tổng giữ hiện tại tương ứng các dòng chi tiết trong nhóm và đơn vị này")
    private BigDecimal allocated;

    @Schema(description = "Tổng khả dụng = onHand - allocated, không ép số âm về 0")
    private BigDecimal available;
}
