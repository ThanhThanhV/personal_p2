package com.xdp.inv.mobile.dto.response;

import java.math.BigDecimal;

public interface ItemAuditDetailMobileResponse {

    Long getId();

    String getState();

    String getLotCode();

    String getItemName();

    BigDecimal getDiscrepancy();

    Integer getStatus();

    BigDecimal getAvailable();

    BigDecimal getTotalAmount();

    BigDecimal getUnitCost();

    String getUnit();

}
