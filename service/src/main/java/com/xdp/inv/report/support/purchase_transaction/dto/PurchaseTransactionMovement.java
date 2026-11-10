package com.xdp.inv.report.support.purchase_transaction.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Dữ liệu nguồn thô từ API support Kho. Mọi phân bổ tiền, dấu và đơn giá báo cáo do PO tính.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Một phân bổ lô nguồn; transactionAmount là tổng tiền dòng gốc, chưa phân bổ theo lô")
public record PurchaseTransactionMovement(
        @Schema(description = "ID dòng kho, khóa gom các lô cùng dòng")
        Long transactionId,

        @Schema(description = "ID phân bổ lô; không có phân bổ thì dùng ID dòng kho")
        Long movementId,

        @Schema(description = "Ngày chứng từ UTC")
        Instant documentDate,

        @Schema(description = "Mã phiếu kho")
        String documentCode,

        @Schema(description = "Số chứng từ, fallback mã phiếu")
        String referenceDocument,

        @Schema(
                description = "Nghiệp vụ kho; TRN legacy chuẩn hóa thành TRANSFER",
                allowableValues = {"GR", "ADJ-IN", "ADJ-OUT", "TRANSFER"}
        )
        String transaction,

        @Schema(description = "Phiếu đảo DOCUMENT-CANCEL, PO phải đảo dấu")
        boolean reversal,

        @Schema(description = "Mã GR mua hàng nguồn, có thể nằm ngoài kỳ")
        String sourceGrCode,

        @Schema(description = "ID dòng GR mua hàng nguồn, dùng cùng sourceGrCode")
        Long sourceGrTransactionId,

        @Schema(description = "0: không phải nguồn mua; 1: duy nhất; >1: lô trộn nguồn, không tự gán supplier")
        int sourceCount,

        @Schema(description = "Mã hàng")
        String itemCode,

        @Schema(description = "Tên hàng")
        String itemName,

        @Schema(description = "Số lô")
        String lotCode,

        @Schema(description = "Serial vật lý, fallback serial nội bộ, đã gom để không nhân movement")
        String serialNumbers,

        @Schema(description = "Đơn vị của quantity, là base unit khi dùng lượng lô")
        String unit,

        @Schema(description = "Lượng thô của lô, chưa áp dấu báo cáo")
        BigDecimal quantity,

        @Schema(description = "Giá thô của lô, chỉ dùng khi transactionAmount bị NULL")
        BigDecimal unitCost,

        @Schema(description = "Toàn bộ tiền dòng kho gốc, lặp ở mỗi lô; PO chỉ phân bổ một lần, 0 khác NULL")
        BigDecimal transactionAmount,

        @Schema(description = "Mã tiền tệ")
        String currency,

        @Schema(description = "Mã chứng từ GL đã callback vào metadata Kho, null nếu chưa có; không chứa bút toán")
        String glDocumentCode,

        @Schema(
                description = "Vế điều chuyển SOURCE/TARGET; null với nhập và điều chỉnh",
                allowableValues = {"SOURCE", "TARGET"}
        )
        String movementDirection,

        @Schema(description = "Mã kho của vế movement hiện tại")
        String warehouseCode,

        @Schema(description = "Tên kho của vế movement hiện tại")
        String warehouseName,

        @Schema(description = "Mã kho đối ứng của điều chuyển; null nếu không xác định duy nhất")
        String relatedWarehouseCode,

        @Schema(description = "Tên kho đối ứng của điều chuyển")
        String relatedWarehouseName,

        @JsonIgnore
        @Schema(description = "ID Item MD dùng nội bộ để map danh mục", hidden = true)
        Long itemId,

        @JsonIgnore
        @Schema(description = "ID kho MD dùng nội bộ để map danh mục", hidden = true)
        Long warehouseId,

        @JsonIgnore
        @Schema(description = "ID kho đối ứng MD dùng nội bộ để map danh mục", hidden = true)
        Long relatedWarehouseId
) {

    /** Giữ constructor response cũ; các ID chỉ phục vụ mapping nội bộ. */
    public PurchaseTransactionMovement(
            Long transactionId, Long movementId, Instant documentDate, String documentCode,
            String referenceDocument, String transaction, boolean reversal, String sourceGrCode,
            Long sourceGrTransactionId, int sourceCount, String itemCode, String itemName, String lotCode,
            String serialNumbers, String unit, BigDecimal quantity, BigDecimal unitCost,
            BigDecimal transactionAmount, String currency, String glDocumentCode, String movementDirection,
            String warehouseCode, String warehouseName, String relatedWarehouseCode, String relatedWarehouseName) {
        this(
                transactionId, movementId, documentDate, documentCode, referenceDocument, transaction, reversal,
                sourceGrCode, sourceGrTransactionId, sourceCount, itemCode, itemName, lotCode, serialNumbers, unit,
                quantity, unitCost, transactionAmount, currency, glDocumentCode, movementDirection, warehouseCode,
                warehouseName, relatedWarehouseCode, relatedWarehouseName, null, null, null);
    }

    /** Chỉ nhận cột movement thật; mã/tên được service bổ sung theo batch MD. */
    public PurchaseTransactionMovement(
            Long transactionId, Long movementId, Instant documentDate, String documentCode,
            String referenceDocument, String transaction, boolean reversal, String sourceGrCode,
            Long sourceGrTransactionId, int sourceCount, String lotCode, String serialNumbers, String unit,
            BigDecimal quantity, BigDecimal unitCost, BigDecimal transactionAmount, String currency,
            String glDocumentCode, String movementDirection, Long itemId, Long warehouseId,
            Long relatedWarehouseId) {
        this(
                transactionId, movementId, documentDate, documentCode, referenceDocument, transaction, reversal,
                sourceGrCode, sourceGrTransactionId, sourceCount, null, null, lotCode, serialNumbers, unit,
                quantity, unitCost, transactionAmount, currency, glDocumentCode, movementDirection, null, null,
                null, null, itemId, warehouseId, relatedWarehouseId);
    }


    /**
     * Khởi tạo dòng nhập/điều chỉnh khi chưa có thông tin GL và kho đối ứng.
     */
    public PurchaseTransactionMovement(
            Long transactionId,
            Long movementId,
            Instant documentDate,
            String documentCode,
            String referenceDocument,
            String transaction,
            boolean reversal,
            String sourceGrCode,
            Long sourceGrTransactionId,
            int sourceCount,
            String itemCode,
            String itemName,
            String lotCode,
            String serialNumbers,
            String unit,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal transactionAmount,
            String currency
    ) {
        this(
                transactionId,
                movementId,
                documentDate,
                documentCode,
                referenceDocument,
                transaction,
                reversal,
                sourceGrCode,
                sourceGrTransactionId,
                sourceCount,
                itemCode,
                itemName,
                lotCode,
                serialNumbers,
                unit,
                quantity,
                unitCost,
                transactionAmount,
                currency,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }
}
