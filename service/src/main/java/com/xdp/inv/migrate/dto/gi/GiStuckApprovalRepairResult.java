package com.xdp.inv.migrate.dto.gi;

import io.swagger.v3.oas.annotations.media.Schema;

/** Cấu trúc một phần tử kết quả trong response envelope của API khôi phục GI. */
@Schema(description = "Kết quả kiểm tra/khôi phục của một phiếu GI; các trường bổ sung có thể vắng mặt theo state")
public record GiStuckApprovalRepairResult(
        @Schema(description = "ID phiếu GI", example = "687395973822208")
        Long headerId,
        @Schema(description = "Mã phiếu GI nếu tìm thấy", example = "GI-SEMI-20260925-000001")
        String code,
        @Schema(description = "ELIGIBLE, BLOCKED, GL_RETRY, GL_OUTCOME_UNCERTAIN, "
                + "REPAIRED_GL_SUCCESS, REPAIRED_GL_SKIPPED, POSTED_GL_FAILED, "
                + "POSTED_GL_OUTCOME_UNCERTAIN hoặc ALREADY_REPAIRED", example = "BLOCKED")
        String state,
        @Schema(description = "Lý do chặn hoặc lỗi xử lý", example = "Later movements exist on the reserved stock")
        String reason,
        @Schema(description = "Số dòng GI đủ điều kiện khi checkOnly=true", example = "1")
        Integer lineCount,
        @Schema(description = "Số allocation GI đủ điều kiện khi checkOnly=true", example = "1")
        Integer allocationCount,
        @Schema(description = "Đã ghi sổ tồn thành công", example = "true")
        Boolean posted,
        @Schema(description = "Kết quả gửi GL: SUCCESS, SKIPPED hoặc trạng thái đã lưu", example = "SUCCESS")
        String glStatus,
        @Schema(description = "Lý do bỏ qua hoặc lỗi đồng bộ GL")
        String glReason
) {
}
