package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class LotAllocationItem {
    @Schema(description = "ID lô hàng")
    private Long lotId;
    @Schema(description = "Mã số lô hàng")
    private String lotCode;
    @Schema(description = "Available số lượng")
    private BigDecimal availableQuantity;
    @Schema(description = "Allocated số lượng")
    private BigDecimal allocatedQuantity;
    @Schema(description = "Đơn giá vốn vật tư")
    private BigDecimal unitCost;
    @Schema(description = "Ngày hết hạn giao dịch")
    private String expiredDate;
    @Schema(description = "Receiver ngày")
    private String receiverDate;
    private Integer priority; // 1 = highest priority
    @Schema(description = "Notes")
    private String notes;
}
