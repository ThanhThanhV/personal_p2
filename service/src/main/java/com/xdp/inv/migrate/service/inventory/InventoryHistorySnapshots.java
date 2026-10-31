package com.xdp.inv.migrate.service.inventory;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.Map;

/** Dựng snapshot trước mỗi movement từ số dư đã replay, giữ nguyên bằng chứng nối lotId của merge. */
final class InventoryHistorySnapshots {
    private final NamedParameterJdbcTemplate jdbc;

    InventoryHistorySnapshots(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void refresh(Long companyId) {
        for (boolean warehouse : List.of(true, false)) {
            String table = warehouse ? "migrate_item_warehouse_history" : "migrate_lot_history";
            String parent = warehouse ? "item_warehouse_id" : "lot_id";
            String fields = warehouse ? """
                    'onHand',s.before_balance,'allocated',s.before_allocated,
                    'allocatedSo',s.before_so,'allocatedGi',s.before_gi,
                    'available',s.before_balance-s.before_allocated
                    """ : """
                    'available',s.before_balance,'unitCost',s.before_cost,
                    'totalAmount',s.before_balance*s.before_cost,'quantity',CASE WHEN s.first_row THEN 0 ELSE m.quantity END,
                    'invHeaderId',CASE WHEN s.first_row THEN NULL ELSE m.inv_header_id END,
                    'invTransactionId',CASE WHEN s.first_row THEN NULL ELSE m.inv_transaction_id END
                    """;
            String source = warehouse ? "migrate_item_warehouse" : "migrate_lot_master";
            String allocation = warehouse ? "h.allocated" : "0::numeric";
            String so = warehouse ? "h.allocated_so" : "0::numeric";
            String gi = warehouse ? "h.allocated_gi" : "0::numeric";
            String cost = warehouse ? "0::numeric" : "h.unit_cost";
            jdbc.update("""
                    WITH snapshots AS (
                      SELECT h.id,h.%s parent_id,h.old_data,
                        h.%s-CASE WHEN h.command='INCREASE' THEN h.quantity ELSE -h.quantity END before_balance,
                        LAG(COALESCE(%s,0),1,0) OVER timeline before_allocated,
                        LAG(COALESCE(%s,0),1,0) OVER timeline before_so,
                        LAG(COALESCE(%s,0),1,0) OVER timeline before_gi,
                        LAG(COALESCE(%s,0),1,0) OVER timeline before_cost,
                        ROW_NUMBER() OVER timeline=1 first_row
                      FROM scm_inv_service.%s h
                      JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                      WHERE h.company_id=:companyId AND h.status=1 AND ih.status=1
                      WINDOW timeline AS (PARTITION BY h.%s ORDER BY CAST(ih.trans_date AS date),
                        CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id)
                    ), data AS (
                      SELECT s.id,s.old_data,jsonb_build_object('id',s.parent_id,'rebuildCreated',s.first_row,%s)::text snapshot
                      FROM snapshots s JOIN scm_inv_service.%s m ON m.company_id=:companyId AND m.id=s.parent_id
                    )
                    UPDATE scm_inv_service.%s h SET old_data=CASE
                      WHEN d.old_data LIKE '%%"inventoryRebuild":%%' THEN '{"inventoryRebuild":'
                        ||(d.old_data::jsonb->'inventoryRebuild')::text||','||SUBSTRING(d.snapshot FROM 2)
                      ELSE d.snapshot END
                    FROM data d WHERE h.company_id=:companyId AND h.id=d.id
                    """.formatted(parent, warehouse ? "on_hand" : "available", allocation, so, gi, cost, table, parent,
                    fields, source, table), Map.of("companyId", companyId));
        }
    }
}
