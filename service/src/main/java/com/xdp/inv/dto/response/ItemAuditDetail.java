package com.xdp.inv.dto.response;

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

    String getReason();

    //INIT, PENDING, Audited ,Missing,Canceled
    String getState();

    String getUnit();
    Double getTotalAmount();

    Double getUnitCost();
}
