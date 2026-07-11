package com.xdp.inv.dto.response;

import java.time.Instant;

/**
 * Response DTO cho InvStatistic - Spring Data JPA Projection Interface
 */
public interface InvAuditResponse {

    Long getId();

    String getCode();

    String getName();

    //kỳ kiểm kê
    String getPeriod();

    String getWarehouseCode();

    String getSiteCode();

    String getPurpose();

    //ngày kiểm kê
    Instant getFromDate();

    Instant getToDate();

    String getInvolveId();

    String getDescription();

    Integer getStatus();

    String getCreateBy();

    Instant getCreateDate();

    String getUpdateBy();

    Instant getModifiedDate();

}
