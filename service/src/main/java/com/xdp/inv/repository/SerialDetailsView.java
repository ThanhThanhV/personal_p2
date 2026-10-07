package com.xdp.inv.repository;

import java.math.BigDecimal;

/** Projection master va ton hien tai cua man hinh chi tiet serial. */
public interface SerialDetailsView {

    Long getSerialId();
    String getSerialCode();
    String getSupplierSerialCode();
    String getSourceType();
    String getMasterState();
    Long getSourceTransactionId();
    Long getItemId();
    String getItemCode();
    String getItemName();
    Long getInventoryId();
    Long getLotId();
    String getLotCode();
    Long getSiteId();
    String getSiteCode();
    String getSiteName();
    Long getWarehouseId();
    String getWarehouseCode();
    String getWarehouseName();
    Long getLocationId();
    String getLocationCode();
    String getLocationName();
    String getInventoryState();
    BigDecimal getQuantity();
}
