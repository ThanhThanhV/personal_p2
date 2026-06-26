package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public interface ItemAuditDetail {

    Long getId();

    Long getAuditId();

    String getAuditCode();

    Long getItemId();

    String getItemName();

    Integer getMinOnHand();

    Integer getMaxOnHand();

    Long getLotId();

    String getItemCode();

    String getLotCode();

    Double getAuditQuantity();

    Double getAvailable();

    Double getDiscrepancy();

    String getReason();

    //INIT, PENDING, Audited ,Missing,Canceled
    String getState();

    String getUnit();

    BigDecimal getTotalAmount();

    Double getUnitCost();

    Integer getStatus();

}
