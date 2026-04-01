package com.xdp.inv.dto.request;

import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class InventoryInboundOutboundRequest {

    Long itemId;
    String codeTransaction; // ma giao dich
    String documentNumber; // so chung tu
    LocalDateTime transDate; // ngay giao dich
    Long lotId;
    Long siteId;
    Long warehouseId;
    BigDecimal quantity; // so luong
    BigDecimal unitCost; // don gia
    BigDecimal amount; // thanh tien
    String transactionType; // loai giao dich
    String itemCode;
    String itemName;
    String lotCode;
    String siteName;
    String warehouseName;
    String unitName;
    Boolean canceled; // da bi huy hay chua
    String refCode; // ma tham chieu (neu co)
    String refType; // loai tham chieu (neu co)

    public InventoryInboundOutboundRequest(
            Long itemId,
            String codeTransaction,
            String documentNumber,
            LocalDateTime transDate,
            Long lotId,
            Long siteId,
            Long warehouseId,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal amount,
            String transactionType,
            Boolean canceled,
            String refCode,
            String refType
    ){
        this.itemId = itemId;
        this.codeTransaction = codeTransaction;
        this.documentNumber = documentNumber;
        this.transDate = transDate;
        this.lotId = lotId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.quantity = quantity;
        this.unitCost = unitCost;
        this.amount = amount;
        this.transactionType = transactionType;
        this.canceled = canceled;
        this.refCode = refCode;
        this.refType = refType;
    }

}
