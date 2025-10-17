package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvTransactionRequest {

    Long index;

    Long id;

    String code;

    Long invHeaderId;

    Long lotId;

    Long itemId;

    String itemCode;

    Long siteId;

    Long warehouseId;

    // Long toSite;

    // Long toWarehouse;

    Double quantity;

    // Vi tri trong kho (Ke)
    String location;

    // Đơn vị tính kg, chiếc, cái
    String unit;

    // Don gia
    Double unitCost;

    String pricingMethod;

    // Thanh tien = unitCost * quantity
    BigDecimal totalAmount;

    String state;

    List<LotPickItem> pickItems;

    List<InvAccountingRequest> account;

    @Builder.Default
    Integer status = ApplicationConstants.ENTITY_ACTIVE;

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
                .siteId(response.getSiteId())
                .warehouseId(response.getWarehouseId())
                //.fromSite(response.getFromSite())
                //.fromWarehouse(response.getFromWarehouse())
                //.toSite(response.getToSite())
                //.toWarehouse(response.getToWarehouse())
                .quantity(response.getQuantity())
                .location(response.getLocation())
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
