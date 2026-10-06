package com.xdp.inv.dto.report.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryAgeReportResponse {

    private String inventoryAgeGroup; //số ngày tồn kho
    private String itemCode; // mã hàng hóa
    private String itemName; // tên hàng hóa
    private String siteName; // tên nhà máy
    private String warehouseName; // tên kho hàng
    private Double totalAvailable; // tổng số lượng tồn kho
    
}
