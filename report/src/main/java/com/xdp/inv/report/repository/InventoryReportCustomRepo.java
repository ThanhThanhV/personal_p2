package com.xdp.inv.report.repository;

import com.xdp.inv.report.dto.response.InventoryReportResponse;
import com.xdp.inv.report.repository.base.BaseReportCustomRepo;
import com.xdp.inv.report.repository.base.ReportPage;
import com.xdp.inv.report.repository.base.ReportQuery;
import com.xdp.lib.dto.RequestContext;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Repository
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryReportCustomRepo extends BaseReportCustomRepo {

    final NamedParameterJdbcTemplate jdbcTemplate;

    @Override
    public String getName() {
        return InventoryReportCustomRepo.class.getSimpleName();
    }

    public ReportPage<InventoryReportResponse> report(
            RequestContext context,
            ReportQuery query,
            Pageable pageable,
            boolean useMonthlySummary
    ) {
        return report(context, query, pageable, false, useMonthlySummary);
    }

    public ReportPage<InventoryReportResponse> reportDetail(
            RequestContext context,
            ReportQuery query,
            Pageable pageable,
            boolean useMonthlySummary
    ) {
        return report(context, query, pageable, true, useMonthlySummary);
    }

    private ReportPage<InventoryReportResponse> report(
            RequestContext context,
            ReportQuery query,
            Pageable pageable,
            boolean detail,
            boolean useMonthlySummary
    ) {
        String sql = withSchema("""
                WITH selected_config AS (
                    SELECT config.config::jsonb AS config_value
                    FROM {{schema}}.config config
                    WHERE config.company_id = :companyId
                      AND config.type = 'scale'
                      AND config.status = 1
                    ORDER BY config.create_date DESC
                    LIMIT 1
                ),
                scale_config AS (
                    SELECT
                        COALESCE(
                            CASE
                                WHEN selected_config.config_value ->> 'scale' ~ '^-?[0-9]+$'
                                    THEN (selected_config.config_value ->> 'scale')::INTEGER
                                ELSE NULL
                            END,
                            0
                        ) AS amount_scale,
                        COALESCE(
                            CASE
                                WHEN selected_config.config_value ->> 'ex' ~ '^-?[0-9]+$'
                                    THEN (selected_config.config_value ->> 'ex')::INTEGER
                                ELSE NULL
                            END,
                            3
                        ) AS quantity_scale
                    FROM (SELECT 1) seed
                    LEFT JOIN selected_config ON TRUE
                ),
                summary_state AS (
                    SELECT
                        :useMonthlySummary
                        AND EXISTS (
                            SELECT 1
                            FROM {{schema}}.warehouse_monthly_summary summary
                            WHERE summary.company_id = :companyId
                              AND summary.month_date = :baseMonthDate
                              AND summary.status = 1
                              AND summary.closed = TRUE
                        )
                        AND NOT EXISTS (
                            SELECT 1
                            FROM {{schema}}.warehouse_monthly_summary summary
                            WHERE summary.company_id = :companyId
                              AND summary.month_date = :baseMonthDate
                              AND summary.status = 1
                              AND summary.closed IS DISTINCT FROM TRUE
                        ) AS enabled
                ),
                effective_range AS (
                    SELECT
                        enabled,
                        CASE WHEN enabled THEN :monthStartTime ELSE :historyStartTime END AS movement_start
                    FROM summary_state
                ),
                base_summary AS (
                    SELECT
                        summary.item_id,
                        summary.site_id,
                        summary.warehouse_id,
                        SUM(COALESCE(summary.closing_qty, 0)) AS opening_quantity,
                        SUM(COALESCE(summary.closing_amount, 0)) AS opening_value
                    FROM {{schema}}.warehouse_monthly_summary summary
                    CROSS JOIN summary_state
                    WHERE summary_state.enabled
                      AND summary.company_id = :companyId
                      AND summary.month_date = :baseMonthDate
                      AND summary.status = 1
                      AND summary.closed = TRUE
                    GROUP BY summary.item_id, summary.site_id, summary.warehouse_id
                ),
                eligible_header AS (
                    SELECT
                        header.id,
                        header.company_id,
                        header.code,
                        header.trans_date,
                        header.transaction,
                        header.ref_code,
                        header.ref_type
                    FROM {{schema}}.inv_header header
                    CROSS JOIN effective_range
                    WHERE header.company_id = :companyId
                      AND header.status = 1
                      AND header.trans_date >= effective_range.movement_start
                      AND header.trans_date < :endTime
                ),
                raw_movement AS (
                    -- 1. Nhập kho: giữ nguyên nguồn và cách lấy giá trị của query cũ.
                    SELECT
                        1 AS branch_priority,
                        'INBOUND' AS movement_type,
                        ih.code AS transaction_code,
                        lot.code AS lot_code,
                        item.id AS item_id,
                        site.id AS site_id,
                        warehouse.id AS warehouse_id,
                        ih.trans_date,
                        CASE WHEN lh.command = 'DECREASE'
                             THEN -ABS(COALESCE(lh.quantity, 0))
                             ELSE ABS(COALESCE(lh.quantity, 0))
                        END AS signed_quantity,
                        CASE WHEN lh.command = 'DECREASE'
                             THEN -ABS(COALESCE(lh.total_amount, 0))
                             ELSE ABS(COALESCE(lh.total_amount, 0))
                        END AS signed_value
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id
                     AND it.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_master lot
                      ON lot.id = it.lot_id
                     AND lot.company_id = :companyId
                    JOIN {{schema}}.lot_history lh
                      ON lh.lot_id = lot.id
                     AND lh.item_id = lot.item_id
                     AND lh.inv_header_id = ih.id
                     AND lh.action = 'GR'
                     AND lh.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = it.item_id AND item.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = it.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse ON warehouse.id = it.warehouse_id AND warehouse.company_id = :companyId
                    WHERE ih.company_id = :companyId
                      AND ih.status = 1
                      AND ih.transaction = 'GR'
                      AND ih.trans_date < :endTime
                      AND (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))

                    UNION ALL

                    -- 2. Xuất kho - phương pháp bình quân.
                    SELECT
                        2,
                        'OUTBOUND',
                        ih.code,
                        lot.code,
                        item.id,
                        site.id,
                        warehouse.id,
                        ih.trans_date,
                        CASE WHEN lth.command = 'DECREASE' THEN -ABS(COALESCE(lt.quantity, 0))
                             WHEN lth.command = 'INCREASE' THEN ABS(COALESCE(lt.quantity, 0))
                             ELSE 0
                        END,
                        CASE WHEN lth.command = 'DECREASE' THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, cost.average_cost, 0))
                             WHEN lth.command = 'INCREASE' THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, cost.average_cost, 0))
                             ELSE 0
                        END
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id
                     AND it.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_transaction_id = it.id
                     AND lt.company_id = :companyId
                    JOIN {{schema}}.item item
                      ON item.id = it.item_id
                     AND item.company_id = :companyId
                     AND item.pricing_method = 'AVERAGE'
                    JOIN {{schema}}.lot_history lth
                      ON lth.inv_header_id = ih.id
                     -- DOCUMENT-CANCEL lưu tham chiếu giao dịch gốc trong lot_history.
                     AND (lth.inv_transaction_id = it.id OR ih.ref_type = 'DOCUMENT-CANCEL')
                     AND lth.item_id = it.item_id
                     AND lth.lot_id = lt.lot_id
                     AND lth.site_id = lt.site_id
                     AND lth.warehouse_id = lt.warehouse_id
                     AND lth.location_id IS NOT DISTINCT FROM lt.location_id
                     AND ABS(COALESCE(lth.quantity, 0)) = ABS(COALESCE(lt.quantity, 0))
                     AND lth.action = 'GI'
                     AND lth.company_id = :companyId
                    LEFT JOIN LATERAL (
                        SELECT history.average_cost
                        FROM {{schema}}.item_site_history history
                        WHERE history.item_id = it.item_id
                          AND history.company_id = :companyId
                          AND history.inv_header_id = ih.id
                        ORDER BY history.create_date DESC
                        LIMIT 1
                    ) cost ON TRUE
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
                    WHERE ih.company_id = :companyId
                      AND ih.status = 1
                      AND ih.transaction = 'GI'
                      AND ih.trans_date < :endTime
                      AND (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))

                    UNION ALL

                    -- 3. Xuất kho - phương pháp khác bình quân.
                    SELECT
                        3,
                        'OUTBOUND',
                        ih.code,
                        lot.code,
                        item.id,
                        site.id,
                        warehouse.id,
                        ih.trans_date,
                        CASE WHEN lth.command = 'DECREASE' THEN -ABS(COALESCE(lt.quantity, 0))
                             WHEN lth.command = 'INCREASE' THEN ABS(COALESCE(lt.quantity, 0))
                             ELSE 0
                        END,
                        CASE WHEN lth.command = 'DECREASE' THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, cost.unit_cost, 0))
                             WHEN lth.command = 'INCREASE' THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, cost.unit_cost, 0))
                             ELSE 0
                        END
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id
                     AND it.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_transaction_id = it.id
                     AND lt.company_id = :companyId
                    JOIN {{schema}}.item item
                      ON item.id = it.item_id
                     AND item.company_id = :companyId
                     AND item.pricing_method <> 'AVERAGE'
                    JOIN {{schema}}.lot_history lth
                      ON lth.inv_header_id = ih.id
                     -- DOCUMENT-CANCEL lưu tham chiếu giao dịch gốc trong lot_history.
                     AND (lth.inv_transaction_id = it.id OR ih.ref_type = 'DOCUMENT-CANCEL')
                     AND lth.item_id = it.item_id
                     AND lth.lot_id = lt.lot_id
                     AND lth.site_id = lt.site_id
                     AND lth.warehouse_id = lt.warehouse_id
                     AND lth.location_id IS NOT DISTINCT FROM lt.location_id
                     AND ABS(COALESCE(lth.quantity, 0)) = ABS(COALESCE(lt.quantity, 0))
                     AND lth.action = 'GI'
                     AND lth.company_id = :companyId
                    LEFT JOIN LATERAL (
                        SELECT history.unit_cost
                        FROM {{schema}}.lot_history history
                        WHERE history.lot_id = it.lot_id
                          AND history.item_id = it.item_id
                          AND history.company_id = :companyId
                          AND history.trans_date <= ih.trans_date
                        ORDER BY history.trans_date DESC
                        LIMIT 1
                    ) cost ON TRUE
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
                    WHERE ih.company_id = :companyId
                      AND ih.status = 1
                      AND ih.transaction = 'GI'
                      AND ih.trans_date < :endTime
                      AND (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))

                    UNION ALL

                    -- 4. Điều chỉnh thông thường.
                    SELECT
                        4,
                        CASE WHEN ih.transaction = 'ADJ-IN' THEN 'ADJUST_IN' ELSE 'ADJUST_OUT' END,
                        ih.code,
                        lot.code,
                        item.id,
                        site.id,
                        warehouse.id,
                        ih.trans_date,
                        CASE WHEN ih.transaction = 'ADJ-IN' THEN ABS(COALESCE(lt.quantity, 0))
                             ELSE -ABS(COALESCE(lt.quantity, 0))
                        END,
                        CASE WHEN ih.transaction = 'ADJ-IN' THEN ABS(COALESCE(it.total_amount, 0))
                             ELSE -ABS(COALESCE(it.total_amount, 0))
                        END
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id
                     AND it.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_transaction_id = it.id
                     AND lt.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = it.item_id AND item.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
                    WHERE ih.company_id = :companyId
                      AND ih.status = 1
                      AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
                      AND NOT EXISTS (
                          SELECT 1
                          FROM {{schema}}.inv_audit audit
                          WHERE audit.company_id = :companyId
                            AND audit.code = ih.ref_code
                      )
                      AND ih.trans_date < :endTime
                      AND (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))

                    UNION ALL

                    -- 5. Điều chỉnh kiểm kê; ưu tiên thấp hơn điều chỉnh thông thường khi trùng khóa cũ.
                    SELECT
                        5,
                        CASE WHEN ih.transaction = 'ADJ-IN' THEN 'ADJUST_IN' ELSE 'ADJUST_OUT' END,
                        ih.code,
                        lot.code,
                        item.id,
                        site.id,
                        warehouse.id,
                        ih.trans_date,
                        CASE WHEN ih.transaction = 'ADJ-IN' THEN ABS(COALESCE(lt.quantity, 0))
                             ELSE -ABS(COALESCE(lt.quantity, 0))
                        END,
                        CASE WHEN ih.transaction = 'ADJ-IN' THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                             ELSE -ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        END
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id
                     AND it.company_id = :companyId
                    JOIN {{schema}}.inv_audit audit
                      ON audit.code = ih.ref_code
                     AND audit.company_id = :companyId
                    JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_header_id = ih.id
                     AND lt.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = lt.item_id AND item.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
                    WHERE ih.company_id = :companyId
                      AND ih.status = 1
                      AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
                      AND ih.trans_date < :endTime
                      AND (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))

                    UNION ALL

                    -- 6. Điều chuyển kho.
                    SELECT
                        6,
                        CASE WHEN LOWER(lt.ref_type) = 'source' THEN 'TRANSFER_OUT' ELSE 'TRANSFER_IN' END,
                        ih.code,
                        lot.code,
                        item.id,
                        site.id,
                        warehouse.id,
                        ih.trans_date,
                        CASE WHEN LOWER(lt.ref_type) = 'source' THEN -ABS(COALESCE(lt.quantity, 0))
                             ELSE ABS(COALESCE(lt.quantity, 0))
                        END,
                        CASE WHEN LOWER(lt.ref_type) = 'source' THEN -ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                             ELSE ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        END
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id
                     AND it.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_header_id = ih.id
                     AND lt.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = lt.item_id AND item.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
                    WHERE ih.company_id = :companyId
                      AND ih.status = 1
                      AND ih.transaction = 'TRN'
                      AND LOWER(COALESCE(lt.ref_type, '')) IN ('source', 'target')
                      AND ih.trans_date < :endTime
                      AND (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))

                    UNION ALL

                    -- 7. Tách lô.
                    SELECT
                        7,
                        CASE WHEN lh.command = 'DECREASE' THEN 'SPLIT_OUT' ELSE 'SPLIT_IN' END,
                        ih.code,
                        lot.code,
                        item.id,
                        site.id,
                        warehouse.id,
                        lh.trans_date,
                        CASE WHEN lh.command = 'DECREASE' THEN -ABS(COALESCE(lh.quantity, 0))
                             ELSE ABS(COALESCE(lh.quantity, 0))
                        END,
                        CASE WHEN lh.command = 'DECREASE' THEN -ABS(COALESCE(lh.total_amount, 0))
                             ELSE ABS(COALESCE(lh.total_amount, 0))
                        END
                    FROM {{schema}}.lot_history lh
                    JOIN {{schema}}.inv_header ih
                      ON ih.id = lh.inv_header_id
                     AND ih.company_id = :companyId
                     AND ih.status = 1
                    LEFT JOIN {{schema}}.lot_master lot
                      ON lot.id = lh.lot_id
                     AND lot.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = lh.item_id AND item.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = lh.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse ON warehouse.id = lh.warehouse_id AND warehouse.company_id = :companyId
                    WHERE lh.company_id = :companyId
                      AND lh.status = 1
                      AND lh.action = 'SPLIT'
                      AND lh.command IN ('INCREASE', 'DECREASE')
                      AND lh.trans_date >= (SELECT movement_start FROM effective_range)
                      AND lh.trans_date < :endTime
                      AND (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))

                    UNION ALL

                    -- 8. Gộp lô.
                    SELECT
                        8,
                        CASE WHEN lh.command = 'DECREASE' THEN 'MERGE_OUT' ELSE 'MERGE_IN' END,
                        ih.code,
                        lot.code,
                        item.id,
                        site.id,
                        warehouse.id,
                        lh.trans_date,
                        CASE WHEN lh.command = 'DECREASE' THEN -ABS(COALESCE(lh.quantity, 0))
                             ELSE ABS(COALESCE(lh.quantity, 0))
                        END,
                        CASE WHEN lh.command = 'DECREASE' THEN -ABS(COALESCE(lh.total_amount, 0))
                             ELSE ABS(COALESCE(lh.total_amount, 0))
                        END
                    FROM {{schema}}.lot_history lh
                    JOIN {{schema}}.inv_header ih
                      ON ih.id = lh.inv_header_id
                     AND ih.company_id = :companyId
                     AND ih.status = 1
                    LEFT JOIN {{schema}}.lot_master lot
                      ON lot.id = lh.lot_id
                     AND lot.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = lh.item_id AND item.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = lh.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse ON warehouse.id = lh.warehouse_id AND warehouse.company_id = :companyId
                    WHERE lh.company_id = :companyId
                      AND lh.status = 1
                      AND lh.action = 'MERGE'
                      AND lh.command IN ('INCREASE', 'DECREASE')
                      AND lh.trans_date >= (SELECT movement_start FROM effective_range)
                      AND lh.trans_date < :endTime
                      AND (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))
                ),
                unique_movement AS (
                    SELECT DISTINCT *
                    FROM raw_movement
                ),
                aggregated AS (
                    SELECT
                        item.code AS item_code,
                        item.name AS item_name,
                        item.unit AS unit_code,
                        item_group.name AS item_group,
                        item_type.name AS item_type,
                        site.name AS site_name,
                        warehouse.name AS warehouse_name,
                        COALESCE(summary.opening_quantity, 0)
                            + COALESCE(SUM(m.signed_quantity) FILTER (WHERE m.trans_date < :startTime), 0) AS opening_quantity,
                        COALESCE(summary.opening_value, 0)
                            + COALESCE(SUM(m.signed_value) FILTER (WHERE m.trans_date < :startTime), 0) AS opening_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.signed_quantity > 0), 0) AS inbound_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.signed_quantity > 0), 0) AS inbound_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.signed_quantity < 0), 0) AS outbound_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.signed_quantity < 0), 0) AS outbound_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'INBOUND'), 0) AS receipt_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'INBOUND'), 0) AS receipt_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'OUTBOUND'), 0) AS issue_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'OUTBOUND'), 0) AS issue_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'ADJUST_IN'), 0) AS adjust_in_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'ADJUST_IN'), 0) AS adjust_in_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'ADJUST_OUT'), 0) AS adjust_out_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'ADJUST_OUT'), 0) AS adjust_out_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'TRANSFER_OUT'), 0) AS transfer_out_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'TRANSFER_OUT'), 0) AS transfer_out_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'TRANSFER_IN'), 0) AS transfer_in_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'TRANSFER_IN'), 0) AS transfer_in_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'SPLIT_OUT'), 0) AS split_out_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'SPLIT_OUT'), 0) AS split_out_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'SPLIT_IN'), 0) AS split_in_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'SPLIT_IN'), 0) AS split_in_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'MERGE_OUT'), 0) AS merge_out_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'MERGE_OUT'), 0) AS merge_out_value,
                        COALESCE(SUM(ABS(m.signed_quantity)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'MERGE_IN'), 0) AS merge_in_quantity,
                        COALESCE(SUM(ABS(m.signed_value)) FILTER (WHERE m.trans_date >= :startTime AND m.movement_type = 'MERGE_IN'), 0) AS merge_in_value,
                        COALESCE(summary.opening_quantity, 0) + COALESCE(SUM(m.signed_quantity), 0) AS closing_quantity,
                        COALESCE(summary.opening_value, 0) + COALESCE(SUM(m.signed_value), 0) AS closing_value
                    FROM unique_movement m
                    FULL OUTER JOIN base_summary summary
                      ON summary.item_id = m.item_id
                     AND summary.site_id = m.site_id
                     AND summary.warehouse_id = m.warehouse_id
                    JOIN {{schema}}.item item
                      ON item.id = COALESCE(m.item_id, summary.item_id)
                     AND item.company_id = :companyId
                    JOIN {{schema}}.site site
                      ON site.id = COALESCE(m.site_id, summary.site_id)
                     AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = COALESCE(m.warehouse_id, summary.warehouse_id)
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                    LEFT JOIN {{schema}}.category item_group
                      ON item_group.id = item.goods_group_id
                     AND item_group.company_id = :companyId
                     AND item_group.type = 'goods-group'
                    LEFT JOIN {{schema}}.category item_type
                      ON item_type.id = item.goods_type_id
                     AND item_type.company_id = :companyId
                     AND item_type.type = 'goods-type'
                    WHERE (:filterItems = FALSE OR item.code IN (:itemCodes))
                      AND (:filterSites = FALSE OR site.code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR warehouse.code IN (:warehouseCodes))
                    GROUP BY
                        item.code, item.name, item.unit,
                        item_group.name, item_type.name,
                        site.name, warehouse.name,
                        summary.opening_quantity, summary.opening_value
                ),
                report_rows AS (
                    SELECT
                        metric.transaction_type,
                        metric.number_type,
                        aggregated.site_name,
                        aggregated.warehouse_name,
                        aggregated.item_code,
                        aggregated.item_name,
                        aggregated.item_group,
                        aggregated.item_type,
                        aggregated.unit_code,
                        :period AS period,
                        metric.metric_value,
                        metric.sort_order
                    FROM aggregated
                    CROSS JOIN scale_config
                    CROSS JOIN LATERAL (
                        VALUES
                            (FALSE, '1 - Tồn đầu kỳ', 'A - Số lượng', ROUND(ABS(aggregated.opening_quantity), scale_config.quantity_scale), 1),
                            (FALSE, '1 - Tồn đầu kỳ', 'B - Giá trị', ROUND(ABS(aggregated.opening_value), scale_config.amount_scale), 2),
                            (FALSE, '2 - Nhập trong kỳ', 'A - Số lượng', ROUND(aggregated.inbound_quantity, scale_config.quantity_scale), 3),
                            (FALSE, '2 - Nhập trong kỳ', 'B - Giá trị', ROUND(aggregated.inbound_value, scale_config.amount_scale), 4),
                            (FALSE, '2 - Xuất trong kỳ', 'A - Số lượng', ROUND(aggregated.outbound_quantity, scale_config.quantity_scale), 5),
                            (FALSE, '2 - Xuất trong kỳ', 'B - Giá trị', ROUND(aggregated.outbound_value, scale_config.amount_scale), 6),
                            (FALSE, '3 - Tồn cuối kỳ', 'A - Số lượng', ROUND(aggregated.closing_quantity, scale_config.quantity_scale), 7),
                            (FALSE, '3 - Tồn cuối kỳ', 'B - Giá trị', ROUND(aggregated.closing_value, scale_config.amount_scale), 8),

                            (TRUE, '1 - Tồn đầu kỳ', 'A - Số lượng', ROUND(aggregated.opening_quantity, scale_config.quantity_scale), 1),
                            (TRUE, '1 - Tồn đầu kỳ', 'B - Giá trị', ROUND(aggregated.opening_value, scale_config.amount_scale), 2),
                            (TRUE, '2 - Nhập trong kỳ', 'A - Số lượng', ROUND(aggregated.receipt_quantity, scale_config.quantity_scale), 3),
                            (TRUE, '2 - Nhập trong kỳ', 'B - Giá trị', ROUND(aggregated.receipt_value, scale_config.amount_scale), 4),
                            (TRUE, '2 - Xuất trong kỳ', 'A - Số lượng', ROUND(aggregated.issue_quantity, scale_config.quantity_scale), 5),
                            (TRUE, '2 - Xuất trong kỳ', 'B - Giá trị', ROUND(aggregated.issue_value, scale_config.amount_scale), 6),
                            (TRUE, '2 - Điều chỉnh tăng', 'A - Số lượng', ROUND(aggregated.adjust_in_quantity, scale_config.quantity_scale), 7),
                            (TRUE, '2 - Điều chỉnh tăng', 'B - Giá trị', ROUND(aggregated.adjust_in_value, scale_config.amount_scale), 8),
                            (TRUE, '2 - Điều chỉnh giảm', 'A - Số lượng', ROUND(aggregated.adjust_out_quantity, scale_config.quantity_scale), 9),
                            (TRUE, '2 - Điều chỉnh giảm', 'B - Giá trị', ROUND(aggregated.adjust_out_value, scale_config.amount_scale), 10),
                            (TRUE, '2 - Điều chuyển từ', 'A - Số lượng', ROUND(aggregated.transfer_out_quantity, scale_config.quantity_scale), 11),
                            (TRUE, '2 - Điều chuyển từ', 'B - Giá trị', ROUND(aggregated.transfer_out_value, scale_config.amount_scale), 12),
                            (TRUE, '2 - Điều chuyển đến', 'A - Số lượng', ROUND(aggregated.transfer_in_quantity, scale_config.quantity_scale), 13),
                            (TRUE, '2 - Điều chuyển đến', 'B - Giá trị', ROUND(aggregated.transfer_in_value, scale_config.amount_scale), 14),
                            (TRUE, '2 - Tách lô giảm', 'A - Số lượng', ROUND(aggregated.split_out_quantity, scale_config.quantity_scale), 15),
                            (TRUE, '2 - Tách lô giảm', 'B - Giá trị', ROUND(aggregated.split_out_value, scale_config.amount_scale), 16),
                            (TRUE, '2 - Tách lô tăng', 'A - Số lượng', ROUND(aggregated.split_in_quantity, scale_config.quantity_scale), 17),
                            (TRUE, '2 - Tách lô tăng', 'B - Giá trị', ROUND(aggregated.split_in_value, scale_config.amount_scale), 18),
                            (TRUE, '2 - Gộp lô giảm', 'A - Số lượng', ROUND(aggregated.merge_out_quantity, scale_config.quantity_scale), 19),
                            (TRUE, '2 - Gộp lô giảm', 'B - Giá trị', ROUND(aggregated.merge_out_value, scale_config.amount_scale), 20),
                            (TRUE, '2 - Gộp lô tăng', 'A - Số lượng', ROUND(aggregated.merge_in_quantity, scale_config.quantity_scale), 21),
                            (TRUE, '2 - Gộp lô tăng', 'B - Giá trị', ROUND(aggregated.merge_in_value, scale_config.amount_scale), 22),
                            (TRUE, '3 - Tồn cuối kỳ', 'A - Số lượng', ROUND(aggregated.closing_quantity, scale_config.quantity_scale), 23),
                            (TRUE, '3 - Tồn cuối kỳ', 'B - Giá trị', ROUND(aggregated.closing_value, scale_config.amount_scale), 24)
                    ) metric(detail, transaction_type, number_type, metric_value, sort_order)
                    WHERE metric.detail = :detail
                ),
                page_data AS (
                    SELECT *
                    FROM report_rows
                    ORDER BY metric_value DESC, item_code, site_name, warehouse_name, sort_order
                    LIMIT :limit OFFSET :offset
                ),
                totals AS (
                    SELECT COUNT(*) AS total_records FROM report_rows
                )
                SELECT page_data.*, totals.total_records
                FROM totals
                LEFT JOIN page_data ON TRUE
                ORDER BY page_data.metric_value DESC,
                         page_data.item_code,
                         page_data.site_name,
                         page_data.warehouse_name,
                         page_data.sort_order
                """);

        var monthStart = query.fromDate().withDayOfMonth(1);
        ZoneId zoneId = ZoneId.systemDefault();

        MapSqlParameterSource parameters = commonParameters(context, query, pageable)
                .addValue("period", query.period())
                .addValue("detail", detail)
                .addValue("useMonthlySummary", useMonthlySummary)
                .addValue("baseMonthDate", monthStart.minusMonths(1))
                .addValue("monthStartTime", monthStart.atStartOfDay(zoneId).toInstant())
                .addValue("historyStartTime", Instant.EPOCH);

        ResultSetExtractor<ReportPage<InventoryReportResponse>> extractor = this::extractPage;
        return jdbcTemplate.query(sql, parameters, extractor);
    }

    private ReportPage<InventoryReportResponse> extractPage(ResultSet resultSet) throws SQLException {
        List<InventoryReportResponse> records = new ArrayList<>();
        long totalRecords = 0L;

        while (resultSet.next()) {
            totalRecords = resultSet.getLong("total_records");
            if (resultSet.getString("transaction_type") != null) {
                records.add(mapRow(resultSet));
            }
        }

        return new ReportPage<>(records, totalRecords);
    }

    private InventoryReportResponse mapRow(ResultSet resultSet) throws SQLException {
        return InventoryReportResponse.builder()
                .transactionType(resultSet.getString("transaction_type"))
                .numberType(resultSet.getString("number_type"))
                .siteName(resultSet.getString("site_name"))
                .warehouseName(resultSet.getString("warehouse_name"))
                .itemCode(resultSet.getString("item_code"))
                .itemName(resultSet.getString("item_name"))
                .itemGroup(resultSet.getString("item_group"))
                .itemType(resultSet.getString("item_type"))
                .unitCode(resultSet.getString("unit_code"))
                .period(resultSet.getString("period"))
                .itemTypeTotalValue(resultSet.getBigDecimal("metric_value"))
                .build();
    }

}
