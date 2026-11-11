/** Giai đoạn 2: SQL danh mục cũ, giữ để đối chiếu lineage và snapshot tiền.
-- Mã nghiệp vụ bind từ ApplicationConstants ở PurchaseMovementRepository; không khai báo lại trong SQL.
-- API SUPPORT Kho: chỉ trả dữ liệu thô và danh tính nguồn. PO sở hữu tính tiền/dấu/group.
-- Giữ tên nội bộ report_transaction; tên wire "transaction" chỉ alias có quote ở SELECT cuối.
-- PostgreSQL bản cũ không chấp nhận keyword transaction làm alias trần khi thiếu AS.
-- Ngày lọc document_date; lineage dùng trans_date và chỉ đi ngược tới các liên kết đã có lúc phát sinh.
-- RECURSIVE UNION khử trùng (lot/cutoff), dừng cả chu trình hỏng mà không giới hạn ngầm số tầng.
-- Không ép MATERIALIZED/NOT MATERIALIZED trên mọi CTE. PostgreSQL tự tái dùng CTE nhiều tham chiếu
-- và có thể inline lineage_edges dùng một lần để tối ưu join. Chỉ ép sau EXPLAIN trên dữ liệu đại diện.
WITH RECURSIVE headers AS (
    SELECT h.*, CASE WHEN h.transaction = :legacyTransferType THEN :transferType ELSE h.transaction END report_transaction,
           NULLIF(NULLIF(h.data, '')::jsonb ->> 'erpGLCode', '') gl_document_code
    FROM {schema}.inv_header h
    WHERE h.company_id = :companyId AND h.status = 1
      AND h.document_date >= :fromDate AND h.document_date <= :toDate
      AND (CASE WHEN h.transaction = :legacyTransferType THEN :transferType ELSE h.transaction END) IN (:transactions)
      AND (h.transaction IN (:increaseType, :decreaseType, :transferType, :legacyTransferType) OR h.trans_type = :purchaseReceiptType)
), lines AS (
    SELECT h.id header_id, h.document_date, h.trans_date, h.code document_code,
           COALESCE(NULLIF(h.document_no, ''), h.code) reference_document,
           h.report_transaction, h.currency, h.ref_type header_ref_type, h.gl_document_code,
           t.id transaction_id, COALESCE(l.id, t.id) movement_id, t.item_id,
           COALESCE(l.lot_id, t.lot_id) lot_id, t.ref_header_code, t.ref_id,
           COALESCE(l.quantity, t.quantity, 0) quantity,
           CASE WHEN l.id IS NOT NULL THEN COALESCE(NULLIF(l.unit, ''), NULLIF(t.base_unit, ''), t.unit) ELSE t.unit END unit,
           CASE WHEN l.id IS NULL THEN t.unit_cost ELSE COALESCE(l.unit_cost, CASE WHEN l.unit = t.unit THEN t.unit_cost END) END unit_cost,
           t.total_amount transaction_amount, COALESCE(l.warehouse_id, t.warehouse_id) warehouse_id,
           NULL::text movement_direction, NULL::text pair_code, i.code item_code, i.name item_name
    FROM headers h
    JOIN {schema}.inv_transaction t ON t.company_id = :companyId AND t.inv_header_id = h.id AND t.status = 1
    JOIN {schema}.item i ON i.company_id = :companyId AND i.id = t.item_id
    LEFT JOIN {schema}.lot_transaction l ON l.company_id = :companyId AND l.inv_transaction_id = t.id AND l.status IN (1, 5)
    WHERE h.report_transaction <> :transferType
      AND (l.id IS NOT NULL OR NOT EXISTS (SELECT 1 FROM {schema}.lot_transaction inactive
          WHERE inactive.company_id = :companyId AND inactive.inv_transaction_id = t.id))
      AND (:allItems OR i.code = ANY(CAST(:itemCodes AS text[])))
      AND (:itemKeyword = '' OR STRPOS(LOWER(CONCAT_WS(' ', i.code, i.name)), LOWER(:itemKeyword)) > 0)

    UNION ALL

    -- V2 và legacy đều lấy hai vế lot_transaction; không đòi luôn có inv_transaction ở dữ liệu cũ.
    -- Snapshot tiền lặp một lần cho MỖI VẾ; PO phân bổ riêng SOURCE/TARGET để không chia đôi tiền.
    SELECT h.id, h.document_date, h.trans_date, h.code,
           COALESCE(NULLIF(h.document_no, ''), h.code), h.report_transaction, h.currency, h.ref_type, h.gl_document_code,
           COALESCE(t.id, l.id), l.id, l.item_id, l.lot_id, NULL::text, NULL::bigint,
           ABS(COALESCE(l.quantity, 0)), COALESCE(NULLIF(l.unit, ''), t.base_unit, t.unit),
           l.unit_cost, t.total_amount, l.warehouse_id, UPPER(l.ref_type), l.ref_code, i.code, i.name
    FROM headers h
    JOIN {schema}.lot_transaction l ON l.company_id = :companyId AND l.inv_header_id = h.id AND l.status IN (1, 5)
        AND LOWER(l.ref_type) IN (:sourceDirection, :targetDirection)
    JOIN {schema}.item i ON i.company_id = :companyId AND i.id = l.item_id
    LEFT JOIN {schema}.inv_transaction t ON t.company_id = :companyId AND t.id = l.inv_transaction_id AND t.inv_header_id = h.id
    WHERE h.report_transaction = :transferType
      AND (:allItems OR i.code = ANY(CAST(:itemCodes AS text[])))
      AND (:itemKeyword = '' OR STRPOS(LOWER(CONCAT_WS(' ', i.code, i.name)), LOWER(:itemKeyword)) > 0)
), history_events AS (
    -- MERGE buildHistory có thể giữ trans_date của phiếu nhập gốc, không phải lúc gộp.
    -- Tách/gộp là thao tác lô trực tiếp: create_date mới là thời điểm quan hệ xuất hiện.
    SELECT history.lot_id, history.parent_id, history.parent_type, history.item_id, history.source_his_ids,
           CASE WHEN history.action IN (:splitAction, :mergeAction) THEN COALESCE(history.create_date, history.trans_date)
                ELSE history.trans_date END event_time
    FROM {schema}.lot_history history
    WHERE history.company_id = :companyId AND history.status = 1 AND history.command = :increaseCommand
      AND history.action IN (:transferAction, :legacyTransferType, :splitAction, :mergeAction)
), lineage_edges AS (
    -- Transfer: phải cùng tenant/header/ref_code/item. Không ghép theo riêng item hay thời gian gần nhau.
    SELECT target.lot_id child_lot_id, source.lot_id parent_lot_id, source.item_id, h.trans_date event_time
    FROM {schema}.inv_header h
    JOIN {schema}.lot_transaction source ON source.company_id = :companyId AND source.inv_header_id = h.id
        AND source.status IN (1, 5) AND LOWER(source.ref_type) = :sourceDirection AND NULLIF(source.ref_code, '') IS NOT NULL
    JOIN {schema}.lot_transaction target ON target.company_id = :companyId AND target.inv_header_id = h.id
        AND target.status IN (1, 5) AND LOWER(target.ref_type) = :targetDirection
        AND target.ref_code = source.ref_code AND target.item_id = source.item_id
    WHERE h.company_id = :companyId AND h.status = 1 AND h.transaction IN (:transferType, :legacyTransferType)
      AND source.lot_id <> target.lot_id AND h.trans_date <= (SELECT MAX(trans_date) FROM headers)

    UNION

    -- History parent có ở transfer/tách lô; parent của vế giảm thường là chính nó và bị bỏ.
    SELECT history.lot_id, history.parent_id, history.item_id, history.event_time
    FROM history_events history
    JOIN {schema}.lot_master parent ON parent.company_id = :companyId AND parent.id = history.parent_id
        AND parent.item_id = history.item_id
    WHERE history.parent_type IN ('LotMaster', 'LotMasterDTO') AND history.lot_id <> history.parent_id
      AND history.event_time <= (SELECT MAX(trans_date) FROM headers)

    UNION

    -- Gộp nhiều lô lưu source_his_ids; phải giữ mọi nguồn để không tự gán lô trộn cho một supplier.
    SELECT child.lot_id, parent.lot_id, child.item_id, child.event_time
    FROM history_events child
    CROSS JOIN LATERAL UNNEST(child.source_his_ids) source_id
    JOIN {schema}.lot_history parent ON parent.company_id = :companyId AND parent.id = source_id
        AND parent.item_id = child.item_id AND parent.command = :decreaseCommand AND parent.status = 1
    WHERE child.lot_id <> parent.lot_id AND child.event_time <= (SELECT MAX(trans_date) FROM headers)
), ancestry(seed_lot_id, item_id, as_of, lot_id, cutoff) AS (
    SELECT DISTINCT lot_id, item_id, trans_date, lot_id, trans_date FROM lines
    WHERE report_transaction <> :receiptType AND lot_id IS NOT NULL
    UNION
    SELECT a.seed_lot_id, a.item_id, a.as_of, edge.parent_lot_id, LEAST(a.cutoff, edge.event_time)
    FROM ancestry a JOIN lineage_edges edge
        ON edge.child_lot_id = a.lot_id AND edge.item_id = a.item_id AND edge.event_time <= a.cutoff
), receipt_edges AS (
    SELECT a.*, allocation.inv_transaction_id receipt_id FROM ancestry a
    JOIN {schema}.lot_transaction allocation ON allocation.company_id = :companyId AND allocation.lot_id = a.lot_id
        AND allocation.item_id = a.item_id AND allocation.status IN (1, 5)
    UNION
    SELECT a.*, receipt.id FROM ancestry a
    JOIN {schema}.inv_transaction receipt ON receipt.company_id = :companyId AND receipt.lot_id = a.lot_id AND receipt.item_id = a.item_id
    WHERE NOT EXISTS (SELECT 1 FROM {schema}.lot_transaction allocation
        WHERE allocation.company_id = :companyId AND allocation.inv_transaction_id = receipt.id)
    UNION
    -- Lô tách/điều chuyển có thể còn snapshot dòng nhập gốc trên master, không sinh receipt mới.
    SELECT a.*, lot.inv_transaction_id FROM ancestry a
    JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = a.lot_id AND lot.item_id = a.item_id
), receipt_origins AS (
    SELECT DISTINCT edge.seed_lot_id, edge.item_id, edge.as_of,
           CASE WHEN h.trans_type = :purchaseReceiptType THEN t.ref_header_code END gr_code,
           CASE WHEN h.trans_type = :purchaseReceiptType THEN t.ref_id END gr_id,
           h.trans_type = :purchaseReceiptType purchase_source,
           CASE WHEN h.trans_type = :purchaseReceiptType AND t.ref_id IS NOT NULL AND NULLIF(t.ref_header_code, '') IS NOT NULL
                THEN t.ref_header_code || ':' || t.ref_id::text ELSE 'INV:' || t.id::text END source_key
    FROM receipt_edges edge
    JOIN {schema}.inv_transaction t ON t.company_id = :companyId AND t.id = edge.receipt_id AND t.item_id = edge.item_id AND t.status = 1
    JOIN {schema}.inv_header h ON h.company_id = :companyId AND h.id = t.inv_header_id AND h.status = 1
        AND h.transaction = :receiptType AND COALESCE(h.ref_type, '') <> :cancelReferenceType AND h.trans_date <= edge.cutoff
), lot_sources AS (
    SELECT seed_lot_id, item_id, as_of, COUNT(DISTINCT source_key) source_count,
           MIN(gr_code) gr_code, MIN(gr_id) gr_id, COUNT(*) FILTER (WHERE purchase_source) purchase_sources
    FROM receipt_origins GROUP BY seed_lot_id, item_id, as_of
), linked AS (
    SELECT line.*,
           CASE WHEN line.report_transaction = :receiptType THEN CASE WHEN line.header_ref_type = :cancelReferenceType
                THEN CASE WHEN original_header.id IS NOT NULL THEN original.ref_header_code END ELSE line.ref_header_code END
                ELSE source.gr_code END source_gr_code,
           CASE WHEN line.report_transaction = :receiptType THEN CASE WHEN line.header_ref_type = :cancelReferenceType
                THEN CASE WHEN original_header.id IS NOT NULL THEN original.ref_id END ELSE line.ref_id END
                ELSE source.gr_id END source_gr_transaction_id,
           CASE WHEN line.report_transaction = :receiptType THEN 1 WHEN source.purchase_sources > 0 THEN source.source_count ELSE 0 END source_count,
           (line.report_transaction = :receiptType OR source.purchase_sources > 0) purchase_candidate
    FROM lines line
    LEFT JOIN lot_sources source ON source.seed_lot_id = line.lot_id AND source.item_id = line.item_id AND source.as_of = line.trans_date
    LEFT JOIN {schema}.inv_transaction original ON original.company_id = :companyId AND original.id = line.ref_id
        AND original.item_id = line.item_id AND line.header_ref_type = :cancelReferenceType
    LEFT JOIN {schema}.inv_header original_header ON original_header.company_id = :companyId AND original_header.id = original.inv_header_id
        AND original_header.code = line.ref_header_code AND original_header.trans_type = :purchaseReceiptType
), eligible AS (
    SELECT DISTINCT header_id, transaction_id FROM linked WHERE purchase_candidate
), serial_positions AS (
    -- Serial transfer giữ cả lot_id xuất và to_lot_id nhập trên cùng chứng từ.
    SELECT st.header_id, st.transaction_id, st.lot_id, st.serial_id
    FROM {schema}.serial_transaction st
    WHERE st.company_id = :companyId AND st.state = :activeSerialState
      AND EXISTS (SELECT 1 FROM eligible e WHERE e.header_id = st.header_id)
    UNION
    SELECT st.header_id, st.transaction_id, st.to_lot_id, st.serial_id
    FROM {schema}.serial_transaction st
    WHERE st.company_id = :companyId AND st.state = :activeSerialState AND st.to_lot_id IS NOT NULL
      AND EXISTS (SELECT 1 FROM headers h WHERE h.id = st.header_id AND h.report_transaction = :transferType)
), serial_details AS (
    -- Chuẩn hóa khóa gom trước khi aggregate: hai vế transfer có thể khác transaction ID.
    -- Không lặp CASE chứa bind trong GROUP BY vì mỗi placeholder có số thứ tự riêng khi prepare SQL.
    SELECT st.header_id,
           CASE WHEN h.report_transaction = :transferType THEN NULL::bigint ELSE st.transaction_id END transaction_id,
           st.lot_id,
           COALESCE(NULLIF(s.supplier_serial_code, ''), s.serial_code) serial_number
    FROM serial_positions st
    JOIN {schema}.serial s ON s.company_id = :companyId AND s.id = st.serial_id
    JOIN headers h ON h.id = st.header_id
), serials AS (
    SELECT header_id, transaction_id, lot_id,
           STRING_AGG(DISTINCT serial_number, ', ' ORDER BY serial_number) serial_numbers
    FROM serial_details
    GROUP BY header_id, transaction_id, lot_id
), pair_locations AS (
    SELECT l.inv_header_id header_id, l.item_id, l.ref_code, UPPER(l.ref_type) direction,
           CASE WHEN COUNT(DISTINCT l.warehouse_id) = 1 THEN MIN(l.warehouse_id) END warehouse_id
    FROM {schema}.lot_transaction l
    WHERE l.company_id = :companyId AND l.status IN (1, 5) AND NULLIF(l.ref_code, '') IS NOT NULL
      AND EXISTS (SELECT 1 FROM headers h WHERE h.id = l.inv_header_id AND h.report_transaction = :transferType)
    GROUP BY l.inv_header_id, l.item_id, l.ref_code, UPPER(l.ref_type)
)
SELECT line.transaction_id, line.movement_id, line.document_date, line.document_code, line.reference_document,
       line.report_transaction AS "transaction", COALESCE(line.header_ref_type = :cancelReferenceType, FALSE) reversal,
       line.source_gr_code, line.source_gr_transaction_id, line.source_count, line.item_code, line.item_name,
       lot.code lot_code, serials.serial_numbers, line.unit, line.quantity, line.unit_cost, line.transaction_amount, line.currency,
       line.gl_document_code, line.movement_direction, warehouse.code warehouse_code, warehouse.name warehouse_name,
       related.code related_warehouse_code, related.name related_warehouse_name
FROM linked line JOIN eligible e ON e.header_id = line.header_id AND e.transaction_id = line.transaction_id
LEFT JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = line.lot_id
LEFT JOIN serials ON serials.header_id = line.header_id
    AND serials.transaction_id IS NOT DISTINCT FROM CASE WHEN line.report_transaction = :transferType THEN NULL::bigint ELSE line.transaction_id END
    AND serials.lot_id IS NOT DISTINCT FROM line.lot_id
LEFT JOIN {schema}.warehouse warehouse ON warehouse.company_id = :companyId AND warehouse.id = line.warehouse_id
LEFT JOIN pair_locations opposite ON opposite.header_id = line.header_id AND opposite.item_id = line.item_id
    AND opposite.ref_code = line.pair_code AND opposite.direction = CASE WHEN line.movement_direction = UPPER(:sourceDirection) THEN UPPER(:targetDirection) ELSE UPPER(:sourceDirection) END
LEFT JOIN {schema}.warehouse related ON related.company_id = :companyId AND related.id = opposite.warehouse_id
ORDER BY line.document_date DESC, line.document_code DESC, line.transaction_id, line.movement_id
LIMIT :limit

*/

