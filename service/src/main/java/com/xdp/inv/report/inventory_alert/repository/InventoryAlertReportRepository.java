package com.xdp.inv.report.inventory_alert.repository;

import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.common.ReportNumbers;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRow;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

// Cảnh báo: checkpoint closed + history tới hết toDate, cộng kho theo hàng+unit.
// So ngưỡng Item sau cộng kho: nhỏ hơn min hoặc lớn hơn max mới cảnh báo, bằng thì không.
// Ví dụ một hàng/unit có min=10, max=50; kho A tồn 3, kho B tồn 5 sau checkpoint+delta.
// Chọn A+B: tổng tồn=8<10 nên cảnh báo thiếu; chênh ngưỡng tính minh họa là 10-8=2.
// Tồn đúng 10/50 không cảnh báo; tồn 55>50 thì vượt 5. Xét tổng kho được chọn, không xét từng kho.
// Bắt buộc checkpoint; lượng quy đổi thiếu rate hiện fallback 1; lọc cảnh báo trước total/page.
@Repository
@RequiredArgsConstructor
public class InventoryAlertReportRepository {

    public static final String SQL_RESOURCE =
            "report/inventory_alert/sql/inventory_alert_report.sql";
    private static final String REPORT_SQL = load();
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final NamedParameterJdbcTemplate jdbc;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    // Chọn checkpoint closed theo ràng buộc tháng của báo cáo; không thay bằng số dư kho hiện tại.
    public LocalDate latestClosedCheckpoint(
            Long companyId, LocalDate reportMonth, boolean includeReportMonth) {
        String sql =
                "SELECT MAX(month_date) FROM %s.warehouse_monthly_summary ".formatted(schema)
                        + "WHERE company_id=:companyId AND closed=TRUE "
                        + "AND (month_date < :reportMonth OR (:includeReportMonth AND month_date=:reportMonth))";
        return jdbc.queryForObject(
                sql,
                new MapSqlParameterSource()
                        .addValue("companyId", companyId)
                        .addValue("reportMonth", Date.valueOf(reportMonth))
                        .addValue("includeReportMonth", includeReportMonth),
                LocalDate.class);
    }

    // Thực thi SQL và ánh xạ kết quả. Nguồn dữ liệu, công thức và thứ tự gom/lọc được mô tả ở đầu class và
    // file SQL tương ứng.
    public List<Object[]> findDimensions(Long companyId, LocalDate checkpointMonth, Instant deltaStart, Instant asOf,
            InventoryAlertReportRequest request) {
        return jdbc.query("""
                SELECT DISTINCT item_id, site_id, warehouse_id FROM (
                    SELECT s.item_id, s.site_id, s.warehouse_id
                    FROM {schema}.warehouse_monthly_summary s
                    WHERE s.company_id = :companyId AND s.closed = TRUE AND s.month_date = :checkpointMonth
                    UNION
                    SELECT h.item_id, h.site_id, h.warehouse_id
                    FROM {schema}.item_warehouse_history h
                    WHERE h.company_id = :companyId AND h.status = 1 AND h.trans_date >= :deltaStart AND h.trans_date < :asOf
                    UNION
                    SELECT h.item_id, h.site_id, h.warehouse_id
                    FROM {schema}.lot_history h
                    WHERE h.company_id = :companyId AND h.status = 1 AND h.trans_date >= :deltaStart AND h.trans_date < :asOf
                ) source
                WHERE (-1 IN (:siteIds) OR site_id IN (:siteIds))
                  AND (-1 IN (:warehouseIds) OR warehouse_id IN (:warehouseIds))
                  AND (-1 IN (:itemIds) OR item_id IN (:itemIds))
                """.replace("{schema}", schema), parameters(companyId, checkpointMonth, deltaStart, asOf, request, 0, 1),
                (rs, index) -> new Object[]{rs.getObject("item_id", Long.class), rs.getObject("site_id", Long.class),
                        rs.getObject("warehouse_id", Long.class), null});
    }

