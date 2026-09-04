package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Cấp và ghi {@code create_date} riêng cho history do cancel_document tạo.
 * Repository dùng chung và các luồng tạo GR/GI/ADJ/TRANSFER không bị thay đổi.
 */
@Service
public class CancellationHistoryCreateDateWriter {
    private static final int BATCH_SIZE = 3_500;

    /** Cấp timestamp trước khi planner replay để thứ tự tính và thứ tự lưu giống nhau. */
    public void prepare(Connection connection, RequestContext context, DocumentResult result) throws SQLException {
        assign(connection, context, "item_warehouse_history", result.getItemWarehouseHistories());
        assign(connection, context, "item_site_history", result.getItemSiteHistories());
        assign(connection, context, "lot_history", result.getLotHistories());
    }

    /** Sau khi repository insert, cập nhật timestamp đã dùng khi replay bằng JDBC batch. */
    public void rewrite(Connection connection, RequestContext context, DocumentResult result) throws SQLException {
        update(connection, context, "item_warehouse_history", rows(result.getItemWarehouseHistories()));
        update(connection, context, "item_site_history", rows(result.getItemSiteHistories()));
        update(connection, context, "lot_history", rows(result.getLotHistories()));
    }

    private void assign(Connection connection, RequestContext context, String table,
                        List<? extends XDPBaseDTO> histories) throws SQLException {
        List<? extends XDPBaseDTO> rows = newRows(histories);
        if (rows.isEmpty()) return;
        Instant cursor = latest(connection, context.getCompanyId(), table);
        Instant now = Instant.now();
        if (cursor == null || cursor.isBefore(now)) cursor = now;
        for (XDPBaseDTO row : rows) {
            cursor = cursor.plusNanos(1_000L);
            row.setCreateDate(cursor);
        }
    }

    private Instant latest(Connection connection, Long companyId, String table) throws SQLException {
        String sql = "SELECT MAX(create_date) FROM scm_inv_service." + table + " WHERE company_id=?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, companyId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return null;
                Timestamp timestamp = result.getTimestamp(1);
                return timestamp == null ? null : timestamp.toInstant();
            }
        }
    }

    private List<Row> rows(List<? extends XDPBaseDTO> histories) {
        return newRows(histories).stream().map(history -> new Row(
                history.getId(), history.getCreateDate())).toList();
    }

    private List<? extends XDPBaseDTO> newRows(List<? extends XDPBaseDTO> histories) {
        if (histories == null) return List.of();
        return histories.stream().filter(XDPBaseDTO::isNew)
                .filter(history -> history.getId() != null)
                .sorted(Comparator.comparing(XDPBaseDTO::getId)).toList();
    }

    private void update(Connection connection, RequestContext context,
                        String table, List<Row> rows) throws SQLException {
        if (rows.isEmpty()) return;
        String sql = "UPDATE scm_inv_service." + table
                + " SET create_date=? WHERE company_id=? AND id=?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int count = 0;
            for (Row row : rows) {
                statement.setTimestamp(1, Timestamp.from(Objects.requireNonNull(row.created)));
                statement.setLong(2, context.getCompanyId());
                statement.setLong(3, row.id);
                statement.addBatch();
                if (++count % BATCH_SIZE == 0) statement.executeBatch();
            }
            if (count % BATCH_SIZE != 0) statement.executeBatch();
        }
    }

    private record Row(Long id, Instant created) {
    }
}
