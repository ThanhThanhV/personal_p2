package com.xdp.inv.report.inventory.repository;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.common.ReportNumbers;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

// Nhập-xuất-tồn: checkpoint closed đúng tháng trước + phát sinh từng tháng theo bucket.
// SQL trả lượng history và nhóm tiền; Java tính WAC rồi lọc/tổng/phân trang toàn tập.
// Ví dụ cùng một bucket/tháng: đầu 10 cái, tiền 100; nhập 10 cái, tiền 200; xuất WAC 5 cái.
// Giá bình quân WAC=(100+200)/(10+10)=15/cái; tiền xuất=5×15=75.
// Cuối=10+10-5=15 cái, tiền=100+200-75=225; tháng tiếp theo bắt đầu từ 15 cái/225 tiền.
// WAREHOUSE cộng vị trí; LOCATION giữ location; thiếu checkpoint dùng đầu 0.
@Repository
@RequiredArgsConstructor
public class InventoryBalanceReportCustomRepo {

    public static final String SQL_RESOURCE = "report/inventory/sql/inventory_balance_report.sql";

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    // SQL báo cáo hoàn chỉnh, được giữ trong một file để có thể copy chạy trực tiếp trên PostgreSQL.
    private static final String REPORT_DATASET_SQL = loadReportSql();

    // Bind companyId, kỳ tháng, asOf và scope vào SQL. Trả toàn bộ bucket/tháng theo thứ tự để Java định giá
    // trước lọc và cắt trang.
    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
    public ReportDataset searchReportDataset(
            Long cid,
            LocalDate fromMonth,
            LocalDate toMonth,
            Instant asOf,
            InventoryBalanceReportRequest request) {
        String sql = reportSql();
        MapSqlParameterSource values =
                parameters(cid, fromMonth, toMonth, request)
                        .addValue("checkpointMonth", fromMonth.minusMonths(1))
                        .addValue("asOf", Timestamp.from(asOf));
        List<ReportDataRow> rows = jdbcTemplate.query(sql, values, this::mapReportRow);
        Instant dataClosedAt =
                rows.stream()
                        .map(ReportDataRow::dataClosedAt)
                        .filter(Objects::nonNull)
                        .max(Instant::compareTo)
                        .orElse(null);
        Instant sourceModifiedAt =
                rows.stream()
                        .map(ReportDataRow::sourceLastModifiedAt)
                        .filter(Objects::nonNull)
                        .max(Instant::compareTo)
                        .orElse(null);
        return new ReportDataset(rows, dataClosedAt, sourceModifiedAt);
    }
    */

    public ReportDataset searchReportDataset(
            Long cid,
            LocalDate fromMonth,
            LocalDate toMonth,
            Instant asOf,
            InventoryBalanceReportRequest request, String catalog) {
        String sql = reportSql();
        MapSqlParameterSource values =
                parameters(cid, fromMonth, toMonth, request)
                        .addValue("checkpointMonth", fromMonth.minusMonths(1))
                        .addValue("asOf", Timestamp.from(asOf))
                        .addValue("catalog", catalog);
        List<ReportDataRow> rows = jdbcTemplate.query(sql, values, this::mapReportRow);
        Instant dataClosedAt =
                rows.stream()
                        .map(ReportDataRow::dataClosedAt)
                        .filter(Objects::nonNull)
                        .max(Instant::compareTo)
                        .orElse(null);
        Instant sourceModifiedAt =
                rows.stream()
                        .map(ReportDataRow::sourceLastModifiedAt)
                        .filter(Objects::nonNull)
                        .max(Instant::compareTo)
                        .orElse(null);
        return new ReportDataset(
                rows,
                dataClosedAt,
                sourceModifiedAt
        );
    }

