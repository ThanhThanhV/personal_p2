package com.xdp.inv.job.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Danh mục trạng thái thực thi job dùng cho giao diện")
public record JobStatusResponse(
        Integer code,
        String name,
        String description
) {
}
