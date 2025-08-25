package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

/**
 * Request DTO cho việc merge lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotMergeRequest {
    
    private List<Long> sourceLotIds;
    private String reason;
    private Date mergeDate;
    private String targetLotCode;
    private Long targetSiteId;
    private Long targetWarehouseId;
    private String note;
}
