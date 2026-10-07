package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Một lot_transaction của giao dịch xuất, join lot_master qua lot_id")
public record GoodsIssueLotDetail(
        @Schema(description = "ID lot_transaction")
        Long lotTransactionId,

        @Schema(description = "ID lô, nối lot_master qua lot_transaction.lot_id")
        Long lotId,

        @Schema(description = "Mã lô xuất, lấy từ lot_master.code")
        String lotCode,

        @Schema(description = "ID nhà máy trên giao dịch lô")
        Long siteId,

        @Schema(description = "Mã nhà máy")
        String siteCode,

        @Schema(description = "Tên nhà máy")
        String siteName,

        @Schema(description = "ID kho xuất trên giao dịch lô")
        Long warehouseId,

        @Schema(description = "Mã kho xuất")
        String warehouseCode,

        @Schema(description = "Tên kho xuất")
        String warehouseName,

        @Schema(description = "ID vị trí kho xuất")
        Long locationId,

        @Schema(description = "Mã vị trí kho xuất")
        String locationCode,

        @Schema(description = "Tên vị trí kho xuất")
        String locationName,

        @Schema(description = "Đơn vị tính của lô")
        String unit,

        @Schema(description = "Số lượng xuất của lô; âm đối với phiếu hủy")
        BigDecimal quantity,

        @Schema(description = "Đơn giá của đúng lot_transaction")
        BigDecimal unitCost,

        @Schema(description = "Giá gốc của lô tại thời điểm xuất")
        BigDecimal originalUnitCost,

        @Schema(description = "Thành tiền của lô; quantity nhân unitCost")
        BigDecimal amount,

        @Schema(description = "Giá trị giảm tồn của lô; quantity nhân originalUnitCost")
        BigDecimal inventoryAmount,

        @Schema(description = "Chênh lệch của lô; quantity nhân (unitCost - originalUnitCost)")
        BigDecimal costVarianceAmount
) {}
