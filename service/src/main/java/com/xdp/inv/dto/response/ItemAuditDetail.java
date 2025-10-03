package com.xdp.inv.dto.response;

import java.math.BigDecimal;

public interface ItemAuditDetail {

    Long getId();

    Long getAuditId();

    Long getItemId();

    String getItemName();

    Long getLotId();

    String getItemCode();

    String getLotCode();

    Double getAuditQuantity();

    Double getAvailable();

    Double getDiscrepancy();

    Integer minOnHand();

    Integer maxOnHand();

    String getReason();

    //INIT, PENDING, Audited ,Missing,Canceled
    String getState();

    String getUnit();

    BigDecimal getTotalAmount();

    Double getUnitCost();

    Integer getStatus();

}
