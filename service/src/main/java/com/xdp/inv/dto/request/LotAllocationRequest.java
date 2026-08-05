package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.util.List;

@Data
public class LotAllocationRequest {
    @Schema(description = "ID vật tư / hàng hóa")
    private Long itemId;
    @Schema(description = "ID kho hàng")
    private Long warehouseId;
    @Schema(description = "ID nhà máy / chi nhánh")
    private Long siteId;
    @Schema(description = "Đơn vị tính giao dịch")
    private String unit;
    @Schema(description = "Required số lượng")
    private BigDecimal requiredQuantity;
    private String allocationMethod; // FIFO, LIFO, FEFO, AVERAGE
    private String transType; // GI, GI-SO, GI-PROD, etc.
    @Schema(description = "ID inv đầu phiếu")
    private Long invHeaderId;
    @Schema(description = "ID inv transaction")
    private Long invTransactionId;
    @Schema(description = "Lô hàng allocations")
    private List<LotAllocationItem> lotAllocations;
    @Schema(description = "Reason")
    private String reason;
    @Schema(description = "Notes")
    private String notes;
}
