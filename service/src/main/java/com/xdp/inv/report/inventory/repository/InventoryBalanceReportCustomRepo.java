package com.xdp.inv.report.inventory.repository;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportTotal;
import com.xdp.inv.report.inventory.dto.InventoryBalanceSort;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Repository
@RequiredArgsConstructor
public class InventoryBalanceReportCustomRepo {

    private static final List<Long> ALL_IDS = List.of(-1L);
    private static final List<String> ALL_TEXT = List.of("#");

    private static final Map<InventoryBalanceSort, String> SORT_COLUMNS = Map.ofEntries(
            Map.entry(InventoryBalanceSort.SITE, "site_name"),
            Map.entry(InventoryBalanceSort.WAREHOUSE, "warehouse_name"),
            Map.entry(InventoryBalanceSort.LOCATION, "location_name"),
            Map.entry(InventoryBalanceSort.ITEM_CODE, "item_code"),
            Map.entry(InventoryBalanceSort.ITEM_NAME, "item_name"),
            Map.entry(InventoryBalanceSort.OPENING_QTY, "opening_qty"),
            Map.entry(InventoryBalanceSort.IMPORT_QTY, "import_qty"),
            Map.entry(InventoryBalanceSort.EXPORT_QTY, "export_qty"),
            Map.entry(InventoryBalanceSort.CLOSING_QTY, "closing_qty"),
            Map.entry(InventoryBalanceSort.OPENING_AMOUNT, "opening_amount"),
            Map.entry(InventoryBalanceSort.IMPORT_AMOUNT, "import_amount"),
            Map.entry(InventoryBalanceSort.EXPORT_AMOUNT, "export_amount"),
            Map.entry(InventoryBalanceSort.CLOSING_AMOUNT, "closing_amount")
    );

