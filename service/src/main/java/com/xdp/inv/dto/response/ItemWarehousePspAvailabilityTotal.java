package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Data
@Schema(description = "Tổng các hàng hóa khớp bộ lọc tại một nhà máy, tách riêng từng đơn vị")
public class ItemWarehousePspAvailabilityTotal {

    @Schema(description = "ID nhà máy tại Inventory")
    private Long siteId;

    @Schema(description = "Mã nhà máy")
    private String siteCode;

    @Schema(description = "Tên nhà máy hiện tại tại Inventory")
    private String siteName;

    @Schema(description = "Đơn vị cơ sở của tổng; không cộng lẫn các đơn vị")
    private String unit;

    @Schema(description = "Tổng tồn các hàng hóa khớp bộ lọc tại nhà máy và đơn vị này")
    private BigDecimal onHand;

    @Schema(description = "Tổng giữ hiện tại tương ứng các dòng chi tiết tại nhà máy và đơn vị này")
    private BigDecimal allocated;

    @Schema(description = "Tổng khả dụng = onHand - allocated, không ép số âm về 0")
    private BigDecimal available;
}
