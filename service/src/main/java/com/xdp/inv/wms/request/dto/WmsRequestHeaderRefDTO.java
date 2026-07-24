package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Thông tin header tham chiếu WMS dùng cho màn hình chọn yêu cầu nhập/xuất kho")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestHeaderRefDTO {

    @Schema(description = "Document ID", example = "1002390020")
    Long id;

    @Schema(description = "Document code", example = "REQ-GR-PO-001")
    String code;

    @Schema(description = "Document type (e.g. REQ-GR, REQ-GI, REQ-TRN, REQ-ADJ, AUDIT)", example = "REQ-GR")
    String type;

    @Schema(description = "Phương thức tạo yêu cầu kho", example = "DIRECT")
    String mode;

    @Schema(description = "Warehouse code", example = "WH-RAW-MAT")
    String warehouseCode;

    @Schema(description = "Description/Name", example = "Yêu cầu nhập nhựa PP")
    String name;

    @Schema(description = "Status of document", example = "1")
    Integer status;

    @Schema(description = "Execution state", example = "IN_PROGRESS")
    String state;

    @Schema(description = "Number of transaction lines that still have available quantity", example = "3")
    Integer availableLineCount;

    @Schema(description = "Total quantity still available across transaction lines", example = "125.5")
    Double availableQuantity;

    @Schema(description = "Tổng số lượng yêu cầu của tất cả dòng REQ-GI", example = "100.0")
    Double requestedQuantity;

    @Schema(description = "Tổng số lượng đã được các phiếu GI claim, không tính claim đã hủy", example = "60.0")
    Double claimedQuantity;

    @Schema(description = "Tổng số lượng đã thực xuất bởi các phiếu GI đã duyệt", example = "40.0")
    Double issuedQuantity;

    @Schema(description = "Tổng số lượng còn có thể claim để tạo hoặc gửi duyệt GI", example = "40.0")
    Double remainingToClaim;
}
