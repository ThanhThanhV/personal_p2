package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
@Data
@AllArgsConstructor
@NoArgsConstructor
public class WarehouseTypeReportResponse {
    private String siteName; // tên nhà máy
    private String warehouse; // tên kho
    private String zone; // tên khu vực
    private String rack; // tên kệ
    private String cell; // tên ô
    private String itemCode; // mã hàng
    private String itemName; // tên hàng
    private String unitName; // đơn vị tính
    private String period;          // yyyy-MM
    private BigDecimal openingQuantity; // số lượng tồn đầu kỳ
    private BigDecimal periodInQuantity; // số lượng nhập trong kỳ
    private BigDecimal periodOutQuantity; // số lượng xuất trong kỳ
    private BigDecimal closingQuantity; // số lượng tồn cuối kỳ
}
