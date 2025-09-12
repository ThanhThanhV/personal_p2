package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvTransactionRequest {
    private Long index;
    private Long id;
    private String code;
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
    private String pricingMethod;
    //thành tiền  = unitCost * quantity
    private BigDecimal totalAmount;
    private String state;
    private Long lotId;

    private List<LotPickItem> pickItems;

    List<InvAccountingRequest> account;

    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;

    public BigDecimal getTotalAmount() {
        if (unitCost != null && quantity != null) {
            totalAmount = BigDecimal.valueOf(unitCost).multiply(BigDecimal.valueOf(quantity));
        }
        return totalAmount;
    }

    public static InvTransactionRequest of(ItemTransactionResponse response) {
        return InvTransactionRequest.builder()
                .id(response.getId())
                .itemId(response.getItemId())
                .itemCode(response.getItemCode())
                .fromSite(response.getFromSite())
                .fromWarehouse(response.getFromWarehouse())
                .toSite(response.getToSite())
                .toWarehouse(response.getToWarehouse())
                .quantity(response.getQuantity())
                .unit(response.getUnit())
                .unitCost(response.getUnitCost())
                .totalAmount(response.getTotalAmount())
                .state(response.getState())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    public static List<InvTransactionRequest> of(List<ItemTransactionResponse> responses) {
        if (responses == null || responses.isEmpty()) {
            return List.of();
        }
        return responses.stream().map(InvTransactionRequest::of).toList();
    }


}
