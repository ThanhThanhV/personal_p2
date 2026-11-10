package com.xdp.inv.report.item_history.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Schema(description = "Một dòng lịch sử giao dịch hàng hóa đã được khử trùng và tổng hợp")
public record ItemHistoryReportRow(
        @Schema(description = "ID hàng hóa")
        Long itemId,

        @Schema(description = "Mã hàng hóa")
        String itemCode,

        @Schema(description = "Tên hàng hóa")
        String itemName,

        @Schema(description = "ID nhà máy")
        Long siteId,

        @Schema(description = "Mã nhà máy")
        String siteCode,

        @Schema(description = "Tên nhà máy")
        String siteName,

        @Schema(description = "ID kho")
        Long warehouseId,

        @Schema(description = "Mã kho")
        String warehouseCode,

        @Schema(description = "Tên kho")
        String warehouseName,

        @Schema(description = "Loại giao dịch đã diễn giải")
        String transactionType,

        @Schema(description = "ID lô")
        Long lotId,

        @Schema(description = "Mã/số lô")
        String batchNumber,

        @Schema(description = "Mã giao dịch")
        String transactionCode,

        @Schema(description = "Số chứng từ")
        String documentNumber,

        @Schema(description = "Thời điểm giao dịch UTC")
        Instant transactionDate,

        @Schema(description = "Tổng số lượng có dấu; nhập dương, xuất âm")
        BigDecimal quantity,

        @Schema(description = "Tổng đơn giá theo quy tắc tương thích báo cáo cũ")
        BigDecimal unitCost,

        @Schema(description = "Tổng thành tiền có dấu")
        BigDecimal amount,

        @Schema(description = "Chứng từ đã hủy")
        Boolean canceled,

        @Schema(description = "Mã tham chiếu")
        String refCode,

        @Schema(description = "Loại tham chiếu")
        String refType,

        @Schema(description = "Đơn vị cơ sở")
        String baseUnit,

        @Schema(description = "Đơn vị quy đổi được sử dụng trên giao dịch")
        String exchangeUnit,

        @Schema(description = "Toàn bộ quy tắc quy đổi đơn vị active của hàng hóa")
        List<ItemUnitExchange> unitExchanges,

        @Schema(description = "Mã chứng từ nguồn của dòng; mã phiếu kiểm kê đối với AUDIT")
        String refHeaderCode,

        @Schema(description = "ID dòng nguồn; ID chi tiết kiểm kê đối với AUDIT")
        Long refId,

        @Schema(description = "Loại điều chỉnh trên phiếu: DIRECT, AUDIT, INVOICE")
        String adjustmentType
) {

    /** Chỉ nhận cột nghiệp vụ; danh mục và quy đổi MD được map sau phân trang. */
    public ItemHistoryReportRow(Long itemId, Long siteId, Long warehouseId,
            String transactionType, Long lotId, String batchNumber,
            String transactionCode, String documentNumber, Instant transactionDate,
            BigDecimal quantity, BigDecimal unitCost, BigDecimal amount,
            Boolean canceled, String refCode, String refType,
            String exchangeUnit, String refHeaderCode, Long refId,
            String adjustmentType) {
        this(itemId, null, null, siteId, null,
                null, warehouseId, null, null, transactionType,
                lotId, batchNumber, transactionCode, documentNumber, transactionDate,
                quantity, unitCost, amount, canceled, refCode,
                refType, null, exchangeUnit, List.of(), refHeaderCode,
                refId, adjustmentType);
    }
}
