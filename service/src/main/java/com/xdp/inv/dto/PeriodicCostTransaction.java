package com.xdp.inv.dto;

import com.xdp.inv.model.LotTransaction;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Giao dịch dùng để tính giá tồn kho theo kỳ")
public class PeriodicCostTransaction {

    @Schema(description = "ID dòng giao dịch kho")
    private Long transactionId;

    @Schema(description = "Mã kho lấy từ MD")
    private String warehouseCode;

    @Schema(description = "ID kho trong MD")
    private Long warehouseId;

    @Schema(description = "Mã lô hàng")
    private String lotCode;

    @Schema(description = "ID lô hàng tại Inventory")
    private Long lotId;

    @Schema(description = "Diễn giải giao dịch phục vụ tính giá kỳ")
    private String description;

    @Schema(description = "Mã hàng hóa lấy từ MD")
    private String itemCode;

    @Schema(description = "ID hàng hóa trong MD")
    private Long itemId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;

    @Schema(description = "ID nhà máy hoặc chi nhánh trong MD")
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

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public PeriodicCostTransaction(
            Long transactionId, Long warehouseId, String lotCode, Long lotId, String description, Long itemId,
            Long siteId, String unit, BigDecimal quantity, BigDecimal totalAmount, Instant transDate, String type) {
        this.transactionId = transactionId;
        this.warehouseId = warehouseId;
        this.lotCode = lotCode;
        this.lotId = lotId;
        this.description = description;
        this.itemId = itemId;
        this.siteId = siteId;
        this.unit = unit;
        this.quantity = quantity;
        this.amount = totalAmount;
        this.transDate = transDate;
        this.transType = type;
    }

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


