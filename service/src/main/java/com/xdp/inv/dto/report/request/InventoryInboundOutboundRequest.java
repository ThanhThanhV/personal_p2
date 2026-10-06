package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.dto.report.response.InvHeaderResponse;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryInboundOutboundRequest {

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    String codeTransaction; // ma giao dich

    String documentNumber; // so chung tu

    LocalDateTime transDate; // ngay giao dich

    @Schema(description = "ID lô hàng")
    Long lotId;

    @Schema(description = "Mã số lô hàng")
    String lotCode;

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    BigDecimal quantity; // so luong
    BigDecimal unitCost; // don gia
    BigDecimal amount; // thanh tien

    String transactionType; // loai giao dich

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "Nhà máy tên")
    String siteName;

    @Schema(description = "Kho tên")
    String warehouseName;

    @Schema(description = "Unit tên")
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
