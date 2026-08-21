package com.xdp.inv.report.inventory_alert.repository;

import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.common.ReportNumbers;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

/** Đọc snapshot tồn động từ item_warehouse/item_warehouse_history và lot_history, không dùng summary tháng. */
@Repository
@RequiredArgsConstructor
public class InventoryAlertReportRepository {

    private final NamedParameterJdbcTemplate jdbc;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    public List<InventoryAlertSourceRow> snapshot(Long companyId, Instant asOf,
                                                   InventoryAlertReportRequest request) {
        LocalDate toDate = request.getToDate();
        if (toDate != null && toDate.equals(toDate.with(TemporalAdjusters.lastDayOfMonth()))) {
            List<InventoryAlertSourceRow> summary = summarySnapshot(companyId, toDate.withDayOfMonth(1), request);
            if (!summary.isEmpty()) return summary;
        }
        return liveSnapshot(companyId, asOf, request);
    }

    /** Đọc dữ liệu đã tổng hợp; tránh quét history khi kỳ tháng đã chốt. */
    private List<InventoryAlertSourceRow> summarySnapshot(Long companyId, LocalDate month,
                                                           InventoryAlertReportRequest request) {
        String sql = """
                SELECT s.item_id, i.code AS item_code, i.name AS item_name,
                       COALESCE(s.unit, i.unit) AS unit,
                       SUM(COALESCE(s.closing_qty, 0)) AS quantity,
                       SUM(COALESCE(s.closing_amount, 0)) AS amount,
                       i.min_on_hand, i.max_on_hand
                FROM %s.warehouse_monthly_summary s
                JOIN %s.item i ON i.company_id=s.company_id AND i.id=s.item_id AND i.status=1
                LEFT JOIN %s.category gg
                  ON gg.company_id=:companyId AND gg.id=i.goods_group_id AND gg.type='goods-group'
                WHERE s.company_id=:companyId AND s.month_date=:month AND s.closed=TRUE
                  AND (-1 IN (:itemIds) OR i.id IN (:itemIds))
                  AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
                  AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
                  AND ('#' IN (:goodsGroupCodes) OR UPPER(gg.code) IN (:goodsGroupCodes))
                  AND ('#' IN (:units) OR UPPER(COALESCE(s.unit, i.unit)) IN (:units))
                GROUP BY s.item_id, i.id, COALESCE(s.unit, i.unit), i.code, i.name,
                         i.min_on_hand, i.max_on_hand
                ORDER BY UPPER(i.code), i.id, UPPER(COALESCE(s.unit, i.unit))
                """.formatted(schema, schema, schema);
        return jdbc.query(sql, filterParams(companyId, request).addValue("month", month), this::mapSourceRow);
    }

