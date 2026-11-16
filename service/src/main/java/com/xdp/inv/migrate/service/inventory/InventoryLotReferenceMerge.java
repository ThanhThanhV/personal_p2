package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.utils.MessageContext;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

/** Áp tham chiếu đã đối soát sau upsert master, trước khi dọn master thừa, trong transaction merge. */
final class InventoryLotReferenceMerge {

    private static final String LINKS = """
            WITH links AS MATERIALIZED (
              SELECT DISTINCT link->>'sourceTable' source_table,(link->>'sourceId')::bigint source_id,
                     (link->>'originalLotId')::bigint original_lot_id,(link->>'resolvedLotId')::bigint lot_id,
                     (link->>'headerId')::bigint inv_header_id,(link->>'itemId')::bigint item_id,
                     (link->>'siteId')::bigint site_id,(link->>'warehouseId')::bigint warehouse_id,
                     (link->>'locationId')::bigint location_id,(link->>'quantity')::numeric quantity,
                     link->>'unit' unit,(link->>'version')::bigint version,
                     (link->>'headerDate')::timestamptz header_date,(link->>'headerVersion')::bigint header_version,
                     (link->>'priceProofVersion')::int price_proof_version,(link->>'unitCost')::numeric unit_cost,
                     (link->>'totalAmount')::numeric total_amount,(link->>'inventoryCost')::numeric inventory_cost
              FROM scm_inv_service.migrate_lot_history h
              CROSS JOIN LATERAL jsonb_array_elements(h.old_data::jsonb->'inventoryRebuild'->'links') link
              WHERE h.company_id=:companyId AND h.old_data LIKE '%"inventoryRebuild":%'
            ), patches AS (
              SELECT source_table,source_id,MIN(original_lot_id) original_lot_id,MIN(lot_id) lot_id,
                     MIN(inv_header_id) inv_header_id,MIN(item_id) item_id,MIN(site_id) site_id,
                     MIN(warehouse_id) warehouse_id,MIN(location_id) location_id,MIN(quantity) quantity,
                     MIN(unit) unit,MIN(version) version
              FROM links GROUP BY source_table,source_id
              HAVING COUNT(DISTINCT lot_id)=1 AND MIN(original_lot_id) IS DISTINCT FROM MIN(lot_id)
            ), sources AS (
              SELECT 'INV_TRANSACTION' source_table,id,inv_header_id,item_id,site_id,warehouse_id,location_id,
                     quantity,unit,version,lot_id,status,unit_cost,total_amount,NULL::numeric inventory_cost,
                     create_date,modified_date
              FROM scm_inv_service.inv_transaction
              WHERE company_id=:companyId
              UNION ALL
              SELECT 'LOT_TRANSACTION',id,inv_header_id,item_id,site_id,warehouse_id,location_id,
                     quantity,unit,version,lot_id,status,unit_cost,NULL::numeric,unit_cost_at_time,
                     create_date,modified_date
              FROM scm_inv_service.lot_transaction
              WHERE company_id=:companyId
            )
            """;
    private final NamedParameterJdbcTemplate jdbc;
    private final List<Long> itemIds;
    private final String catalog;