    /** ID cấu hình giá/đơn vị cho checkpoint và các nguồn phát sinh trong kỳ. */
    public Set<Long> findItemIds(Long cid, LocalDate fromMonth, LocalDate toMonth, Instant asOf,
            InventoryBalanceReportRequest request) {
        if (!dbSchema.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid inventory schema");
        }
        String sql = """
                SELECT item_id FROM (
                    SELECT s.item_id
                    FROM {schema}.warehouse_monthly_summary s
                    WHERE s.company_id = :companyId AND s.closed = TRUE AND s.month_date = :checkpointMonth
                        AND (:scope <> 'LOCATION' OR s.location_id IS NOT NULL)
                    UNION
                    SELECT h.item_id
                    FROM {schema}.item_warehouse_history h
                    WHERE h.company_id = :companyId AND h.status = 1
                        AND h.trans_date >= :fromMonth
                        AND h.trans_date < LEAST(CAST(:toMonth AS date) + interval '1 month', :asOf)
                        AND (:scope <> 'LOCATION' OR h.location_id IS NOT NULL)
                    UNION
                    SELECT t.item_id
                    FROM {schema}.inv_transaction t
                    JOIN {schema}.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
                    WHERE h.company_id = :companyId AND h.status = 1 AND t.status <> 0
                        AND h.transaction IN ('GR', 'GI', 'ADJ-IN', 'ADJ-OUT', 'SPLIT', 'MERGE')
                        AND h.trans_date >= :fromMonth
                        AND h.trans_date < LEAST(CAST(:toMonth AS date) + interval '1 month', :asOf)
                    UNION
                    SELECT t.item_id
                    FROM {schema}.lot_transaction t
                    JOIN {schema}.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
                    WHERE h.company_id = :companyId AND h.status = 1 AND t.status <> 0
                        AND h.transaction = 'TRANSFER' AND h.trans_date >= :fromMonth
                        AND h.trans_date < LEAST(CAST(:toMonth AS date) + interval '1 month', :asOf)
                    UNION
                    SELECT t.item_id
                    FROM {schema}.lot_history t
                    JOIN {schema}.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
                    WHERE h.company_id = :companyId AND h.status = 1 AND t.status <> 0
                        AND t.action IN ('SPLIT', 'MERGE') AND h.trans_date >= :fromMonth
                        AND h.trans_date < LEAST(CAST(:toMonth AS date) + interval '1 month', :asOf)
                ) source
                WHERE item_id IS NOT NULL AND (-1 IN (:itemIds) OR item_id IN (:itemIds))
                """.replace("{schema}", dbSchema);
        MapSqlParameterSource values = parameters(cid, fromMonth, toMonth, request)
                .addValue("checkpointMonth", fromMonth.minusMonths(1)).addValue("asOf", Timestamp.from(asOf));
        return new HashSet<>(jdbcTemplate.queryForList(sql, values, Long.class));
    }

    // Thay schema cấu hình vào file SQL hoàn chỉnh; không ghép thêm bất kỳ query thành phần nào.
    private String reportSql() {
        return REPORT_DATASET_SQL.replace("{schema}", dbSchema);
    }

