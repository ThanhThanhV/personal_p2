package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.Set;

/** So luong deu theo don vi kiem ke; available goc khong phai han muc dieu chinh. */
public record AuditAdjustmentTransactionOption(
        String refType,
        String refHeaderCode,
        @Schema(description = "Mã chi tiết kiểm kê; hiện chưa có mã nên trả null, không dùng mã phiếu thay thế")
        String refCode,
        @Schema(description = "ID chi tiết kiểm kê, dùng để liên kết và kiểm tra hạn mức")
        Long refId,
        Long auditId,
        Long itemId,
        String itemCode,
        String itemName,
        Long lotId,
        String lotCode,
        Long siteId,
        @Schema(description = "Mã nhà máy theo lô")
        String siteCode,
        @Schema(description = "Tên nhà máy theo lô")
        String siteName,
        Long warehouseId,
        @Schema(description = "Mã kho theo lô")
        String warehouseCode,
        @Schema(description = "Tên kho theo lô")
        String warehouseName,
        Long locationId,
        String locationCode,
        String locationName,
        String unit,
        BigDecimal unitCost,
        BigDecimal discrepancy,
        BigDecimal approvedQuantity,
        BigDecimal pendingQuantity,
        BigDecimal draftQuantity,
        @Schema(description = "abs(discrepancy) - đã duyệt - chờ duyệt - nháp. Chỉ trả dòng có remainingQuantity > 0")
        BigDecimal remainingQuantity,
        @Schema(description = "Các phiếu đang chiếm hạn mức, gồm nháp/chờ duyệt/đã duyệt")
        Set<String> usedDocumentCodes
) {
}
