package com.xdp.inv.dto.report.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryReportResponse {

    private String transactionType; // loại giao dịch: nhập, xuất, điều chuyển, tách, gộp
    private String numberType; // loại số
    private String siteName;
    private String warehouseName;
    private String itemCode;
    private String itemName;
    private String itemGroup; // nhóm hàng
    private String itemType; // loại hàng
    private String unitName;
    private String period;
    private BigDecimal itemTypeTotalValue; // tổng giá trị của loại hàng (tính theo đơn giá)
    private Boolean canceled; // giao dịch đã bị hủy
    private String refCode;
    private String refType;

}
