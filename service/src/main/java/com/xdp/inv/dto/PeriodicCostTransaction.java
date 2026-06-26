package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.LotTransaction;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PeriodicCostTransaction {

    @Schema(description = "ID vật tư / hàng hóa")
    private Long transactionId;

    private String warehouseCode;

    private String lotCode;

    private String description;

    private String itemCode;

    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;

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
            String lotCode,
            String description,
            String itemCode,
            String siteCode,
            String unit,
            Double quantity,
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
        this.quantity = quantity == null ? null : BigDecimal.valueOf(quantity);
        this.amount = totalAmount;
        this.transDate = transDate;
        this.transType = type;
    }

    public PeriodicCostTransaction(LotTransaction tx) {
        this.transactionId = tx.getId();
        this.warehouseCode = tx.getWarehouseCode();
        this.lotCode = tx.getLotCode();
        this.itemCode = tx.getItemCode();
        this.siteCode = tx.getSiteCode();

        this.unit = tx.getUnit();

        this.quantity = tx.getQuantity() == null
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(tx.getQuantity());

        this.transDate = tx.getCreateDate();

        this.transType = tx.getRefType();

    }
}