    private static final String REPORT_SQL = """
            WITH period_state AS (
                SELECT MIN(month_date) AS data_from_month,
                       MAX(month_date) AS data_to_month,
                       COUNT(DISTINCT month_date) AS included_month_count,
                       MAX(closed_date) FILTER (WHERE month_date = :toMonth) AS data_closed_at,
                       (SELECT MAX(iw.modified_date)
                          FROM {schema}.item_warehouse iw
                         WHERE iw.company_id = :companyId AND iw.status = 1) AS source_last_modified_at,
                       (SELECT MAX(latest.month_date)
                          FROM {schema}.warehouse_monthly_summary latest
                         WHERE latest.company_id = :companyId AND latest.closed = TRUE) AS latest_closed_month
                FROM {schema}.warehouse_monthly_summary
                WHERE company_id = :companyId
                  AND month_date BETWEEN :fromMonth AND :toMonth
                  AND closed = TRUE
            ), monthly_bucket AS (
                SELECT
                    s.month_date,
                    s.site_id,
                    st.code AS site_code,
                    st.name AS site_name,
                    s.warehouse_id,
                    w.code AS warehouse_code,
                    w.name AS warehouse_name,
                    w.type AS warehouse_type,
                    CASE WHEN :scope = 'LOCATION' THEN s.location_type END AS location_type,
                    CASE WHEN :scope = 'LOCATION' THEN s.location_id END AS location_id,
                    CASE WHEN :scope = 'LOCATION' THEN wl.code END AS location_code,
                    CASE WHEN :scope = 'LOCATION' THEN wl.name END AS location_name,
                    s.item_id,
                    i.code AS item_code,
                    i.name AS item_name,
                    i.goods_type_id,
                    gt.code AS goods_type_code,
                    gt.name AS goods_type_name,
                    i.goods_group_id,
                    gg.code AS goods_group_code,
                    gg.name AS goods_group_name,
                    i.pricing_method,
                    COALESCE(s.unit, i.unit) AS unit,
                    SUM(COALESCE(s.opening_qty, 0)) AS opening_qty,
                    SUM(COALESCE(s.opening_amount, 0)) AS opening_amount,
                    SUM(COALESCE(s.import_qty, 0)) AS import_qty,
                    SUM(COALESCE(s.import_amount, 0)) AS import_amount,
                    SUM(COALESCE(s.export_qty, 0)) AS export_qty,
                    SUM(COALESCE(s.export_amount, 0)) AS export_amount,
                    SUM(COALESCE(s.closing_qty, 0)) AS closing_qty,
                    SUM(COALESCE(s.closing_amount, 0)) AS closing_amount
                FROM {schema}.warehouse_monthly_summary s
                JOIN {schema}.site st
                  ON st.company_id = s.company_id AND st.id = s.site_id
                JOIN {schema}.warehouse w
                  ON w.company_id = s.company_id AND w.id = s.warehouse_id
                JOIN {schema}.item i
                  ON i.company_id = s.company_id AND i.id = s.item_id
                LEFT JOIN {schema}.warehouse_location wl
                  ON wl.company_id = s.company_id AND wl.id = s.location_id
                LEFT JOIN {schema}.category gt
                  ON gt.company_id = i.company_id AND gt.id = i.goods_type_id AND gt.type = 'goods-type'
                LEFT JOIN {schema}.category gg
                  ON gg.company_id = i.company_id AND gg.id = i.goods_group_id AND gg.type = 'goods-group'
                WHERE s.company_id = :companyId
                  AND s.month_date BETWEEN :fromMonth AND :toMonth
                  AND s.closed = TRUE
                  -- Cấp kho phải gom cả tồn trực tiếp tại kho và tồn ở mọi vị trí con.
                  -- Cấp vị trí chỉ bung các bucket có location_id, không lặp bucket kho.
                  AND (:scope = 'WAREHOUSE'
                    OR (:scope = 'LOCATION' AND s.location_id IS NOT NULL))
                  AND (-1 IN (:siteIds) OR s.site_id IN (:siteIds))
                  AND ('#' IN (:siteCodes) OR UPPER(st.code) IN (:siteCodes))
                  AND (-1 IN (:warehouseIds) OR s.warehouse_id IN (:warehouseIds))
                  AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
                  AND ('#' IN (:warehouseTypes) OR UPPER(w.type) IN (:warehouseTypes))
                  AND (:scope <> 'LOCATION' OR -1 IN (:locationIds) OR s.location_id IN (:locationIds))
                  AND (:scope <> 'LOCATION' OR '#' IN (:locationCodes) OR UPPER(wl.code) IN (:locationCodes))
                  AND (:scope <> 'LOCATION' OR '#' IN (:locationTypes) OR LOWER(s.location_type) IN (:locationTypes))
                  AND (-1 IN (:itemIds) OR s.item_id IN (:itemIds))
                  AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
                  AND ('#' IN (:itemNames) OR UPPER(i.name) IN (:itemNames))
                  AND (-1 IN (:goodsTypeIds) OR i.goods_type_id IN (:goodsTypeIds))
                  AND ('#' IN (:goodsTypeCodes) OR UPPER(gt.code) IN (:goodsTypeCodes))
                  AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
                  AND ('#' IN (:goodsGroupCodes) OR UPPER(gg.code) IN (:goodsGroupCodes))
                  AND ('#' IN (:pricingMethods) OR UPPER(i.pricing_method) IN (:pricingMethods))
                  AND ('#' IN (:units) OR UPPER(COALESCE(s.unit, i.unit)) IN (:units))
                  AND (:stockOnly = FALSE OR COALESCE(i.stock, FALSE) = TRUE)
                  AND (:keyword = '#'
                    OR LOWER(CONCAT_WS(' ', st.code, st.name, w.code, w.name,
                        wl.code, wl.name, i.code, i.name, gt.code, gt.name, gg.code, gg.name))
                       LIKE :keywordPattern)
                GROUP BY 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12,
                         13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23
            ), report_rows AS (
                SELECT
                    site_id, site_code, site_name,
                    warehouse_id, warehouse_code, warehouse_name, warehouse_type,
                    location_type, location_id, location_code, location_name,
                    item_id, item_code, item_name,
                    goods_type_id, goods_type_code, goods_type_name,
                    goods_group_id, goods_group_code, goods_group_name,
                    pricing_method, unit,
                    (ARRAY_AGG(opening_qty ORDER BY month_date))[1] AS opening_qty,
                    (ARRAY_AGG(opening_amount ORDER BY month_date))[1] AS opening_amount,
                    SUM(import_qty) AS import_qty,
                    SUM(import_amount) AS import_amount,
                    SUM(export_qty) AS export_qty,
                    SUM(export_amount) AS export_amount,
                    (ARRAY_AGG(closing_qty ORDER BY month_date DESC))[1] AS closing_qty,
                    (ARRAY_AGG(closing_amount ORDER BY month_date DESC))[1] AS closing_amount
                FROM monthly_bucket
                GROUP BY 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11,
                         12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22
            ), filtered_rows AS (
                SELECT *
                FROM report_rows
                WHERE :includeZeroRows = TRUE
                   OR opening_qty <> 0 OR opening_amount <> 0
                   OR import_qty <> 0 OR import_amount <> 0
                   OR export_qty <> 0 OR export_amount <> 0
                   OR closing_qty <> 0 OR closing_amount <> 0
            ), report_total AS (
                SELECT
                    COUNT(*) AS total_elements,
                    COUNT(DISTINCT unit) AS unit_count,
                    COALESCE(SUM(opening_qty), 0) AS total_opening_qty,
                    COALESCE(SUM(opening_amount), 0) AS total_opening_amount,
                    COALESCE(SUM(import_qty), 0) AS total_import_qty,
                    COALESCE(SUM(import_amount), 0) AS total_import_amount,
                    COALESCE(SUM(export_qty), 0) AS total_export_qty,
                    COALESCE(SUM(export_amount), 0) AS total_export_amount,
                    COALESCE(SUM(closing_qty), 0) AS total_closing_qty,
                    COALESCE(SUM(closing_amount), 0) AS total_closing_amount
                FROM filtered_rows
            ), paged_rows AS (
                SELECT *
                FROM filtered_rows
                ORDER BY %s %s NULLS LAST, site_name, warehouse_name, location_name, item_code, item_id
                LIMIT :limit OFFSET :offset
            )
            SELECT r.*,
                   CASE WHEN r.opening_qty = 0 THEN 0 ELSE r.opening_amount / r.opening_qty END AS opening_average_cost,
                   CASE WHEN r.closing_qty = 0 THEN 0 ELSE r.closing_amount / r.closing_qty END AS closing_average_cost,
                   t.*,
                   ps.data_from_month,
                   ps.data_to_month,
                   ps.included_month_count,
                   ps.data_closed_at,
                   ps.source_last_modified_at,
                   (:toMonth = ps.latest_closed_month
                     AND ps.source_last_modified_at > ps.data_closed_at) AS stale_data
            FROM report_total t
            CROSS JOIN period_state ps
            LEFT JOIN paged_rows r ON TRUE
            ORDER BY %s %s NULLS LAST, site_name, warehouse_name, location_name, item_code, item_id
            """;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public boolean hasClosedMonth(Long companyId, LocalDate month) {
        Boolean value = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM " + dbSchema
                        + ".warehouse_monthly_summary WHERE company_id = :companyId "
                        + "AND month_date = :month AND closed = TRUE)",
                Map.of("companyId", companyId, "month", month), Boolean.class);
        return Boolean.TRUE.equals(value);
    }

    public boolean hasMovementBefore(
            Long companyId, Instant cutoff, InventoryBalanceReportRequest request
    ) {
        String sql = """
                SELECT EXISTS (
                    SELECT 1
                    FROM {schema}.item_warehouse_history h
                    JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = h.item_id
                    JOIN {schema}.site st ON st.company_id = h.company_id AND st.id = h.site_id
                    JOIN {schema}.warehouse w ON w.company_id = h.company_id AND w.id = h.warehouse_id
                    LEFT JOIN {schema}.warehouse_location wl
                      ON wl.company_id = h.company_id AND wl.id = h.location_id
                    WHERE h.company_id = :companyId AND h.status = 1 AND h.trans_date < :cutoff
                      AND (-1 IN (:siteIds) OR h.site_id IN (:siteIds))
                      AND ('#' IN (:siteCodes) OR UPPER(st.code) IN (:siteCodes))
                      AND (-1 IN (:warehouseIds) OR h.warehouse_id IN (:warehouseIds))
                      AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
                      AND ('#' IN (:warehouseTypes) OR UPPER(w.type) IN (:warehouseTypes))
                      AND (:scope <> 'LOCATION' OR -1 IN (:locationIds) OR h.location_id IN (:locationIds))
                      AND (:scope <> 'LOCATION' OR '#' IN (:locationCodes) OR UPPER(wl.code) IN (:locationCodes))
                      AND (:scope <> 'LOCATION' OR '#' IN (:locationTypes) OR LOWER(h.location_type) IN (:locationTypes))
                      AND (-1 IN (:itemIds) OR h.item_id IN (:itemIds))
                      AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
                      AND ('#' IN (:itemNames) OR UPPER(i.name) IN (:itemNames))
                      AND (-1 IN (:goodsTypeIds) OR i.goods_type_id IN (:goodsTypeIds))
                      AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
                      AND ('#' IN (:pricingMethods) OR UPPER(i.pricing_method) IN (:pricingMethods))
                      AND ('#' IN (:units) OR UPPER(COALESCE(h.unit, i.unit)) IN (:units))
                      AND (:stockOnly = FALSE OR COALESCE(i.stock, FALSE) = TRUE)
                )
                """.replace("{schema}", dbSchema);
        MapSqlParameterSource values = parameters(companyId, LocalDate.of(1970, 1, 1),
                LocalDate.of(1970, 1, 1), request)
                .addValue("cutoff", java.sql.Timestamp.from(cutoff));
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(sql, values, Boolean.class));
    }

    public LocalDate findLatestClosedMonth(Long companyId) {
        return jdbcTemplate.queryForObject(
                "SELECT MAX(month_date) FROM " + dbSchema
                        + ".warehouse_monthly_summary WHERE company_id = :companyId AND closed = TRUE",
                Map.of("companyId", companyId), LocalDate.class);
    }

    public SearchResult search(
            Long companyId,
            LocalDate fromMonth,
            LocalDate toMonth,
            InventoryBalanceReportRequest request
    ) {
        String sortColumn = SORT_COLUMNS.getOrDefault(request.getSortBy(), "item_code");
        String sortDirection = "DESC".equalsIgnoreCase(request.getSortDirection()) ? "DESC" : "ASC";
        String sql = REPORT_SQL.formatted(
                sortColumn, sortDirection, sortColumn, sortDirection).replace("{schema}", dbSchema);
        MapSqlParameterSource parameters = parameters(companyId, fromMonth, toMonth, request);
        List<RawRow> rawRows = jdbcTemplate.query(sql, parameters, this::mapRow);
        if (rawRows.isEmpty()) {
            return new SearchResult(List.of(), zeroTotal(), 0L, null, null, 0L,
                    null, null, false);
        }
        RawRow first = rawRows.get(0);
        return new SearchResult(
                rawRows.stream().map(RawRow::row).filter(Objects::nonNull).toList(),
                first.total(), first.totalElements(),
                first.dataFromMonth(), first.dataToMonth(), first.includedMonthCount(),
                first.dataClosedAt(), first.sourceLastModifiedAt(), first.staleData());
    }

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

    private RawRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        Long itemId = number(rs, "item_id");
        InventoryBalanceReportRow row = itemId == null ? null : new InventoryBalanceReportRow(
                number(rs, "site_id"), rs.getString("site_code"), rs.getString("site_name"),
                number(rs, "warehouse_id"), rs.getString("warehouse_code"), rs.getString("warehouse_name"),
                rs.getString("warehouse_type"), rs.getString("location_type"), number(rs, "location_id"),
                rs.getString("location_code"), rs.getString("location_name"), itemId,
                rs.getString("item_code"), rs.getString("item_name"), number(rs, "goods_type_id"),
                rs.getString("goods_type_code"), rs.getString("goods_type_name"), number(rs, "goods_group_id"),
                rs.getString("goods_group_code"), rs.getString("goods_group_name"), rs.getString("pricing_method"),
                rs.getString("unit"), null, decimal(rs, "opening_qty"), decimal(rs, "opening_amount"),
                decimal(rs, "opening_average_cost"), decimal(rs, "import_qty"), decimal(rs, "import_amount"),
                decimal(rs, "export_qty"), decimal(rs, "export_amount"), decimal(rs, "closing_qty"),
                decimal(rs, "closing_amount"), decimal(rs, "closing_average_cost")
        );
        InventoryBalanceReportTotal total = new InventoryBalanceReportTotal(
                decimal(rs, "total_opening_qty"), decimal(rs, "total_opening_amount"),
                decimal(rs, "total_import_qty"), decimal(rs, "total_import_amount"),
                decimal(rs, "total_export_qty"), decimal(rs, "total_export_amount"),
                decimal(rs, "total_closing_qty"), decimal(rs, "total_closing_amount"),
                rs.getLong("unit_count") > 1
        );
        return new RawRow(
                row, total, rs.getLong("total_elements"),
                rs.getObject("data_from_month", LocalDate.class),
                rs.getObject("data_to_month", LocalDate.class),
                rs.getLong("included_month_count"),
                instant(rs, "data_closed_at"), instant(rs, "source_last_modified_at"),
                rs.getBoolean("stale_data"));
    }

    private List<Long> ids(List<Long> values) {
        if (values == null) return ALL_IDS;
        List<Long> normalized = values.stream().filter(Objects::nonNull).distinct().toList();
        return normalized.isEmpty() ? ALL_IDS : normalized;
    }

    private List<String> upper(List<String> values) {
        return text(values, true);
    }

    private List<String> lower(List<String> values) {
        return text(values, false);
    }

    private List<String> text(List<String> values, boolean uppercase) {
        if (values == null) return ALL_TEXT;
        List<String> normalized = values.stream().filter(Objects::nonNull).map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> uppercase ? value.toUpperCase(Locale.ROOT) : value.toLowerCase(Locale.ROOT))
                .distinct().toList();
        return normalized.isEmpty() ? ALL_TEXT : normalized;
    }

    private String normalizeKeyword(String value) {
        return value == null || value.isBlank() ? "#" : value.trim();
    }

    private Long number(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private BigDecimal decimal(ResultSet rs, String column) throws SQLException {
        BigDecimal value = rs.getBigDecimal(column);
        return value == null ? BigDecimal.ZERO : value;
    }

    private java.time.Instant instant(ResultSet rs, String column) throws SQLException {
        java.sql.Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private InventoryBalanceReportTotal zeroTotal() {
        return new InventoryBalanceReportTotal(
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false);
    }

    private record RawRow(
            InventoryBalanceReportRow row,
            InventoryBalanceReportTotal total,
            long totalElements,
            LocalDate dataFromMonth,
            LocalDate dataToMonth,
            long includedMonthCount,
            java.time.Instant dataClosedAt,
            java.time.Instant sourceLastModifiedAt,
            boolean staleData
    ) {
    }

    public record SearchResult(
            List<InventoryBalanceReportRow> rows,
            InventoryBalanceReportTotal total,
            long totalElements,
            LocalDate dataFromMonth,
            LocalDate dataToMonth,
            long includedMonthCount,
            java.time.Instant dataClosedAt,
            java.time.Instant sourceLastModifiedAt,
            boolean staleData
    ) {
    }
}
