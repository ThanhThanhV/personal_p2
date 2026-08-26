package com.xdp.inv.integration.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Kết quả đồng bộ một phiếu Inventory sang ERP GL")
public record GlSyncResult(
        @Schema(description = "ID phiếu Inventory") Long headerId,
        @Schema(description = "Trạng thái đồng bộ") GlSyncStatus status,
        @Schema(description = "Lý do skip hoặc thông tin lỗi") String reason
) {
    public static GlSyncResult success(Long headerId) {
        return new GlSyncResult(headerId, GlSyncStatus.SUCCESS, null);
    }

    public static GlSyncResult skipped(Long headerId, String reason) {
        return new GlSyncResult(headerId, GlSyncStatus.SKIPPED, reason);
    }
}
