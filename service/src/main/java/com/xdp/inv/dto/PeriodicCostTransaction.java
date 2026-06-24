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

    private Long warehouseId;

    private Long lotId;

    private String description;

    private Long itemId;

    @Schema(description = "ID nhà máy / chi nhánh")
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
            Long warehouseId,
            Long lotId,
            String description,
            Long itemId,
            Long siteId,
            String unit,
            Double quantity,
            BigDecimal totalAmount,
            Instant transDate,
            String type
    ) {
        this.transactionId = transactionId;
        this.description = description;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.lotId = lotId;
        this.unit = unit;
        this.quantity = quantity == null ? null : BigDecimal.valueOf(quantity);
        this.amount = totalAmount;
        this.transDate = transDate;
        this.transType = type;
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
                : BigDecimal.valueOf(tx.getQuantity());

        this.transDate = tx.getCreateDate();

        this.transType = tx.getRefType();

    }
}


