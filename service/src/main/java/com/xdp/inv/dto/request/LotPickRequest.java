package com.xdp.inv.dto.request;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class LotPickRequest {

    private Long invHeaderId;
    private Long transactionId;
    private Long itemId;
    private Long warehouseId;
    private Long siteId;
    private Double quantity;
    private Double unitCost;
    private String unit;
    private String transCode; // GI-SO, GI-PROD, etc.
    private String reason;
    private List<LotPickItem> pickItems;
    private String allocationMethod; // FIFO, LIFO, FEFO, AVERAGE
    private Date pickExpiredDate; // Thời hạn pick (cho reserve)

    public static LotPickRequest pickGoodsReceiver(InvHeader header, InvTransaction transaction, Item item, List<LotPickItem> pickItems) {
        return LotPickRequest.builder()
                .itemId(item.getId())
                .invHeaderId(header.getId())
                .transactionId(transaction.getId())
                .pickExpiredDate(header.getExpiredDate())
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .quantity(transaction.getQuantity())
                .allocationMethod(item.getPricingMethod())
                .unit(transaction.getUnit())
                .unitCost(transaction.getUnitCost())
                .transCode(header.getTransCode())
                .pickItems(pickItems).build();
    }

}
