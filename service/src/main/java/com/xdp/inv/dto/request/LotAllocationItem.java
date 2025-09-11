package com.xdp.inv.dto.request;

import lombok.Data;

@Data
public class LotAllocationItem {
    private Long lotId;
    private String lotCode;
    private Double availableQuantity;
    private Double allocatedQuantity;
    private Double unitCost;
    private String expiredDate;
    private String receiverDate;
    private Integer priority; // 1 = highest priority
    private String notes;
}
