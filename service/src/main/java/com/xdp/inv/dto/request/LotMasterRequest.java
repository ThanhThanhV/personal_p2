package com.xdp.inv.dto.request;

import java.math.BigDecimal;
import java.util.Date;

/**
 * Request DTO cho LotMaster
 */
public interface LotMasterRequest {

    // Từ ItemTransaction
    Long getId();
    String getCode();
    Long getInvHeaderId();
    String getTransCode();
    String getType();
    Long getItemId();
    String getItemCode();

    // Long getToSiteId();
    // Long getToWarehouseId();
    // Long getFromSiteId();
    // Long getFromWarehouseId();

    Long getSiteId();
    Long getWarehouseId();

    Long getLocationId();
    String getLocationCode();
    String getLocationType();
    Double getQuantity();
    String getUnit();
    String getBaseUnit();
    Double getCost();
    BigDecimal getTotalAmount();
    String getDescription();
    String getState();
    
    // Từ Item
    String getItemName();
    String getItemDescription();
    Integer getShelfLife();
    String getItemUnit();
    
    // Từ InvHeader (nếu cần)
    Date getTransDate();
    String getInvoiceNo();
    String getInvHeaderCode();
}
