package com.xdp.inv.dto.report.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TransactionResponse {

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;
    @Schema(description = "Unit tên")
    String unitName;
    String itemGroup;      // nhóm hàng
    String itemType;      // loai hàng

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;
    @Schema(description = "Nhà máy tên")
    String siteName;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;
    @Schema(description = "Kho tên")
    String warehouseName;

    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    String period;

    BigDecimal openingStock; // Tồn đầu kỳ
    BigDecimal inboundDuringPeriod; // Nhập trong kỳ
    BigDecimal outboundDuringPeriod; // Xuất trong kỳ
    BigDecimal endingInventory; // Tồn cuối kỳ

}
