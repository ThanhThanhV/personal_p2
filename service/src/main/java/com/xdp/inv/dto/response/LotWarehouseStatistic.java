package com.xdp.inv.dto.response;

/**
 * Interface cho thống kê lot theo warehouse
 */
public interface LotWarehouseStatistic {
    Long getItemId();

    String getPricingMethod();

    String getUnit();

    String getType();

    Long getItemCode();

    Long getSiteId();

    Long getWarehouseId();

    Long getLocationId();
    String getLocationPath();
    String getLocationType();

    Double getAvailable();

    String getTransType();
    
    Double getUnitCost();
}
