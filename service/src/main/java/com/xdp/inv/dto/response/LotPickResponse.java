package com.xdp.inv.dto.response;

import com.xdp.inv.dto.request.LotPickItem;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class LotPickResponse {
    private Long invHeaderId;
    private Long invTransactionId;
    private Long itemId;
    private String itemCode;
    private Double requiredQuantity;
    private Double pickedQuantity;
    private Double remainingQuantity;
    private String allocationMethod;
    private Double totalAmount;
    private Integer status;
    private List<LotPickItem> pickItems;
    private Map<String, Object> summary;
    private String message;
    private List<String> warnings;
    private List<String> errors;


}