    /** Snapshot động cho tháng chưa chốt hoặc ngày giữa tháng. */
    private List<InventoryAlertSourceRow> liveSnapshot(Long companyId, Instant asOf,
                                                       InventoryAlertReportRequest request) {
        String sql = """
                WITH filtered_items AS (
                    SELECT i.*
                    FROM %s.item i
                    LEFT JOIN %s.category gg
                      ON gg.company_id=:companyId AND gg.id=i.goods_group_id AND gg.type='goods-group'
                    WHERE i.company_id=:companyId AND i.status=1
                      AND (-1 IN (:itemIds) OR i.id IN (:itemIds))
                      AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
                      AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
                      AND ('#' IN (:goodsGroupCodes) OR UPPER(gg.code) IN (:goodsGroupCodes))
                ), history_ranked AS (
                    SELECT h.*, ROW_NUMBER() OVER (
                        PARTITION BY COALESCE(h.item_warehouse_id, 0), h.item_id,
                                     h.site_id, h.warehouse_id, h.location_id, h.unit
                        ORDER BY h.trans_date DESC NULLS LAST, h.id DESC) AS rn
                    FROM %s.item_warehouse_history h
                    JOIN filtered_items i ON i.company_id=h.company_id AND i.id=h.item_id
                    WHERE h.company_id=:companyId
                      AND h.trans_date < :asOf
                ), quantity_source AS (
                    SELECT h.item_id, COALESCE(h.unit, i.unit) AS unit,
                           SUM(COALESCE(h.on_hand, 0)) AS quantity
                    FROM history_ranked h
                    JOIN filtered_items i ON i.company_id=h.company_id AND i.id=h.item_id
                    WHERE h.rn=1 AND h.status=1
                    GROUP BY h.item_id, COALESCE(h.unit, i.unit)
                    UNION ALL
                    SELECT w.item_id, COALESCE(w.unit, i.unit) AS unit,
                           SUM(COALESCE(w.on_hand, 0)) AS quantity
                    FROM %s.item_warehouse w
                    JOIN filtered_items i ON i.company_id=w.company_id AND i.id=w.item_id
                    WHERE w.company_id=:companyId AND w.status=1
                      AND NOT EXISTS (
                          SELECT 1 FROM history_ranked h
                          WHERE h.rn=1 AND h.item_id=w.item_id
                            AND h.site_id=w.site_id AND h.warehouse_id=w.warehouse_id
                            AND h.location_id IS NOT DISTINCT FROM w.location_id
                            AND h.unit IS NOT DISTINCT FROM w.unit)
                    GROUP BY w.item_id, COALESCE(w.unit, i.unit)
                ), lot_ranked AS (
                    SELECT h.*, ROW_NUMBER() OVER (
                        PARTITION BY h.lot_id
                        ORDER BY h.trans_date DESC NULLS LAST, h.id DESC) AS rn
                    FROM %s.lot_history h
                    JOIN filtered_items i ON i.company_id=h.company_id AND i.id=h.item_id
                    WHERE h.company_id=:companyId
                      AND h.lot_id IS NOT NULL
                      AND h.trans_date < :asOf
                ), lot_value AS (
                    SELECT h.item_id, COALESCE(h.unit, i.unit) AS unit,
                           SUM(COALESCE(h.available, 0) * COALESCE(h.unit_cost, 0)) AS amount
                    FROM lot_ranked h
                    JOIN filtered_items i ON i.company_id=h.company_id AND i.id=h.item_id
                    WHERE h.rn=1 AND h.status=1 AND COALESCE(h.available, 0) > 0
                    GROUP BY h.item_id, COALESCE(h.unit, i.unit)
                ), site_history_ranked AS (
                    SELECT h.*, ROW_NUMBER() OVER (
                        PARTITION BY h.item_site_id
                        ORDER BY h.create_date DESC NULLS LAST, h.id DESC) AS rn
                    FROM %s.item_site_history h
                    JOIN filtered_items i ON i.company_id=h.company_id AND i.id=h.item_id
                    WHERE h.company_id=:companyId AND h.create_date < :asOf
                ), average_value AS (
                    SELECT h.item_id, COALESCE(h.unit, i.unit) AS unit,
                           SUM(COALESCE(h.available, 0) * COALESCE(h.average_cost, 0)) AS amount
                    FROM site_history_ranked h
                    JOIN filtered_items i ON i.company_id=h.company_id AND i.id=h.item_id
                    WHERE h.rn=1 AND h.status=1
                    GROUP BY h.item_id, COALESCE(h.unit, i.unit)
                ), grouped AS (
                    SELECT q.item_id, q.unit, SUM(q.quantity) AS quantity,
                           COALESCE(MAX(v.amount), 0) AS lot_amount,
                           MAX(v.item_id) AS lot_present,
                           COALESCE(MAX(a.amount), 0) AS average_amount,
                           MAX(a.item_id) AS average_present
                    FROM quantity_source q
                    LEFT JOIN lot_value v ON v.item_id=q.item_id AND UPPER(v.unit)=UPPER(q.unit)
                    LEFT JOIN average_value a ON a.item_id=q.item_id AND UPPER(a.unit)=UPPER(q.unit)
                    GROUP BY q.item_id, q.unit
                )
                SELECT g.item_id, i.code AS item_code, i.name AS item_name,
                       g.unit, g.quantity,
                       CASE WHEN UPPER(COALESCE(i.pricing_method,''))='AVERAGE'
                                  AND g.average_present IS NOT NULL THEN g.average_amount
                            WHEN g.lot_present IS NOT NULL THEN g.lot_amount
                            ELSE g.quantity * COALESCE(i.last_cost, i.standard_cost, 0)
                       END AS amount,
                       i.min_on_hand, i.max_on_hand
                FROM grouped g
                JOIN filtered_items i ON i.company_id=:companyId AND i.id=g.item_id
                WHERE ('#' IN (:units) OR UPPER(g.unit) IN (:units))
                ORDER BY UPPER(i.code), i.id, UPPER(g.unit)
                """.formatted(schema, schema, schema, schema, schema, schema);

        MapSqlParameterSource params = filterParams(companyId, request)
                .addValue("asOf", Timestamp.from(asOf));
        return jdbc.query(sql, params, this::mapSourceRow);
    }

    private MapSqlParameterSource filterParams(Long companyId, InventoryAlertReportRequest request) {
        return new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("itemIds", ReportFilterUtils.ids(request.getItemIds()))
                .addValue("itemCodes", ReportFilterUtils.upperText(request.getItemCodes()))
                .addValue("goodsGroupIds", ReportFilterUtils.ids(request.getGoodsGroupIds()))
                .addValue("goodsGroupCodes", ReportFilterUtils.upperText(request.getGoodsGroupCodes()))
                .addValue("units", ReportFilterUtils.upperText(request.getUnits()));
    }

    private InventoryAlertSourceRow mapSourceRow(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new InventoryAlertSourceRow(
                rs.getLong("item_id"), rs.getString("item_code"), rs.getString("item_name"),
                rs.getString("unit"), ReportNumbers.decimal(rs.getBigDecimal("quantity")),
                ReportNumbers.decimal(rs.getBigDecimal("amount")), ReportNumbers.integer(rs.getObject("min_on_hand")),
                ReportNumbers.integer(rs.getObject("max_on_hand")));
    }

    public record InventoryAlertSourceRow(Long itemId, String itemCode, String itemName, String unit,
                                          BigDecimal quantity, BigDecimal amount,
                                          Integer minimumQuantity, Integer maximumQuantity) { }
}
