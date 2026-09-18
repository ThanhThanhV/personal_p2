package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(name = "LotExpiryAmendmentResponse",
        description = "Kết quả cập nhật đồng bộ hạn sử dụng Catalog–LotMaster")
public record LotExpiryAmendmentResponse(
        @Schema(description = "ID catalog") Long catalogId,
        @Schema(description = "ID LotMaster") Long lotId,
        @Schema(description = "Hạn sử dụng cũ trên catalog") Instant oldCatalogExpiredAt,
        @Schema(description = "Hạn sử dụng cũ trên LotMaster") Instant oldLotExpiredDate,
        @Schema(description = "Hạn sử dụng mới") Instant newExpiredAt,
        @Schema(description = "Lý do điều chỉnh") String reason,
        @Schema(description = "Thời điểm điều chỉnh") Instant amendedAt,
        @Schema(description = "Người điều chỉnh") String amendedBy
) {
}
