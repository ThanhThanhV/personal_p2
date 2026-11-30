package com.xdp.inv.dto.response;

import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "Dong GR kha dung, tat ca so luong theo source.unit. "
        + "availableQuantity da bao gom phan cua chinh phieu dang sua, UI khong cong ownQuantity lan nua.")
public record GrPoLineResponse(
        @Schema(description = "Giao dich GR nguon. Map id vao refId, headerCode vao refHeaderCode, "
                + "code vao refCode cua giao dich kho. Item/site/warehouse co ID/code/name.")
        GrTransactionDTO source,

        @Schema(description = "Luong usage chinh thuc cua phieu kho KHAC, gom gui duyet va da duyet; "
                + "khong gom nhap hay chinh phieu dang sua.", example = "6")
        BigDecimal usedQuantity,

        @Schema(description = "Luong nhap cua phieu kho KHAC, tinh tu inv_transaction.", example = "1")
        BigDecimal draftQuantity,

        @Schema(description = "Luong dang luu cua chinh phieu kho dang sua; tao moi tra 0.", example = "2")
        BigDecimal ownQuantity,

        @Schema(description = "Gioi han duoc keo/sua = source.quantity - usedQuantity - draftQuantity. "
                + "Chi tra dong con luong > 0; luu/gui duyet van kiem tra lai.", example = "3")
        BigDecimal availableQuantity,

        @Schema(description = "SL GR gốc trừ lượng Kho đã duyệt của phiếu khác, theo source.unit")
        BigDecimal receiptOrderQuantity
) {
    public record ProgressLine(Long sourceTransId, String unit, Integer status, BigDecimal quantity) {
    }

    public record ProgressAttempt(Long id, Instant time, String step, String state, String message) {
    }
}
