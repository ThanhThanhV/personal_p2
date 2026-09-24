package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Tong hop so luong vat tu ma cac phieu kho da giu hoac da ghi so.
 *
 * <p>Mot ban ghi duoc gom theo cap (prdOrdId, itemId). DTO nay la hop dong
 * lien service giua Inventory va MRP, khong dai dien cho mot dong giao dich rieng le.</p>
 *
 * <p>GI-MATERIAL su dung reservedQuantity va issuedQuantity.
 * GR-MATERIAL su dung returnReservedQuantity va returnedQuantity.</p>
 */
@Data
@Builder
@NoArgsConstructor
@Schema(
        name = "PrdMatCommitment",
        description = "Tổng hợp cam kết xuất và nhập trả nguyên vật liệu theo một lệnh sản xuất "
                + "và một hàng hóa. Inventory cung cấp dữ liệu này cho MRP để tính số lượng "
                + "còn được xuất hoặc nhập trả.")
public class PrdMatCommitmentDTO {

    @Schema(description = "ID lệnh sản xuất MRP", example = "677118891727616")
    private Long prdOrdId;

    @Schema(description = "ID nguyên vật liệu", example = "677118891727620")
    private Long itemId;

    @Schema(description = "Số lượng GI-MATERIAL đang ở trạng thái nháp hoặc chờ duyệt", example = "6")
    private BigDecimal reservedQuantity;

    @Schema(description = "Số lượng GI-MATERIAL đã ghi sổ; DOCUMENT-CANCEL được tính âm", example = "4")
    private BigDecimal issuedQuantity;

    @Schema(description = "Số lượng GR-MATERIAL đang ở trạng thái nháp hoặc chờ duyệt", example = "1")
    private BigDecimal returnReservedQuantity;

    @Schema(description = "Số lượng GR-MATERIAL đã nhập trả và ghi sổ; DOCUMENT-CANCEL được tính âm", example = "2")
    private BigDecimal returnedQuantity;

    public PrdMatCommitmentDTO(
            Long prdOrdId,
            Long itemId,
            BigDecimal reservedQuantity,
            BigDecimal issuedQuantity
    ) {
        this(prdOrdId, itemId, reservedQuantity, issuedQuantity, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public PrdMatCommitmentDTO(
            Long prdOrdId,
            Long itemId,
            BigDecimal reservedQuantity,
            BigDecimal issuedQuantity,
            BigDecimal returnReservedQuantity,
            BigDecimal returnedQuantity) {
        this.prdOrdId = prdOrdId;
        this.itemId = itemId;
        this.reservedQuantity = reservedQuantity == null ? BigDecimal.ZERO : reservedQuantity;
        this.issuedQuantity = issuedQuantity == null ? BigDecimal.ZERO : issuedQuantity;
        this.returnReservedQuantity = returnReservedQuantity == null ? BigDecimal.ZERO : returnReservedQuantity;
        this.returnedQuantity = returnedQuantity == null ? BigDecimal.ZERO : returnedQuantity;
    }
}
