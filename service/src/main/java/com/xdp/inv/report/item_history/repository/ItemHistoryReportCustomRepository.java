package com.xdp.inv.report.item_history.repository;

import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRow;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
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
import java.util.Map;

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
    private static final Map<String, List<String>> TRANSACTION_TYPE_GROUPS = Map.of(
            "điều chuyển kho", List.of("Điều chuyển từ", "Điều chuyển đến"),
            "điều chỉnh kho", List.of("Điều chỉnh tăng", "Điều chỉnh giảm"),
            "tách/gộp lô", List.of("Tách lô giảm", "Lô tách mới", "Gộp lô giảm", "Gộp lô tăng")
    );

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    // Thực thi SQL và ánh xạ kết quả. Nguồn dữ liệu, công thức và thứ tự gom/lọc được mô tả ở đầu class và
    // file SQL tương ứng.
    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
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
    */

    public Dataset search(
            Long cid,
            ItemHistoryReportRequest request,
            int page,
            int size,
            ItemHistoryReportSort sort,
            String direction, String catalog) {
        List<DataRow> rows =
                jdbcTemplate.query(
                        REPORT_SQL.replace("{schema}", dbSchema),
                        parameters(cid, request, page, size, sort, direction).addValue("catalog", catalog),
                        this::mapRow);
        long total = rows.isEmpty() ? 0 : rows.getFirst().totalElements();
        return new Dataset(rows.stream().map(DataRow::row).toList(), total);
    }

    /** Dimensions nguồn trong kỳ để nạp MD một lần, không đọc bảng danh mục Kho. */
    public List<Object[]> findDimensions(Long cid, ItemHistoryReportRequest request) {
        if (!dbSchema.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid inventory schema");
        }
        String sql = """
                SELECT DISTINCT item_id, site_id, warehouse_id FROM (
                    SELECT t.item_id, t.site_id, t.warehouse_id, h.trans_date
                    FROM {schema}.inv_transaction t
                    JOIN {schema}.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
                    WHERE h.company_id = :companyId AND h.status = 1 AND h.transaction IN ('GR', 'GI', 'ADJ-IN', 'ADJ-OUT')
                    UNION
                    SELECT CASE WHEN h.transaction = 'TRANSFER' THEN t.item_id ELSE COALESCE(it.item_id, t.item_id) END,
                        t.site_id, t.warehouse_id, h.trans_date
                    FROM {schema}.lot_transaction t
                    JOIN {schema}.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
                    LEFT JOIN {schema}.inv_transaction it ON it.company_id = t.company_id AND it.id = t.inv_transaction_id
                    WHERE h.company_id = :companyId AND h.status = 1 AND h.transaction IN ('GI', 'TRANSFER', 'ADJ-IN', 'ADJ-OUT')
                    UNION
                    SELECT t.item_id, t.site_id, t.warehouse_id, t.trans_date
                    FROM {schema}.lot_history t
                    JOIN {schema}.lot_master lot ON lot.company_id = t.company_id AND lot.id = t.lot_id AND lot.item_id = t.item_id
                    JOIN {schema}.inv_header h ON h.company_id = lot.company_id AND h.id = lot.inv_header_id
                    WHERE h.company_id = :companyId AND h.status = 1 AND t.action IN ('SPLIT', 'MERGE')
                        AND (t.action = 'MERGE' OR h.transaction = 'GR')
                ) source
                WHERE (CAST(:fromDate AS timestamp) IS NULL OR trans_date >= CAST(:fromDate AS timestamp))
                    AND (CAST(:toDate AS timestamp) IS NULL OR trans_date <= CAST(:toDate AS timestamp))
                    AND (-1 IN (:itemIds) OR item_id IN (:itemIds))
                """.replace("{schema}", dbSchema);
        return jdbcTemplate.query(sql, parameters(cid, request, 0, 1, ItemHistoryReportSort.TRANSACTION_DATE, "DESC"),
                (rs, rowNum) -> new Object[]{nullableLong(rs, "item_id"), nullableLong(rs, "site_id"),
                        nullableLong(rs, "warehouse_id"), null});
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
                .addValue("transactionTypes", expandTransactionTypes(filter.getTransactionTypes()))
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
    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
    private DataRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp date = rs.getTimestamp("transaction_date");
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
    */

    private DataRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp date = rs.getTimestamp("transaction_date");
        ItemHistoryReportRow row =
                new ItemHistoryReportRow(
                        nullableLong(rs, "item_id"),
                        nullableLong(rs, "site_id"),
                        nullableLong(rs, "warehouse_id"),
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
                        rs.getString("exchange_unit"),
                        rs.getString("ref_header_code"),
                        nullableLong(rs, "ref_id"),
                        rs.getString("adjustment_type")
                );
        return new DataRow(row, rs.getLong("total_elements"));
    }

    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
    private List<ItemUnitExchange> exchanges(String json) throws SQLException {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new SQLException("Cannot map item unit exchanges", exception);
        }
    }
    */



    private List<String> expandTransactionTypes(List<String> rawTypes) {
        List<String> normalized = ReportFilterUtils.text(rawTypes);
        if (normalized.equals(ReportFilterUtils.ALL_TEXT)) {
            return normalized;
        }
        return normalized.stream()
                .flatMap(v -> TRANSACTION_TYPE_GROUPS.getOrDefault(v.toLowerCase(Locale.ROOT), List.of(v)).stream())
                .distinct()
                .toList();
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