-- Mã nghiệp vụ bind từ ApplicationConstants ở PurchaseMovementRepository; không khai báo lại trong SQL.
-- API SUPPORT Kho: chỉ trả dữ liệu thô và danh tính nguồn. PO sở hữu tính tiền/dấu/group.
-- Giữ tên nội bộ report_transaction; tên wire "transaction" chỉ alias có quote ở SELECT cuối.
-- PostgreSQL bản cũ không chấp nhận keyword transaction làm alias trần khi thiếu AS.
-- Ngày lọc document_date; lineage dùng trans_date và chỉ đi ngược tới các liên kết đã có lúc phát sinh.
-- RECURSIVE UNION khử trùng (lot/cutoff), dừng cả chu trình hỏng mà không giới hạn ngầm số tầng.
-- Không ép MATERIALIZED/NOT MATERIALIZED trên mọi CTE. PostgreSQL tự tái dùng CTE nhiều tham chiếu
-- và có thể inline lineage_edges dùng một lần để tối ưu join. Chỉ ép sau EXPLAIN trên dữ liệu đại diện.
WITH RECURSIVE headers AS (
    SELECT h.*, CASE WHEN h.transaction = :legacyTransferType THEN :transferType ELSE h.transaction END report_transaction,
           NULLIF(NULLIF(h.data, '')::jsonb ->> 'erpGLCode', '') gl_document_code
    FROM {schema}.inv_header h
    WHERE h.company_id = :companyId AND h.status = 1
      AND h.document_date >= :fromDate AND h.document_date <= :toDate
      AND (CASE WHEN h.transaction = :legacyTransferType THEN :transferType ELSE h.transaction END) IN (:transactions)
      AND (h.transaction IN (:increaseType, :decreaseType, :transferType, :legacyTransferType) OR h.trans_type = :purchaseReceiptType)
), lines AS (
    SELECT h.id header_id, h.document_date, h.trans_date, h.code document_code,
           COALESCE(NULLIF(h.document_no, ''), h.code) reference_document,
           h.report_transaction, h.currency, h.ref_type header_ref_type, h.gl_document_code,
           t.id transaction_id, COALESCE(l.id, t.id) movement_id, t.item_id,
           COALESCE(l.lot_id, t.lot_id) lot_id, t.ref_header_code, t.ref_id,
           COALESCE(l.quantity, t.quantity, 0) quantity,
           CASE WHEN l.id IS NOT NULL THEN COALESCE(NULLIF(l.unit, ''), NULLIF(t.base_unit, ''), t.unit) ELSE t.unit END unit,
           CASE WHEN l.id IS NULL THEN t.unit_cost ELSE COALESCE(l.unit_cost, CASE WHEN l.unit = t.unit THEN t.unit_cost END) END unit_cost,
           t.total_amount transaction_amount, COALESCE(l.warehouse_id, t.warehouse_id) warehouse_id,
           NULL::text movement_direction, NULL::text pair_code
    FROM headers h
    JOIN {schema}.inv_transaction t ON t.company_id = :companyId AND t.inv_header_id = h.id AND t.status = 1
    LEFT JOIN {schema}.lot_transaction l ON l.company_id = :companyId AND l.inv_transaction_id = t.id AND l.status IN (1, 5)
    WHERE h.report_transaction <> :transferType
      AND (l.id IS NOT NULL OR NOT EXISTS (SELECT 1 FROM {schema}.lot_transaction inactive
          WHERE inactive.company_id = :companyId AND inactive.inv_transaction_id = t.id))
      AND (:allItems OR t.item_id = ANY(CAST(:itemIds AS bigint[])))

    UNION ALL

    -- V2 và legacy đều lấy hai vế lot_transaction; không đòi luôn có inv_transaction ở dữ liệu cũ.
    -- Snapshot tiền lặp một lần cho MỖI VẾ; PO phân bổ riêng SOURCE/TARGET để không chia đôi tiền.
    SELECT h.id, h.document_date, h.trans_date, h.code,
           COALESCE(NULLIF(h.document_no, ''), h.code), h.report_transaction, h.currency, h.ref_type, h.gl_document_code,
           COALESCE(t.id, l.id), l.id, l.item_id, l.lot_id, NULL::text, NULL::bigint,
           ABS(COALESCE(l.quantity, 0)), COALESCE(NULLIF(l.unit, ''), t.base_unit, t.unit),
           l.unit_cost, t.total_amount, l.warehouse_id, UPPER(l.ref_type), l.ref_code
    FROM headers h
    JOIN {schema}.lot_transaction l ON l.company_id = :companyId AND l.inv_header_id = h.id AND l.status IN (1, 5)
        AND LOWER(l.ref_type) IN (:sourceDirection, :targetDirection)
    LEFT JOIN {schema}.inv_transaction t ON t.company_id = :companyId AND t.id = l.inv_transaction_id AND t.inv_header_id = h.id
    WHERE h.report_transaction = :transferType
      AND (:allItems OR l.item_id = ANY(CAST(:itemIds AS bigint[])))
), history_events AS (
    -- MERGE buildHistory có thể giữ trans_date của phiếu nhập gốc, không phải lúc gộp.
    -- Tách/gộp là thao tác lô trực tiếp: create_date mới là thời điểm quan hệ xuất hiện.
    SELECT history.lot_id, history.parent_id, history.parent_type, history.item_id, history.source_his_ids,
           CASE WHEN history.action IN (:splitAction, :mergeAction) THEN COALESCE(history.create_date, history.trans_date)
                ELSE history.trans_date END event_time
    FROM {schema}.lot_history history
    WHERE history.company_id = :companyId AND history.status = 1 AND history.command = :increaseCommand
      AND history.action IN (:transferAction, :legacyTransferType, :splitAction, :mergeAction)
), lineage_edges AS (
    -- Transfer: phải cùng tenant/header/ref_code/item. Không ghép theo riêng item hay thời gian gần nhau.
    SELECT target.lot_id child_lot_id, source.lot_id parent_lot_id, source.item_id, h.trans_date event_time
    FROM {schema}.inv_header h
    JOIN {schema}.lot_transaction source ON source.company_id = :companyId AND source.inv_header_id = h.id
        AND source.status IN (1, 5) AND LOWER(source.ref_type) = :sourceDirection AND NULLIF(source.ref_code, '') IS NOT NULL
    JOIN {schema}.lot_transaction target ON target.company_id = :companyId AND target.inv_header_id = h.id
        AND target.status IN (1, 5) AND LOWER(target.ref_type) = :targetDirection
        AND target.ref_code = source.ref_code AND target.item_id = source.item_id
    WHERE h.company_id = :companyId AND h.status = 1 AND h.transaction IN (:transferType, :legacyTransferType)
      AND source.lot_id <> target.lot_id AND h.trans_date <= (SELECT MAX(trans_date) FROM headers)

    UNION

    -- History parent có ở transfer/tách lô; parent của vế giảm thường là chính nó và bị bỏ.
    SELECT history.lot_id, history.parent_id, history.item_id, history.event_time
    FROM history_events history
    JOIN {schema}.lot_master parent ON parent.company_id = :companyId AND parent.id = history.parent_id
        AND parent.item_id = history.item_id
    WHERE history.parent_type IN ('LotMaster', 'LotMasterDTO') AND history.lot_id <> history.parent_id
      AND history.event_time <= (SELECT MAX(trans_date) FROM headers)

    UNION

    -- Gộp nhiều lô lưu source_his_ids; phải giữ mọi nguồn để không tự gán lô trộn cho một supplier.
    SELECT child.lot_id, parent.lot_id, child.item_id, child.event_time
    FROM history_events child
    CROSS JOIN LATERAL UNNEST(child.source_his_ids) source_id
    JOIN {schema}.lot_history parent ON parent.company_id = :companyId AND parent.id = source_id
        AND parent.item_id = child.item_id AND parent.command = :decreaseCommand AND parent.status = 1
    WHERE child.lot_id <> parent.lot_id AND child.event_time <= (SELECT MAX(trans_date) FROM headers)
), ancestry(seed_lot_id, item_id, as_of, lot_id, cutoff) AS (
    SELECT DISTINCT lot_id, item_id, trans_date, lot_id, trans_date FROM lines
    WHERE report_transaction <> :receiptType AND lot_id IS NOT NULL
    UNION
    SELECT a.seed_lot_id, a.item_id, a.as_of, edge.parent_lot_id, LEAST(a.cutoff, edge.event_time)
    FROM ancestry a JOIN lineage_edges edge
        ON edge.child_lot_id = a.lot_id AND edge.item_id = a.item_id AND edge.event_time <= a.cutoff
), receipt_edges AS (
    SELECT a.*, allocation.inv_transaction_id receipt_id FROM ancestry a
    JOIN {schema}.lot_transaction allocation ON allocation.company_id = :companyId AND allocation.lot_id = a.lot_id
        AND allocation.item_id = a.item_id AND allocation.status IN (1, 5)
    UNION
    SELECT a.*, receipt.id FROM ancestry a
    JOIN {schema}.inv_transaction receipt ON receipt.company_id = :companyId AND receipt.lot_id = a.lot_id AND receipt.item_id = a.item_id
    WHERE NOT EXISTS (SELECT 1 FROM {schema}.lot_transaction allocation
        WHERE allocation.company_id = :companyId AND allocation.inv_transaction_id = receipt.id)
    UNION
    -- Lô tách/điều chuyển có thể còn snapshot dòng nhập gốc trên master, không sinh receipt mới.
    SELECT a.*, lot.inv_transaction_id FROM ancestry a
    JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = a.lot_id AND lot.item_id = a.item_id
), receipt_origins AS (
    SELECT DISTINCT edge.seed_lot_id, edge.item_id, edge.as_of,
           CASE WHEN h.trans_type = :purchaseReceiptType THEN t.ref_header_code END gr_code,
           CASE WHEN h.trans_type = :purchaseReceiptType THEN t.ref_id END gr_id,
           h.trans_type = :purchaseReceiptType purchase_source,
           CASE WHEN h.trans_type = :purchaseReceiptType AND t.ref_id IS NOT NULL AND NULLIF(t.ref_header_code, '') IS NOT NULL
                THEN t.ref_header_code || ':' || t.ref_id::text ELSE 'INV:' || t.id::text END source_key
    FROM receipt_edges edge
    JOIN {schema}.inv_transaction t ON t.company_id = :companyId AND t.id = edge.receipt_id AND t.item_id = edge.item_id AND t.status = 1
    JOIN {schema}.inv_header h ON h.company_id = :companyId AND h.id = t.inv_header_id AND h.status = 1
        AND h.transaction = :receiptType AND COALESCE(h.ref_type, '') <> :cancelReferenceType AND h.trans_date <= edge.cutoff
), lot_sources AS (
    SELECT seed_lot_id, item_id, as_of, COUNT(DISTINCT source_key) source_count,
           MIN(gr_code) gr_code, MIN(gr_id) gr_id, COUNT(*) FILTER (WHERE purchase_source) purchase_sources
    FROM receipt_origins GROUP BY seed_lot_id, item_id, as_of
), linked AS (
    SELECT line.*,
           CASE WHEN line.report_transaction = :receiptType THEN CASE WHEN line.header_ref_type = :cancelReferenceType
                THEN CASE WHEN original_header.id IS NOT NULL THEN original.ref_header_code END ELSE line.ref_header_code END
                ELSE source.gr_code END source_gr_code,
           CASE WHEN line.report_transaction = :receiptType THEN CASE WHEN line.header_ref_type = :cancelReferenceType
                THEN CASE WHEN original_header.id IS NOT NULL THEN original.ref_id END ELSE line.ref_id END
                ELSE source.gr_id END source_gr_transaction_id,
           CASE WHEN line.report_transaction = :receiptType THEN 1 WHEN source.purchase_sources > 0 THEN source.source_count ELSE 0 END source_count,
           (line.report_transaction = :receiptType OR source.purchase_sources > 0) purchase_candidate
    FROM lines line
    LEFT JOIN lot_sources source ON source.seed_lot_id = line.lot_id AND source.item_id = line.item_id AND source.as_of = line.trans_date
    LEFT JOIN {schema}.inv_transaction original ON original.company_id = :companyId AND original.id = line.ref_id
        AND original.item_id = line.item_id AND line.header_ref_type = :cancelReferenceType
    LEFT JOIN {schema}.inv_header original_header ON original_header.company_id = :companyId AND original_header.id = original.inv_header_id
        AND original_header.code = line.ref_header_code AND original_header.trans_type = :purchaseReceiptType
), eligible AS (
    SELECT DISTINCT header_id, transaction_id FROM linked WHERE purchase_candidate
), serial_positions AS (
    -- Serial transfer giữ cả lot_id xuất và to_lot_id nhập trên cùng chứng từ.
    SELECT st.header_id, st.transaction_id, st.lot_id, st.serial_id
    FROM {schema}.serial_transaction st
    WHERE st.company_id = :companyId AND st.state = :activeSerialState
      AND EXISTS (SELECT 1 FROM eligible e WHERE e.header_id = st.header_id)
    UNION
    SELECT st.header_id, st.transaction_id, st.to_lot_id, st.serial_id
    FROM {schema}.serial_transaction st
    WHERE st.company_id = :companyId AND st.state = :activeSerialState AND st.to_lot_id IS NOT NULL
      AND EXISTS (SELECT 1 FROM headers h WHERE h.id = st.header_id AND h.report_transaction = :transferType)
), serial_details AS (
    -- Chuẩn hóa khóa gom trước khi aggregate: hai vế transfer có thể khác transaction ID.
    -- Không lặp CASE chứa bind trong GROUP BY vì mỗi placeholder có số thứ tự riêng khi prepare SQL.
    SELECT st.header_id,
           CASE WHEN h.report_transaction = :transferType THEN NULL::bigint ELSE st.transaction_id END transaction_id,
           st.lot_id,
           COALESCE(NULLIF(s.supplier_serial_code, ''), s.serial_code) serial_number
    FROM serial_positions st
    JOIN {schema}.serial s ON s.company_id = :companyId AND s.id = st.serial_id
    JOIN headers h ON h.id = st.header_id
), serials AS (
    SELECT header_id, transaction_id, lot_id,
           STRING_AGG(DISTINCT serial_number, ', ' ORDER BY serial_number) serial_numbers
    FROM serial_details
    GROUP BY header_id, transaction_id, lot_id
), pair_locations AS (
    SELECT l.inv_header_id header_id, l.item_id, l.ref_code, UPPER(l.ref_type) direction,
           CASE WHEN COUNT(DISTINCT l.warehouse_id) = 1 THEN MIN(l.warehouse_id) END warehouse_id
    FROM {schema}.lot_transaction l
    WHERE l.company_id = :companyId AND l.status IN (1, 5) AND NULLIF(l.ref_code, '') IS NOT NULL
      AND EXISTS (SELECT 1 FROM headers h WHERE h.id = l.inv_header_id AND h.report_transaction = :transferType)
    GROUP BY l.inv_header_id, l.item_id, l.ref_code, UPPER(l.ref_type)
)
SELECT line.transaction_id, line.movement_id, line.document_date, line.document_code, line.reference_document,
       line.report_transaction AS "transaction", COALESCE(line.header_ref_type = :cancelReferenceType, FALSE) reversal,
       line.source_gr_code, line.source_gr_transaction_id, line.source_count, line.item_id,
       lot.code lot_code, serials.serial_numbers, line.unit, line.quantity, line.unit_cost, line.transaction_amount, line.currency,
       line.gl_document_code, line.movement_direction, line.warehouse_id, opposite.warehouse_id related_warehouse_id
FROM linked line JOIN eligible e ON e.header_id = line.header_id AND e.transaction_id = line.transaction_id
LEFT JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = line.lot_id
LEFT JOIN serials ON serials.header_id = line.header_id
    AND serials.transaction_id IS NOT DISTINCT FROM CASE WHEN line.report_transaction = :transferType THEN NULL::bigint ELSE line.transaction_id END
    AND serials.lot_id IS NOT DISTINCT FROM line.lot_id
LEFT JOIN pair_locations opposite ON opposite.header_id = line.header_id AND opposite.item_id = line.item_id
    AND opposite.ref_code = line.pair_code AND opposite.direction = CASE WHEN line.movement_direction = UPPER(:sourceDirection) THEN UPPER(:targetDirection) ELSE UPPER(:sourceDirection) END
ORDER BY line.document_date DESC, line.document_code DESC, line.transaction_id, line.movement_id
LIMIT :limit
