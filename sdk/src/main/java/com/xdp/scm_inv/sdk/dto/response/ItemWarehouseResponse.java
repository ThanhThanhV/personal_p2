package com.xdp.scm_inv.sdk.dto.response;


import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.beans.factory.annotation.Value;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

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

    Double getAvailable();

    Double getOnHand();

    // Thong tin so luong giu
    Double getAllocated();

    Double getAllocatedSo();

    Double getAllocatedGi();

    Double getQuantityPo();

    Double getQuantityPp();

    BigDecimal getLastCost();

    BigDecimal getUnitCost();

    BigDecimal getAverageCost();

    BigDecimal getTotalAmount();

    String getStockUnits();

}
