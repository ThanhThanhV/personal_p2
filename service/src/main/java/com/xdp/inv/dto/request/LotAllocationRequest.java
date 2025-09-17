package com.xdp.inv.dto.request;

import lombok.Data;
import java.util.List;

@Data
public class LotAllocationRequest {
    private Long itemId;
    private Long warehouseId;
    private Long siteId;
    private String unit;
    private Double requiredQuantity;
    private String allocationMethod; // FIFO, LIFO, FEFO, AVERAGE
    private String transType; // GI, GI-SO, GI-PROD, etc.
    private Long invHeaderId;
    private Long invTransactionId;
    private List<LotAllocationItem> lotAllocations;
    private String reason;
    private String notes;
}