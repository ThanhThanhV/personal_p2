package com.xdp.inv.report.inventory.repository;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Repository
@RequiredArgsConstructor
public class InventoryBalanceReportCustomRepo {

    public static final String SQL_RESOURCE = "report/inventory/sql/inventory_balance_report.sql";

    private static final List<Long> ALL_IDS = List.of(-1L);
    private static final List<String> ALL_TEXT = List.of("#");

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    /** SQL báo cáo hoàn chỉnh, được giữ trong một file để có thể copy chạy trực tiếp trên PostgreSQL. */
    private static final String REPORT_DATASET_SQL = loadReportSql();

    /**
     * Thực thi đúng một statement SQL để lấy toàn bộ dataset phục vụ báo cáo.
     *
     * <p>Statement bao gồm dãy tháng, checkpoint trước kỳ, số lượng movement, giá trị movement, master data
     * và toàn bộ điều kiện lọc. Kết quả vẫn giữ từng tháng để service áp dụng WAC tuần tự chính xác.
     * Metadata thời điểm chốt/cập nhật được rút ra từ cùng result set, không phát sinh query phụ.</p>
     */
    public ReportDataset searchReportDataset(
            Long companyId, LocalDate fromMonth, LocalDate toMonth,
            java.time.Instant asOf, InventoryBalanceReportRequest request
    ) {
        String sql = reportSql();
        MapSqlParameterSource values = parameters(companyId, fromMonth, toMonth, request)
                .addValue("checkpointMonth", fromMonth.minusMonths(1))
                .addValue("asOf", java.sql.Timestamp.from(asOf));
        List<ReportDataRow> rows = jdbcTemplate.query(sql, values, this::mapReportRow);
        java.time.Instant dataClosedAt = rows.stream().map(ReportDataRow::dataClosedAt)
                .filter(Objects::nonNull).max(java.time.Instant::compareTo).orElse(null);
        java.time.Instant sourceModifiedAt = rows.stream().map(ReportDataRow::sourceLastModifiedAt)
                .filter(Objects::nonNull).max(java.time.Instant::compareTo).orElse(null);
        return new ReportDataset(rows, dataClosedAt, sourceModifiedAt);
    }

    /** Thay schema cấu hình vào file SQL hoàn chỉnh; không ghép thêm bất kỳ query thành phần nào. */
    private String reportSql() {
        return REPORT_DATASET_SQL.replace("{schema}", dbSchema);
    }

