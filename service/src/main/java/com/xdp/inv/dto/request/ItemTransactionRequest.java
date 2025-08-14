package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemTransactionRequest {
    private Long index;
    private Long id;
    private Long invHeader;
    private Long itemId;
    private String itemCode;
    private Long fromSite;
    private Long fromWarehouse;
    private Long toSite;
    private Long toWarehouse;
    private Double quantity;
    //Đơn vị tính kg, chiếc, cái
    private String unit;
    //đơn gí
    private Double unitCost;
    //thành tiền  = unitCost * quantity
    private BigDecimal totalAmount;
    private String state;

    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;

    public BigDecimal getTotalAmount() {
        if (unitCost != null && quantity != null) {
            totalAmount = BigDecimal.valueOf(unitCost).multiply(BigDecimal.valueOf(quantity));
        }
        return totalAmount;
    }

    public String getItemCode() {
        if (this.itemCode != null) {
            return this.itemCode.toUpperCase();
        }
        return null;
    }
}
