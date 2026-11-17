package com.xdp.inv.migrate.service.gr;

import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Đọc phụ thuộc theo tập dòng/lô; tuyệt đối không sửa hoặc chuyển lô của phiếu xuất sang hàng mới. */
@Component
@RequiredArgsConstructor
public class GrItemReplacementGuard {
    private final NamedParameterJdbcTemplate jdbc;
    private final MdInventoryCatalog mdCatalog;

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    public void validate(RequestContext context, Map<String, Object> params) {
        List<Map<String, Object>> references = jdbc.queryForList("""
                WITH dependencies AS (
                  SELECT 'lot_transaction' source_table,l.inv_header_id,l.item_id,l.lot_id,l.quantity,l.unit
                  FROM scm_inv_service.lot_transaction l
                  JOIN scm_inv_service.inv_header h ON h.company_id=l.company_id AND h.id=l.inv_header_id
                  WHERE l.company_id=:companyId AND l.status<>0 AND h.status IN (1,2,3,5)
                    AND h.id<>:headerId AND l.lot_id = ANY(CAST(:oldLotIds AS bigint[]))
                  UNION ALL
                  SELECT 'inv_transaction',t.inv_header_id,t.item_id,t.lot_id,t.quantity,t.unit
                  FROM scm_inv_service.inv_transaction t
                  JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                  WHERE t.company_id=:companyId AND t.status<>0 AND h.status IN (1,2,3,5) AND h.id<>:headerId
                    AND (t.lot_id = ANY(CAST(:oldLotIds AS bigint[])) OR t.ref_id IN (:transactionIds)
                      OR t.ref_header_code=:code)
                  UNION ALL
                  SELECT 'lot_history',l.inv_header_id,l.item_id,l.lot_id,l.quantity,l.unit
                  FROM scm_inv_service.lot_history l
                  JOIN scm_inv_service.inv_header h ON h.company_id=l.company_id AND h.id=l.inv_header_id
                  WHERE l.company_id=:companyId AND l.status=1 AND h.status=1 AND h.id<>:headerId
                    AND l.lot_id = ANY(CAST(:oldLotIds AS bigint[]))
                  UNION ALL
                  SELECT 'inv_header',h.id,NULL::bigint,NULL::bigint,NULL::numeric,NULL::varchar
                  FROM scm_inv_service.inv_header h WHERE h.company_id=:companyId
                    AND h.id<>:headerId AND h.status IN (1,2,3,5) AND h.ref_code=:code
                )
                SELECT COUNT(*) OVER() total_count,d.*,h.code header_code,h.trans_date,h.transaction,
                       i.code item_code,i.name item_name,l.code lot_code,s.code site_code,
                       w.code warehouse_code,p.code location_code
                FROM dependencies d
                JOIN scm_inv_service.inv_header h ON h.company_id=:companyId AND h.id=d.inv_header_id
                LEFT JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=d.item_id
                LEFT JOIN scm_inv_service.lot_master l ON l.company_id=:companyId AND l.id=d.lot_id
                LEFT JOIN scm_inv_service.site s ON s.company_id=:companyId AND s.id=l.site_id
                LEFT JOIN scm_inv_service.warehouse w ON w.company_id=:companyId AND w.id=l.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location p ON p.company_id=:companyId AND p.id=l.location_id
                ORDER BY h.trans_date,h.code,d.source_table LIMIT 1000
                """, params);
        if (!references.isEmpty()) {
            throw GrItemReplacementErrors.details(context, "lot_transaction / inv_transaction / lot_history",
                    "dependent_document", references);
        }
        List<Map<String, Object>> allocations = jdbc.queryForList("""
                SELECT COUNT(*) OVER() total_count,a.id allocation_id,h.code header_code,h.trans_date,
                       i.code item_code,i.name item_name,l.code lot_code,a.state,a.remaining_quantity,
                       s.code site_code,w.code warehouse_code,p.code location_code
                FROM scm_inv_service.item_warehouse_allocation a
                LEFT JOIN scm_inv_service.inv_header h ON h.company_id=a.company_id AND h.id=a.header_id
                LEFT JOIN scm_inv_service.item i ON i.company_id=a.company_id AND i.id=a.item_id
                LEFT JOIN scm_inv_service.lot_master l ON l.company_id=a.company_id AND l.id=a.lot_id
                LEFT JOIN scm_inv_service.site s ON s.company_id=a.company_id AND s.id=a.site_id
                LEFT JOIN scm_inv_service.warehouse w ON w.company_id=a.company_id AND w.id=a.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location p ON p.company_id=a.company_id AND p.id=a.location_id
                WHERE a.company_id=:companyId AND a.status<>0 AND UPPER(a.state) IN ('HOLD','CONFIRMED')
                  AND a.remaining_quantity>0 AND (a.lot_id = ANY(CAST(:oldLotIds AS bigint[])) OR EXISTS (
                    SELECT 1 FROM scm_inv_service.inv_transaction t
                    WHERE t.company_id=a.company_id AND t.id IN (:transactionIds) AND t.item_id=a.item_id
                      AND t.site_id=a.site_id AND t.warehouse_id=a.warehouse_id
                      AND t.location_id IS NOT DISTINCT FROM a.location_id))
                ORDER BY a.id LIMIT 1000
                """, params);
        if (!allocations.isEmpty()) {
            throw GrItemReplacementErrors.details(context, "item_warehouse_allocation", "allocation", allocations);
        }
        Map<String, String> dependentTables = Map.of(
                "serial_inventory", "a.quantity>0",
                "serial_transaction", "UPPER(a.state) IN ('ACTIVE','DRAFT')",
                "item_location", "(a.on_hand>0 OR a.allocated>0)",
                "item_location_history", "TRUE",
                "wms_task_line", "UPPER(COALESCE(a.state,'')) NOT IN ('CANCELLED','CANCELED')");
        // Vòng theo năm bảng cố định, không query theo dòng hoặc theo từng lô.
        for (Map.Entry<String, String> table : dependentTables.entrySet()) {
            Boolean exists = jdbc.queryForObject("SELECT to_regclass(:tableName) IS NOT NULL",
                    Map.of("tableName", "scm_inv_service." + table.getKey()), Boolean.class);
            if (!Boolean.TRUE.equals(exists)) {
                continue;
            }
            String extra = switch (table.getKey()) {
                case "serial_transaction" -> " OR a.transaction_id IN (:transactionIds)"
                        + " OR a.to_lot_id = ANY(CAST(:oldLotIds AS bigint[]))";
                case "wms_task_line" -> " OR a.ref_id IN (:transactionIds) OR a.ref_header_code=:code"
                        + " OR a.to_lot_id = ANY(CAST(:oldLotIds AS bigint[]))";
                default -> "";
            };
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT COUNT(*) OVER() total_count,"
                    + "a.id dependent_id,i.code item_code,i.name item_name,l.code lot_code FROM scm_inv_service."
                    + table.getKey() + " a LEFT JOIN scm_inv_service.item i ON i.company_id=a.company_id AND i.id=a.item_id"
                    + " LEFT JOIN scm_inv_service.lot_master l ON l.company_id=a.company_id AND l.id=a.lot_id"
                    + " WHERE a.company_id=:companyId AND a.status<>0 AND " + table.getValue()
                    + " AND (a.lot_id = ANY(CAST(:oldLotIds AS bigint[]))" + extra + ") ORDER BY a.id LIMIT 1000", params);
            if (!rows.isEmpty()) {
                throw GrItemReplacementErrors.details(context, table.getKey(), "physical_dependency", rows);
            }
        }
    }
    */

    public void validate(RequestContext context, Map<String, Object> params) {
        List<Map<String, Object>> references = jdbc.queryForList("""
                WITH dependencies AS (
                  SELECT 'lot_transaction' source_table,l.inv_header_id,l.item_id,l.lot_id,l.quantity,l.unit
                  FROM scm_inv_service.lot_transaction l
                  JOIN scm_inv_service.inv_header h ON h.company_id=l.company_id AND h.id=l.inv_header_id
                  WHERE l.company_id=:companyId AND l.status<>0 AND h.status IN (1,2,3,5)
                    AND h.id<>:headerId AND l.lot_id = ANY(CAST(:oldLotIds AS bigint[]))
                  UNION ALL
                  SELECT 'inv_transaction',t.inv_header_id,t.item_id,t.lot_id,t.quantity,t.unit
                  FROM scm_inv_service.inv_transaction t
                  JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                  WHERE t.company_id=:companyId AND t.status<>0 AND h.status IN (1,2,3,5) AND h.id<>:headerId
                    AND (t.lot_id = ANY(CAST(:oldLotIds AS bigint[])) OR t.ref_id IN (:transactionIds)
                      OR t.ref_header_code=:code)
                  UNION ALL
                  SELECT 'lot_history',l.inv_header_id,l.item_id,l.lot_id,l.quantity,l.unit
                  FROM scm_inv_service.lot_history l
                  JOIN scm_inv_service.inv_header h ON h.company_id=l.company_id AND h.id=l.inv_header_id
                  WHERE l.company_id=:companyId AND l.status=1 AND h.status=1 AND h.id<>:headerId
                    AND l.lot_id = ANY(CAST(:oldLotIds AS bigint[]))
                  UNION ALL
                  SELECT 'inv_header',h.id,NULL::bigint,NULL::bigint,NULL::numeric,NULL::varchar
                  FROM scm_inv_service.inv_header h WHERE h.company_id=:companyId
                    AND h.id<>:headerId AND h.status IN (1,2,3,5) AND h.ref_code=:code
                )
                SELECT COUNT(*) OVER() total_count,d.*,h.code header_code,h.trans_date,h.transaction,
                       l.code lot_code, l.site_id, l.warehouse_id, l.location_id
                FROM dependencies d
                JOIN scm_inv_service.inv_header h ON h.company_id=:companyId AND h.id=d.inv_header_id
                LEFT JOIN scm_inv_service.lot_master l ON l.company_id=:companyId AND l.id=d.lot_id
                ORDER BY h.trans_date,h.code,d.source_table LIMIT 1000
                """, params);
        if (!references.isEmpty()) {
            throw GrItemReplacementErrors.details(context, "lot_transaction / inv_transaction / lot_history",
                    "dependent_document", mdCatalog.enrichCatalogMaps(context, references));
        }
        List<Map<String, Object>> allocations = jdbc.queryForList("""
                SELECT COUNT(*) OVER() total_count,a.id allocation_id,h.code header_code,h.trans_date,
                       a.item_id, a.site_id, a.warehouse_id, a.location_id, l.code lot_code, a.state, a.remaining_quantity
                FROM scm_inv_service.item_warehouse_allocation a
                LEFT JOIN scm_inv_service.inv_header h ON h.company_id=a.company_id AND h.id=a.header_id
                LEFT JOIN scm_inv_service.lot_master l ON l.company_id=a.company_id AND l.id=a.lot_id
                WHERE a.company_id=:companyId AND a.status<>0 AND UPPER(a.state) IN ('HOLD','CONFIRMED')
                  AND a.remaining_quantity>0 AND (a.lot_id = ANY(CAST(:oldLotIds AS bigint[])) OR EXISTS (
                    SELECT 1 FROM scm_inv_service.inv_transaction t
                    WHERE t.company_id=a.company_id AND t.id IN (:transactionIds) AND t.item_id=a.item_id
                      AND t.site_id=a.site_id AND t.warehouse_id=a.warehouse_id
                      AND t.location_id IS NOT DISTINCT FROM a.location_id))
                ORDER BY a.id LIMIT 1000
                """, params);
        if (!allocations.isEmpty()) {
            throw GrItemReplacementErrors.details(context, "item_warehouse_allocation", "allocation", mdCatalog.enrichCatalogMaps(context, allocations));
        }
        Map<String, String> dependentTables = Map.of(
                "serial_inventory", "a.quantity>0",
                "serial_transaction", "UPPER(a.state) IN ('ACTIVE','DRAFT')",
                "item_location", "(a.on_hand>0 OR a.allocated>0)",
                "item_location_history", "TRUE",
                "wms_task_line", "UPPER(COALESCE(a.state,'')) NOT IN ('CANCELLED','CANCELED')");
        // Vòng theo năm bảng cố định, không query theo dòng hoặc theo từng lô.
        for (Map.Entry<String, String> table : dependentTables.entrySet()) {
            Boolean exists = jdbc.queryForObject("SELECT to_regclass(:tableName) IS NOT NULL",
                    Map.of("tableName", "scm_inv_service." + table.getKey()), Boolean.class);
            if (!Boolean.TRUE.equals(exists)) {
                continue;
            }
            String extra = switch (table.getKey()) {
                case "serial_transaction" -> " OR a.transaction_id IN (:transactionIds)"
                        + " OR a.to_lot_id = ANY(CAST(:oldLotIds AS bigint[]))";
                case "wms_task_line" -> " OR a.ref_id IN (:transactionIds) OR a.ref_header_code=:code"
                        + " OR a.to_lot_id = ANY(CAST(:oldLotIds AS bigint[]))";
                default -> "";
            };
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT COUNT(*) OVER() total_count,"
                    + "a.id dependent_id, a.item_id, l.code lot_code FROM scm_inv_service."
                    + table.getKey() + " a"
                    + " LEFT JOIN scm_inv_service.lot_master l ON l.company_id=a.company_id AND l.id=a.lot_id"
                    + " WHERE a.company_id=:companyId AND a.status<>0 AND " + table.getValue()
                    + " AND (a.lot_id = ANY(CAST(:oldLotIds AS bigint[]))" + extra + ") ORDER BY a.id LIMIT 1000", params);
            if (!rows.isEmpty()) {
                throw GrItemReplacementErrors.details(context, table.getKey(), "physical_dependency", mdCatalog.enrichCatalogMaps(context, rows));
            }
        }
    }
}
