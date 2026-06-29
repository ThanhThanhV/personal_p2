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

    Instant getReceiverDate();

    String getSiteCode();

    String getWarehouseCode();

    Instant getExpiredDate();

    String getLocationCode();

    String getLocationName();

    String getLocationType();

    Double getQuantity();

    Double getAvailable();

    Double getTotalAmount();

    Integer getStatus();

    String getUnit();

    Double getUnitCost();

}
