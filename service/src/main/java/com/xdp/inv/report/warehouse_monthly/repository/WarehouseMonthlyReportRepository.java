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

/** Custom repository của báo cáo monthly; SQL nằm cạnh report trong classpath để dễ tìm/copy/EXPLAIN. */
@Repository
@RequiredArgsConstructor
public class WarehouseMonthlyReportRepository {

    public static final String SQL_RESOURCE =
            "report/warehouse_monthly/sql/warehouse_monthly_report.sql";
    private static final String REPORT_SQL = loadSql();

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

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
    ) {}
}
