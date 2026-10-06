package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public interface ItemAuditDetail {

    Long getId();

    Long getAuditId();

    Long getSiteId();
    String getSiteCode();
    String getSiteName();
    Long getWarehouseId();
    String getWarehouseCode();
    String getWarehouseName();
    Long getLocationId();
    String getLocationCode();
    String getLocationName();

    String getAuditCode();

    Long getItemId();

    String getItemName();

    Integer getMinOnHand();

    Integer getMaxOnHand();

    Long getLotId();

    String getItemCode();

    String getLotCode();

    BigDecimal getAuditQuantity();

    BigDecimal getAvailable();

    BigDecimal getDiscrepancy();

    String getReason();

    //INIT, PENDING, Audited ,Missing,Canceled
    String getState();

    String getUnit();

    BigDecimal getTotalAmount();

    BigDecimal getUnitCost();

    Integer getStatus();

}