    InventoryLotReferenceMerge(NamedParameterJdbcTemplate jdbc, List<Long> itemIds, String catalog) {
        this.jdbc = jdbc;
        this.itemIds = List.copyOf(itemIds);
        this.catalog = catalog;
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    Map<String, Object> inspect(Long companyId, int limit) {
        Map<String, Object> params = new LinkedHashMap<>(params(companyId));
        params.put("detailLimit", Math.max(1, Math.min(limit, 1000)));
        List<Map<String, Object>> issues = new ArrayList<>();
        List<Map<String, Object>> changed = jdbc.queryForList(links() + """
                SELECT COUNT(*) OVER() total_count,l.*,i.code item_code,h.code header_code,
                       s.lot_id current_lot_id,s.quantity current_quantity,s.unit current_unit,
                       s.unit_cost current_unit_cost,s.total_amount current_total_amount,s.inventory_cost current_inventory_cost,
                       s.id IS NOT NULL current_source_present,s.status current_source_status,s.version current_version,
                       h.status current_header_status,COALESCE(h.trans_date,h.create_date) current_header_date,
                       h.version current_header_version,s.inv_header_id current_inv_header_id,
                       s.item_id current_item_id,s.site_id current_site_id,s.warehouse_id current_warehouse_id,
                       s.location_id current_location_id,i.name item_name,
                       site.code site_code,w.code warehouse_code,p.code location_code,
                       current_item.code current_item_code,current_site.code current_site_code,
                       current_header.code current_header_code,
                       current_w.code current_warehouse_code,current_p.code current_location_code,
                       original_lot.code original_lot_code,current_lot.code current_lot_code,
                       COALESCE((s.lot_id IS NOT DISTINCT FROM l.original_lot_id AND s.version IS NOT DISTINCT FROM l.version)
                         OR (s.lot_id=l.lot_id AND s.version=COALESCE(l.version,0)+1),false) source_identity_accepted
                FROM links l LEFT JOIN sources s ON s.source_table=l.source_table AND s.id=l.source_id
                LEFT JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=l.item_id
                LEFT JOIN scm_inv_service.inv_header h ON h.company_id=:companyId AND h.id=l.inv_header_id
                LEFT JOIN scm_inv_service.inv_header current_header ON current_header.company_id=:companyId
                  AND current_header.id=s.inv_header_id
                LEFT JOIN scm_inv_service.site site ON site.company_id=:companyId AND site.id=l.site_id
                LEFT JOIN scm_inv_service.warehouse w ON w.company_id=:companyId AND w.id=l.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location p ON p.company_id=:companyId AND p.id=l.location_id
                LEFT JOIN scm_inv_service.item current_item ON current_item.company_id=:companyId AND current_item.id=s.item_id
                LEFT JOIN scm_inv_service.site current_site ON current_site.company_id=:companyId AND current_site.id=s.site_id
                LEFT JOIN scm_inv_service.warehouse current_w ON current_w.company_id=:companyId AND current_w.id=s.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location current_p ON current_p.company_id=:companyId AND current_p.id=s.location_id
                LEFT JOIN scm_inv_service.lot_master original_lot ON original_lot.company_id=:companyId AND original_lot.id=l.original_lot_id
                LEFT JOIN scm_inv_service.lot_master current_lot ON current_lot.company_id=:companyId AND current_lot.id=s.lot_id
                WHERE s.id IS NULL OR s.status=0 OR h.status IS DISTINCT FROM 1
                  OR COALESCE(h.trans_date,h.create_date) IS DISTINCT FROM l.header_date
                  OR h.version IS DISTINCT FROM l.header_version
                  OR NOT ((s.lot_id IS NOT DISTINCT FROM l.original_lot_id AND s.version IS NOT DISTINCT FROM l.version)
                    OR (s.lot_id=l.lot_id AND s.version=COALESCE(l.version,0)+1))
                  OR s.quantity IS DISTINCT FROM l.quantity OR s.unit IS DISTINCT FROM l.unit
                  OR s.inv_header_id IS DISTINCT FROM l.inv_header_id OR s.item_id IS DISTINCT FROM l.item_id
                  OR s.site_id IS DISTINCT FROM l.site_id OR s.warehouse_id IS DISTINCT FROM l.warehouse_id
                  OR s.location_id IS DISTINCT FROM l.location_id
                  OR COALESCE(l.price_proof_version,0)>0 AND (s.unit_cost IS DISTINCT FROM l.unit_cost
                    OR s.total_amount IS DISTINCT FROM l.total_amount OR s.inventory_cost IS DISTINCT FROM l.inventory_cost)
                ORDER BY l.source_table,l.source_id LIMIT :detailLimit
                """, params);
        changed.forEach(InventoryMergeSourceDiagnostics::changed);
        addIssue(issues, "inventory_migrate_lot_source_changed", changed);
        List<Map<String, Object>> uncovered = jdbc.queryForList(links() + """
                SELECT COUNT(*) OVER() total_count,s.source_table,s.id source_id,s.inv_header_id,h.code header_code,
                       COUNT(*) FILTER (WHERE s.source_table='INV_TRANSACTION') OVER() source_line_count,
                       COUNT(*) FILTER (WHERE s.source_table='LOT_TRANSACTION') OVER() lot_allocation_count,
                       s.item_id,i.code item_code,i.name item_name,s.quantity,s.unit,
                       s.site_id,s.warehouse_id,s.location_id,site.code site_code,w.code warehouse_code,
                       p.code location_code,COALESCE(h.trans_date,h.create_date) header_date,
                       s.create_date source_create_date,s.modified_date source_modified_date
                FROM sources s JOIN scm_inv_service.inv_header h ON h.company_id=:companyId AND h.id=s.inv_header_id
                JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=s.item_id
                LEFT JOIN scm_inv_service.site site ON site.company_id=:companyId AND site.id=s.site_id
                LEFT JOIN scm_inv_service.warehouse w ON w.company_id=:companyId AND w.id=s.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location p ON p.company_id=:companyId AND p.id=s.location_id
                WHERE s.status<>0 AND h.status=1 AND COALESCE(i.stock,TRUE)
                  AND (h.transaction LIKE 'GR%' OR h.transaction LIKE 'GI%' OR h.transaction LIKE 'ADJ%'
                    OR h.transaction LIKE 'TRANSFER%' OR h.transaction IN ('INV-GR','INV-GI','SR','SI')
                    OR h.trans_type IN ('ADJ-IN','ADJ-OUT','GI-RET'))
                  AND NOT EXISTS (SELECT 1 FROM links l WHERE l.source_table=s.source_table AND l.source_id=s.id)
                ORDER BY s.source_table,s.id LIMIT :detailLimit
                """, params);
        uncovered.forEach(InventoryMergeSourceDiagnostics::uncovered);
        addIssue(issues, "inventory_migrate_lot_source_changed", uncovered, "inventory_migrate.source.uncovered");
        List<Map<String, Object>> ambiguous = jdbc.queryForList(links() + """
                SELECT COUNT(*) OVER() total_count,source_table,source_id,ARRAY_AGG(DISTINCT lot_id)::text lot_ids
                FROM links GROUP BY source_table,source_id
                HAVING COUNT(DISTINCT lot_id)>1 AND (source_table='LOT_TRANSACTION'
                  OR MIN(original_lot_id) IS NOT NULL AND NOT BOOL_OR(original_lot_id=lot_id))
                ORDER BY source_table,source_id LIMIT :detailLimit
                """, params);
        addIssue(issues, "inventory_migrate_lot_identity_ambiguous", ambiguous);
        List<Map<String, Object>> missing = jdbc.queryForList(links() + """
                SELECT COUNT(*) OVER() total_count,s.source_table,s.id source_id,s.inv_header_id,h.code header_code,
                       s.item_id,i.code item_code,s.lot_id original_lot_id,COALESCE(p.lot_id,s.lot_id) required_lot_id
                FROM sources s LEFT JOIN patches p ON p.source_table=s.source_table AND p.source_id=s.id
                LEFT JOIN scm_inv_service.inv_header h ON h.company_id=:companyId AND h.id=s.inv_header_id
                LEFT JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=s.item_id
                WHERE s.status<>0 AND COALESCE(p.lot_id,s.lot_id)>0 AND NOT EXISTS (
                  SELECT 1 FROM scm_inv_service.migrate_lot_master m
                  WHERE m.company_id=:companyId AND m.id=COALESCE(p.lot_id,s.lot_id))
                ORDER BY s.source_table,s.id LIMIT :detailLimit
                """, params);
        addIssue(issues, "inventory_migrate_lot_reference_missing", missing);
        List<Map<String, Object>> held = jdbc.queryForList("""
                SELECT COUNT(*) OVER() total_count,a.id allocation_id,a.lot_id,a.item_id,i.code item_code,
                       a.site_id,a.warehouse_id,a.location_id,a.remaining_quantity
                FROM scm_inv_service.item_warehouse_allocation a
                LEFT JOIN scm_inv_service.item i ON i.company_id=a.company_id AND i.id=a.item_id
                WHERE a.company_id=:companyId AND a.status=1 AND a.state='HOLD' AND a.remaining_quantity>0
                  %s
                  AND a.lot_id>0 AND NOT EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_master m
                    WHERE m.company_id=a.company_id AND m.id=a.lot_id)
                ORDER BY a.id LIMIT :detailLimit
                """.formatted(itemScope("a")), params);
        addIssue(issues, "inventory_migrate_lot_reference_missing", held);
        Map<String, String> dependentTables = Map.of("serial_inventory", "a.quantity>0",
                "serial_transaction", "a.state IN ('ACTIVE','DRAFT')",
                "item_location", "(a.on_hand>0 OR a.allocated>0)");
        for (Map.Entry<String, String> dependent : dependentTables.entrySet()) {
            Boolean exists = jdbc.queryForObject("SELECT to_regclass(:tableName) IS NOT NULL",
                    Map.of("tableName", "scm_inv_service." + dependent.getKey()), Boolean.class);
            if (!Boolean.TRUE.equals(exists)) {
                continue;
            }
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT COUNT(*) OVER() total_count,"
                    + "a.id dependent_id,a.lot_id,a.item_id,i.code item_code FROM scm_inv_service."
                    + dependent.getKey() + " a LEFT JOIN scm_inv_service.item i "
                    + "ON i.company_id=a.company_id AND i.id=a.item_id WHERE a.company_id=:companyId AND a.status=1"
                    + itemScope("a")
                    + " AND " + dependent.getValue() + " AND a.lot_id>0 AND NOT EXISTS (SELECT 1"
                    + " FROM scm_inv_service.migrate_lot_master m WHERE m.company_id=a.company_id AND m.id=a.lot_id)"
                    + " ORDER BY a.id LIMIT :detailLimit", params);
            if (!rows.isEmpty()) {
                rows.forEach(row -> row.put("dependent_table", dependent.getKey()));
            }
            addIssue(issues, "inventory_migrate_lot_reference_missing", rows);
        }
        long total = issues.stream().mapToLong(issue -> ((Number) issue.get("totalRows")).longValue()).sum();
        Long patchCount = jdbc.queryForObject(links() + "SELECT COUNT(*) FROM patches", params, Long.class);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("companyId", companyId);
        result.put("readyToMerge", total == 0);
        result.put("totalErrors", total);
        result.put("issues", issues);
        result.put("referencesToUpdate", patchCount == null ? 0L : patchCount);
        return result;
    }
    */
    Map<String, Object> inspect(Long companyId, int limit) {
        return inspect(companyId, limit, UnaryOperator.identity());
    }

