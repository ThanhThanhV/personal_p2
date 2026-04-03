package com.xdp.inv.dto.report.request;

import com.xdp.inv.dto.report.response.InvHeaderResponse;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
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

    public InventoryInboundOutboundRequest(InvHeaderResponse response) {
        this.itemId = response.getItemId();
        this.codeTransaction = response.getTransactionCode();
        this.documentNumber = response.getDocumentNo();
        this.transDate = response.getTransDate();
        this.lotId = response.getLotId();
        this.siteId = response.getSiteId();
        this.warehouseId = response.getWarehouseId();
        this.quantity = response.getQuantity();
        this.unitCost = Optional.ofNullable(response.getUnitCost()).orElse(BigDecimal.ZERO);
        this.amount = response.getTotalAmount();
        this.transactionType = response.getTransactionType();
        this.canceled = response.getCanceled();
        this.refCode = response.getRefCode();
        this.refType = response.getRefType();
    }

}
