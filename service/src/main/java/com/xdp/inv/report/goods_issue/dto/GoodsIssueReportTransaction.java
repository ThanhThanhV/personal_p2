package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(
    description =
        "Một inv_transaction cùng toàn bộ lot_transaction và inv_accounting liên quan")
public record GoodsIssueReportTransaction(
        @Schema(description = "ID inv_transaction")
        Long invTransactionId,

        @Schema(description = "Mã giao dịch kho")
        String transactionCode,

        @Schema(description = "Phương pháp tính giá được snapshot trên giao dịch")
        String pricingMethod,

        @Schema(description = "ID vật tư")
        Long itemId,

        @Schema(description = "Mã vật tư")
        String itemCode,

        @Schema(description = "Tên vật tư")
        String itemName,

        @Schema(description = "ID loại vật tư")
        Long goodsTypeId,

        @Schema(description = "Mã loại vật tư")
        String goodsTypeCode,

        @Schema(description = "Tên loại vật tư")
        String goodsTypeName,

        @Schema(description = "ID nhóm vật tư")
        Long goodsGroupId,

        @Schema(description = "Mã nhóm vật tư")
        String goodsGroupCode,

        @Schema(description = "Tên nhóm vật tư")
        String goodsGroupName,

        @Schema(description = "ID nhà máy xuất trên inv_transaction")
        Long siteId,

        @Schema(description = "Mã nhà máy xuất")
        String siteCode,

        @Schema(description = "Tên nhà máy xuất")
        String siteName,

        @Schema(description = "ID kho xuất trên inv_transaction")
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

        @Schema(description = "Đơn vị tính giao dịch")
        String unit,

        @Schema(description = "Số lượng lưu trên inv_transaction trước đối soát")
        BigDecimal requestedQuantity,

        @Schema(description = "Tổng số lượng thực tế từ các lot_transaction; âm đối với phiếu hủy")
        BigDecimal quantity,

        @Schema(description = "Đơn giá; null khi các lô có đơn giá khác nhau")
        BigDecimal unitCost,

        @Schema(description = "True khi giao dịch có nhiều đơn giá lô")
        boolean mixedLotCosts,

        @Schema(description = "Thành tiền lưu trên inv_transaction trước đối soát")
        BigDecimal storedAmount,

        @Schema(description = "Tổng thành tiền thực tế từ các lô; âm đối với phiếu hủy")
        BigDecimal amount,

        @Schema(description = "Tổng giá trị giảm tồn theo giá gốc của các lô")
        BigDecimal inventoryAmount,

        @Schema(description = "Tổng chênh lệch giá xuất thủ công so với giá gốc các lô")
        BigDecimal costVarianceAmount,

        @Schema(description = "True khi số lượng transaction khớp tổng số lượng lô")
        boolean quantityMatched,

        @Schema(description = "True khi thành tiền transaction khớp tổng thành tiền lô")
        boolean amountMatched,

        @Schema(description = "Diễn giải giao dịch")
        String description,

        @Schema(description = "Toàn bộ dòng inv_accounting bên Nợ của giao dịch")
        List<GoodsIssueAccountEntry> debitAccounts,

        @Schema(description = "Toàn bộ dòng inv_accounting bên Có của giao dịch")
        List<GoodsIssueAccountEntry> creditAccounts,

        @Schema(description = "Tổng giá trị bên Nợ")
        BigDecimal debitTotal,

        @Schema(description = "Tổng giá trị bên Có")
        BigDecimal creditTotal,

        @Schema(description = "Trạng thái đối soát Nợ/Có")
        GoodsIssueAccountingStatus accountingStatus,

        @Schema(description = "True khi có đủ hai vế và tổng Nợ bằng tổng Có")
        boolean accountingBalanced,

        @Schema(description = "Toàn bộ lot_transaction của giao dịch; không phân trang riêng")
        List<GoodsIssueLotDetail> lots,

        @Schema(description = "ID lệnh sản xuất lưu trên dòng giao dịch")
        Long prdOrdId,

        @Schema(description = "Mã lệnh sản xuất snapshot trên dòng giao dịch")
        String prdOrdCode,

        @Schema(description = "Loại tham chiếu dòng; AUDIT đối với điều chỉnh kiểm kê")
        String refType,

        @Schema(description = "Mã dòng tham chiếu; có thể null với AUDIT")
        String refCode,

        @Schema(description = "Mã chứng từ nguồn; mã phiếu kiểm kê đối với AUDIT")
        String refHeaderCode,

        @Schema(description = "ID dòng nguồn; ID chi tiết kiểm kê đối với AUDIT")
        Long refId
) {

    /** Chỉ nhận cột nghiệp vụ; tên/mã danh mục được map theo lô từ MD. */
    public GoodsIssueReportTransaction(Long invTransactionId, String transactionCode, String pricingMethod,
            Long itemId, Long siteId, Long warehouseId,
            Long locationId, String unit, BigDecimal requestedQuantity,
            BigDecimal quantity, BigDecimal unitCost, boolean mixedLotCosts,
            BigDecimal storedAmount, BigDecimal amount, BigDecimal inventoryAmount,
            BigDecimal costVarianceAmount, boolean quantityMatched, boolean amountMatched,
            String description, List<GoodsIssueAccountEntry> debitAccounts, List<GoodsIssueAccountEntry> creditAccounts,
            BigDecimal debitTotal, BigDecimal creditTotal, GoodsIssueAccountingStatus accountingStatus,
            boolean accountingBalanced, List<GoodsIssueLotDetail> lots, Long prdOrdId,
            String prdOrdCode, String refType, String refCode,
            String refHeaderCode, Long refId) {
        this(invTransactionId, transactionCode, pricingMethod, itemId, null,
                null, null, null, null, null,
                null, null, siteId, null, null,
                warehouseId, null, null, locationId, null,
                null, unit, requestedQuantity, quantity, unitCost,
                mixedLotCosts, storedAmount, amount, inventoryAmount, costVarianceAmount,
                quantityMatched, amountMatched, description, debitAccounts, creditAccounts,
                debitTotal, creditTotal, accountingStatus, accountingBalanced, lots,
                prdOrdId, prdOrdCode, refType, refCode, refHeaderCode,
                refId);
    }
}
