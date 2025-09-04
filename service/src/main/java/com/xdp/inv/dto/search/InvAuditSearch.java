package com.xdp.inv.dto.search;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * Search DTO cho InvStatistic
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvAuditSearch {

    @Builder.Default
    private Long siteId =-1L;
    @Builder.Default
    private Long warehouseId=-1L;

    @Builder.Default
    private String code = "#";
    @Builder.Default
    private String period = "#";
    private Date fromDate;
    private Date toDate;
    @Builder.Default
    private Integer status = -1;


    public Long getSiteId() {
        if (siteId == null) {
            siteId = -11L;
        }
        return siteId;
    }

    public Long getWarehouseId() {
        if (warehouseId == null) {
            warehouseId = -11L;
        }
        return warehouseId;
    }

    public String getCode() {
        if (code == null || code.isEmpty()) {
            return "#";
        }
        return code.toUpperCase();
    }

    public String getPeriod() {
        if (period == null || period.isEmpty()) {
            return "#";
        }
        return period.toUpperCase();
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }

}
