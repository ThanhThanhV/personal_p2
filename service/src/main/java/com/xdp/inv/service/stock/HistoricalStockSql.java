package com.xdp.inv.service.stock;

/** Tính lượng từ chứng từ/phân bổ gốc; không dùng snapshot available lịch sử vốn có thể đã lệch. */
public final class HistoricalStockSql {
    private HistoricalStockSql() {
    }

    /** Chỉ nhận cấu hình do SDK MD trả về; không đọc bảng danh mục Inventory. */
    public static final String CATALOG_INPUT = """
            WITH md_items AS (
                SELECT *
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb)) AS i(
                    id bigint, code text, name text, unit text, stock boolean, exchanges jsonb
                )
            ), md_exchanges AS (
                SELECT i.id AS item_id, e.*
                FROM md_items i
                CROSS JOIN LATERAL jsonb_to_recordset(i.exchanges) AS e(
                    id bigint, from_unit text, to_unit text, rate numeric, status integer, modified_date timestamptz
                )
            ),
            """;

    /** Giai đoạn 2: query đọc danh mục cũ, giữ để đối chiếu quy đổi/timeline.
    static final String VALIDATE = """
            WITH requested AS (
              SELECT * FROM jsonb_to_recordset(CAST(:documents AS jsonb)) AS r(
                id bigint,code text,transaction text,trans_type text,ref_type text,trans_date timestamptz)
            ), candidate AS (
              SELECT r.*,t.id transaction_id,l.id allocation_id,l.item_id,l.site_id,l.warehouse_id,l.location_id,
                     l.lot_id,l.ref_type lot_side,l.quantity,l.unit,t.quantity line_quantity,
                     t.unit line_unit,t.base_quantity,t.base_unit,true proposed
              FROM requested r JOIN scm_inv_service.lot_transaction l
                ON l.company_id=:companyId AND l.inv_header_id=r.id AND l.status<>0
              LEFT JOIN scm_inv_service.inv_transaction t ON t.company_id=l.company_id
                AND t.id=l.inv_transaction_id AND t.inv_header_id=r.id
              UNION ALL
              SELECT r.*,t.id,NULL::bigint,t.item_id,t.site_id,t.warehouse_id,t.location_id,t.lot_id,
                     NULL::text,t.quantity,t.unit,t.quantity,t.unit,t.base_quantity,t.base_unit,true
              FROM requested r JOIN scm_inv_service.inv_transaction t
                ON t.company_id=:companyId AND t.inv_header_id=r.id AND t.status<>0
              WHERE NOT EXISTS (SELECT 1 FROM scm_inv_service.lot_transaction l
                WHERE l.company_id=t.company_id AND l.inv_header_id=t.inv_header_id AND l.status<>0
                  AND (l.inv_transaction_id=t.id OR (r.transaction='TRANSFER' AND l.inv_transaction_id IS NULL)))
            ), buckets AS (
              SELECT DISTINCT item_id,site_id,warehouse_id,location_id FROM candidate
            ), approved AS (
              SELECT h.id,h.code,h.transaction,h.trans_type,h.ref_type,h.trans_date,
                     t.id transaction_id,l.id allocation_id,l.item_id,l.site_id,l.warehouse_id,l.location_id,
                     l.lot_id,l.ref_type lot_side,l.quantity,l.unit,t.quantity line_quantity,
                     t.unit line_unit,t.base_quantity,t.base_unit,false proposed
              FROM buckets b JOIN scm_inv_service.lot_transaction l
                ON l.company_id=:companyId AND l.item_id=b.item_id AND l.site_id=b.site_id
                AND l.warehouse_id=b.warehouse_id AND l.location_id IS NOT DISTINCT FROM b.location_id AND l.status<>0
              JOIN scm_inv_service.inv_header h ON h.company_id=l.company_id AND h.id=l.inv_header_id AND h.status=1
              LEFT JOIN scm_inv_service.inv_transaction t ON t.company_id=l.company_id
                AND t.id=l.inv_transaction_id AND t.inv_header_id=h.id
              WHERE NOT EXISTS (SELECT 1 FROM requested r WHERE r.id=h.id)
                AND COALESCE(h.data::text,'') !~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"'
              UNION ALL
              SELECT h.id,h.code,h.transaction,h.trans_type,h.ref_type,h.trans_date,
                     t.id,NULL::bigint,t.item_id,t.site_id,t.warehouse_id,t.location_id,t.lot_id,
                     NULL::text,t.quantity,t.unit,t.quantity,t.unit,t.base_quantity,t.base_unit,false
              FROM buckets b JOIN scm_inv_service.inv_transaction t
                ON t.company_id=:companyId AND t.item_id=b.item_id AND t.site_id=b.site_id
                AND t.warehouse_id=b.warehouse_id AND t.location_id IS NOT DISTINCT FROM b.location_id AND t.status<>0
              JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id AND h.status=1
              WHERE NOT EXISTS (SELECT 1 FROM requested r WHERE r.id=h.id)
                AND COALESCE(h.data::text,'') !~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"'
                AND NOT EXISTS (SELECT 1 FROM scm_inv_service.lot_transaction l
                  WHERE l.company_id=t.company_id AND l.inv_header_id=t.inv_header_id AND l.status<>0
                    AND (l.inv_transaction_id=t.id OR (h.transaction='TRANSFER' AND l.inv_transaction_id IS NULL)))
            ), raw AS (
              SELECT * FROM candidate UNION ALL SELECT * FROM approved
            ), exchanges AS (
              SELECT DISTINCT ON (e.item_id,LOWER(e.from_unit),LOWER(e.to_unit))
                     e.item_id,LOWER(e.from_unit) from_unit,LOWER(e.to_unit) to_unit,e.rate
              FROM scm_inv_service.item_exchange e
              WHERE e.company_id=:companyId AND e.status=1 AND e.rate>0
                AND e.item_id IN (SELECT item_id FROM buckets)
              ORDER BY e.item_id,LOWER(e.from_unit),LOWER(e.to_unit),e.modified_date DESC NULLS LAST,e.id DESC
            ), movements AS (
              SELECT r.*,i.code item_code,i.name item_name,i.unit stock_unit,
                     CASE WHEN LOWER(r.unit)=LOWER(i.unit) THEN r.quantity
                          WHEN LOWER(r.unit)=LOWER(r.line_unit) AND LOWER(r.base_unit)=LOWER(i.unit)
                            AND r.base_quantity>0 AND r.line_quantity>0
                            THEN r.quantity*r.base_quantity/r.line_quantity
                          WHEN direct.rate>0 THEN r.quantity*direct.rate
                          WHEN reverse.rate>0 THEN r.quantity/reverse.rate END base_amount,
                     (CASE WHEN r.transaction='TRANSFER' THEN
                             CASE LOWER(r.lot_side) WHEN 'source' THEN -1 WHEN 'target' THEN 1 ELSE 0 END
                           WHEN r.transaction LIKE 'ADJ-IN%' OR r.trans_type='ADJ-IN' THEN 1
                           WHEN r.transaction LIKE 'ADJ-OUT%' OR r.trans_type IN ('ADJ-OUT','GI-RET','INV-GI','SI')
                             OR r.transaction LIKE 'GI%' OR r.transaction IN ('INV-GI','SI') THEN -1
                           WHEN r.transaction LIKE 'GR%' OR r.transaction IN ('INV-GR','SR')
                             OR r.trans_type IN ('INV-GR','SR') THEN 1 ELSE 0 END)
                       * CASE WHEN r.ref_type='DOCUMENT-CANCEL' THEN -1 ELSE 1 END direction,
                     r.trans_date movement_time
              FROM raw r JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=r.item_id
              LEFT JOIN exchanges direct ON direct.item_id=r.item_id
                AND direct.from_unit=LOWER(r.unit) AND direct.to_unit=LOWER(i.unit)
              LEFT JOIN exchanges reverse ON reverse.item_id=r.item_id
                AND reverse.from_unit=LOWER(i.unit) AND reverse.to_unit=LOWER(r.unit)
              WHERE COALESCE(i.stock,true)
            ), dimensions AS (
              SELECT m.*,k.kind,CASE WHEN k.kind='LOT' THEN m.lot_id ELSE 0 END stock_lot_id,
                     CASE WHEN m.transaction='TRANSFER' THEN 1 WHEN m.direction>0 THEN 0 ELSE 2 END priority
              FROM movements m CROSS JOIN (VALUES ('WAREHOUSE'),('LOT')) k(kind)
              WHERE m.direction<>0 AND (k.kind='WAREHOUSE' OR m.lot_id>0)
            ), scope AS (
              SELECT kind,item_id,site_id,warehouse_id,location_id,stock_lot_id,
                     MIN(movement_time) from_time,STRING_AGG(DISTINCT code,', ') requested_codes
              FROM dimensions WHERE proposed AND direction<0
              GROUP BY kind,item_id,site_id,warehouse_id,location_id,stock_lot_id
            ), relevant AS (
              SELECT d.*,s.from_time,s.requested_codes FROM dimensions d JOIN scope s
                ON s.kind=d.kind AND s.item_id=d.item_id AND s.site_id=d.site_id
                AND s.warehouse_id=d.warehouse_id AND s.location_id IS NOT DISTINCT FROM d.location_id
                AND s.stock_lot_id=d.stock_lot_id
            ), events AS (
              SELECT kind,item_id,site_id,warehouse_id,location_id,stock_lot_id,movement_time,priority,id,code,
                     MIN(trans_date) trans_date,MIN(from_time) from_time,MIN(requested_codes) requested_codes,
                     MIN(item_code) item_code,MIN(item_name) item_name,MIN(stock_unit) stock_unit,
                     SUM(base_amount*direction) delta,BOOL_OR(proposed) proposed
              FROM relevant GROUP BY kind,item_id,site_id,warehouse_id,location_id,stock_lot_id,
                                     movement_time,priority,id,code
            ), balances AS (
              SELECT e.*,SUM(delta) OVER (PARTITION BY kind,item_id,site_id,warehouse_id,location_id,stock_lot_id
                ORDER BY movement_time,priority,id ROWS UNBOUNDED PRECEDING) balance_after FROM events e
            ), failures AS (
              SELECT 'QUANTITY' reason,b.kind,b.item_id,b.site_id,b.warehouse_id,b.location_id,b.stock_lot_id,
                     b.code,b.trans_date,b.item_code,b.item_name,b.stock_unit,b.requested_codes,
                     b.delta,b.balance_after-b.delta balance_before,b.balance_after,b.id header_id,b.priority event_priority
              FROM balances b WHERE b.movement_time>=b.from_time AND b.balance_after<0
              UNION ALL
              SELECT 'SOURCE',r.kind,r.item_id,r.site_id,r.warehouse_id,r.location_id,r.stock_lot_id,
                     r.code,r.trans_date,r.item_code,r.item_name,r.stock_unit,r.requested_codes,
                     NULL::numeric,NULL::numeric,NULL::numeric,r.id,r.priority
              FROM relevant r WHERE r.base_amount IS NULL OR r.base_amount<0 OR r.trans_date IS NULL
              UNION ALL
              SELECT 'LOT','LOT',m.item_id,m.site_id,m.warehouse_id,m.location_id,m.lot_id,
                     m.code,m.trans_date,m.item_code,m.item_name,m.stock_unit,m.code,
                     NULL::numeric,NULL::numeric,NULL::numeric,m.id,
                     CASE WHEN m.transaction='TRANSFER' THEN 1 WHEN m.direction>0 THEN 0 ELSE 2 END
              FROM movements m WHERE m.proposed AND m.direction<0 AND COALESCE(m.lot_id,0)<=0
            ), first_failure AS (
              SELECT * FROM failures
              ORDER BY CASE reason WHEN 'SOURCE' THEN 0 WHEN 'LOT' THEN 1 ELSE 2 END,
                       trans_date,CASE kind WHEN 'WAREHOUSE' THEN 0 ELSE 1 END,code,item_code,stock_lot_id LIMIT 1
            )
            SELECT f.*,s.code site_code,w.code warehouse_code,p.code location_code,l.code lot_code,
                   prior.receipts::text receipts_before,prior.receipt_count,prior.increase_total,
                   prior.decrease_total,prior.decrease_count,
                   later.receipts::text receipts_after,later.receipt_count later_receipt_count,
                   current_stock.on_hand current_on_hand
            FROM first_failure f LEFT JOIN scm_inv_service.site s ON s.company_id=:companyId AND s.id=f.site_id
            LEFT JOIN scm_inv_service.warehouse w ON w.company_id=:companyId AND w.id=f.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location p ON p.company_id=:companyId AND p.id=f.location_id
            LEFT JOIN scm_inv_service.lot_master l ON l.company_id=:companyId AND l.id=f.stock_lot_id
            LEFT JOIN LATERAL (
              -- Tổng vật lý tại địa chỉ hiển thị (có vị trí thì lọc đúng vị trí); không quyết định tồn lịch sử.
              SELECT CASE WHEN COUNT(*)=COUNT(q.quantity) THEN COALESCE(SUM(q.quantity),0) END on_hand
              FROM (
                SELECT CASE WHEN LOWER(m.unit)=LOWER(f.stock_unit) THEN m.on_hand
                            WHEN direct.rate>0 THEN m.on_hand*direct.rate
                            WHEN reverse.rate>0 THEN m.on_hand/reverse.rate END quantity
                FROM scm_inv_service.item_warehouse m
                LEFT JOIN exchanges direct ON direct.item_id=m.item_id
                  AND direct.from_unit=LOWER(m.unit) AND direct.to_unit=LOWER(f.stock_unit)
                LEFT JOIN exchanges reverse ON reverse.item_id=m.item_id
                  AND reverse.from_unit=LOWER(f.stock_unit) AND reverse.to_unit=LOWER(m.unit)
                WHERE m.company_id=:companyId AND m.item_id=f.item_id AND m.site_id=f.site_id
                  AND m.warehouse_id=f.warehouse_id AND m.status=1
                  AND (NULLIF(BTRIM(p.code),'') IS NULL OR m.location_id=f.location_id)
              ) q
            ) current_stock ON TRUE
            LEFT JOIN LATERAL (
              SELECT jsonb_agg(jsonb_build_object('code',r.code,'trans_date',r.trans_date,'quantity',r.delta)
                       ORDER BY r.movement_time DESC,r.priority DESC,r.id DESC)
                       FILTER (WHERE r.delta>0 AND r.ordinal<=3) receipts,
                     COUNT(*) FILTER (WHERE r.delta>0) receipt_count,
                     COALESCE(SUM(r.delta) FILTER (WHERE r.delta>0),0) increase_total,
                     -COALESCE(SUM(r.delta) FILTER (WHERE r.delta<0),0) decrease_total,
                     COUNT(*) FILTER (WHERE r.delta<0) decrease_count
              FROM (
                SELECT e.*,ROW_NUMBER() OVER (PARTITION BY e.delta>0
                  ORDER BY e.movement_time DESC,e.priority DESC,e.id DESC) ordinal
                FROM events e WHERE f.reason='QUANTITY' AND e.kind=f.kind AND e.item_id=f.item_id
                  AND e.site_id=f.site_id AND e.warehouse_id=f.warehouse_id
                  AND e.location_id IS NOT DISTINCT FROM f.location_id AND e.stock_lot_id=f.stock_lot_id
                  AND (e.movement_time,e.priority,e.id)<(f.trans_date,f.event_priority,f.header_id)
              ) r
            ) prior ON TRUE
            LEFT JOIN LATERAL (
              SELECT jsonb_agg(jsonb_build_object('code',r.code,'trans_date',r.trans_date,'quantity',r.delta)
                       ORDER BY r.movement_time,r.priority,r.id) FILTER (WHERE r.ordinal<=3) receipts,
                     COUNT(*) receipt_count
              FROM (
                SELECT e.*,ROW_NUMBER() OVER (ORDER BY e.movement_time,e.priority,e.id) ordinal
                FROM events e WHERE f.reason='QUANTITY' AND e.kind=f.kind AND e.item_id=f.item_id
                  AND e.site_id=f.site_id AND e.warehouse_id=f.warehouse_id
                  AND e.location_id IS NOT DISTINCT FROM f.location_id AND e.stock_lot_id=f.stock_lot_id
                  AND NOT e.proposed AND e.delta>0 AND e.movement_time>f.trans_date
              ) r
            ) later ON TRUE
            """;
    */