    Map<String, Object> inspect(Long companyId, int limit,
                                UnaryOperator<List<Map<String, Object>>> enrichCatalog) {
        Map<String, Object> params = new LinkedHashMap<>(params(companyId));
        params.put("detailLimit", Math.max(1, Math.min(limit, 1000)));
        List<Map<String, Object>> issues = new ArrayList<>();
        List<Map<String, Object>> changed = jdbc.queryForList(links() + """
                SELECT COUNT(*) OVER() total_count,l.*,i.code item_code,h.code header_code,
                       s.lot_id current_lot_id,s.quantity current_quantity,s.unit current_unit,
                       s.unit_cost current_unit_cost,s.total_amount current_total_amount,s.inventory_cost current_inventory_cost,
                       s.id IS NOT NULL current_source_present,s.status current_source_status,s.version current_version,
                       h.status current_header_status,COALESCE(h.trans_date,h.create_date) current_header_date,
                       h.version current_header_version,s.inv_header_id current_inv_header_id,
                       s.item_id current_item_id,s.site_id current_site_id,s.warehouse_id current_warehouse_id,
                       s.location_id current_location_id,i.name item_name,
                       current_item.code current_item_code,current_header.code current_header_code,
                       original_lot.code original_lot_code,current_lot.code current_lot_code,
                       COALESCE((s.lot_id IS NOT DISTINCT FROM l.original_lot_id AND s.version IS NOT DISTINCT FROM l.version)
                         OR (s.lot_id=l.lot_id AND s.version=COALESCE(l.version,0)+1),false) source_identity_accepted
                FROM links l LEFT JOIN sources s ON s.source_table=l.source_table AND s.id=l.source_id
                LEFT JOIN md_items i ON i.company_id=:companyId AND i.id=l.item_id
                LEFT JOIN scm_inv_service.inv_header h ON h.company_id=:companyId AND h.id=l.inv_header_id
                LEFT JOIN scm_inv_service.inv_header current_header ON current_header.company_id=:companyId
                  AND current_header.id=s.inv_header_id
                LEFT JOIN md_items current_item ON current_item.company_id=:companyId AND current_item.id=s.item_id
                LEFT JOIN scm_inv_service.lot_master original_lot ON original_lot.company_id=:companyId
                  AND original_lot.id=l.original_lot_id
                LEFT JOIN scm_inv_service.lot_master current_lot ON current_lot.company_id=:companyId
                  AND current_lot.id=s.lot_id
                WHERE s.id IS NULL OR s.status=0 OR h.status IS DISTINCT FROM 1
                  OR COALESCE(h.trans_date,h.create_date) IS DISTINCT FROM l.header_date
                  OR h.version IS DISTINCT FROM l.header_version
                  OR NOT ((s.lot_id IS NOT DISTINCT FROM l.original_lot_id AND s.version IS NOT DISTINCT FROM l.version)
                    OR (s.lot_id=l.lot_id AND s.version=COALESCE(l.version,0)+1))
                  OR s.quantity IS DISTINCT FROM l.quantity OR s.unit IS DISTINCT FROM l.unit
                  OR s.inv_header_id IS DISTINCT FROM l.inv_header_id OR s.item_id IS DISTINCT FROM l.item_id
                  OR s.site_id IS DISTINCT FROM l.site_id OR s.warehouse_id IS DISTINCT FROM l.warehouse_id
                  OR s.location_id IS DISTINCT FROM l.location_id
                  OR COALESCE(l.price_proof_version,0)>0 AND (s.unit_cost IS DISTINCT FROM l.unit_cost
                    OR s.total_amount IS DISTINCT FROM l.total_amount OR s.inventory_cost IS DISTINCT FROM l.inventory_cost)
                ORDER BY l.source_table,l.source_id LIMIT :detailLimit
                """, params);
        changed = enrichChanges(changed, enrichCatalog);
        changed.forEach(InventoryMergeSourceDiagnostics::changed);
        addIssue(issues, "inventory_migrate_lot_source_changed", changed);
        List<Map<String, Object>> uncovered = jdbc.queryForList(links() + """
                SELECT COUNT(*) OVER() total_count,s.source_table,s.id source_id,s.inv_header_id,h.code header_code,
                       COUNT(*) FILTER (WHERE s.source_table='INV_TRANSACTION') OVER() source_line_count,
                       COUNT(*) FILTER (WHERE s.source_table='LOT_TRANSACTION') OVER() lot_allocation_count,
                       s.item_id,i.code item_code,i.name item_name,s.quantity,s.unit,
                       s.site_id,s.warehouse_id,s.location_id,COALESCE(h.trans_date,h.create_date) header_date,
                       s.create_date source_create_date,s.modified_date source_modified_date
                FROM sources s JOIN scm_inv_service.inv_header h ON h.company_id=:companyId AND h.id=s.inv_header_id
                JOIN md_items i ON i.company_id=:companyId AND i.id=s.item_id
                WHERE s.status<>0 AND h.status=1 AND COALESCE(i.stock,TRUE)
                  AND (h.transaction LIKE 'GR%' OR h.transaction LIKE 'GI%' OR h.transaction LIKE 'ADJ%'
                    OR h.transaction LIKE 'TRANSFER%' OR h.transaction IN ('INV-GR','INV-GI','SR','SI')
                    OR h.trans_type IN ('ADJ-IN','ADJ-OUT','GI-RET'))
                  AND NOT EXISTS (SELECT 1 FROM links l WHERE l.source_table=s.source_table AND l.source_id=s.id)
                ORDER BY s.source_table,s.id LIMIT :detailLimit
                """, params);
        uncovered = enrichCatalog.apply(uncovered);
        uncovered.forEach(InventoryMergeSourceDiagnostics::uncovered);
        addIssue(issues, "inventory_migrate_lot_source_changed", uncovered, "inventory_migrate.source.uncovered");
        List<Map<String, Object>> ambiguous = jdbc.queryForList(links() + """
                SELECT COUNT(*) OVER() total_count,source_table,source_id,ARRAY_AGG(DISTINCT lot_id)::text lot_ids
                FROM links GROUP BY source_table,source_id
                HAVING COUNT(DISTINCT lot_id)>1 AND (source_table='LOT_TRANSACTION'
                  OR MIN(original_lot_id) IS NOT NULL AND NOT BOOL_OR(original_lot_id=lot_id))
                ORDER BY source_table,source_id LIMIT :detailLimit
                """, params);
        addIssue(issues, "inventory_migrate_lot_identity_ambiguous", ambiguous);
        List<Map<String, Object>> missing = jdbc.queryForList(links() + """
                SELECT COUNT(*) OVER() total_count,s.source_table,s.id source_id,s.inv_header_id,h.code header_code,
                       s.item_id,i.code item_code,s.lot_id original_lot_id,COALESCE(p.lot_id,s.lot_id) required_lot_id
                FROM sources s LEFT JOIN patches p ON p.source_table=s.source_table AND p.source_id=s.id
                LEFT JOIN scm_inv_service.inv_header h ON h.company_id=:companyId AND h.id=s.inv_header_id
                LEFT JOIN md_items i ON i.company_id=:companyId AND i.id=s.item_id
                WHERE s.status<>0 AND COALESCE(p.lot_id,s.lot_id)>0 AND NOT EXISTS (
                  SELECT 1 FROM scm_inv_service.migrate_lot_master m
                  WHERE m.company_id=:companyId AND m.id=COALESCE(p.lot_id,s.lot_id))
                ORDER BY s.source_table,s.id LIMIT :detailLimit
                """, params);
        addIssue(issues, "inventory_migrate_lot_reference_missing", missing);
        List<Map<String, Object>> held = jdbc.queryForList(InventoryUnitConversionSql.withCatalog("""
                SELECT COUNT(*) OVER() total_count,a.id allocation_id,a.lot_id,a.item_id,i.code item_code,
                       a.site_id,a.warehouse_id,a.location_id,a.remaining_quantity
                FROM scm_inv_service.item_warehouse_allocation a
                LEFT JOIN md_items i ON i.company_id=a.company_id AND i.id=a.item_id
                WHERE a.company_id=:companyId AND a.status=1 AND a.state='HOLD' AND a.remaining_quantity>0
                  %s
                  AND a.lot_id>0 AND NOT EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_master m
                    WHERE m.company_id=a.company_id AND m.id=a.lot_id)
                ORDER BY a.id LIMIT :detailLimit
                """.formatted(itemScope("a"))), params);
        addIssue(issues, "inventory_migrate_lot_reference_missing", held);
        Map<String, String> dependentTables = Map.of("serial_inventory", "a.quantity>0",
                "serial_transaction", "a.state IN ('ACTIVE','DRAFT')",
                "item_location", "(a.on_hand>0 OR a.allocated>0)");
        for (Map.Entry<String, String> dependent : dependentTables.entrySet()) {
            Boolean exists = jdbc.queryForObject("SELECT to_regclass(:tableName) IS NOT NULL",
                    Map.of("tableName", "scm_inv_service." + dependent.getKey()), Boolean.class);
            if (!Boolean.TRUE.equals(exists)) {
                continue;
            }
            List<Map<String, Object>> rows = jdbc.queryForList(InventoryUnitConversionSql.withCatalog("SELECT COUNT(*) OVER() total_count,"
                    + "a.id dependent_id,a.lot_id,a.item_id,i.code item_code FROM scm_inv_service."
                    + dependent.getKey() + " a LEFT JOIN md_items i "
                    + "ON i.company_id=a.company_id AND i.id=a.item_id WHERE a.company_id=:companyId AND a.status=1"
                    + itemScope("a")
                    + " AND " + dependent.getValue() + " AND a.lot_id>0 AND NOT EXISTS (SELECT 1"
                    + " FROM scm_inv_service.migrate_lot_master m WHERE m.company_id=a.company_id AND m.id=a.lot_id)"
                    + " ORDER BY a.id LIMIT :detailLimit"), params);
            if (!rows.isEmpty()) {
                rows.forEach(row -> row.put("dependent_table", dependent.getKey()));
            }
            addIssue(issues, "inventory_migrate_lot_reference_missing", rows);
        }
        long total = issues.stream().mapToLong(issue -> ((Number) issue.get("totalRows")).longValue()).sum();
        Long patchCount = jdbc.queryForObject(links() + "SELECT COUNT(*) FROM patches", params, Long.class);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("companyId", companyId);
        result.put("readyToMerge", total == 0);
        result.put("totalErrors", total);
        result.put("issues", issues);
        result.put("referencesToUpdate", patchCount == null ? 0L : patchCount);
        return result;
    }

