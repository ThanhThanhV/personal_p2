package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Điều kiện tra cứu dòng xuất nguyên vật liệu theo lệnh sản xuất")
public class PrdMatIssueSearch {

    @NotNull
    @Schema(description = "Thời điểm bắt đầu kỳ, lấy cả mốc này", requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant fromDate;

    @NotNull
    @Schema(description = "Thời điểm kết thúc kỳ, lấy cả mốc này", requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant toDate;

    @Schema(description = "ID nguyên vật liệu cần lọc; bỏ trống để lấy tất cả", example = "677118891727620")
    private Long itemId;
}
