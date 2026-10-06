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