    // Nạp file SQL một lần khi class được khởi tạo. Nếu resource bị thiếu thì service fail-fast ngay lúc
    // startup, tránh chạy API với một câu query chưa đầy đủ.
    private static String loadReportSql() {
        try {
            return new ClassPathResource(SQL_RESOURCE).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    // Chuẩn hóa toàn bộ bộ lọc thành named parameters. Danh sách rỗng được đổi thành sentinel để biểu diễn
    // "không lọc", tránh sinh câu SQL khác nhau theo từng tổ hợp request.
    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
    private MapSqlParameterSource parameters(
            Long cid,
            LocalDate fromMonth,
            LocalDate toMonth,
            InventoryBalanceReportRequest request) {
        String keyword = normalizeKeyword(request.getKeyword());
        return new MapSqlParameterSource()
                .addValue("companyId", cid)
                .addValue("fromMonth", fromMonth)
                .addValue("toMonth", toMonth)
                .addValue("scope", request.getScope().name())
                .addValue("keyword", keyword)
                .addValue(
                        "keywordPattern",
                        "#".equals(keyword) ? "%%" : "%" + keyword.toLowerCase(Locale.ROOT) + "%")
                .addValue("siteIds", ReportFilterUtils.ids(request.getSiteIds()))
                .addValue("siteCodes", ReportFilterUtils.upperText(request.getSiteCodes()))
                .addValue("warehouseIds", ReportFilterUtils.ids(request.getWarehouseIds()))
                .addValue(
                        "warehouseCodes", ReportFilterUtils.upperText(request.getWarehouseCodes()))
                .addValue(
                        "warehouseTypes", ReportFilterUtils.upperText(request.getWarehouseTypes()))
                .addValue("locationIds", ReportFilterUtils.ids(request.getLocationIds()))
                .addValue("locationCodes", ReportFilterUtils.upperText(request.getLocationCodes()))
                .addValue(
                        "locationTypes",
                        ReportFilterUtils.text(request.getLocationTypes()).stream()
                                .map(String::toLowerCase)
                                .toList())
                .addValue("itemIds", ReportFilterUtils.ids(request.getItemIds()))
                .addValue("itemCodes", ReportFilterUtils.upperText(request.getItemCodes()))
                .addValue("itemNames", ReportFilterUtils.upperText(request.getItemNames()))
                .addValue("goodsTypeIds", ReportFilterUtils.ids(request.getGoodsTypeIds()))
                .addValue(
                        "goodsTypeCodes", ReportFilterUtils.upperText(request.getGoodsTypeCodes()))
                .addValue("goodsGroupIds", ReportFilterUtils.ids(request.getGoodsGroupIds()))
                .addValue(
                        "goodsGroupCodes",
                        ReportFilterUtils.upperText(request.getGoodsGroupCodes()))
                .addValue(
                        "pricingMethods", ReportFilterUtils.upperText(request.getPricingMethods()))
                .addValue("units", ReportFilterUtils.upperText(request.getUnits()))
                .addValue("stockOnly", Boolean.TRUE.equals(request.getStockOnly()))
                .addValue("includeZeroRows", Boolean.TRUE.equals(request.getIncludeZeroRows()))
                .addValue("limit", request.getSize())
                .addValue("offset", (long) request.getPage() * request.getSize());
    }
    */

    private MapSqlParameterSource parameters(
            Long cid, LocalDate fromMonth, LocalDate toMonth, InventoryBalanceReportRequest request) {
        return new MapSqlParameterSource()
                .addValue("companyId", cid)
                .addValue("fromMonth", fromMonth)
                .addValue("toMonth", toMonth)
                .addValue("scope", request.getScope().name())
                .addValue("siteIds", ReportFilterUtils.ids(request.getSiteIds()))
                .addValue("warehouseIds", ReportFilterUtils.ids(request.getWarehouseIds()))
                .addValue("locationIds", ReportFilterUtils.ids(request.getLocationIds()))
                .addValue("locationTypes", ReportFilterUtils.text(request.getLocationTypes()).stream()
                        .map(String::toLowerCase).toList())
                .addValue("itemIds", ReportFilterUtils.ids(request.getItemIds()))
                .addValue("units", ReportFilterUtils.upperText(request.getUnits()));
    }

    // Ánh xạ bucket/tháng, checkpoint và nhóm nhập/xuất định giá từ SQL; giữ BigDecimal để Java tính WAC
    // không mất độ chính xác.
    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
    private ReportDataRow mapReportRow(ResultSet rs, int rowNum) throws SQLException {
        InventoryBalanceReportRow dimensions =
                new InventoryBalanceReportRow(
                        number(rs, "site_id"),
                        rs.getString("site_code"),
                        rs.getString("site_name"),
                        number(rs, "warehouse_id"),
                        rs.getString("warehouse_code"),
                        rs.getString("warehouse_name"),
                        rs.getString("warehouse_type"),
                        rs.getString("location_type"),
                        number(rs, "location_id"),
                        rs.getString("location_code"),
                        rs.getString("location_name"),
                        number(rs, "item_id"),
                        rs.getString("item_code"),
                        rs.getString("item_name"),
                        number(rs, "goods_type_id"),
                        rs.getString("goods_type_code"),
                        rs.getString("goods_type_name"),
                        number(rs, "goods_group_id"),
                        rs.getString("goods_group_code"),
                        rs.getString("goods_group_name"),
                        rs.getString("pricing_method"),
                        rs.getString("unit"),
                        null,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO
                );
        return new ReportDataRow(
                rs.getObject("month_date", LocalDate.class),
                dimensions,
                ReportNumbers.decimal(rs, "opening_qty"),
                ReportNumbers.decimal(rs, "opening_amount"),
                ReportNumbers.decimal(rs, "import_qty"),
                ReportNumbers.decimal(rs, "wac_export_qty"),
                ReportNumbers.decimal(rs, "fixed_export_qty"),
                ReportNumbers.decimal(rs, "import_amount"),
                ReportNumbers.decimal(rs, "fixed_export_amount"),
                instant(rs, "data_closed_at"),
                instant(rs, "source_last_modified_at"),
                rs.getBoolean("checkpoint_present")
        );
    }
    */

    private ReportDataRow mapReportRow(ResultSet rs, int rowNum) throws SQLException {
        InventoryBalanceReportRow dimensions = new InventoryBalanceReportRow(
                number(rs, "site_id"),
                number(rs, "warehouse_id"),
                rs.getString("location_type"),
                number(rs, "location_id"),
                number(rs, "item_id"),
                rs.getString("unit")
        );
        return new ReportDataRow(
                rs.getObject("month_date", LocalDate.class),
                dimensions,
                ReportNumbers.decimal(rs, "opening_qty"),
                ReportNumbers.decimal(rs, "opening_amount"),
                ReportNumbers.decimal(rs, "import_qty"),
                ReportNumbers.decimal(rs, "wac_export_qty"),
                ReportNumbers.decimal(rs, "fixed_export_qty"),
                ReportNumbers.decimal(rs, "import_amount"),
                ReportNumbers.decimal(rs, "fixed_export_amount"),
                instant(rs, "data_closed_at"),
                instant(rs, "source_last_modified_at"),
                rs.getBoolean("checkpoint_present")
        );
    }

    // Chuẩn hóa danh sách ID; {@code [-1]} có nghĩa là không giới hạn ID trong SQL. Keyword rỗng được đổi
    // thành sentinel {@code #}; SQL sẽ bỏ qua điều kiện LIKE tương ứng.
    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
    private String normalizeKeyword(String value) {
        return value == null || value.isBlank() ? "#" : value.trim();
    }
    */

    // Đọc Long nhưng vẫn phân biệt giá trị SQL NULL với số 0.
    private Long number(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    // Đọc số tiền/số lượng với độ chính xác BigDecimal và quy null về 0. Chuyển timestamp PostgreSQL sang
    // Instant dùng chung trong response.
    private Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    // Một bucket trong một tháng, gồm dimensions, opening checkpoint và movement đã tổng hợp.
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

            Instant dataClosedAt,

            Instant sourceLastModifiedAt,

            boolean checkpointPresent
    ) {}

    // Toàn bộ result set của statement báo cáo cùng metadata nguồn dữ liệu.
    public record ReportDataset(
            List<ReportDataRow> rows,

            Instant dataClosedAt,

            Instant sourceLastModifiedAt
    ) {}
}
