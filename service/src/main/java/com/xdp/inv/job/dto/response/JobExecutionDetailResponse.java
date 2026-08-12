package com.xdp.inv.job.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Dòng master và toàn bộ attempt/retry chi tiết của execution")
public record JobExecutionDetailResponse(
        JobExecutionResponse execution,
        List<JobExecutionResponse> attempts
) {
}
