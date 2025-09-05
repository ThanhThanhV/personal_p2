package com.xdp.inv.dto.response;

/**
 * Interface cho thống kê lot theo warehouse
 */
public interface LotWarehouseStatistic {
    Long getItemId();
    Long getItemCode();
    Long getSiteId();
    Long getWarehouseId();
    Double getAvailable();
    String  getTransType();
}
