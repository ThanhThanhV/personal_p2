package com.xdp.inv.migrate.service.inventory;

/** Projection chung: chứng từ đã duyệt là nguồn; không cần master/history kho còn tồn tại. */
final class InventoryDocumentMovements {

    private InventoryDocumentMovements() {
    }

    static final String HEADERS = """
            /* inventory_document_rebuild_headers */
            WITH documents AS (
            SELECT id,COALESCE(trans_date,create_date) trans_date,%s movement_order
            FROM scm_inv_service.inv_header
            WHERE company_id=:companyId AND status=1
              AND (transaction LIKE 'GR%%' OR transaction LIKE 'GI%%'
                OR transaction LIKE 'TRANSFER%%' OR transaction LIKE 'ADJ%%'
                OR transaction IN ('INV-GR','INV-GI','SR','SI')
                OR trans_type IN ('ADJ-IN','ADJ-OUT','GI-RET')))
            SELECT id,trans_date,movement_order FROM documents
            WHERE (CAST(trans_date AS date),movement_order,id)>(CAST(:afterDate AS date),:afterOrder,:afterId)
            ORDER BY CAST(trans_date AS date),movement_order,id LIMIT 200
            """.formatted(movementOrder(""));

    private static String movementOrder(String alias) {
        String transaction = alias + "transaction";
        String type = alias + "trans_type";
        String cancelled = "COALESCE(" + alias + "ref_type,'')='DOCUMENT-CANCEL'";
        String increase = "(" + transaction + " LIKE 'GR%' OR " + transaction + " LIKE 'ADJ-IN%' OR "
                + transaction + " IN ('INV-GR','SR') OR " + type + " IN ('INV-GR','SR','ADJ-IN'))";
        return "CASE WHEN " + transaction + " LIKE 'TRANSFER%' THEN 1 WHEN (" + increase + ")<>("
                + cancelled + ") THEN 0 ELSE 2 END";
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
static String rows(String filter) {
        return InventoryUnitConversionSql.withEvidence("""
                // inventory_document_rebuild_movements
                WITH movements AS (
                  SELECT lt.id lot_transaction_id,lt.inv_transaction_id,lt.inv_header_id,
                         lt.lot_id,lt.item_id,lt.site_id,lt.warehouse_id,lt.location_id,lt.location_type,
                         lt.unit,lt.quantity,
                         CASE WHEN ih.transaction LIKE 'GR%%' AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL'
                                THEN COALESCE(lt.unit_cost,it.unit_cost)
                              WHEN ih.transaction LIKE 'ADJ-IN%%' OR ih.trans_type='ADJ-IN'
                                THEN COALESCE(NULLIF(lt.unit_cost,0),lt.unit_cost_at_time)
                              ELSE COALESCE(lt.unit_cost_at_time,lt.unit_cost,it.unit_cost) END raw_unit_cost,
                         lt.ref_type lot_ref_type,lt.ref_code lot_ref_code,lt.expired_date movement_expiry,
                         lt.create_date movement_create_date,lt.create_by movement_create_by,lt.version source_version
                  FROM scm_inv_service.lot_transaction lt
                  JOIN scm_inv_service.inv_header ih ON ih.company_id=lt.company_id AND ih.id=lt.inv_header_id
                  LEFT JOIN scm_inv_service.inv_transaction it
                    ON it.company_id=lt.company_id AND it.id=lt.inv_transaction_id AND it.inv_header_id=ih.id
                  WHERE lt.company_id=:companyId AND lt.inv_header_id IN (:headerIds) AND lt.status<>0
                    AND ih.status=1
                  UNION ALL
                  SELECT NULL::bigint,it.id,it.inv_header_id,it.lot_id,it.item_id,it.site_id,it.warehouse_id,
                         it.location_id,it.location_type,it.unit,it.quantity,
                         COALESCE(it.unit_cost,it.total_amount/NULLIF(it.quantity,0)),
                         NULL::varchar,NULL::varchar,it.expired_at,it.create_date,it.create_by,it.version
                  FROM scm_inv_service.inv_transaction it
                  JOIN scm_inv_service.inv_header ih ON ih.company_id=it.company_id AND ih.id=it.inv_header_id
                  WHERE it.company_id=:companyId AND it.inv_header_id IN (:headerIds) AND it.status<>0
                    AND ih.status=1 AND NOT EXISTS (
                      SELECT 1 FROM scm_inv_service.lot_transaction lt
                      WHERE lt.company_id=it.company_id AND lt.inv_header_id=it.inv_header_id
                        AND (lt.inv_transaction_id=it.id OR
                             (ih.transaction LIKE 'TRANSFER%%' AND lt.inv_transaction_id IS NULL)) AND lt.status<>0)
                )
                SELECT m.*,ih.company_id,ih.code header_code,ih.transaction header_transaction,
                       CASE WHEN (ih.transaction LIKE 'GR%%' OR ih.transaction IN ('INV-GR','SR')
                                  OR ih.transaction LIKE 'ADJ-IN%%' OR ih.trans_type='ADJ-IN')
                             AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL' AND it.id IS NOT NULL
                         -- Giá phiếu theo đơn vị dòng -> giá base -> đơn vị movement; normalize chỉ chia một lần.
                         THEN COALESCE(it.total_amount/NULLIF(it.quantity,0),it.unit_cost)
                           / NULLIF(CASE WHEN LOWER(it.unit)=LOWER(item.unit) THEN 1
                                         WHEN snapshot.rate>0 THEN snapshot.rate
                                         ELSE transaction_exchange.rate END,0)
                           * CASE WHEN LOWER(m.unit)=LOWER(item.unit) THEN 1
                                  WHEN LOWER(m.unit)=LOWER(it.unit) AND snapshot.rate>0 THEN snapshot.rate
                                  WHEN direct_exchange.rate>0 THEN direct_exchange.rate
                                  WHEN reverse_exchange.rate>0 THEN 1/reverse_exchange.rate END
                         ELSE m.raw_unit_cost END unit_cost,
                       ih.trans_type header_trans_type,ih.ref_type header_ref_type,ih.trans_code,
                       ih.version header_version,
                       COALESCE(ih.trans_date,ih.create_date) trans_date,
                       ih.create_by header_create_by,ih.create_date header_create_date,
                       item.code item_code,item.name item_name,item.unit base_unit,item.serial_required,
                       it.lot_id transaction_lot_id,it.quantity transaction_quantity,it.unit transaction_unit,
                       it.version transaction_version,it.ref_id transaction_ref_id,
                       it.unit_cost transaction_unit_cost,it.total_amount transaction_total_amount,
                       CASE WHEN m.lot_transaction_id IS NULL THEN it.unit_cost ELSE source_lt.unit_cost END source_unit_cost,
                       source_lt.unit_cost_at_time source_inventory_cost,
                       it.id IS NOT NULL transaction_present,
                       it.site_id transaction_site_id,it.warehouse_id transaction_warehouse_id,
                       it.location_id transaction_location_id,
                       COALESCE(lm.code,lc.code) lot_code,lm.receiver_date,
                       CASE WHEN lm.id IS NOT NULL THEN lm.manufactured_at
                            ELSE it.manufactured_at END manufactured_at,
                       CASE WHEN lm.id IS NOT NULL THEN lm.expired_date
                            ELSE COALESCE(m.movement_expiry,it.expired_at) END expired_date,
                       COALESCE(lm.lot_catalog_id,it.selected_lot_catalog_id) lot_catalog_id,
                       COALESCE(lm.lot_binding_id,b.id) lot_binding_id,
                       CASE WHEN ih.transaction LIKE 'TRANSFER%%' THEN item.unit ELSE m.unit END normalized_unit,
                       CASE WHEN ih.transaction LIKE 'TRANSFER%%' OR LOWER(m.unit)=LOWER(item.unit) THEN 1
                            WHEN LOWER(m.unit)=LOWER(it.unit) AND snapshot.rate>0 THEN snapshot.rate
                            WHEN direct_exchange.rate>0 THEN direct_exchange.rate
                            WHEN reverse_exchange.rate>0 THEN 1/reverse_exchange.rate END unit_factor
                FROM movements m
                JOIN scm_inv_service.inv_header ih ON ih.company_id=:companyId AND ih.id=m.inv_header_id
                LEFT JOIN scm_inv_service.inv_transaction it
                  ON it.company_id=ih.company_id AND it.id=m.inv_transaction_id AND it.inv_header_id=ih.id
                LEFT JOIN scm_inv_service.lot_transaction source_lt
                  ON source_lt.company_id=ih.company_id AND source_lt.id=m.lot_transaction_id
                LEFT JOIN scm_inv_service.item item ON item.company_id=ih.company_id AND item.id=m.item_id
                LEFT JOIN inventory_unit_snapshots snapshot ON snapshot.id=it.id
                LEFT JOIN scm_inv_service.lot_master lm ON lm.company_id=ih.company_id AND lm.id=m.lot_id
                LEFT JOIN scm_inv_service.lot_catalog lc
                  ON lc.company_id=ih.company_id AND lc.id=COALESCE(lm.lot_catalog_id,it.selected_lot_catalog_id)
                LEFT JOIN scm_inv_service.lot_binding b ON b.company_id=ih.company_id AND b.lot_catalog_id=lc.id
                  AND b.item_id=m.item_id AND b.site_id=m.site_id AND b.warehouse_id=m.warehouse_id
                  AND b.location_id IS NOT DISTINCT FROM m.location_id
                LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange e
                  WHERE e.company_id=ih.company_id AND e.item_id=m.item_id AND e.status=1 AND e.rate>0
                    AND LOWER(e.from_unit)=LOWER(m.unit) AND LOWER(e.to_unit)=LOWER(item.unit)
                  ORDER BY e.modified_date DESC NULLS LAST,e.id DESC LIMIT 1) direct_exchange ON TRUE
                LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange e
                  WHERE e.company_id=ih.company_id AND e.item_id=m.item_id AND e.status=1 AND e.rate>0
                    AND LOWER(e.from_unit)=LOWER(item.unit) AND LOWER(e.to_unit)=LOWER(m.unit)
                  ORDER BY e.modified_date DESC NULLS LAST,e.id DESC LIMIT 1) reverse_exchange ON TRUE
                LEFT JOIN LATERAL (
                  SELECT CASE WHEN LOWER(e.from_unit)=LOWER(it.unit) THEN e.rate ELSE 1/e.rate END rate
                  FROM scm_inv_service.item_exchange e
                  WHERE e.company_id=ih.company_id AND e.item_id=m.item_id AND e.status=1 AND e.rate>0
                    AND (LOWER(e.from_unit)=LOWER(it.unit) AND LOWER(e.to_unit)=LOWER(item.unit)
                      OR LOWER(e.to_unit)=LOWER(it.unit) AND LOWER(e.from_unit)=LOWER(item.unit))
                  ORDER BY CASE WHEN LOWER(e.from_unit)=LOWER(it.unit) THEN 0 ELSE 1 END,
                    e.modified_date DESC NULLS LAST,e.id DESC LIMIT 1
                ) transaction_exchange ON TRUE
                WHERE COALESCE(item.stock,true)=true %s
                ORDER BY CAST(COALESCE(ih.trans_date,ih.create_date) AS date),%s,ih.id,
                         CASE WHEN LOWER(COALESCE(m.lot_ref_type,''))='source' THEN 0 ELSE 1 END,
                         m.inv_transaction_id NULLS FIRST,m.lot_transaction_id NULLS FIRST
                """.formatted(filter, movementOrder("ih.")));
    }
    */
    static String rows(String filter) {
        return InventoryUnitConversionSql.withCatalogEvidence("""
                /* inventory_document_rebuild_movements */
                WITH movements AS (
                  SELECT lt.id lot_transaction_id,lt.inv_transaction_id,lt.inv_header_id,
                         lt.lot_id,lt.item_id,lt.site_id,lt.warehouse_id,lt.location_id,lt.location_type,
                         lt.unit,lt.quantity,
                         CASE WHEN ih.transaction LIKE 'GR%%' AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL'
                                THEN COALESCE(lt.unit_cost,it.unit_cost)
                              WHEN ih.transaction LIKE 'ADJ-IN%%' OR ih.trans_type='ADJ-IN'
                                THEN COALESCE(NULLIF(lt.unit_cost,0),lt.unit_cost_at_time)
                              ELSE COALESCE(lt.unit_cost_at_time,lt.unit_cost,it.unit_cost) END raw_unit_cost,
                         lt.ref_type lot_ref_type,lt.ref_code lot_ref_code,lt.expired_date movement_expiry,
                         lt.create_date movement_create_date,lt.create_by movement_create_by,lt.version source_version
                  FROM scm_inv_service.lot_transaction lt
                  JOIN scm_inv_service.inv_header ih ON ih.company_id=lt.company_id AND ih.id=lt.inv_header_id
                  LEFT JOIN scm_inv_service.inv_transaction it
                    ON it.company_id=lt.company_id AND it.id=lt.inv_transaction_id AND it.inv_header_id=ih.id
                  WHERE lt.company_id=:companyId AND lt.inv_header_id IN (:headerIds) AND lt.status<>0
                    AND ih.status=1
                  UNION ALL
                  SELECT NULL::bigint,it.id,it.inv_header_id,it.lot_id,it.item_id,it.site_id,it.warehouse_id,
                         it.location_id,it.location_type,it.unit,it.quantity,
                         COALESCE(it.unit_cost,it.total_amount/NULLIF(it.quantity,0)),
                         NULL::varchar,NULL::varchar,it.expired_at,it.create_date,it.create_by,it.version
                  FROM scm_inv_service.inv_transaction it
                  JOIN scm_inv_service.inv_header ih ON ih.company_id=it.company_id AND ih.id=it.inv_header_id
                  WHERE it.company_id=:companyId AND it.inv_header_id IN (:headerIds) AND it.status<>0
                    AND ih.status=1 AND NOT EXISTS (
                      SELECT 1 FROM scm_inv_service.lot_transaction lt
                      WHERE lt.company_id=it.company_id AND lt.inv_header_id=it.inv_header_id
                        AND (lt.inv_transaction_id=it.id OR
                             (ih.transaction LIKE 'TRANSFER%%' AND lt.inv_transaction_id IS NULL)) AND lt.status<>0)
                )
                SELECT m.*,ih.company_id,ih.code header_code,ih.transaction header_transaction,
                       CASE WHEN (ih.transaction LIKE 'GR%%' OR ih.transaction IN ('INV-GR','SR')
                                  OR ih.transaction LIKE 'ADJ-IN%%' OR ih.trans_type='ADJ-IN')
                             AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL' AND it.id IS NOT NULL
                         -- Giá phiếu theo đơn vị dòng -> giá base -> đơn vị movement; normalize chỉ chia một lần.
                         THEN COALESCE(it.total_amount/NULLIF(it.quantity,0),it.unit_cost)
                           / NULLIF(CASE WHEN LOWER(it.unit)=LOWER(item.unit) THEN 1
                                         WHEN snapshot.rate>0 THEN snapshot.rate
                                         ELSE transaction_exchange.rate END,0)
                           * CASE WHEN LOWER(m.unit)=LOWER(item.unit) THEN 1
                                  WHEN LOWER(m.unit)=LOWER(it.unit) AND snapshot.rate>0 THEN snapshot.rate
                                  WHEN direct_exchange.rate>0 THEN direct_exchange.rate
                                  WHEN reverse_exchange.rate>0 THEN 1/reverse_exchange.rate END
                         ELSE m.raw_unit_cost END unit_cost,
                       ih.trans_type header_trans_type,ih.ref_type header_ref_type,ih.trans_code,
                       ih.version header_version,
                       COALESCE(ih.trans_date,ih.create_date) trans_date,
                       ih.create_by header_create_by,ih.create_date header_create_date,
                       item.code item_code,item.name item_name,item.unit base_unit,item.serial_required,
                       it.lot_id transaction_lot_id,it.quantity transaction_quantity,it.unit transaction_unit,
                       it.version transaction_version,it.ref_id transaction_ref_id,
                       it.unit_cost transaction_unit_cost,it.total_amount transaction_total_amount,
                       CASE WHEN m.lot_transaction_id IS NULL THEN it.unit_cost ELSE source_lt.unit_cost END source_unit_cost,
                       source_lt.unit_cost_at_time source_inventory_cost,
                       it.id IS NOT NULL transaction_present,
                       it.site_id transaction_site_id,it.warehouse_id transaction_warehouse_id,
                       it.location_id transaction_location_id,
                       COALESCE(lm.code,lc.code) lot_code,lm.receiver_date,
                       CASE WHEN lm.id IS NOT NULL THEN lm.manufactured_at
                            ELSE it.manufactured_at END manufactured_at,
                       CASE WHEN lm.id IS NOT NULL THEN lm.expired_date
                            ELSE COALESCE(m.movement_expiry,it.expired_at) END expired_date,
                       COALESCE(lm.lot_catalog_id,it.selected_lot_catalog_id) lot_catalog_id,
                       COALESCE(lm.lot_binding_id,b.id) lot_binding_id,
                       CASE WHEN ih.transaction LIKE 'TRANSFER%%' THEN item.unit ELSE m.unit END normalized_unit,
                       CASE WHEN ih.transaction LIKE 'TRANSFER%%' OR LOWER(m.unit)=LOWER(item.unit) THEN 1
                            WHEN LOWER(m.unit)=LOWER(it.unit) AND snapshot.rate>0 THEN snapshot.rate
                            WHEN direct_exchange.rate>0 THEN direct_exchange.rate
                            WHEN reverse_exchange.rate>0 THEN 1/reverse_exchange.rate END unit_factor
                FROM movements m
                JOIN scm_inv_service.inv_header ih ON ih.company_id=:companyId AND ih.id=m.inv_header_id
                LEFT JOIN scm_inv_service.inv_transaction it
                  ON it.company_id=ih.company_id AND it.id=m.inv_transaction_id AND it.inv_header_id=ih.id
                LEFT JOIN scm_inv_service.lot_transaction source_lt
                  ON source_lt.company_id=ih.company_id AND source_lt.id=m.lot_transaction_id
                LEFT JOIN md_items item ON item.company_id=ih.company_id AND item.id=m.item_id
                LEFT JOIN inventory_unit_snapshots snapshot ON snapshot.id=it.id
                LEFT JOIN scm_inv_service.lot_master lm ON lm.company_id=ih.company_id AND lm.id=m.lot_id
                LEFT JOIN scm_inv_service.lot_catalog lc
                  ON lc.company_id=ih.company_id AND lc.id=COALESCE(lm.lot_catalog_id,it.selected_lot_catalog_id)
                LEFT JOIN scm_inv_service.lot_binding b ON b.company_id=ih.company_id AND b.lot_catalog_id=lc.id
                  AND b.item_id=m.item_id AND b.site_id=m.site_id AND b.warehouse_id=m.warehouse_id
                  AND b.location_id IS NOT DISTINCT FROM m.location_id
                LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges e
                  WHERE e.company_id=ih.company_id AND e.item_id=m.item_id AND e.status=1 AND e.rate>0
                    AND LOWER(e.from_unit)=LOWER(m.unit) AND LOWER(e.to_unit)=LOWER(item.unit)
                  ORDER BY e.modified_date DESC NULLS LAST,e.id DESC LIMIT 1) direct_exchange ON TRUE
                LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges e
                  WHERE e.company_id=ih.company_id AND e.item_id=m.item_id AND e.status=1 AND e.rate>0
                    AND LOWER(e.from_unit)=LOWER(item.unit) AND LOWER(e.to_unit)=LOWER(m.unit)
                  ORDER BY e.modified_date DESC NULLS LAST,e.id DESC LIMIT 1) reverse_exchange ON TRUE
                LEFT JOIN LATERAL (
                  SELECT CASE WHEN LOWER(e.from_unit)=LOWER(it.unit) THEN e.rate ELSE 1/e.rate END rate
                  FROM md_item_exchanges e
                  WHERE e.company_id=ih.company_id AND e.item_id=m.item_id AND e.status=1 AND e.rate>0
                    AND (LOWER(e.from_unit)=LOWER(it.unit) AND LOWER(e.to_unit)=LOWER(item.unit)
                      OR LOWER(e.to_unit)=LOWER(it.unit) AND LOWER(e.from_unit)=LOWER(item.unit))
                  ORDER BY CASE WHEN LOWER(e.from_unit)=LOWER(it.unit) THEN 0 ELSE 1 END,
                    e.modified_date DESC NULLS LAST,e.id DESC LIMIT 1
                ) transaction_exchange ON TRUE
                WHERE COALESCE(item.stock,true)=true %s
                ORDER BY CAST(COALESCE(ih.trans_date,ih.create_date) AS date),%s,ih.id,
                         CASE WHEN LOWER(COALESCE(m.lot_ref_type,''))='source' THEN 0 ELSE 1 END,
                         m.inv_transaction_id NULLS FIRST,m.lot_transaction_id NULLS FIRST
                """.formatted(filter, movementOrder("ih.")));
    }
}
