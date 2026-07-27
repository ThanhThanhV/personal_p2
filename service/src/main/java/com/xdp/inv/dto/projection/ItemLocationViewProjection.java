package com.xdp.inv.dto.projection;

import java.math.BigDecimal;
import java.time.Instant;

public interface ItemLocationViewProjection {
    Long getId();
    Long getSiteId();
    String getSiteCode();
    String getSiteName();
    Long getWarehouseId();
    String getWarehouseCode();
    String getWarehouseName();
    String getWarehouseType();
    Long getLocationId();
    String getLocationCode();
    String getLocationName();
    String getLocationType();
    String getLocationPathCode();
    String getLocationPathName();
    String getLocationPolicy();
    Long getItemId();
    String getItemCode();
    String getItemSku();
    String getItemName();
    Long getLotId();
    String getLotCode();
    Instant getLotReceiverDate();
    Instant getLotExpiredDate();
    String getUnit();
    BigDecimal getOnHand();
    BigDecimal getAllocated();
    BigDecimal getAvailable();
    BigDecimal getAllocatedSo();
    BigDecimal getAllocatedGi();
    Integer getStatus();
    Instant getCreateDate();
    Instant getModifiedDate();
}
