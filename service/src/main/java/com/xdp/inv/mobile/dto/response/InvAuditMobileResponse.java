package com.xdp.inv.mobile.dto.response;

import java.time.Instant;

public interface InvAuditMobileResponse {

    Long getId();

    Integer getStatus();

    String getCode();

    Long getSiteId();

    Long getWarehouseId();

    Instant getFromDate();

    Instant getToDate();

}
