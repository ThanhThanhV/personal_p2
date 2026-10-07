package com.xdp.inv.report.goods_receipt.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Schema(
    description =
        "Một phiếu nhập trong trang kết quả, kèm các giao dịch/lô/tài khoản thuộc phiếu")
public record GoodsReceiptReportHeader(
        @Schema(description = "ID phiếu kho")
        Long headerId,

        @Schema(
            description = "Nhóm nghiệp vụ",
            allowableValues = {"GR", "ADJ-IN", "TRANSFER"})
        String transaction,

        @Schema(description = "Mã chứng từ, lấy từ inv_header.code", example = "GR_20260821_0001")
        String documentCode,

        @Schema(description = "Số chứng từ hiển thị", example = "PN0001")
        String documentNumber,

        @Schema(description = "Số chứng từ bên GL, lấy từ inv_header.invoice_no")
        String glDocumentNumber,

        @Schema(description = "Ngày chứng từ")
        Instant documentDate,

        @Schema(description = "Diễn giải chung của phiếu")
        String description,

        @Schema(description = "True khi đây là chứng từ hủy có ref_type=DOCUMENT-CANCEL")
        Boolean cancellationDocument,

        @Schema(description = "Mã chứng từ bị hủy; chỉ trả ref_code khi ref_type=DOCUMENT-CANCEL")
        String canceledDocumentCode,

        @Schema(description = "Phiếu đã hủy")
        Boolean canceled,

        @Schema(description = "Số dòng giao dịch/lô thuộc phiếu")
        long detailCount,

        @Schema(description = "Tổng số lượng toàn phiếu")
        BigDecimal totalQuantity,

        @Schema(description = "True khi phiếu có nhiều đơn vị; khi đó totalQuantity là null")
        boolean mixedUnits,

        @Schema(description = "Tổng giá trị toàn phiếu")
        BigDecimal totalAmount,

        @Schema(description = "Toàn bộ giao dịch/lô/tài khoản; không phân trang riêng")
        List<GoodsReceiptReportDetail> details,

        @Schema(description = "Loại điều chỉnh: DIRECT, AUDIT, INVOICE; null với nghiệp vụ khác")
        String adjustmentType
) {}
