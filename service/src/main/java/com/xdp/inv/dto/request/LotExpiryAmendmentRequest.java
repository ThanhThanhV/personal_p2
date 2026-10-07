package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

@Schema(name = "LotExpiryAmendmentRequest",
        description = "Điều chỉnh có kiểm soát hạn sử dụng của catalog và LotMaster đã phát sinh")
public record LotExpiryAmendmentRequest(
        @NotNull
        @Schema(description = "Hạn sử dụng mới; phải sau ngày nhận và không trước ngày sản xuất",
                example = "2027-09-01T00:00:00Z", requiredMode = Schema.RequiredMode.REQUIRED)
        Instant expiredAt,

        @NotBlank
        @Size(max = 1000)
        @Schema(description = "Lý do điều chỉnh để lưu vết kiểm toán",
                example = "Điều chỉnh theo biên bản QA-2027-001", requiredMode = Schema.RequiredMode.REQUIRED)
        String reason
) {
}
