package com.xdp.inv.dto.response;

import java.util.Date;

/**
 * Response DTO cho InvStatistic - Spring Data JPA Projection Interface
 */
public interface InvStatisticResponse {
    
    Long getId();
    String getCode();
    String getName();
    //kỳ kiểm kê
    String getPeriod();
    //ngày kiểm kê
    Date getFromDate();
    Date getToDate();
    String getDescription();
    Integer getStatus();
    String getCreateBy();
    Date getCreateDate();
    String getUpdateBy();
    Date getModifiedDate();
}
