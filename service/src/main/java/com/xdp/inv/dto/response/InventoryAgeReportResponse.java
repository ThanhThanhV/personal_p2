package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class InventoryAgeReportResponse {
    private String inventoryAgeGroup; //số ngày tồn kho
    private String itemCode; // mã hàng hóa
    private String itemName; // tên hàng hóa
    private String siteName; // tên nhà máy
    private String warehouseName; // tên kho hàng
    private Double totalAvailable; // tổng số lượng tồn kho
}
