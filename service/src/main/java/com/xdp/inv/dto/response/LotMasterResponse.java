package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * Response DTO cho LotMaster - Spring Data JPA Projection Interface
 */
public interface LotMasterResponse {

    Long getId();

    String getCode();

    String getItemCode();

    String getItemName();

    Long getItemId();

    Instant getReceiverDate();

    Long getSiteId();

    Long getWarehouseId();

    Instant getExpiredDate();

    Long getLocationId();

    String getLocationType();

    Double getQuantity();

    Double getAvailable();

    Double getTotalAmount();

    Integer getStatus();

    String getUnit();

    Double getUnitCost();

}
