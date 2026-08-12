package com.xdp.inv.job.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Kết quả tiếp nhận một job chạy nền")
public record JobSubmissionResponse(
        @Schema(description = "Mã duy nhất dùng để theo dõi execution") String executionId,
        @Schema(description = "Mã job") String jobCode,
        @Schema(description = "Trạng thái ngay sau khi tiếp nhận", example = "QUEUED") String status
) {
}
