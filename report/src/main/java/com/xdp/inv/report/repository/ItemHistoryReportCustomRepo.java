package com.xdp.inv.report.repository;

import com.xdp.inv.report.dto.response.ItemHistoryReportResponse;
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
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

@Repository
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemHistoryReportCustomRepo extends BaseReportCustomRepo {

    final NamedParameterJdbcTemplate jdbcTemplate;

    @Override
    public String getName() {
        return ItemHistoryReportCustomRepo.class.getSimpleName();
    }

    public ReportPage<ItemHistoryReportResponse> report(
            RequestContext context,
            ReportQuery query,
            Pageable pageable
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
                        COALESCE(CASE WHEN selected_config.config_value ->> 'scale' ~ '^-?[0-9]+$'
                            THEN (selected_config.config_value ->> 'scale')::INTEGER END, 0) AS amount_scale,
                        COALESCE(CASE WHEN selected_config.config_value ->> 'ex' ~ '^-?[0-9]+$'
                            THEN (selected_config.config_value ->> 'ex')::INTEGER END, 3) AS quantity_scale
                    FROM (SELECT 1) seed
                    LEFT JOIN selected_config ON TRUE
                ),
                eligible_header AS (
                    SELECT id, code, document_no, trans_date, transaction, canceled, ref_code, ref_type
                    FROM {{schema}}.inv_header
                    WHERE company_id = :companyId
                      AND status = 1
                      AND trans_date >= :startTime
                      AND trans_date < :endTime
                ),
                raw_transaction AS (
                    -- 1. Nhập kho.
                    SELECT item.code AS item_code, item.name AS item_name,
                           site.code AS site_code, site.name AS site_name,
                           warehouse.code AS warehouse_code, warehouse.name AS warehouse_name,
                           ih.code AS transaction_code, ih.document_no, ih.trans_date,
                           lot.code AS lot_code,
                           CASE WHEN lh.command = 'DECREASE' THEN -lh.quantity ELSE lh.quantity END AS quantity,
                           COALESCE(lh.unit_cost, 0) AS unit_cost,
                           CASE WHEN lh.command = 'DECREASE' THEN -lh.total_amount ELSE lh.total_amount END AS amount,
                           'Nhập hàng' AS transaction_type,
                           ih.canceled, ih.ref_code, ih.ref_type
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id AND it.company_id = :companyId
                    JOIN {{schema}}.item item
                      ON item.id = it.item_id AND item.company_id = :companyId
                    JOIN {{schema}}.site site
                      ON site.id = it.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = it.warehouse_id
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                    LEFT JOIN {{schema}}.lot_master lot
                      ON lot.id = it.lot_id AND lot.company_id = :companyId
                    JOIN {{schema}}.lot_history lh
                      ON lh.lot_id = lot.id
                     AND lh.item_id = lot.item_id
                     AND lh.inv_header_id = ih.id
                     AND lh.action = 'GR'
                     AND lh.company_id = :companyId
                    WHERE ih.transaction = 'GR'

                    UNION ALL

                    -- 2. Xuất kho đối với hàng hóa tính giá trung bình.
                    SELECT item.code, item.name, site.code, site.name, warehouse.code, warehouse.name,
                           ih.code, ih.document_no, ih.trans_date, lot.code,
                           CASE WHEN history.command = 'DECREASE' THEN -lt.quantity
                                WHEN history.command = 'INCREASE' THEN lt.quantity END,
                           COALESCE(lt.unit_cost, cost.average_cost, 0),
                           CASE WHEN history.command = 'DECREASE' THEN -(lt.quantity * COALESCE(lt.unit_cost, cost.average_cost, 0))
                                WHEN history.command = 'INCREASE' THEN lt.quantity * COALESCE(lt.unit_cost, cost.average_cost, 0) END,
                           'Xuất hàng', ih.canceled, ih.ref_code, ih.ref_type
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id AND it.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
                    JOIN {{schema}}.item item
                      ON item.id = it.item_id AND item.company_id = :companyId AND item.pricing_method = 'AVERAGE'
                    JOIN {{schema}}.lot_history history
                      ON history.inv_header_id = ih.id
                     AND (history.inv_transaction_id = it.id OR ih.ref_type = 'DOCUMENT-CANCEL')
                     AND history.item_id = it.item_id
                     AND history.lot_id = lt.lot_id
                     AND history.site_id = lt.site_id
                     AND history.warehouse_id = lt.warehouse_id
                     AND history.location_id IS NOT DISTINCT FROM lt.location_id
                     AND ABS(COALESCE(history.quantity, 0)) = ABS(COALESCE(lt.quantity, 0))
                     AND history.action = 'GI'
                     AND history.company_id = :companyId
                    LEFT JOIN LATERAL (
                        SELECT item_history.average_cost
                        FROM {{schema}}.item_site_history item_history
                        WHERE item_history.item_id = it.item_id
                          AND item_history.company_id = :companyId
                          AND item_history.inv_header_id = ih.id
                        ORDER BY item_history.create_date DESC
                        LIMIT 1
                    ) cost ON TRUE
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = lt.warehouse_id
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                    WHERE ih.transaction = 'GI'

                    UNION ALL

                    -- 3. Xuất kho đối với các phương pháp tính giá còn lại.
                    SELECT item.code, item.name, site.code, site.name, warehouse.code, warehouse.name,
                           ih.code, ih.document_no, ih.trans_date, lot.code,
                           CASE WHEN history.command = 'DECREASE' THEN -lt.quantity
                                WHEN history.command = 'INCREASE' THEN lt.quantity END,
                           COALESCE(lt.unit_cost, cost.unit_cost, 0),
                           CASE WHEN history.command = 'DECREASE' THEN -(lt.quantity * COALESCE(lt.unit_cost, cost.unit_cost, 0))
                                WHEN history.command = 'INCREASE' THEN lt.quantity * COALESCE(lt.unit_cost, cost.unit_cost, 0) END,
                           'Xuất hàng', ih.canceled, ih.ref_code, ih.ref_type
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id AND it.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
                    JOIN {{schema}}.item item
                      ON item.id = it.item_id AND item.company_id = :companyId AND item.pricing_method <> 'AVERAGE'
                    JOIN {{schema}}.lot_history history
                      ON history.inv_header_id = ih.id
                     AND (history.inv_transaction_id = it.id OR ih.ref_type = 'DOCUMENT-CANCEL')
                     AND history.item_id = it.item_id
                     AND history.lot_id = lt.lot_id
                     AND history.site_id = lt.site_id
                     AND history.warehouse_id = lt.warehouse_id
                     AND history.location_id IS NOT DISTINCT FROM lt.location_id
                     AND ABS(COALESCE(history.quantity, 0)) = ABS(COALESCE(lt.quantity, 0))
                     AND history.action = 'GI'
                     AND history.company_id = :companyId
                    LEFT JOIN LATERAL (
                        SELECT lot_history.unit_cost
                        FROM {{schema}}.lot_history lot_history
                        WHERE lot_history.lot_id = it.lot_id
                          AND lot_history.item_id = it.item_id
                          AND lot_history.trans_date <= ih.trans_date
                          AND lot_history.company_id = :companyId
                        ORDER BY lot_history.trans_date DESC
                        LIMIT 1
                    ) cost ON TRUE
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = lt.warehouse_id
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                    WHERE ih.transaction = 'GI'

                    UNION ALL

                    -- 4. Điều chỉnh thông thường.
                    SELECT item.code, item.name, site.code, site.name, warehouse.code, warehouse.name,
                           ih.code, ih.document_no, ih.trans_date, lot.code,
                           CASE WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity ELSE -lt.quantity END,
                           COALESCE(it.unit_cost, 0),
                           CASE WHEN ih.transaction = 'ADJ-IN' THEN it.total_amount ELSE -it.total_amount END,
                           CASE WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END,
                           ih.canceled, ih.ref_code, ih.ref_type
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_transaction it
                      ON it.inv_header_id = ih.id AND it.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = it.item_id AND item.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = lt.warehouse_id
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                    WHERE ih.transaction IN ('ADJ-IN', 'ADJ-OUT')

                    UNION ALL

                    -- 5. Điều chỉnh phát sinh từ kiểm kê.
                    SELECT item.code, item.name, site.code, site.name, warehouse.code, warehouse.name,
                           ih.code, ih.document_no, ih.trans_date, lot.code,
                           lt.quantity, COALESCE(lt.unit_cost, 0), lt.quantity * COALESCE(lt.unit_cost, 0),
                           CASE WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END,
                           ih.canceled, ih.ref_code, ih.ref_type
                    FROM eligible_header ih
                    JOIN {{schema}}.inv_audit audit ON audit.code = ih.ref_code AND audit.company_id = :companyId
                    JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_header_id = ih.id AND lt.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = lt.item_id AND item.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = lt.warehouse_id
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                    WHERE ih.transaction IN ('ADJ-IN', 'ADJ-OUT')

                    UNION ALL

                    -- 6. Điều chuyển kho.
                    SELECT item.code, item.name, site.code, site.name, warehouse.code, warehouse.name,
                           ih.code, ih.document_no, ih.trans_date, lot.code,
                           CASE WHEN lt.ref_type = 'source' THEN -lt.quantity ELSE lt.quantity END,
                           COALESCE(lt.unit_cost, 0),
                           CASE WHEN lt.ref_type = 'source' THEN -(lt.quantity * COALESCE(lt.unit_cost, 0))
                                ELSE lt.quantity * COALESCE(lt.unit_cost, 0) END,
                           CASE WHEN lt.ref_type = 'source' THEN 'Điều chuyển từ' ELSE 'Điều chuyển đến' END,
                           ih.canceled, ih.ref_code, ih.ref_type
                    FROM eligible_header ih
                    JOIN {{schema}}.lot_transaction lt
                      ON lt.inv_header_id = ih.id AND lt.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = lt.item_id AND item.company_id = :companyId
                    LEFT JOIN {{schema}}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = lt.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = lt.warehouse_id
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                    WHERE ih.transaction = 'TRN'

                    UNION ALL

                    -- 7. Tách lô.
                    SELECT item.code, item.name, site.code, site.name, warehouse.code, warehouse.name,
                           ih.code, ih.document_no, history.trans_date, lot.code,
                           CASE WHEN history.command = 'DECREASE' THEN -history.quantity ELSE history.quantity END,
                           COALESCE(history.unit_cost, 0),
                           CASE WHEN history.command = 'DECREASE' THEN -history.total_amount ELSE history.total_amount END,
                           CASE WHEN history.command = 'DECREASE' THEN 'Tách lô giảm' ELSE 'Lô tách mới' END,
                           ih.canceled, ih.ref_code, ih.ref_type
                    FROM eligible_header ih
                    JOIN {{schema}}.lot_master lot
                      ON lot.inv_header_id = ih.id AND lot.company_id = :companyId
                    JOIN {{schema}}.lot_history history
                      ON history.lot_id = lot.id
                     AND history.item_id = lot.item_id
                     AND history.action = 'SPLIT'
                     AND history.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = history.item_id AND item.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = history.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = history.warehouse_id
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                    WHERE ih.transaction = 'GR'

                    UNION ALL

                    -- 8. Gộp lô.
                    SELECT item.code, item.name, site.code, site.name, warehouse.code, warehouse.name,
                           ih.code, ih.document_no, history.trans_date, lot.code,
                           CASE WHEN history.command = 'DECREASE' THEN -history.quantity ELSE history.quantity END,
                           COALESCE(history.unit_cost, 0),
                           CASE WHEN history.command = 'DECREASE' THEN -history.total_amount ELSE history.total_amount END,
                           CASE WHEN history.command = 'DECREASE' THEN 'Gộp lô giảm' ELSE 'Gộp lô tăng' END,
                           ih.canceled, ih.ref_code, ih.ref_type
                    FROM eligible_header ih
                    JOIN {{schema}}.lot_master lot
                      ON lot.inv_header_id = ih.id AND lot.company_id = :companyId
                    JOIN {{schema}}.lot_history history
                      ON history.lot_id = lot.id
                     AND history.item_id = lot.item_id
                     AND history.action = 'MERGE'
                     AND history.company_id = :companyId
                    JOIN {{schema}}.item item ON item.id = history.item_id AND item.company_id = :companyId
                    JOIN {{schema}}.site site ON site.id = history.site_id AND site.company_id = :companyId
                    JOIN {{schema}}.warehouse warehouse
                      ON warehouse.id = history.warehouse_id
                     AND warehouse.company_id = :companyId
                     AND warehouse.site_id = site.id
                ),
                unique_transaction AS (
                    SELECT DISTINCT *
                    FROM raw_transaction transaction_data
                    WHERE transaction_data.trans_date >= :startTime
                      AND transaction_data.trans_date < :endTime
                      AND (:filterItems = FALSE OR transaction_data.item_code IN (:itemCodes))
                      AND (:filterSites = FALSE OR transaction_data.site_code IN (:siteCodes))
                      AND (:filterWarehouses = FALSE OR transaction_data.warehouse_code IN (:warehouseCodes))
                      AND (:filterLots = FALSE OR transaction_data.lot_code IN (:lotCodes))
                      AND (:filterTransactions = FALSE OR transaction_data.transaction_code IN (:transactionCodes))
                      AND (:filterCanceled = FALSE OR transaction_data.canceled = :canceled)
                ),
                report_rows AS (
                    SELECT
                        item_code, item_name, site_code, site_name, warehouse_code, warehouse_name,
                        transaction_type, lot_code, transaction_code, document_no, trans_date,
                        ROUND(SUM(COALESCE(quantity, 0)), scale_config.quantity_scale) AS quantity,
                        ROUND(SUM(COALESCE(unit_cost, 0)), scale_config.amount_scale) AS unit_cost,
                        ROUND(SUM(COALESCE(amount, 0)), scale_config.amount_scale) AS amount,
                        canceled, ref_code, ref_type
                    FROM unique_transaction
                    CROSS JOIN scale_config
                    GROUP BY item_code, item_name, site_code, site_name, warehouse_code, warehouse_name,
                             transaction_type, lot_code, transaction_code, document_no, trans_date,
                             canceled, ref_code, ref_type, scale_config.quantity_scale, scale_config.amount_scale
                ),
                page_data AS (
                    SELECT *
                    FROM report_rows
                    ORDER BY quantity DESC, trans_date DESC, transaction_code, item_code
                    LIMIT :limit OFFSET :offset
                ),
                totals AS (
                    SELECT COUNT(*) AS total_records FROM report_rows
                )
                SELECT page_data.*, totals.total_records
                FROM totals
                LEFT JOIN page_data ON TRUE
                ORDER BY page_data.quantity DESC, page_data.trans_date DESC,
                         page_data.transaction_code, page_data.item_code
                """);

        MapSqlParameterSource parameters = commonParameters(context, query, pageable)
                .addValue("filterLots", !query.lotCodes().isEmpty())
                .addValue("filterTransactions", !query.transactionCodes().isEmpty())
                .addValue("filterCanceled", query.canceled() != null)
                .addValue("lotCodes", valueOrPlaceholder(query.lotCodes()))
                .addValue("transactionCodes", valueOrPlaceholder(query.transactionCodes()))
                .addValue("canceled", query.canceled());

        ResultSetExtractor<ReportPage<ItemHistoryReportResponse>> extractor = this::extractPage;
        return jdbcTemplate.query(sql, parameters, extractor);
    }

    private ReportPage<ItemHistoryReportResponse> extractPage(ResultSet resultSet) throws SQLException {
        List<ItemHistoryReportResponse> records = new ArrayList<>();
        long totalRecords = 0L;

        while (resultSet.next()) {
            totalRecords = resultSet.getLong("total_records");
            if (resultSet.getString("transaction_code") != null) {
                records.add(mapRow(resultSet));
            }
        }
        return new ReportPage<>(records, totalRecords);
    }

    private ItemHistoryReportResponse mapRow(ResultSet resultSet) throws SQLException {
        Timestamp transactionDate = resultSet.getTimestamp("trans_date");
        return ItemHistoryReportResponse.builder()
                .itemCode(resultSet.getString("item_code"))
                .itemName(resultSet.getString("item_name"))
                .siteCode(resultSet.getString("site_code"))
                .siteName(resultSet.getString("site_name"))
                .warehouseCode(resultSet.getString("warehouse_code"))
                .warehouseName(resultSet.getString("warehouse_name"))
                .transactionType(resultSet.getString("transaction_type"))
                .batchNumber(resultSet.getString("lot_code"))
                .transactionCode(resultSet.getString("transaction_code"))
                .documentNumber(resultSet.getString("document_no"))
                .transactionDate(transactionDate != null ? transactionDate.toLocalDateTime() : null)
                .quantity(resultSet.getBigDecimal("quantity"))
                .unitCost(resultSet.getBigDecimal("unit_cost"))
                .amount(resultSet.getBigDecimal("amount"))
                .canceled(resultSet.getObject("canceled", Boolean.class))
                .refCode(resultSet.getString("ref_code"))
                .refType(resultSet.getString("ref_type"))
                .build();
    }

}
