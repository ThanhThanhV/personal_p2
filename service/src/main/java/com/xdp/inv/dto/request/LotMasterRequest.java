package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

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

    String getSiteCode();

    Long getWarehouseId();

    String getWarehouseCode();

    Long getLocationId();

    String getLocationCode();

    String getLocationType();

    BigDecimal getQuantity();

    String getUnit();

    String getBaseUnit();

    BigDecimal getCost();

    BigDecimal getTotalAmount();

    String getDescription();

    String getState();

    // Từ Item
    String getItemName();

    String getItemDescription();

    Integer getShelfLife();

    String getItemUnit();

    // Từ InvHeader (nếu cần)
    Instant getTransDate();

    String getInvoiceNo();

    String getInvHeaderCode();
}
