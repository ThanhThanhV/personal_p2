package com.xdp.inv.dto.response;

import java.util.Date;

/**
 * Response DTO cho InvStatistic - Spring Data JPA Projection Interface
 */
public interface InvAuditResponse {

    Long getId();

    String getCode();

    String getName();

    //kỳ kiểm kê
    String getPeriod();

    Long getWarehouseId();

    Long getSiteId();

    String getPurpose();

    //ngày kiểm kê
    Date getFromDate();

    Date getToDate();

    String getInvolveId();

    String getDescription();

    Integer getStatus();

    String getCreateBy();

    Date getCreateDate();

    String getUpdateBy();

    Date getModifiedDate();


}
