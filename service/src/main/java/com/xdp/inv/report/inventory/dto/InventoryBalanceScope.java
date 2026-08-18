package com.xdp.inv.report.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Cấp dữ liệu của báo cáo: theo kho hoặc chi tiết theo vị trí")
public enum InventoryBalanceScope {
    WAREHOUSE,
    LOCATION
}