    private static List<Map<String, Object>> enrichChanges(List<Map<String, Object>> rows,
            UnaryOperator<List<Map<String, Object>>> enrichCatalog) {
        if (rows.isEmpty()) {
            return rows;
        }
        List<Map<String, Object>> dimensions = new ArrayList<>(rows);
        for (Map<String, Object> row : rows) {
            Map<String, Object> current = new LinkedHashMap<>();
            for (String field : List.of("item_id", "site_id", "warehouse_id", "location_id")) {
                current.put(field, row.get("current_" + field));
            }
            dimensions.add(current);
        }
        List<Map<String, Object>> enriched = enrichCatalog.apply(dimensions);
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (int index = 0; index < rows.size(); index++) {
            Map<String, Object> row = new LinkedHashMap<>(enriched.get(index));
            Map<String, Object> current = enriched.get(index + rows.size());
            for (String field : List.of("item_code", "site_code", "warehouse_code", "location_code")) {
                if (current.containsKey(field)) {
                    row.put("current_" + field, current.get(field));
                }
            }
            result.add(row);
        }
        return result;
    }

    Map<String, Integer> apply(Long companyId, String requester) {
        Map<String, Object> params = new LinkedHashMap<>(params(companyId));
        params.put("requester", requester);
        Map<String, Integer> updated = new LinkedHashMap<>();
        for (String table : List.of("inv_transaction", "lot_transaction")) {
            Map<String, Object> scoped = new LinkedHashMap<>(params);
            scoped.put("sourceTable", table.toUpperCase(Locale.ROOT));
            Long expected = jdbc.queryForObject(links()
                    + "SELECT COUNT(*) FROM patches p JOIN sources s "
                    + "ON s.source_table=p.source_table AND s.id=p.source_id"
                    + " WHERE p.source_table=:sourceTable AND s.lot_id IS NOT DISTINCT FROM p.original_lot_id"
                    + " AND s.version IS NOT DISTINCT FROM p.version", scoped, Long.class);
            int actual = jdbc.update(links() + "UPDATE scm_inv_service." + table + " t"
                    + " SET lot_id=p.lot_id,update_by=:requester,modified_date=NOW(),version=COALESCE(t.version,0)+1"
                    + " FROM patches p WHERE p.source_table=:sourceTable "
                    + "AND t.company_id=:companyId AND t.id=p.source_id"
                    + " AND t.lot_id IS NOT DISTINCT FROM p.original_lot_id "
                    + "AND t.version IS NOT DISTINCT FROM p.version"
                    + " AND t.quantity IS NOT DISTINCT FROM p.quantity AND t.unit IS NOT DISTINCT FROM p.unit"
                    + " AND t.item_id IS NOT DISTINCT FROM p.item_id "
                    + "AND t.inv_header_id IS NOT DISTINCT FROM p.inv_header_id"
                    + " AND t.site_id IS NOT DISTINCT FROM p.site_id "
                    + "AND t.warehouse_id IS NOT DISTINCT FROM p.warehouse_id"
                    + " AND t.location_id IS NOT DISTINCT FROM p.location_id", scoped);
            if (expected != null && actual != expected) {
                throw InventoryRebuildProblems.failure(Map.of("company_id", companyId),
                        "inventory_migrate_lot_source_changed", Map.of("sourceTable", table,
                                "expectedUpdates", expected, "actualUpdates", actual));
            }
            updated.put(table, actual);
        }
        return updated;
    }

