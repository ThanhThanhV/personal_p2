package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Schema(description = "Một phiếu xuất và toàn bộ inv_transaction thuộc phiếu")
public record GoodsIssueReportHeader(
        @Schema(description = "ID phiếu kho")
        Long headerId,

        @Schema(
            description = "Nhóm nghiệp vụ",
            allowableValues = {"GI", "ADJ-OUT", "TRANSFER"})
        String transaction,

        @Schema(description = "Loại phiếu xuất, lấy từ inv_header.trans_type", example = "GI-OTHER")
        String transactionType,

        @Schema(description = "Mã chứng từ, lấy từ inv_header.code")
        String documentCode,

        @Schema(description = "Số chứng từ hiển thị")
        String documentNumber,

        @Schema(description = "Số chứng từ bên GL, lấy từ inv_header.invoice_no")
        String glDocumentNumber,

        @Schema(description = "Ngày chứng từ")
        Instant documentDate,

        @Schema(description = "Diễn giải chung của phiếu")
        String description,

        @Schema(description = "True khi ref_type=DOCUMENT-CANCEL")
        Boolean cancellationDocument,

        @Schema(description = "Mã chứng từ bị hủy; lấy từ ref_code đối với phiếu DOCUMENT-CANCEL")
        String canceledDocumentCode,

        @Schema(description = "Trạng thái hủy của phiếu")
        Boolean canceled,

        @Schema(description = "Số inv_transaction thuộc phiếu")
        long transactionCount,

        @Schema(description = "Tổng số lượng; null khi phiếu có nhiều đơn vị tính")
        BigDecimal totalQuantity,

        @Schema(description = "True khi phiếu có nhiều đơn vị tính")
        boolean mixedUnits,

        @Schema(description = "Tổng giá trị xuất của phiếu")
        BigDecimal totalAmount,

        @Schema(description = "Toàn bộ inv_transaction thuộc phiếu; không phân trang riêng")
        List<GoodsIssueReportTransaction> transactions,

        @Schema(description = "Loại điều chỉnh: DIRECT, AUDIT, INVOICE; null với nghiệp vụ khác")
        String adjustmentType
) {}
