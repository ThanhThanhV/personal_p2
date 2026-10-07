package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.LotTransaction;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PeriodicCostTransaction {

    @Schema(description = "ID vật tư / hàng hóa")
    private Long transactionId;

    private String warehouseCode;

    private Long warehouseId;

    private String lotCode;

    private Long lotId;

    private String description;

    private String itemCode;

    private Long itemId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;

    private Long siteId;

    @Schema(description = "Đơn vị tính giao dịch")
    private String unit;

    @Schema(description = "Số lượng giao dịch")
    private BigDecimal quantity;

    @Schema(description = "Số tiền/giá trị")
    private BigDecimal amount;

    @Schema(description = "Ngày giao dịch")
    private Instant transDate;

    @Schema(description = "Loại giao dịch")
    private String transType;

    public PeriodicCostTransaction(
            Long transactionId,
            String warehouseCode,
            Long warehouseId,
            String lotCode,
            Long lotId,
            String description,
            String itemCode,
            Long itemId,
            String siteCode,
            Long siteId,
            String unit,
            BigDecimal quantity,
            BigDecimal totalAmount,
            Instant transDate,
            String type
    ) {
        this.transactionId = transactionId;
        this.description = description;
        this.itemCode = itemCode;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.lotCode = lotCode;
        this.unit = unit;
        this.quantity = quantity;
        this.amount = totalAmount;
        this.transDate = transDate;
        this.transType = type;
        this.warehouseId = warehouseId;
        this.itemId = itemId;
        this.siteId = siteId;
        this.lotId = lotId;
    }

    public PeriodicCostTransaction(LotTransaction tx) {
        this.transactionId = tx.getId();
        this.warehouseId = tx.getWarehouseId();
        this.lotId = tx.getLotId();
        this.itemId = tx.getItemId();
        this.siteId = tx.getSiteId();

        this.unit = tx.getUnit();

        this.quantity = tx.getQuantity() == null
                ? BigDecimal.ZERO
                : tx.getQuantity();

        this.transDate = tx.getCreateDate();

        this.transType = tx.getRefType();

    }
}


