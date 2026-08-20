package com.xdp.inv.handler.cancel_document.process;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.util.List;

/**
 * Kế hoạch cập nhật đã tính xong trước lần ghi đầu tiên.
 * Mỗi batch chứa một câu SQL và toàn bộ dòng cần cập nhật cho cùng một nhóm lịch sử.
 */
public record CancellationPlan(List<Batch> batches) {
    public record Batch(String sql, List<MapSqlParameterSource> rows) {
    }
}