    /**
     * Nạp file SQL một lần khi class được khởi tạo. Nếu resource bị thiếu thì service fail-fast ngay lúc startup,
     * tránh chạy API với một câu query chưa đầy đủ.
     */
    private static String loadReportSql() {
        try {
            return new ClassPathResource(SQL_RESOURCE)
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    /**
     * Chuẩn hóa toàn bộ bộ lọc thành named parameters. Danh sách rỗng được đổi thành sentinel để biểu diễn
     * "không lọc", tránh sinh câu SQL khác nhau theo từng tổ hợp request.
     */
    private MapSqlParameterSource parameters(
            Long companyId, LocalDate fromMonth, LocalDate toMonth, InventoryBalanceReportRequest request
    ) {
        String keyword = normalizeKeyword(request.getKeyword());
        return new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("fromMonth", fromMonth)
                .addValue("toMonth", toMonth)
                .addValue("scope", request.getScope().name())
                .addValue("keyword", keyword)
                .addValue("keywordPattern", "#".equals(keyword) ? "%%" : "%" + keyword.toLowerCase(Locale.ROOT) + "%")
                .addValue("siteIds", ids(request.getSiteIds()))
                .addValue("siteCodes", upper(request.getSiteCodes()))
                .addValue("warehouseIds", ids(request.getWarehouseIds()))
                .addValue("warehouseCodes", upper(request.getWarehouseCodes()))
                .addValue("warehouseTypes", upper(request.getWarehouseTypes()))
                .addValue("locationIds", ids(request.getLocationIds()))
                .addValue("locationCodes", upper(request.getLocationCodes()))
                .addValue("locationTypes", lower(request.getLocationTypes()))
                .addValue("itemIds", ids(request.getItemIds()))
                .addValue("itemCodes", upper(request.getItemCodes()))
                .addValue("itemNames", upper(request.getItemNames()))
                .addValue("goodsTypeIds", ids(request.getGoodsTypeIds()))
                .addValue("goodsTypeCodes", upper(request.getGoodsTypeCodes()))
                .addValue("goodsGroupIds", ids(request.getGoodsGroupIds()))
                .addValue("goodsGroupCodes", upper(request.getGoodsGroupCodes()))
                .addValue("pricingMethods", upper(request.getPricingMethods()))
                .addValue("units", upper(request.getUnits()))
                .addValue("stockOnly", Boolean.TRUE.equals(request.getStockOnly()))
                .addValue("includeZeroRows", Boolean.TRUE.equals(request.getIncludeZeroRows()))
                .addValue("limit", request.getSize())
                .addValue("offset", (long) request.getPage() * request.getSize());
    }

    /**
     * Map một bucket-tháng từ JDBC thành dữ liệu trung gian. Các giá trị số null luôn được đưa về 0;
     * {@code checkpointPresent} được giữ theo từng bucket để service biết khi nào được phép fallback opening 0.
     */
    private ReportDataRow mapReportRow(ResultSet rs, int rowNum) throws SQLException {
        InventoryBalanceReportRow dimensions = new InventoryBalanceReportRow(
                number(rs, "site_id"), rs.getString("site_code"), rs.getString("site_name"),
                number(rs, "warehouse_id"), rs.getString("warehouse_code"), rs.getString("warehouse_name"),
                rs.getString("warehouse_type"), rs.getString("location_type"), number(rs, "location_id"),
                rs.getString("location_code"), rs.getString("location_name"), number(rs, "item_id"),
                rs.getString("item_code"), rs.getString("item_name"), number(rs, "goods_type_id"),
                rs.getString("goods_type_code"), rs.getString("goods_type_name"), number(rs, "goods_group_id"),
                rs.getString("goods_group_code"), rs.getString("goods_group_name"),
                rs.getString("pricing_method"), rs.getString("unit"), null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        return new ReportDataRow(rs.getObject("month_date", LocalDate.class), dimensions,
                decimal(rs, "opening_qty"), decimal(rs, "opening_amount"),
                decimal(rs, "import_qty"), decimal(rs, "wac_export_qty"),
                decimal(rs, "fixed_export_qty"), decimal(rs, "import_amount"),
                decimal(rs, "fixed_export_amount"), instant(rs, "data_closed_at"),
                instant(rs, "source_last_modified_at"), rs.getBoolean("checkpoint_present"));
    }

    /** Chuẩn hóa danh sách ID; {@code [-1]} có nghĩa là không giới hạn ID trong SQL. */
    private List<Long> ids(List<Long> values) {
        if (values == null) return ALL_IDS;
        List<Long> normalized = values.stream().filter(Objects::nonNull).distinct().toList();
        return normalized.isEmpty() ? ALL_IDS : normalized;
    }

    /** Chuẩn hóa danh sách chuỗi về chữ hoa để so sánh mã/loại không phân biệt hoa thường. */
    private List<String> upper(List<String> values) {
        return text(values, true);
    }

    /** Chuẩn hóa danh sách chuỗi về chữ thường, chủ yếu dùng cho location type. */
    private List<String> lower(List<String> values) {
        return text(values, false);
    }

    /** Loại null/rỗng/trùng và trả sentinel {@code ["#"]} khi người dùng không truyền bộ lọc. */
    private List<String> text(List<String> values, boolean uppercase) {
        if (values == null) return ALL_TEXT;
        List<String> normalized = values.stream().filter(Objects::nonNull).map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> uppercase ? value.toUpperCase(Locale.ROOT) : value.toLowerCase(Locale.ROOT))
                .distinct().toList();
        return normalized.isEmpty() ? ALL_TEXT : normalized;
    }

    /** Keyword rỗng được đổi thành sentinel {@code #}; SQL sẽ bỏ qua điều kiện LIKE tương ứng. */
    private String normalizeKeyword(String value) {
        return value == null || value.isBlank() ? "#" : value.trim();
    }

    /** Đọc Long nhưng vẫn phân biệt giá trị SQL NULL với số 0. */
    private Long number(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    /** Đọc số tiền/số lượng với độ chính xác BigDecimal và quy null về 0. */
    private BigDecimal decimal(ResultSet rs, String column) throws SQLException {
        BigDecimal value = rs.getBigDecimal(column);
        return value == null ? BigDecimal.ZERO : value;
    }

    /** Chuyển timestamp PostgreSQL sang Instant dùng chung trong response. */
    private java.time.Instant instant(ResultSet rs, String column) throws SQLException {
        java.sql.Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    /** Một bucket trong một tháng, gồm dimensions, opening checkpoint và movement đã tổng hợp. */
    public record ReportDataRow(
            LocalDate monthDate,
            InventoryBalanceReportRow dimensions,
            BigDecimal openingQty,
            BigDecimal openingAmount,
            BigDecimal importQty,
            BigDecimal wacExportQty,
            BigDecimal fixedExportQty,
            BigDecimal importAmount,
            BigDecimal fixedExportAmount,
            java.time.Instant dataClosedAt,
            java.time.Instant sourceLastModifiedAt,
            boolean checkpointPresent
    ) {
    }

    /** Toàn bộ result set của statement báo cáo cùng metadata nguồn dữ liệu. */
    public record ReportDataset(
            List<ReportDataRow> rows,
            java.time.Instant dataClosedAt,
            java.time.Instant sourceLastModifiedAt
    ) {
    }
}
