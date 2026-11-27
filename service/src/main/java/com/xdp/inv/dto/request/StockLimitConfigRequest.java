package com.xdp.inv.dto.request;

import com.xdp.inv.dto.response.StockLimitResult.Mode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Yêu cầu thiết lập chế độ kiểm soát tồn kho Min/Max")
public record StockLimitConfigRequest(
        @Schema(description = "Chế độ kiểm soát: WARN (cho phép lưu kèm cảnh báo) hoặc BLOCK (chặn nghiêm ngặt khi vi phạm)", requiredMode = Schema.RequiredMode.REQUIRED, example = "WARN")
        @NotNull Mode mode
) { }
