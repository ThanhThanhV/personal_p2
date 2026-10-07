package com.xdp.inv.report.item_history.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRow;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.dto.ItemUnitExchange;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

// Lịch sử: gom GR/GI/TRANSFER/SPLIT/MERGE và ADJ; tăng dương, giảm âm, hủy đảo dấu.
// ADJ giữ tham chiếu từng dòng; tiền transaction phân bổ theo lượng lô, không cần join audit.
// Ví dụ ADJ-IN: transaction.total_amount=70, hai lô cùng giao dịch có quantity=2 và 3 (cùng đơn vị).
// Tổng lượng=5; tiền lô 1=70×2/5=28, lô 2=70×3/5=42; cộng lại đúng 70, không thành 140.
// ADJ-OUT tương ứng trả lượng -2/-3, tiền -28/-42; DOCUMENT-CANCEL đảo dấu lần nữa.
// SQL lấy scale công ty (tiền mặc định 0, lượng 3), lọc/sort rồi phân trang.
@Repository
@RequiredArgsConstructor
public class ItemHistoryReportCustomRepository {
    public static final String SQL_RESOURCE = "report/item_history/sql/item_history_report.sql";
    private static final String REPORT_SQL = loadSql();

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    // Thực thi SQL và ánh xạ kết quả. Nguồn dữ liệu, công thức và thứ tự gom/lọc được mô tả ở đầu class và
    // file SQL tương ứng.
    public Dataset search(
            Long cid,
            ItemHistoryReportRequest request,
            int page,
            int size,
            ItemHistoryReportSort sort,
            String direction) {
        List<DataRow> rows =
                jdbcTemplate.query(
                        REPORT_SQL.replace("{schema}", dbSchema),
                        parameters(cid, request, page, size, sort, direction),
                        this::mapRow);
        long total = rows.isEmpty() ? 0 : rows.getFirst().totalElements();
        return new Dataset(rows.stream().map(DataRow::row).toList(), total);
    }

    private MapSqlParameterSource parameters(
            Long cid,
            ItemHistoryReportRequest request,
            int page,
            int size,
            ItemHistoryReportSort sort,
            String direction) {
        ItemHistoryReportRequest filter =
                request == null ? new ItemHistoryReportRequest() : request;
        String keyword =
                filter.getKeyword() == null || filter.getKeyword().isBlank()
                        ? "%%"
                        : "%" + filter.getKeyword().trim().toLowerCase(Locale.ROOT) + "%";
        return new MapSqlParameterSource()
                .addValue("companyId", cid)
                .addValue("keyword", keyword)
                .addValue(
                        "fromDate",
                        filter.getFromDate() == null ? null : Timestamp.from(filter.getFromDate()))
                .addValue(
                        "toDate",
                        filter.getToDate() == null ? null : Timestamp.from(filter.getToDate()))
                .addValue("itemIds", ReportFilterUtils.ids(filter.getItemIds()))
                .addValue("siteIds", ReportFilterUtils.ids(filter.getSiteIds()))
                .addValue("warehouseIds", ReportFilterUtils.ids(filter.getWarehouseIds()))
                .addValue("transactionTypes", ReportFilterUtils.text(filter.getTransactionTypes()))
                .addValue("transactionCodes", ReportFilterUtils.text(filter.getTransactionCodes()))
                .addValue("batchNumbers", ReportFilterUtils.text(filter.getBatchNumbers()))
                .addValue("canceled", filter.getCanceled())
                .addValue("sort", sort.name())
                .addValue("direction", direction)
                .addValue("limit", size)
                .addValue("offset", (long) page * size);
    }

    // Ánh xạ cột/JSON đã tổng hợp trong SQL sang dữ liệu báo cáo; không tính lại nghiệp vụ hay gom snapshot
    // thêm tại bước mapping.
    private DataRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        java.sql.Timestamp date = rs.getTimestamp("transaction_date");
        ItemHistoryReportRow row =
                new ItemHistoryReportRow(
                        nullableLong(rs, "item_id"),
                        rs.getString("item_code"),
                        rs.getString("item_name"),
                        nullableLong(rs, "site_id"),
                        rs.getString("site_code"),
                        rs.getString("site_name"),
                        nullableLong(rs, "warehouse_id"),
                        rs.getString("warehouse_code"),
                        rs.getString("warehouse_name"),
                        rs.getString("transaction_type"),
                        nullableLong(rs, "lot_id"),
                        rs.getString("batch_number"),
                        rs.getString("transaction_code"),
                        rs.getString("document_number"),
                        date == null ? null : date.toInstant(),
                        rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("unit_cost"),
                        rs.getBigDecimal("amount"),
                        rs.getObject("canceled", Boolean.class),
                        rs.getString("ref_code"),
                        rs.getString("ref_type"),
                        rs.getString("base_unit"),
                        rs.getString("exchange_unit"),
                        exchanges(rs.getString("unit_exchanges")),
                        rs.getString("ref_header_code"),
                        nullableLong(rs, "ref_id"),
                        rs.getString("adjustment_type")
                );
        return new DataRow(row, rs.getLong("total_elements"));
    }

    private List<ItemUnitExchange> exchanges(String json) throws SQLException {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new SQLException("Cannot map item unit exchanges", exception);
        }
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static String loadSql() {
        try {
            return new ClassPathResource(SQL_RESOURCE).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private record DataRow(
            ItemHistoryReportRow row,

            long totalElements
    ) {}

    public record Dataset(
            List<ItemHistoryReportRow> rows,

            long totalElements
    ) {}
}