    static final String ITEM_IDS = """
            WITH requested_items AS (
                SELECT CAST(value ->> 'id' AS bigint) AS id
                FROM jsonb_array_elements(CAST(:documents AS jsonb))
            )
            SELECT t.item_id
            FROM scm_inv_service.inv_transaction t
            JOIN requested_items r ON r.id = t.inv_header_id
            WHERE t.company_id = :companyId AND t.status <> 0 AND t.item_id IS NOT NULL
            UNION
            SELECT l.item_id
            FROM scm_inv_service.lot_transaction l
            JOIN requested_items r ON r.id = l.inv_header_id
            WHERE l.company_id = :companyId AND l.status <> 0 AND l.item_id IS NOT NULL
            """;

    static final String VALIDATE = CATALOG_INPUT + """
            requested AS (
              SELECT * FROM jsonb_to_recordset(CAST(:documents AS jsonb)) AS r(
                id bigint,code text,transaction text,trans_type text,ref_type text,trans_date timestamptz)
            ), candidate AS (
              SELECT r.*,t.id transaction_id,l.id allocation_id,l.item_id,l.site_id,l.warehouse_id,l.location_id,
                     l.lot_id,l.ref_type lot_side,l.quantity,l.unit,t.quantity line_quantity,
                     t.unit line_unit,t.base_quantity,t.base_unit,true proposed
              FROM requested r JOIN scm_inv_service.lot_transaction l
                ON l.company_id=:companyId AND l.inv_header_id=r.id AND l.status<>0
              LEFT JOIN scm_inv_service.inv_transaction t ON t.company_id=l.company_id
                AND t.id=l.inv_transaction_id AND t.inv_header_id=r.id
              UNION ALL
              SELECT r.*,t.id,NULL::bigint,t.item_id,t.site_id,t.warehouse_id,t.location_id,t.lot_id,
                     NULL::text,t.quantity,t.unit,t.quantity,t.unit,t.base_quantity,t.base_unit,true
              FROM requested r JOIN scm_inv_service.inv_transaction t
                ON t.company_id=:companyId AND t.inv_header_id=r.id AND t.status<>0
              WHERE NOT EXISTS (SELECT 1 FROM scm_inv_service.lot_transaction l
                WHERE l.company_id=t.company_id AND l.inv_header_id=t.inv_header_id AND l.status<>0
                  AND (l.inv_transaction_id=t.id OR (r.transaction='TRANSFER' AND l.inv_transaction_id IS NULL)))
            ), buckets AS (
              SELECT DISTINCT item_id,site_id,warehouse_id,location_id FROM candidate
            ), approved AS (
              SELECT h.id,h.code,h.transaction,h.trans_type,h.ref_type,h.trans_date,
                     t.id transaction_id,l.id allocation_id,l.item_id,l.site_id,l.warehouse_id,l.location_id,
                     l.lot_id,l.ref_type lot_side,l.quantity,l.unit,t.quantity line_quantity,
                     t.unit line_unit,t.base_quantity,t.base_unit,false proposed
              FROM buckets b JOIN scm_inv_service.lot_transaction l
                ON l.company_id=:companyId AND l.item_id=b.item_id AND l.site_id=b.site_id
                AND l.warehouse_id=b.warehouse_id AND l.location_id IS NOT DISTINCT FROM b.location_id AND l.status<>0
              JOIN scm_inv_service.inv_header h ON h.company_id=l.company_id AND h.id=l.inv_header_id AND h.status=1
              LEFT JOIN scm_inv_service.inv_transaction t ON t.company_id=l.company_id
                AND t.id=l.inv_transaction_id AND t.inv_header_id=h.id
              WHERE NOT EXISTS (SELECT 1 FROM requested r WHERE r.id=h.id)
                AND COALESCE(h.data::text,'') !~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"'
              UNION ALL
              SELECT h.id,h.code,h.transaction,h.trans_type,h.ref_type,h.trans_date,
                     t.id,NULL::bigint,t.item_id,t.site_id,t.warehouse_id,t.location_id,t.lot_id,
                     NULL::text,t.quantity,t.unit,t.quantity,t.unit,t.base_quantity,t.base_unit,false
              FROM buckets b JOIN scm_inv_service.inv_transaction t
                ON t.company_id=:companyId AND t.item_id=b.item_id AND t.site_id=b.site_id
                AND t.warehouse_id=b.warehouse_id AND t.location_id IS NOT DISTINCT FROM b.location_id AND t.status<>0
              JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id AND h.status=1
              WHERE NOT EXISTS (SELECT 1 FROM requested r WHERE r.id=h.id)
                AND COALESCE(h.data::text,'') !~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"'
                AND NOT EXISTS (SELECT 1 FROM scm_inv_service.lot_transaction l
                  WHERE l.company_id=t.company_id AND l.inv_header_id=t.inv_header_id AND l.status<>0
                    AND (l.inv_transaction_id=t.id OR (h.transaction='TRANSFER' AND l.inv_transaction_id IS NULL)))
            ), raw AS (
              SELECT * FROM candidate UNION ALL SELECT * FROM approved
            ), exchanges AS (
              SELECT DISTINCT ON (e.item_id,LOWER(e.from_unit),LOWER(e.to_unit))
                     e.item_id,LOWER(e.from_unit) from_unit,LOWER(e.to_unit) to_unit,e.rate
              FROM md_exchanges e
              WHERE e.status=1 AND e.rate>0
                AND e.item_id IN (SELECT item_id FROM buckets)
              ORDER BY e.item_id,LOWER(e.from_unit),LOWER(e.to_unit),e.modified_date DESC NULLS LAST,e.id DESC
            ), movements AS (
              SELECT r.*,i.code item_code,i.name item_name,i.unit stock_unit,
                     CASE WHEN LOWER(r.unit)=LOWER(i.unit) THEN r.quantity
                          WHEN LOWER(r.unit)=LOWER(r.line_unit) AND LOWER(r.base_unit)=LOWER(i.unit)
                            AND r.base_quantity>0 AND r.line_quantity>0
                            THEN r.quantity*r.base_quantity/r.line_quantity
                          WHEN direct.rate>0 THEN r.quantity*direct.rate
                          WHEN reverse.rate>0 THEN r.quantity/reverse.rate END base_amount,
                     (CASE WHEN r.transaction='TRANSFER' THEN
                             CASE LOWER(r.lot_side) WHEN 'source' THEN -1 WHEN 'target' THEN 1 ELSE 0 END
                           WHEN r.transaction LIKE 'ADJ-IN%' OR r.trans_type='ADJ-IN' THEN 1
                           WHEN r.transaction LIKE 'ADJ-OUT%' OR r.trans_type IN ('ADJ-OUT','GI-RET','INV-GI','SI')
                             OR r.transaction LIKE 'GI%' OR r.transaction IN ('INV-GI','SI') THEN -1
                           WHEN r.transaction LIKE 'GR%' OR r.transaction IN ('INV-GR','SR')
                             OR r.trans_type IN ('INV-GR','SR') THEN 1 ELSE 0 END)
                       * CASE WHEN r.ref_type='DOCUMENT-CANCEL' THEN -1 ELSE 1 END direction,
                     r.trans_date movement_time
              FROM raw r LEFT JOIN md_items i ON i.id=r.item_id
              LEFT JOIN exchanges direct ON direct.item_id=r.item_id
                AND direct.from_unit=LOWER(r.unit) AND direct.to_unit=LOWER(i.unit)
              LEFT JOIN exchanges reverse ON reverse.item_id=r.item_id
                AND reverse.from_unit=LOWER(i.unit) AND reverse.to_unit=LOWER(r.unit)
              WHERE COALESCE(i.stock,true)
            ), dimensions AS (
              SELECT m.*,k.kind,CASE WHEN k.kind='LOT' THEN m.lot_id ELSE 0 END stock_lot_id,
                     CASE WHEN m.transaction='TRANSFER' THEN 1 WHEN m.direction>0 THEN 0 ELSE 2 END priority
              FROM movements m CROSS JOIN (VALUES ('WAREHOUSE'),('LOT')) k(kind)
              WHERE m.direction<>0 AND (k.kind='WAREHOUSE' OR m.lot_id>0)
            ), scope AS (
              SELECT kind,item_id,site_id,warehouse_id,location_id,stock_lot_id,
                     MIN(movement_time) from_time,STRING_AGG(DISTINCT code,', ') requested_codes
              FROM dimensions WHERE proposed AND direction<0
              GROUP BY kind,item_id,site_id,warehouse_id,location_id,stock_lot_id
            ), relevant AS (
              SELECT d.*,s.from_time,s.requested_codes FROM dimensions d JOIN scope s
                ON s.kind=d.kind AND s.item_id=d.item_id AND s.site_id=d.site_id
                AND s.warehouse_id=d.warehouse_id AND s.location_id IS NOT DISTINCT FROM d.location_id
                AND s.stock_lot_id=d.stock_lot_id
            ), events AS (
              SELECT kind,item_id,site_id,warehouse_id,location_id,stock_lot_id,movement_time,priority,id,code,
                     MIN(trans_date) trans_date,MIN(from_time) from_time,MIN(requested_codes) requested_codes,
                     MIN(item_code) item_code,MIN(item_name) item_name,MIN(stock_unit) stock_unit,
                     SUM(base_amount*direction) delta,BOOL_OR(proposed) proposed
              FROM relevant GROUP BY kind,item_id,site_id,warehouse_id,location_id,stock_lot_id,
                                     movement_time,priority,id,code
            ), balances AS (
              SELECT e.*,SUM(delta) OVER (PARTITION BY kind,item_id,site_id,warehouse_id,location_id,stock_lot_id
                ORDER BY movement_time,priority,id ROWS UNBOUNDED PRECEDING) balance_after FROM events e
            ), failures AS (
              SELECT 'QUANTITY' reason,b.kind,b.item_id,b.site_id,b.warehouse_id,b.location_id,b.stock_lot_id,
                     b.code,b.trans_date,b.item_code,b.item_name,b.stock_unit,b.requested_codes,
                     b.delta,b.balance_after-b.delta balance_before,b.balance_after,b.id header_id,b.priority event_priority
              FROM balances b WHERE b.movement_time>=b.from_time AND b.balance_after<0
              UNION ALL
              SELECT 'SOURCE',r.kind,r.item_id,r.site_id,r.warehouse_id,r.location_id,r.stock_lot_id,
                     r.code,r.trans_date,r.item_code,r.item_name,r.stock_unit,r.requested_codes,
                     NULL::numeric,NULL::numeric,NULL::numeric,r.id,r.priority
              FROM relevant r WHERE r.base_amount IS NULL OR r.base_amount<0 OR r.trans_date IS NULL
              UNION ALL
              SELECT 'LOT','LOT',m.item_id,m.site_id,m.warehouse_id,m.location_id,m.lot_id,
                     m.code,m.trans_date,m.item_code,m.item_name,m.stock_unit,m.code,
                     NULL::numeric,NULL::numeric,NULL::numeric,m.id,
                     CASE WHEN m.transaction='TRANSFER' THEN 1 WHEN m.direction>0 THEN 0 ELSE 2 END
              FROM movements m WHERE m.proposed AND m.direction<0 AND COALESCE(m.lot_id,0)<=0
            ), first_failure AS (
              SELECT * FROM failures
              ORDER BY CASE reason WHEN 'SOURCE' THEN 0 WHEN 'LOT' THEN 1 ELSE 2 END,
                       trans_date,CASE kind WHEN 'WAREHOUSE' THEN 0 ELSE 1 END,code,item_code,stock_lot_id LIMIT 1
            )
            SELECT f.*,l.code lot_code,
                   prior.receipts::text receipts_before,prior.receipt_count,prior.increase_total,
                   prior.decrease_total,prior.decrease_count,
                   later.receipts::text receipts_after,later.receipt_count later_receipt_count,
                   current_stock.on_hand current_on_hand
            FROM first_failure f
            LEFT JOIN scm_inv_service.lot_master l ON l.company_id=:companyId AND l.id=f.stock_lot_id
            LEFT JOIN LATERAL (
              -- Tổng vật lý tại địa chỉ hiển thị (có vị trí thì lọc đúng vị trí); không quyết định tồn lịch sử.
              SELECT CASE WHEN COUNT(*)=COUNT(q.quantity) THEN COALESCE(SUM(q.quantity),0) END on_hand
              FROM (
                SELECT CASE WHEN LOWER(m.unit)=LOWER(f.stock_unit) THEN m.on_hand
                            WHEN direct.rate>0 THEN m.on_hand*direct.rate
                            WHEN reverse.rate>0 THEN m.on_hand/reverse.rate END quantity
                FROM scm_inv_service.item_warehouse m
                LEFT JOIN exchanges direct ON direct.item_id=m.item_id
                  AND direct.from_unit=LOWER(m.unit) AND direct.to_unit=LOWER(f.stock_unit)
                LEFT JOIN exchanges reverse ON reverse.item_id=m.item_id
                  AND reverse.from_unit=LOWER(f.stock_unit) AND reverse.to_unit=LOWER(m.unit)
                WHERE m.company_id=:companyId AND m.item_id=f.item_id AND m.site_id=f.site_id
                  AND m.warehouse_id=f.warehouse_id AND m.status=1
                  AND (COALESCE(f.location_id,0)<=0 OR m.location_id=f.location_id)
              ) q
            ) current_stock ON TRUE
            LEFT JOIN LATERAL (
              SELECT jsonb_agg(jsonb_build_object('code',r.code,'trans_date',r.trans_date,'quantity',r.delta)
                       ORDER BY r.movement_time DESC,r.priority DESC,r.id DESC)
                       FILTER (WHERE r.delta>0 AND r.ordinal<=3) receipts,
                     COUNT(*) FILTER (WHERE r.delta>0) receipt_count,
                     COALESCE(SUM(r.delta) FILTER (WHERE r.delta>0),0) increase_total,
                     -COALESCE(SUM(r.delta) FILTER (WHERE r.delta<0),0) decrease_total,
                     COUNT(*) FILTER (WHERE r.delta<0) decrease_count
              FROM (
                SELECT e.*,ROW_NUMBER() OVER (PARTITION BY e.delta>0
                  ORDER BY e.movement_time DESC,e.priority DESC,e.id DESC) ordinal
                FROM events e WHERE f.reason='QUANTITY' AND e.kind=f.kind AND e.item_id=f.item_id
                  AND e.site_id=f.site_id AND e.warehouse_id=f.warehouse_id
                  AND e.location_id IS NOT DISTINCT FROM f.location_id AND e.stock_lot_id=f.stock_lot_id
                  AND (e.movement_time,e.priority,e.id)<(f.trans_date,f.event_priority,f.header_id)
              ) r
            ) prior ON TRUE
            LEFT JOIN LATERAL (
              SELECT jsonb_agg(jsonb_build_object('code',r.code,'trans_date',r.trans_date,'quantity',r.delta)
                       ORDER BY r.movement_time,r.priority,r.id) FILTER (WHERE r.ordinal<=3) receipts,
                     COUNT(*) receipt_count
              FROM (
                SELECT e.*,ROW_NUMBER() OVER (ORDER BY e.movement_time,e.priority,e.id) ordinal
                FROM events e WHERE f.reason='QUANTITY' AND e.kind=f.kind AND e.item_id=f.item_id
                  AND e.site_id=f.site_id AND e.warehouse_id=f.warehouse_id
                  AND e.location_id IS NOT DISTINCT FROM f.location_id AND e.stock_lot_id=f.stock_lot_id
                  AND NOT e.proposed AND e.delta>0 AND e.movement_time>f.trans_date
              ) r
            ) later ON TRUE
            """;
}
