package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.Set;

/** So luong deu theo don vi kiem ke; available goc khong phai han muc dieu chinh. */
@Schema(description = "Dòng kiểm kê còn hạn mức cho phép điều chỉnh")
public record AuditAdjustmentTransactionOption(
        @Schema(description = "Loại tham chiếu nghiệp vụ")
        String refType,

        @Schema(description = "Mã đầu phiếu tham chiếu")
        String refHeaderCode,

        @Schema(description = "Mã chi tiết kiểm kê; hiện chưa có mã nên trả null, không dùng mã phiếu thay thế")
        String refCode,

        @Schema(description = "ID chi tiết kiểm kê, dùng để liên kết và kiểm tra hạn mức")
        Long refId,

        @Schema(description = "ID phiếu kiểm kê")
        Long auditId,

        @Schema(description = "ID hàng hóa trong MD")
        Long itemId,

        @Schema(description = "Mã hàng hóa lấy từ MD")
        String itemCode,

        @Schema(description = "Tên hàng hóa lấy từ MD")
        String itemName,

        @Schema(description = "ID lô hàng tại Inventory")
        Long lotId,

        @Schema(description = "Mã lô hàng")
        String lotCode,

        @Schema(description = "ID nhà máy hoặc chi nhánh trong MD")
        Long siteId,

        @Schema(description = "Mã nhà máy theo lô")
        String siteCode,

        @Schema(description = "Tên nhà máy theo lô")
        String siteName,

        @Schema(description = "ID kho trong MD")
        Long warehouseId,

        @Schema(description = "Mã kho theo lô")
        String warehouseCode,

        @Schema(description = "Tên kho theo lô")
        String warehouseName,

        @Schema(description = "ID vị trí trong MD; null khi dữ liệu thuộc cấp kho")
        Long locationId,

        @Schema(description = "Mã vị trí lấy từ MD")
        String locationCode,

        @Schema(description = "Tên vị trí lấy từ MD")
        String locationName,

        @Schema(description = "Đơn vị tính của dòng")
        String unit,

        @Schema(description = "Đơn giá vốn của dòng")
        BigDecimal unitCost,

        @Schema(description = "Chênh lệch kiểm kê theo đơn vị dòng: dương là thừa, âm là thiếu")
        BigDecimal discrepancy,

        @Schema(description = "Số lượng đã được phiếu điều chỉnh duyệt sử dụng")
        BigDecimal approvedQuantity,

        @Schema(description = "Số lượng đang được phiếu điều chỉnh chờ duyệt sử dụng")
        BigDecimal pendingQuantity,

        @Schema(description = "Số lượng đang được phiếu điều chỉnh nháp hoặc mở lại sử dụng")
        BigDecimal draftQuantity,

        @Schema(description = "abs(discrepancy) - đã duyệt - chờ duyệt - nháp. Chỉ trả dòng có remainingQuantity > 0")
        BigDecimal remainingQuantity,

        @Schema(description = "Các phiếu đang chiếm hạn mức, gồm nháp/chờ duyệt/đã duyệt")
        Set<String> usedDocumentCodes
) {

    public AuditAdjustmentTransactionOption(String refType, String refHeaderCode, String refCode,
            Long refId, Long auditId, Long itemId, Long lotId, String lotCode, Long siteId, Long warehouseId,
            Long locationId, String unit, BigDecimal unitCost, BigDecimal discrepancy, BigDecimal approvedQuantity,
            BigDecimal pendingQuantity, BigDecimal draftQuantity, BigDecimal remainingQuantity, Set<String> usedDocumentCodes) {
        this(refType, refHeaderCode, refCode, refId, auditId, itemId, null, null, lotId, lotCode, siteId,
                null, null, warehouseId, null, null, locationId, null, null, unit, unitCost, discrepancy,
                approvedQuantity, pendingQuantity, draftQuantity, remainingQuantity, usedDocumentCodes);
    }
}
