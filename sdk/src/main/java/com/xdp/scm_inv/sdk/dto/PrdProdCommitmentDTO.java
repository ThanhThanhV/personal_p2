package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Tong hop so luong thanh pham da duoc phieu GR-PROD giu hoac ghi so.
 *
 * <p>Mot ban ghi duoc gom theo cap (prdOrdId, itemId). Inventory la nguon su
 * that cua commitment; MRP dung du lieu nay de tinh so luong LSX con duoc nhap.</p>
 */
@Data
@Builder
@NoArgsConstructor
@Schema(
        name = "PrdProdCommitment",
        description = "Tổng hợp lượng thành phẩm đang giữ và đã nhập kho theo lệnh sản xuất.")
public class PrdProdCommitmentDTO {

    @Schema(description = "ID lệnh sản xuất MRP", example = "677118891727616")
    private Long prdOrdId;

    @Schema(description = "ID thành phẩm hoặc bán thành phẩm", example = "671391966779390")
    private Long itemId;

    @Schema(description = "Số lượng GR-PROD đang ở trạng thái nháp hoặc chờ duyệt", example = "2")
    private BigDecimal reservedQuantity;

    @Schema(description = "Số lượng GR-PROD đã ghi sổ; DOCUMENT-CANCEL được tính âm", example = "5")
    private BigDecimal receivedQuantity;

    public PrdProdCommitmentDTO(
            Long prdOrdId,
            Long itemId,
            BigDecimal reservedQuantity,
            BigDecimal receivedQuantity
    ) {
        this.prdOrdId = prdOrdId;
        this.itemId = itemId;
        this.reservedQuantity = reservedQuantity == null ? BigDecimal.ZERO : reservedQuantity;
        this.receivedQuantity = receivedQuantity == null ? BigDecimal.ZERO : receivedQuantity;
    }
}
