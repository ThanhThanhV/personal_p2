package com.xdp.inv.report.warehouse_monthly.repository;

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
import java.time.LocalDate;
import java.util.List;

// Kho tháng: chỉ warehouse_monthly_summary closed, không nối realtime; unit luôn là khóa gom.
// Có MONTH trả từng tháng; bỏ MONTH lấy đầu tháng đầu, cộng nhập/xuất, lấy cuối tháng cuối.
// Ví dụ cùng nhóm/unit: tháng 8 đầu 100, nhập 20, xuất 10, cuối 110; tháng 9 đầu 110, nhập 5, xuất 30, cuối 85.
// Bỏ MONTH: đầu=100, nhập=20+5=25, xuất=10+30=40, cuối=85; kiểm tra 100+25-40=85.
// Giữ MONTH trả hai dòng riêng; không cộng đầu 100+110 hay cuối 110+85 thành số dư của cả kỳ.
@Repository
@RequiredArgsConstructor
public class WarehouseMonthlyReportRepository {

    public static final String SQL_RESOURCE =
            "report/warehouse_monthly/sql/warehouse_monthly_report.sql";
    private static final String REPORT_SQL = loadSql();

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    // Thực thi SQL và ánh xạ kết quả. Nguồn dữ liệu, công thức và thứ tự gom/lọc được mô tả ở đầu class và
    // file SQL tương ứng.
    public List<Long> findItemIds(Long cid, LocalDate fromMonth, LocalDate toMonth,
            List<Long> siteIds, List<Long> warehouseIds, List<String> locationTypes,
            List<Long> locationIds, List<Long> itemIds) {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT s.item_id
                FROM {schema}.warehouse_monthly_summary s
                WHERE s.company_id = :companyId AND s.month_date >= :fromMonth AND s.month_date <= :toMonth
                  AND s.closed = TRUE AND s.item_id IS NOT NULL
                  AND (-1 IN (:siteIds) OR s.site_id IN (:siteIds))
                  AND (-1 IN (:warehouseIds) OR s.warehouse_id IN (:warehouseIds))
                  AND ('#' IN (:locationTypes) OR LOWER(s.location_type) IN (:locationTypes))
                  AND (-1 IN (:locationIds) OR s.location_id IN (:locationIds))
                  AND (-1 IN (:itemIds) OR s.item_id IN (:itemIds))
                """.replace("{schema}", dbSchema), new MapSqlParameterSource("companyId", cid)
                .addValue("fromMonth", fromMonth).addValue("toMonth", toMonth)
                .addValue("siteIds", siteIds).addValue("warehouseIds", warehouseIds)
                .addValue("locationTypes", locationTypes).addValue("locationIds", locationIds)
                .addValue("itemIds", itemIds), Long.class);
    }

    /** Giai đoạn 2: hàm cũ đọc metadata trong SQL.
    public List<Row> search(
            Long cid,
            LocalDate fromMonth,
            LocalDate toMonth,
            List<String> groupBy,
            List<Long> siteIds,
            List<Long> warehouseIds,
            List<String> locationTypes,
            List<Long> locationIds,
            List<Long> itemIds,
            int limit,
            long offset) {
        MapSqlParameterSource parameters =
                new MapSqlParameterSource()
                        .addValue("companyId", cid)
                        .addValue("fromMonth", fromMonth)
                        .addValue("toMonth", toMonth)
                        .addValue("groupBy", groupBy)
                        .addValue("siteIds", siteIds)
                        .addValue("warehouseIds", warehouseIds)
                        .addValue("locationTypes", locationTypes)
                        .addValue("locationIds", locationIds)
                        .addValue("itemIds", itemIds)
                        .addValue("limit", limit)
                        .addValue("offset", offset);
        return jdbcTemplate.query(
                REPORT_SQL.replace("{schema}", dbSchema), parameters, this::mapRow);
    }

    */

    public List<Row> search(
            Long cid,
            LocalDate fromMonth,
            LocalDate toMonth,
            List<String> groupBy,
            List<Long> siteIds,
            List<Long> warehouseIds,
            List<String> locationTypes,
            List<Long> locationIds,
            List<Long> itemIds,
            int limit,
            long offset,
            String catalog) {
        MapSqlParameterSource parameters =
                new MapSqlParameterSource()
                        .addValue("companyId", cid)
                        .addValue("fromMonth", fromMonth)
                        .addValue("toMonth", toMonth)
                        .addValue("groupBy", groupBy)
                        .addValue("siteIds", siteIds)
                        .addValue("warehouseIds", warehouseIds)
                        .addValue("locationTypes", locationTypes)
                        .addValue("locationIds", locationIds)
                        .addValue("itemIds", itemIds)
                        .addValue("limit", limit)
                        .addValue("offset", offset)
                        .addValue("catalog", catalog);
        return jdbcTemplate.query(
                REPORT_SQL.replace("{schema}", dbSchema), parameters, this::mapRow);
    }

    // Ánh xạ cột/JSON đã tổng hợp trong SQL sang dữ liệu báo cáo; không tính lại nghiệp vụ hay gom snapshot
    // thêm tại bước mapping.
    /** Giai đoạn 2: mapper cũ đọc nhãn danh mục trong ResultSet.
    private Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        java.sql.Date monthDate = rs.getDate("month_date");
        return new Row(
                monthDate == null ? null : monthDate.toLocalDate(),
                nullableLong(rs, "site_id"),
                rs.getString("site_code"),
                rs.getString("site_name"),
                nullableLong(rs, "warehouse_id"),
                rs.getString("warehouse_code"),
                rs.getString("warehouse_name"),
                rs.getString("warehouse_type"),
                rs.getString("location_type"),
                nullableLong(rs, "location_id"),
                rs.getString("location_code"),
                rs.getString("location_name"),
                nullableLong(rs, "item_id"),
                rs.getString("item_code"),
                rs.getString("item_name"),
                nullableLong(rs, "goods_type_id"),
                rs.getString("goods_type_code"),
                rs.getString("goods_type_name"),
                nullableLong(rs, "goods_group_id"),
                rs.getString("goods_group_code"),
                rs.getString("goods_group_name"),
                rs.getString("unit"),
                ReportNumbers.decimal(rs, "opening_qty"),
                ReportNumbers.decimal(rs, "opening_amount"),
                ReportNumbers.decimal(rs, "import_qty"),
                ReportNumbers.decimal(rs, "import_amount"),
                ReportNumbers.decimal(rs, "export_qty"),
                ReportNumbers.decimal(rs, "export_amount"),
                ReportNumbers.decimal(rs, "closing_qty"),
                ReportNumbers.decimal(rs, "closing_amount"),
                ReportNumbers.decimal(rs, "average_cost"),
                rs.getLong("total_rows")
        );
    }

    */

    private Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        java.sql.Date monthDate = rs.getDate("month_date");
        return new Row(
                monthDate == null ? null : monthDate.toLocalDate(),
                nullableLong(rs, "site_id"),
                nullableLong(rs, "warehouse_id"),
                rs.getString("location_type"),
                nullableLong(rs, "location_id"),
                nullableLong(rs, "item_id"),
                rs.getString("unit"),
                ReportNumbers.decimal(rs, "opening_qty"),
                ReportNumbers.decimal(rs, "opening_amount"),
                ReportNumbers.decimal(rs, "import_qty"),
                ReportNumbers.decimal(rs, "import_amount"),
                ReportNumbers.decimal(rs, "export_qty"),
                ReportNumbers.decimal(rs, "export_amount"),
                ReportNumbers.decimal(rs, "closing_qty"),
                ReportNumbers.decimal(rs, "closing_amount"),
                ReportNumbers.decimal(rs, "average_cost"),
                rs.getLong("total_rows")
        );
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

    public record Row(
            LocalDate monthDate,

            Long siteId,

            String siteCode,

            String siteName,

            Long warehouseId,

            String warehouseCode,

            String warehouseName,

            String warehouseType,

            String locationType,

            Long locationId,

            String locationCode,

            String locationName,

            Long itemId,

            String itemCode,

            String itemName,

            Long goodsTypeId,

            String goodsTypeCode,

            String goodsTypeName,

            Long goodsGroupId,

            String goodsGroupCode,

            String goodsGroupName,

            String unit,

            BigDecimal openingQty,

            BigDecimal openingAmount,

            BigDecimal importQty,

            BigDecimal importAmount,

            BigDecimal exportQty,

            BigDecimal exportAmount,

            BigDecimal closingQty,

            BigDecimal closingAmount,

            BigDecimal averageCost,

            Long totalRows
    ) {

        public Row(LocalDate monthDate, Long siteId, Long warehouseId, String locationType, Long locationId,
                Long itemId, String unit, BigDecimal openingQty, BigDecimal openingAmount, BigDecimal importQty,
                BigDecimal importAmount, BigDecimal exportQty, BigDecimal exportAmount, BigDecimal closingQty,
                BigDecimal closingAmount, BigDecimal averageCost, Long totalRows) {
            this(monthDate, siteId, null, null, warehouseId, null, null, null, locationType, locationId, null, null,
                    itemId, null, null, null, null, null, null, null, null, unit, openingQty, openingAmount,
                    importQty, importAmount, exportQty, exportAmount, closingQty, closingAmount, averageCost, totalRows);
        }
    }
}
