package com.xdp.inv.dto.response;

import java.util.Date;

/**
 * Response DTO cho LotMaster - Spring Data JPA Projection Interface
 */
public interface LotMasterResponse {

    Long getId();

    String getCode();

    String getItemCode();

    String getItemName();

    Long getItemId();

    Date getReceiverDate();

    Long getSiteId();

    Long getWarehouseId();

    Date getExpiredDate();

    Long getLocationId();

    String getLocationCode();

    String getLocationType();

    String getLocationName();

    Double getQuantity();

    Double getAvailable();

    Double getTotalAmount();

    Integer getStatus();

    String getUnit();

    Double getUnitCost();

}
