package com.xdp.scm_inv.sdk.dto.response;


import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

public interface ItemWarehouseResponse {

    @Schema(description = "Internal ID of the item-warehouse stock record")
    Long getId();

    @Schema(description = "Internal warehouse ID represented by this stock record")
    Long getWarehouseId();

    @Schema(description = "Internal warehouse-location ID; null for warehouse-level stock")
    Long getLocationId();

    @Schema(description = "Internal site or branch ID represented by this stock record")
    Long getSiteId();

    @Schema(description = "Internal item ID represented by this stock record")
    Long getItemId();

    String getCode();

    String getName();

    // Warehouse
    String getWarehouseCode();

    String getWarehouseName();

    // Location
    String getLocationCode();

    String getLocationName();

    // Site
    String getSiteCode();

    String getSiteName();

    // Item
    String getItemCode();

    String getItemName();

    String getPricingMethod();

    String getUnit();

    BigDecimal getAvailable();

    BigDecimal getOnHand();

    // Thong tin so luong giu
    BigDecimal getAllocated();

    BigDecimal getAllocatedSo();

    BigDecimal getAllocatedGi();

    BigDecimal getAllocatedTransfer();

    BigDecimal getQuantityPo();

    BigDecimal getQuantityPp();

    BigDecimal getLastCost();

    BigDecimal getUnitCost();

    BigDecimal getAverageCost();

    BigDecimal getTotalAmount();

    String getStockUnits();

}
