package com.xdp.inv.report.goods_receipt.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "Một giao dịch/lô thuộc phiếu nhập")
public record GoodsReceiptReportDetail(
        @Schema(
            description =
                "ID dòng nhận kho; là InvTransaction ID hoặc LotTransaction target ID")
        Long movementId,

        @Schema(description = "ID InvTransaction nguồn; có thể null với điều chuyển legacy")
        Long invTransactionId,

        @Schema(description = "ID vật tư")
        Long itemId,

        @Schema(description = "Mã vật tư")
        String itemCode,

        @Schema(description = "Tên vật tư")
        String itemName,

        @Schema(description = "ID nhà máy nhận")
        Long siteId,

        @Schema(description = "Mã nhà máy nhận")
        String siteCode,

        @Schema(description = "Tên nhà máy nhận")
        String siteName,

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

        @Schema(description = "ID lô")
        Long lotId,

        @Schema(description = "Số/mã lô; đây không phải serial")
        String lotCode,

        @Schema(description = "Đơn vị tính trên giao dịch")
        String unit,

        @Schema(description = "Số lượng giao dịch")
        BigDecimal quantity,

        @Schema(description = "Đơn giá")
        BigDecimal unitCost,

        @Schema(description = "Thành tiền của dòng, không cộng cả hai vế Nợ/Có")
        BigDecimal amount,

        @Schema(description = "ID kho nhập/kho nhận")
        Long warehouseId,

        @Schema(description = "Mã kho nhập/kho nhận")
        String warehouseCode,

        @Schema(description = "Tên kho nhập/kho nhận")
        String warehouseName,

        @Schema(description = "ID vị trí kho nhận; null khi giao dịch ở cấp kho")
        Long locationId,

        @Schema(description = "Mã vị trí kho nhận")
        String locationCode,

        @Schema(description = "Tên vị trí kho nhận")
        String locationName,

        @Schema(description = "ID kho xuất; chỉ có với điều chuyển")
        Long transferWarehouseId,

        @Schema(description = "Mã kho xuất; chỉ có với điều chuyển")
        String transferWarehouseCode,

        @Schema(description = "Tên kho xuất; chỉ có với điều chuyển")
        String transferWarehouseName,

        @Schema(description = "Diễn giải của dòng giao dịch")
        String description,

        @Schema(description = "Các TK vật tư; với GR/ADJ-IN là các tài khoản Nợ cơ sở")
        List<GoodsReceiptAccountEntry> materialAccounts,

        @Schema(description = "Các TK đối ứng; với GR/ADJ-IN là các tài khoản Có cơ sở")
        List<GoodsReceiptAccountEntry> counterpartAccounts,

        @Schema(
            description =
                "BALANCED, MULTIPLE_ACCOUNTS, UNBALANCED, MISSING hoặc NOT_APPLICABLE")
        GoodsReceiptAccountingStatus accountingStatus,

        @Schema(description = "True khi có đủ hai vế và tổng Nợ bằng tổng Có")
        boolean accountingBalanced,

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
    public GoodsReceiptReportDetail(Long movementId, Long invTransactionId, Long itemId,
            Long siteId, Long lotId, String lotCode,
            String unit, BigDecimal quantity, BigDecimal unitCost,
            BigDecimal amount, Long warehouseId, Long locationId,
            Long transferWarehouseId, String description, List<GoodsReceiptAccountEntry> materialAccounts,
            List<GoodsReceiptAccountEntry> counterpartAccounts, GoodsReceiptAccountingStatus accountingStatus, boolean accountingBalanced,
            Long prdOrdId, String prdOrdCode, String refType,
            String refCode, String refHeaderCode, Long refId) {
        this(movementId, invTransactionId, itemId, null, null,
                siteId, null, null, null, null,
                null, null, null, null, lotId,
                lotCode, unit, quantity, unitCost, amount,
                warehouseId, null, null, locationId, null,
                null, transferWarehouseId, null, null, description,
                materialAccounts, counterpartAccounts, accountingStatus, accountingBalanced, prdOrdId,
                prdOrdCode, refType, refCode, refHeaderCode, refId);
    }
}
