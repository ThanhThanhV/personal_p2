package com.xdp.inv.dto.response;

import com.xdp.inv.dto.request.LotAllocationItem;
import lombok.Data;
import java.util.List;
import java.util.Map;

@Data
public class LotAllocationResponse {
    private Long itemId;
    private String itemCode;
    private Double requiredQuantity;
    private Double allocatedQuantity;
    private Double remainingQuantity;
    private String allocationMethod;
    private List<LotAllocationItem> allocations;
    private Map<String, Object> summary;
}
