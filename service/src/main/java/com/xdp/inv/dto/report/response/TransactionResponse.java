package com.xdp.inv.dto.report.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TransactionResponse {

    Long itemId;
    String itemCode;
    String itemName;
    String unitName;
    String itemGroup;      // nhóm hàng
    String itemType;      // loai hàng

    Long siteId;
    String siteName;

    Long warehouseId;
    String warehouseName;

    String period;

    BigDecimal openingStock; // Tồn đầu kỳ
    BigDecimal inboundDuringPeriod; // Nhập trong kỳ
    BigDecimal outboundDuringPeriod; // Xuất trong kỳ
    BigDecimal endingInventory; // Tồn cuối kỳ

}
