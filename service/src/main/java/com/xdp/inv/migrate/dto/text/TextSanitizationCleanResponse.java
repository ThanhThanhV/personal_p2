package com.xdp.inv.migrate.dto.text;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Value;

import java.util.List;
import java.util.Set;

@Value
@Builder
@Schema(name = "TextSanitizationCleanResponse",
        description = "Kết quả làm sạch một batch ID, gồm các dòng cập nhật, không đổi và xung đột đồng thời")
public class TextSanitizationCleanResponse {

    @Schema(description = "Bảng đã xử lý", example = "item")
    String tableName;

    @Schema(description = "Các cột đã kiểm tra và xử lý", example = "[\"name\", \"description\"]")
    List<String> columns;

    @Schema(description = "Tổng số ID operator yêu cầu", example = "3", minimum = "0")
    int requestedRows;

    @Schema(description = "Số dòng cập nhật thành công", example = "1", minimum = "0")
    int updatedRows;

    @Schema(description = "Tổng số ô được sửa; có thể lớn hơn updatedRows", example = "2", minimum = "0")
    int updatedCells;

    @Schema(description = "Số dòng bị writer khác thay đổi trong lúc xử lý và không bị ghi đè", example = "1", minimum = "0")
    int conflictedRows;

    @Schema(description = "Các ID đã cập nhật thành công", example = "[10001]")
    Set<Long> updatedIds;

    @Schema(description = "Các ID không tồn tại trong tenant hoặc hiện không còn control code cần sửa", example = "[10002]")
    Set<Long> unchangedIds;

    @Schema(description = "Các ID bị optimistic concurrency conflict; phải scan lại trước khi clean tiếp",
            example = "[10003]")
    Set<Long> conflictIds;

    @Schema(description = "Mô tả cơ chế bảo vệ dữ liệu khi có cập nhật đồng thời",
            example = "Dòng thay đổi sau lúc đọc không bị ghi đè và được trả trong conflictIds.")
    String concurrencyHandling;

    @Schema(description = "Trạng thái xóa cache cho các ID đã cập nhật",
            allowableValues = {"AFTER_COMMIT", "COMPLETED", "NOT_APPLICABLE", "NOT_REQUIRED"},
            example = "AFTER_COMMIT")
    String cacheInvalidation;
}
