package com.xdp.inv.migrate.service.inventory;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Cùng một release gate cho rebuild, các đầu WAC và merge; chỉ đọc workspace đúng company. */
public final class InventoryWorkspaceValidator {

    private static final Map<String, Pair> PAIRS = Map.of(
            InventoryV2RebuildService.ITEM_SITE, new Pair("item_site", "item_site_history", "item_site_id"),
            InventoryV2RebuildService.ITEM_WAREHOUSE,
            new Pair("item_warehouse", "item_warehouse_history", "item_warehouse_id"),
            InventoryV2RebuildService.LOT, new Pair("lot_master", "lot_history", "lot_id"));
    private final NamedParameterJdbcTemplate jdbc;

    public InventoryWorkspaceValidator(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> inspect(Long companyId, Set<String> pairs, int detailLimit, BigDecimal tolerance) {
        if (companyId == null || companyId <= 0) {
            throw new IllegalArgumentException("Cần chọn công ty hợp lệ trước khi kiểm tra tồn kho migrate.");
        }
        Map<String, Object> params = Map.of("companyId", companyId,
                "detailLimit", Math.max(1, Math.min(detailLimit, 1000)),
                "tolerance", tolerance == null ? new BigDecimal("0.000001") : tolerance.abs());
        List<Map<String, Object>> groups = new ArrayList<>();
        long errors = 0;
        for (String name : pairs) {
            Pair pair = PAIRS.get(name);
            if (pair == null) {
                throw new IllegalArgumentException("Cặp tồn kho chưa được hỗ trợ: " + name);
            }
            errors += collect(groups, "migrate_" + pair.master(), "MASTER_BALANCE",
                    invalidRows(pair, false, params));
            errors += collect(groups, "migrate_" + pair.history(), "HISTORY_BALANCE",
                    invalidRows(pair, true, params));
            errors += collect(groups, "migrate_" + pair.history(), "HISTORY_PARENT",
                    historyParents(pair, params));
            errors += collect(groups, "migrate_" + pair.history(), "HISTORY_SEQUENCE",
                    historySequence(pair, params));
            errors += collect(groups, "migrate_" + pair.master(), "MASTER_LAST_HISTORY",
                    latestHistory(pair, params));
        }
        if (pairs.contains(InventoryV2RebuildService.ITEM_WAREHOUSE)
                && pairs.contains(InventoryV2RebuildService.LOT)) {
            errors += collect(groups, "migrate_item_warehouse", "WAREHOUSE_LOT_BALANCE", warehouseLots(params));
        }
        if (pairs.contains(InventoryV2RebuildService.ITEM_SITE)
                && pairs.contains(InventoryV2RebuildService.ITEM_WAREHOUSE)) {
            errors += collect(groups, "migrate_item_site", "SITE_WAREHOUSE_BALANCE", siteWarehouses(params));
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("companyId", companyId);
        report.put("targetTable", "migrate");
        report.put("readyToMerge", errors == 0);
        report.put("totalErrors", errors);
        report.put("issues", groups);
        report.put("message", errors == 0 ? "Dữ liệu migrate đã qua kiểm tra tồn, công thức và lịch sử."
                : "Dữ liệu migrate chưa hợp lệ; tìm phiếu/hàng/kho theo chi tiết để đối soát trước khi merge.");
        return report;
    }

    public void requireValid(Map<String, Object> report) {
        if (!Boolean.TRUE.equals(report.get("readyToMerge"))) {
            throw new InventoryWorkspaceValidationException(report);
        }
    }

    private long collect(List<Map<String, Object>> groups, String table, String rule,
                         List<Map<String, Object>> details) {
        if (details.isEmpty()) {
            return 0;
        }
        long total = ((Number) details.getFirst().get("total_count")).longValue();
        groups.add(Map.of("table", table, "rule", rule, "totalRows", total,
                "truncated", total > details.size(), "details", details));
        return total;
    }

    private List<Map<String, Object>> invalidRows(Pair pair, boolean history, Map<String, Object> params) {
        boolean warehouse = pair.warehouse();
        String table = "migrate_" + (history ? pair.history() : pair.master());
        String condition = "COALESCE(r.available,0)<0";
        String measured = "r.available";
        if (warehouse) {
            condition += " OR COALESCE(r.on_hand,0)<0 OR COALESCE(r.allocated,0)<0"
                    + " OR COALESCE(r.allocated_so,0)<0 OR COALESCE(r.allocated_gi,0)<0"
                    + " OR ABS(COALESCE(r.available,0)-COALESCE(r.on_hand,0)+COALESCE(r.allocated,0))>:tolerance";
            measured += ",r.on_hand,r.allocated,r.on_hand-COALESCE(r.allocated,0) expected_available";
        } else if (pair.lot()) {
            condition += " OR COALESCE(r.quantity,0)<0 OR COALESCE(r.unit_cost,0)<0 OR COALESCE(r.total_amount,0)<0";
            // unit_cost/value là NUMERIC(38,6): không báo sai do giá đã làm tròn nửa đơn vị của số lẻ thứ 6.
            String quantity = history ? "r.quantity" : "r.available";
            condition += " OR ABS(COALESCE(r.total_amount,0)-COALESCE(" + quantity + ",0)*COALESCE(r.unit_cost,0))"
                    + ">GREATEST(:tolerance,ABS(COALESCE(" + quantity + ",0))*0.0000005+0.0000005)";
            measured += ",r.quantity,r.unit_cost,r.total_amount";
        } else {
            condition += " OR COALESCE(r.average_cost,0)<0";
            measured += ",r.average_cost";
        }
        if (history) {
            condition += " OR COALESCE(r.quantity,0)<0 OR (COALESCE(r.quantity,0)<>0"
                    + " AND COALESCE(r.command,'') NOT IN ('INCREASE','DECREASE'))";
        }
        String header = history || pair.lot() ? "r.inv_header_id" : "NULL::bigint";
        String transaction = pair.site() || !history && warehouse ? "NULL::bigint" : "r.inv_transaction_id";
        String locations = pair.site() ? "NULL::bigint warehouse_id,NULL::bigint location_id"
                : "r.warehouse_id,r.location_id";
        return jdbc.queryForList("""
                /* inventory_workspace_invalid_rows */
                SELECT COUNT(*) OVER() total_count,r.id row_id,r.item_id,i.code item_code,r.site_id,
                       %s,%s inv_header_id,ih.code header_code,%s inv_transaction_id,%s
                FROM scm_inv_service.%s r
                LEFT JOIN scm_inv_service.item i ON i.company_id=r.company_id AND i.id=r.item_id
                LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=r.company_id AND ih.id=%s
                WHERE r.company_id=:companyId AND (%s)
                ORDER BY r.id LIMIT :detailLimit
                """.formatted(locations, header, transaction, measured, table, header, condition), params);
    }

    private List<Map<String, Object>> historyParents(Pair pair, Map<String, Object> params) {
        String dimensions = "h.item_id IS DISTINCT FROM m.item_id OR h.site_id IS DISTINCT FROM m.site_id"
                + " OR LOWER(COALESCE(h.unit,''))<>LOWER(COALESCE(m.unit,''))";
        if (!pair.site()) {
            dimensions += " OR h.warehouse_id IS DISTINCT FROM m.warehouse_id"
                    + " OR h.location_id IS DISTINCT FROM m.location_id";
        }
        return jdbc.queryForList("""
                /* inventory_workspace_history_parent */
                SELECT COUNT(*) OVER() total_count,h.id history_id,h.%s parent_id,h.item_id,i.code item_code,
                       h.site_id,h.inv_header_id,ih.code header_code,h.unit history_unit,m.unit master_unit
                FROM scm_inv_service.migrate_%s h
                LEFT JOIN scm_inv_service.migrate_%s m ON m.company_id=h.company_id AND m.id=h.%s
                LEFT JOIN scm_inv_service.item i ON i.company_id=h.company_id AND i.id=h.item_id
                LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                WHERE h.company_id=:companyId AND (m.id IS NULL OR %s)
                ORDER BY h.id LIMIT :detailLimit
                """.formatted(pair.parent(), pair.history(), pair.master(), pair.parent(), dimensions), params);
    }

    private List<Map<String, Object>> historySequence(Pair pair, Map<String, Object> params) {
        String balance = pair.warehouse() ? "h.on_hand" : "h.available";
        return jdbc.queryForList("""
                /* inventory_workspace_history_sequence */
                WITH sequence AS (
                  SELECT h.id,h.%s parent_id,h.item_id,h.site_id,h.inv_header_id,ih.code header_code,
                         h.command,h.quantity,%s balance_after,
                         CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                              WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END movement,
                         LAG(%s) OVER (PARTITION BY h.%s ORDER BY %s,
                           CASE WHEN h.old_data LIKE '%%"inventoryRebuildOrder":%%'
                             THEN (h.old_data::jsonb->>'inventoryRebuildOrder')::bigint END NULLS LAST,
                           CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) balance_before
                  FROM scm_inv_service.migrate_%s h
                  LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                  WHERE h.company_id=:companyId AND h.status=1 AND (h.inv_header_id IS NULL OR ih.status=1))
                SELECT COUNT(*) OVER() total_count,s.*,i.code item_code,balance_before+movement expected_balance
                FROM sequence s LEFT JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=s.item_id
                WHERE (balance_before IS NOT NULL AND ABS(balance_after-balance_before-movement)>:tolerance)
                   OR (balance_before IS NULL AND balance_after-movement<0)
                ORDER BY s.parent_id,s.id LIMIT :detailLimit
                """.formatted(pair.parent(), balance, balance, pair.parent(), timeline(pair), pair.history()), params);
    }

    private List<Map<String, Object>> latestHistory(Pair pair, Map<String, Object> params) {
        String balance = pair.warehouse() ? "on_hand" : "available";
        return jdbc.queryForList("""
                /* inventory_workspace_master_latest */
                WITH latest AS (
                  SELECT DISTINCT ON (h.%s) h.%s parent_id,h.id history_id,h.%s history_balance,
                         h.inv_header_id,ih.code header_code
                  FROM scm_inv_service.migrate_%s h
                  LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                  WHERE h.company_id=:companyId AND h.status=1 AND (h.inv_header_id IS NULL OR ih.status=1)
                  ORDER BY h.%s,%s DESC,
                           CASE WHEN h.old_data LIKE '%%"inventoryRebuildOrder":%%'
                             THEN (h.old_data::jsonb->>'inventoryRebuildOrder')::bigint END DESC NULLS LAST,
                           CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,
                           h.create_date DESC,h.id DESC)
                SELECT COUNT(*) OVER() total_count,m.id master_id,l.*,m.item_id,i.code item_code,
                       m.%s master_balance
                FROM scm_inv_service.migrate_%s m JOIN latest l ON l.parent_id=m.id
                LEFT JOIN scm_inv_service.item i ON i.company_id=m.company_id AND i.id=m.item_id
                WHERE m.company_id=:companyId AND ABS(COALESCE(m.%s,0)-COALESCE(l.history_balance,0))>:tolerance
                ORDER BY m.id LIMIT :detailLimit
                """.formatted(pair.parent(), pair.parent(), balance, pair.history(), pair.parent(), timeline(pair),
                balance, pair.master(), balance), params);
    }

    private List<Map<String, Object>> warehouseLots(Map<String, Object> params) {
        return jdbc.queryForList("""
                /* inventory_workspace_warehouse_lots */
                WITH warehouses AS (
                  SELECT * FROM scm_inv_service.migrate_item_warehouse WHERE company_id=:companyId
                ), lots AS (
                  SELECT item_id,site_id,warehouse_id,location_id,LOWER(unit) unit,SUM(COALESCE(available,0)) on_hand
                  FROM scm_inv_service.migrate_lot_master WHERE company_id=:companyId
                  GROUP BY item_id,site_id,warehouse_id,location_id,LOWER(unit))
                SELECT COUNT(*) OVER() total_count,w.id item_warehouse_id,COALESCE(w.item_id,l.item_id) item_id,
                       i.code item_code,COALESCE(w.site_id,l.site_id) site_id,
                       COALESCE(w.warehouse_id,l.warehouse_id) warehouse_id,
                       COALESCE(w.location_id,l.location_id) location_id,
                       w.on_hand warehouse_on_hand,COALESCE(l.on_hand,0) lots_on_hand
                FROM warehouses w
                FULL JOIN lots l ON l.item_id=w.item_id AND l.site_id=w.site_id AND l.warehouse_id=w.warehouse_id
                  AND l.location_id IS NOT DISTINCT FROM w.location_id AND l.unit=LOWER(w.unit)
                LEFT JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=COALESCE(w.item_id,l.item_id)
                WHERE ABS(COALESCE(w.on_hand,0)-COALESCE(l.on_hand,0))>:tolerance
                ORDER BY w.id LIMIT :detailLimit
                """, params);
    }

    private List<Map<String, Object>> siteWarehouses(Map<String, Object> params) {
        Boolean companyPricing = jdbc.queryForObject("""
                SELECT COALESCE((SELECT UPPER(COALESCE(config::jsonb->>'type','COMPANY'))='COMPANY'
                  FROM scm_inv_service.config WHERE company_id=:companyId AND type='item_site' AND status=1
                  ORDER BY create_date DESC,id DESC LIMIT 1),TRUE)
                """, params, Boolean.class);
        Map<String, Object> scoped = new LinkedHashMap<>(params);
        scoped.put("companyPricing", !Boolean.FALSE.equals(companyPricing));
        return jdbc.queryForList("""
                /* inventory_workspace_site_warehouses */
                WITH sites AS (
                  SELECT * FROM scm_inv_service.migrate_item_site WHERE company_id=:companyId
                ), warehouses AS (
                  SELECT item_id,CASE WHEN :companyPricing THEN 0 ELSE site_id END site_id,
                         LOWER(unit) unit,SUM(COALESCE(on_hand,0)) on_hand
                  FROM scm_inv_service.migrate_item_warehouse WHERE company_id=:companyId
                  GROUP BY 1,2,3)
                SELECT COUNT(*) OVER() total_count,s.id item_site_id,COALESCE(s.item_id,w.item_id) item_id,
                       i.code item_code,COALESCE(s.site_id,w.site_id) site_id,COALESCE(s.unit,w.unit) unit,
                       s.available site_available,w.on_hand warehouse_on_hand
                FROM sites s FULL JOIN warehouses w
                  ON w.item_id=s.item_id AND w.site_id=s.site_id AND w.unit=LOWER(s.unit)
                LEFT JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=COALESCE(s.item_id,w.item_id)
                WHERE ABS(COALESCE(s.available,0)-COALESCE(w.on_hand,0))>:tolerance
                ORDER BY COALESCE(s.item_id,w.item_id),COALESCE(s.site_id,w.site_id) LIMIT :detailLimit
                """, scoped);
    }

    private String timeline(Pair pair) {
        return pair.site() ? "CAST(COALESCE(ih.trans_date,h.create_date) AS date)"
                : "CAST(COALESCE(ih.trans_date,h.trans_date,h.create_date) AS date)";
    }

    private record Pair(String master, String history, String parent) {
        private boolean warehouse() {
            return "item_warehouse".equals(master);
        }

        private boolean site() {
            return "item_site".equals(master);
        }

        private boolean lot() {
            return "lot_master".equals(master);
        }
    }
}
