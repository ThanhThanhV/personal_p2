package com.xdp.inv.mobile.dto.response;

import java.math.BigDecimal;

public interface ItemAuditDetailMobileResponse {

    Long getAuditId();

    BigDecimal getAuditQuantity();

    BigDecimal getAvailable();

    BigDecimal getDiscrepancy();

    Long getId();

    String getItemCode();

    String getItemName();

    String getLotCode();

    String getState();

    Integer getStatus();

    BigDecimal getTotalAmount();

    String getUnit();

    BigDecimal getUnitCost();

}
