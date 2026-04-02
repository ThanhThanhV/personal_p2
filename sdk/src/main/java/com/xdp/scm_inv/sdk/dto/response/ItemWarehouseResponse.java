package com.xdp.scm_inv.sdk.dto.response;


import org.springframework.beans.factory.annotation.Value;

import java.util.List;
import java.util.Map;

public interface ItemWarehouseResponse {

    Long getId();

    String getCode();

    String getName();

    // Warehouse
    Long getWarehouseId();

    String getWarehouseCode();

    String getWarehouseName();

    // Location
    Long getLocationId();

    String getLocationCode();

    String getLocationName();

    // Site
    Long getSiteId();

    String getSiteCode();

    String getSiteName();

    // Item
    Long getItemId();

    String getItemCode();

    String getItemName();

    String getPricingMethod();

    String getUnit();

    Double getAvailable();

    Double getOnHand();

    // Thong tin so luong giu
    Double getAllocated();

    Double getAllocatedSo();

    Double getAllocatedGi();

    Double getLastCost();

    Double getUnitCost();

    @Value("#{T(com.fasterxml.jackson.databind.ObjectMapper).newInstance().readValue(target.stockUnits, T(java.util.List))}")
    List<Map<String, Object>> getStockUnits();

}
