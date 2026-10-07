package com.xdp.inv.job.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Job đang được ứng dụng cung cấp")
public record JobCatalogResponse(
        String jobCode,
        boolean globalJob,
        boolean enabled,
        String cron,
        String timezone
) {
}
