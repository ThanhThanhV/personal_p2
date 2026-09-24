package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@Schema(description = "Tổng lượng nguyên vật liệu đã được phiếu GI-MATERIAL giữ hoặc ghi sổ")
public class PrdMatCommitmentDTO {

    @Schema(description = "ID lệnh sản xuất MRP", example = "677118891727616")
    private Long prdOrdId;

    @Schema(description = "ID nguyên vật liệu", example = "677118891727620")
    private Long itemId;

    @Schema(description = "Lượng trên phiếu nháp/chờ duyệt", example = "6")
    private BigDecimal reservedQuantity;

    @Schema(description = "Lượng đã ghi sổ; phiếu DOCUMENT-CANCEL được tính âm", example = "4")
    private BigDecimal issuedQuantity;

    public PrdMatCommitmentDTO(
            Long prdOrdId,
            Long itemId,
            BigDecimal reservedQuantity,
            BigDecimal issuedQuantity
    ) {
        this.prdOrdId = prdOrdId;
        this.itemId = itemId;
        this.reservedQuantity = reservedQuantity == null ? BigDecimal.ZERO : reservedQuantity;
        this.issuedQuantity = issuedQuantity == null ? BigDecimal.ZERO : issuedQuantity;
    }
}
