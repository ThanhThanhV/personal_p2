package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemTransactionRequest {
    private Long id;
    private Long invHeader;
    private Long itemId;
    private String itemCode;
    private Long fromSite;
    private Long fromWarehouse;
    private Long toSite;
    private Long toWarehouse;
    private Double quantity;
    private String unit;
    private Double unitCost;
    private Double totalAmount;
    private String state;
    
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
}