    /** Giai đoạn 2: query và mapper cũ lấy code/name từ danh mục local.
    public AlertPage search(
            Long companyId,
            LocalDate checkpointMonth,
            Instant deltaStart,
            Instant asOf,
            InventoryAlertReportRequest request,
            int page,
            int size) {
        List<AlertResultRow> result =
                jdbc.query(
                        REPORT_SQL.replace("{schema}", schema),
                        parameters(
                                companyId, checkpointMonth, deltaStart, asOf, request, page, size),
                        (rs, row) ->
                                new AlertResultRow(
                                        new InventoryAlertReportRow(
                                            rs.getInt("row_no"),
                                            rs.getLong("item_id"),
                                            rs.getString("item_code"),
                                            rs.getString("item_name"),
                                            rs.getString("unit"),
                                            rs.getString("unit"),
                                            ReportNumbers.decimal(rs.getBigDecimal("quantity")),
                                            ReportNumbers.decimal(
                                                    rs.getBigDecimal("minimum_quantity")),
                                            ReportNumbers.decimal(
                                                    rs.getBigDecimal("maximum_quantity")),
                                            ReportNumbers.decimal(rs.getBigDecimal("amount"))),
                                        rs.getLong("total_elements"),
                                        ReportNumbers.decimal(rs.getBigDecimal("total_quantity")),
                                        ReportNumbers.decimal(rs.getBigDecimal("total_amount"))
                                ));
        if (result.isEmpty()) return new AlertPage(
                List.of(),
                0,
                ZERO,
                ZERO
        );
        AlertResultRow first = result.getFirst();
        return new AlertPage(
                result.stream().map(AlertResultRow::row).toList(),
                first.totalElements(),
                first.totalQuantity(),
                first.totalAmount()
        );
    }

    */

    public AlertPage search(
            Long companyId,
            LocalDate checkpointMonth,
            Instant deltaStart,
            Instant asOf,
            InventoryAlertReportRequest request,
            int page,
            int size,
            String catalog, String warehouses) {
        List<AlertResultRow> result =
                jdbc.query(
                        REPORT_SQL.replace("{schema}", schema),
                        parameters(
                                companyId, checkpointMonth, deltaStart, asOf, request, page, size)
                                .addValue("catalog", catalog).addValue("warehouses", warehouses),
                        (rs, row) ->
                                new AlertResultRow(
                                        new InventoryAlertReportRow(
                                            rs.getInt("row_no"),
                                            rs.getLong("item_id"),
                                            rs.getString("unit"),
                                            ReportNumbers.decimal(rs.getBigDecimal("quantity")),
                                            ReportNumbers.decimal(
                                                    rs.getBigDecimal("minimum_quantity")),
                                            ReportNumbers.decimal(
                                                    rs.getBigDecimal("maximum_quantity")),
                                            ReportNumbers.decimal(rs.getBigDecimal("amount"))),
                                        rs.getLong("total_elements"),
                                        ReportNumbers.decimal(rs.getBigDecimal("total_quantity")),
                                        ReportNumbers.decimal(rs.getBigDecimal("total_amount"))
                                ));
        if (result.isEmpty()) return new AlertPage(
                List.of(),
                0,
                ZERO,
                ZERO
        );
        AlertResultRow first = result.getFirst();
        return new AlertPage(
                result.stream().map(AlertResultRow::row).toList(),
                first.totalElements(),
                first.totalQuantity(),
                first.totalAmount()
        );
    }

    private MapSqlParameterSource parameters(
            Long companyId,
            LocalDate checkpointMonth,
            Instant deltaStart,
            Instant asOf,
            InventoryAlertReportRequest request,
            int page,
            int size) {
        return new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("checkpointMonth", Date.valueOf(checkpointMonth))
                .addValue("deltaStart", Timestamp.from(deltaStart))
                .addValue("asOf", Timestamp.from(asOf))
                .addValue("siteIds", ReportFilterUtils.ids(request.getSiteIds()))
                .addValue("siteCodes", ReportFilterUtils.upperText(request.getSiteCodes()))
                .addValue("warehouseIds", ReportFilterUtils.ids(request.getWarehouseIds()))
                .addValue(
                        "warehouseCodes", ReportFilterUtils.upperText(request.getWarehouseCodes()))
                .addValue("itemIds", ReportFilterUtils.ids(request.getItemIds()))
                .addValue("itemCodes", ReportFilterUtils.upperText(request.getItemCodes()))
                .addValue("goodsGroupIds", ReportFilterUtils.ids(request.getGoodsGroupIds()))
                .addValue(
                        "goodsGroupCodes",
                        ReportFilterUtils.upperText(request.getGoodsGroupCodes()))
                .addValue("units", ReportFilterUtils.upperText(request.getUnits()))
                .addValue("limit", size)
                .addValue("offset", (long) page * size);
    }

    private static String load() {
        try {
            return new ClassPathResource(SQL_RESOURCE).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private record AlertResultRow(
            InventoryAlertReportRow row,

            long totalElements,

            BigDecimal totalQuantity,

            BigDecimal totalAmount
    ) {}

    public record AlertPage(
            List<InventoryAlertReportRow> rows,

            long totalElements,

            BigDecimal totalQuantity,

            BigDecimal totalAmount
    ) {}
}
