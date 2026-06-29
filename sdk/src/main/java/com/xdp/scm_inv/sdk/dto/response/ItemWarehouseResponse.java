package com.xdp.scm_inv.sdk.dto.response;


import java.math.BigDecimal;

public interface ItemWarehouseResponse {

    Long getId();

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

    BigDecimal getQuantityPo();

    BigDecimal getQuantityPp();

    BigDecimal getLastCost();

    BigDecimal getUnitCost();

    BigDecimal getAverageCost();

    BigDecimal getTotalAmount();

    String getStockUnits();

}
