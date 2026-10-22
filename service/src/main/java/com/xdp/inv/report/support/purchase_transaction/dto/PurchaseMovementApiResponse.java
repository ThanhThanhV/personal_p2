package com.xdp.inv.report.support.purchase_transaction.dto;

import com.xdp.lib.dto.BaseResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Mô tả envelope Swagger; dữ liệu bên trong là các movement chưa tính tiền báo cáo.
 */
public final class PurchaseMovementApiResponse {

    private PurchaseMovementApiResponse() {
    }

    @Schema(
            name = "PurchaseMovementSupportEnvelope", description = "Dữ liệu thô support PO, không phải báo cáo đã tính tiền"
    )
    public static class Batch extends BaseResponse<List<PurchaseTransactionMovement>> {
    }

    @Schema(name = "PurchaseMovementSupportErrorEnvelope", description = "Lỗi theo Accept-Language en/vi/lo")
    public static class Error extends BaseResponse<Void> {
    }
}
