package com.xdp.inv.dto.projection;

import java.math.BigDecimal;

public interface InvReceiptDetailProjection {
    Long getId();
    Long getHeaderId();
    String getHeaderCode();
    Long getItemId();
    String getItemCode();
    String getItemName();
    String getUnit();
    BigDecimal getQuantity();
    BigDecimal getUnitCost();
    BigDecimal getTotalAmount();
    Long getWarehouseId();
    Long getSiteId();
    String getRefCode();
    String getRefHeaderCode();
    String getDescription();
    BigDecimal getInvoiceUsedQuantity();
    Boolean getIsDiscountItem();
}