    private void addIssue(List<Map<String, Object>> issues, String rule, List<Map<String, Object>> rows) {
        addIssue(issues, rule, rows, rule);
    }

    private void addIssue(List<Map<String, Object>> issues, String rule, List<Map<String, Object>> rows, String messageKey) {
        if (!rows.isEmpty()) {
            long total = ((Number) rows.getFirst().get("total_count")).longValue();
            Object[] arguments = "inventory_migrate.source.uncovered".equals(messageKey)
                    ? new Object[]{total, rows.getFirst().get("source_line_count"), rows.getFirst().get("lot_allocation_count")}
                    : new Object[]{total};
            issues.add(Map.of("rule", rule, "message", MessageContext.getMessage(messageKey,
                            arguments, Locale.forLanguageTag("vi")),
                    "totalRows", total, "truncated", total > rows.size(), "details", rows));
        }
    }

    private String links() {
        String statement = itemIds.isEmpty() ? LINKS : LINKS
                .replace("WHERE h.company_id=:companyId", "WHERE h.company_id=:companyId" + itemScope("h"))
                .replace("WHERE company_id=:companyId", "WHERE company_id=:companyId" + itemScope(""));
        return InventoryUnitConversionSql.withCatalog(statement);
    }

    private String itemScope(String alias) {
        return itemIds.isEmpty() ? "" : " AND " + (alias.isEmpty() ? "" : alias + ".")
                + "item_id = ANY(CAST(:resyncItemIds AS bigint[]))";
    }

    private Map<String, Object> params(Long companyId) {
        return itemIds.isEmpty() ? Map.of("companyId", companyId, "mdItems", catalog)
                : Map.of("companyId", companyId, "resyncItemIds", InventoryResyncScope.bindIds(itemIds),
                        "mdItems", catalog);
    }
}
