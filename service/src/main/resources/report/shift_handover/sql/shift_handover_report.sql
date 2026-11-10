/** Giai đoạn 2: SQL cũ đọc danh mục Kho, giữ để đối chiếu.
-- BÀN GIAO CA V2: danh sách biến động, kế thừa cột người tạo và vị trí của bản cũ.
-- Ca = fromDate <= thời điểm < toDate. Hai ca 06–14 và 14–22 không lấy trùng giao dịch lúc 14:00.
-- Không phải tồn đầu/cuối ca và không phải số liệu PICKING/PUT_AWAY chưa ghi sổ.
-- companyId luôn ràng buộc nguồn và danh mục. GR/GI/ADJ từ transaction; chuyển kho từ lô;
-- tách/gộp từ lot_history. Chỉ phiếu approved và nguồn active/posted; không đọc draft.
-- Canceled đánh dấu gốc đã hủy; gốc vẫn thuộc ca đã phát sinh, phiếu DOCUMENT-CANCEL đảo tác động
-- ở ca của phiếu đảo. Không xóa phiếu gốc khỏi ca cũ chỉ vì bị hủy ở ca sau.
-- Giữ unit của nguồn để không gán 2 THUNG thành 2 CAI. Không tự đổi lượng/giá theo Item hiện tại.
-- NULL là thiếu giá trị, 0 là giá trị đã có; COALESCE bỏ NULL chứ không bỏ 0.
-- Giá/tiền khác nhau: 3 cái × giá xuất 120 đồng/cái = -360 đồng; giá gốc 100 → -300 đồng định giá;
-- chênh = -360 - (-300) = -60 đồng. Chênh đã nằm trong tiền chứng từ, không cộng thêm lần nữa.
-- ADJ 5 cái/70 đồng chia lô 2 và 3 → 28/42 đồng, không ghi 70 cho cả hai thành 140.
-- ADJ chỉ tiền 15 đồng, hai lô lượng 0 → 15/0 đồng theo ID lô movement tăng dần, tổng đúng 15.
-- Chỉ có lot inactive thì không dựng dòng transaction fallback giả. Không join inv_audit qua header.
-- Tách/gộp dùng create_date history (thời điểm thực hiện), fallback trans_date nếu dữ liệu cũ thiếu.
-- MERGE buildHistory có thể giữ trans_date của phiếu nhập cũ; lấy ngày đó sẽ xếp nhầm ca.
-- Ví dụ nhập lô 01/10, gộp lúc 07/10 08:00 → thuộc ca 07/10, không thuộc ca nhập 01/10.
-- Bước đọc: headers → transaction_parts/values + transfer + split/merge → movements → detailed.
-- Sau đó LEFT JOIN mã/tên → filtered → totals + paged. Tổng giữ cả khi trang vượt kết quả.
-- CELL và ROW cùng cấp ô/hàng vị trí; trả cellCode/cellName, giữ rowCode/rowName tương thích.
-- ref_header_code giữ mã phiếu nguồn từng dòng (ví dụ AUDIT), không dùng mã phiếu kho thay thế.
-- Java bổ sung tên user/unit, cây Zone/Rack/Cell, làm tròn theo công ty; không tính lại giá hiện tại.
-- Duyệt cha theo ID, cùng công ty và kho. UNION loại cặp trùng nên cây có chu trình vẫn dừng.
-- Ví dụ hàng R1 nằm trong kệ K1/khu Z1: chọn Z1 hoặc K1 vẫn lấy giao dịch ở R1.
WITH RECURSIVE location_ancestors(location_id, ancestor_id, warehouse_id) AS (
    SELECT id, id, warehouse_id FROM {schema}.warehouse_location WHERE company_id = :companyId
    UNION
    SELECT a.location_id, parent.id, a.warehouse_id
    FROM location_ancestors a
    JOIN {schema}.warehouse_location node ON node.id = a.ancestor_id
        AND node.company_id = :companyId AND node.warehouse_id = a.warehouse_id
    JOIN {schema}.warehouse_location parent ON parent.id = node.parent_id
        AND parent.company_id = :companyId AND parent.warehouse_id = a.warehouse_id
),
location_levels AS (
    SELECT a.location_id,
        MIN(CASE WHEN LOWER(TRIM(n.type)) = 'zone' THEN n.id END) zone_id,
        MIN(CASE WHEN LOWER(TRIM(n.type)) = 'rack' THEN n.id END) rack_id,
        MIN(CASE WHEN LOWER(TRIM(n.type)) IN ('row', 'cell', 'bin') THEN n.id END) row_id
    FROM location_ancestors a
    JOIN {schema}.warehouse_location n ON n.id = a.ancestor_id
        AND n.company_id = :companyId AND n.warehouse_id = a.warehouse_id
    GROUP BY a.location_id
),
headers AS (
    SELECT h.*
    FROM {schema}.inv_header h
    WHERE h.company_id = :companyId AND h.status = 1
        AND ((h.trans_date >= :fromDate AND h.trans_date < :toDate)
            OR EXISTS (
                SELECT 1 FROM {schema}.lot_history lh
                WHERE lh.company_id = h.company_id AND lh.inv_header_id = h.id AND lh.status = 1
                    AND lh.action IN ('SPLIT', 'MERGE')
                    AND COALESCE(lh.create_date, lh.trans_date) >= :fromDate
                    AND COALESCE(lh.create_date, lh.trans_date) < :toDate))
),
-- Mỗi lot_transaction là một phần giao dịch; không JOIN tất cả history của cùng hàng làm nhân dòng.
-- GR gốc có history GR vẫn được giữ dù lô tách/gộp ở ca sau.
-- Header GR clone chỉ có SPLIT/MERGE không được tính thành nhập mới thêm lần nữa.
transaction_parts AS (
    SELECT h.id header_id, it.id inv_transaction_id, COALESCE(lt.id, it.id) movement_id,
        'TRANSACTION' movement_source, h.code transaction_code, h.document_no document_number,
        h.trans_date trans_date, h.transaction,
        CASE WHEN h.transaction = 'GR' THEN 'Nhập hàng' WHEN h.transaction = 'GI' THEN 'Xuất hàng'
            WHEN h.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END transaction_type,
        CASE WHEN h.transaction IN ('GR', 'ADJ-IN') THEN 1 ELSE -1 END
            * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END movement_sign,
        it.item_id, COALESCE(lt.site_id, it.site_id) site_id,
        COALESCE(lt.warehouse_id, it.warehouse_id) warehouse_id,
        CASE WHEN lt.id IS NOT NULL THEN lt.location_id ELSE it.location_id END location_id,
        COALESCE(lt.lot_id, it.lot_id) lot_id,
        UPPER(COALESCE(NULLIF(TRIM(lt.unit), ''), NULLIF(TRIM(it.unit), ''), NULLIF(TRIM(i.unit), ''))) unit,
        COALESCE(lt.quantity, it.quantity, 0) q, COALESCE(lt.unit_cost, it.unit_cost, 0) AS source_unit_cost,
        COALESCE(lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0) original_cost,
        COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost, 0) standard_cost,
        COALESCE(it.pricing_method, i.pricing_method) pricing_method,
        it.total_amount stored_amount,
        lt.id lot_transaction_id, h.create_by, COALESCE(it.description, h.description) description,
        COALESCE(h.canceled, FALSE) canceled, COALESCE(h.ref_type, '') = 'DOCUMENT-CANCEL' cancellation_document,
        CASE WHEN h.transaction IN ('ADJ-IN', 'ADJ-OUT') THEN h.type END adjustment_type,
        COALESCE(it.ref_type, h.ref_type) ref_type, COALESCE(it.ref_code, h.ref_code) ref_code,
        COALESCE(it.ref_header_code, CASE WHEN h.ref_type = 'AUDIT' THEN h.ref_code END) ref_header_code,
        it.ref_id, it.prd_ord_id, it.prd_ord_code
    FROM headers h
    JOIN {schema}.inv_transaction it ON it.company_id = h.company_id AND it.inv_header_id = h.id AND it.status = 1
    LEFT JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = it.item_id
    LEFT JOIN {schema}.lot_transaction lt
        ON lt.company_id = h.company_id AND lt.inv_header_id = h.id AND lt.inv_transaction_id = it.id
        AND lt.status IN (1, 5)
    WHERE h.transaction IN ('GR', 'GI', 'ADJ-IN', 'ADJ-OUT')
        AND h.trans_date >= :fromDate AND h.trans_date < :toDate
        AND (lt.id IS NOT NULL OR NOT EXISTS (
            SELECT 1 FROM {schema}.lot_transaction any_lot
            WHERE any_lot.company_id = h.company_id AND any_lot.inv_header_id = h.id
                AND any_lot.inv_transaction_id = it.id))
        AND NOT (h.transaction = 'GR' AND NOT EXISTS (
            SELECT 1 FROM {schema}.lot_history receipt
            WHERE receipt.company_id = h.company_id AND receipt.inv_header_id = h.id AND receipt.status = 1
                AND receipt.action = 'GR' AND receipt.inv_transaction_id = it.id) AND EXISTS (
            SELECT 1 FROM {schema}.lot_history special
            WHERE special.company_id = h.company_id AND special.inv_header_id = h.id AND special.status = 1
                AND special.action IN ('SPLIT', 'MERGE')
                AND (special.inv_transaction_id = it.id OR special.inv_transaction_id IS NULL)))
),
-- Phân bổ trước filter kho/lô: lấy riêng lô 2 cái vẫn nhận 28, không đổi thành cả 70 đồng.
-- Không có tiền transaction thì dùng q×cost. GI đã phân lô dùng giá xuất của từng lô.
allocated AS (
    SELECT p.*,
        CASE WHEN stored_amount IS NULL THEN q * source_unit_cost
            WHEN transaction = 'GI' AND lot_transaction_id IS NOT NULL
                AND SUM(q) OVER (PARTITION BY inv_transaction_id) <> 0 THEN q * source_unit_cost
            WHEN SUM(q) OVER (PARTITION BY inv_transaction_id) = 0
                THEN CASE WHEN ROW_NUMBER() OVER (PARTITION BY inv_transaction_id ORDER BY movement_id) = 1
                    THEN stored_amount ELSE 0 END
            ELSE stored_amount * q / NULLIF(SUM(q) OVER (PARTITION BY inv_transaction_id), 0)
        END part_amount
    FROM transaction_parts p
),
-- Định giá: NO_COST=0; xuất STANDARD lấy snapshot chuẩn, xuất MANUAL lấy giá gốc lúc xuất.
-- GR/ADJ nhánh thường giữ tiền phân bổ; không tự định giá bằng WAC hiện tại rồi làm đổi ca cũ.
transaction_values AS (
    SELECT a.*,
        CASE WHEN pricing_method = 'NO_COST' THEN 0
            WHEN pricing_method = 'STANDARD_COST' THEN q * standard_cost
            WHEN pricing_method = 'MANUAL_SPECIFIC_COST' AND lot_transaction_id IS NOT NULL
                AND transaction IN ('GI', 'ADJ-OUT') THEN q * original_cost
            ELSE part_amount END part_inventory_amount
    FROM allocated a
),
-- UNION ALL giữ đủ movement giống số lượng/giá. Chuyển kho SOURCE âm, TARGET dương,
-- DOCUMENT-CANCEL đảo cả hai phía; toàn cặp 4 cái×10 đồng/cái → -4/-40 và +4/+40, ròng 0.
movements AS (
    SELECT movement_id, movement_source, header_id, inv_transaction_id, transaction_code, document_number,
        trans_date, transaction, transaction_type, movement_sign,
        item_id, site_id, warehouse_id, location_id, lot_id, unit,
        movement_sign * q quantity, movement_sign * part_amount amount,
        movement_sign * part_inventory_amount inventory_amount,
        create_by, description, canceled, cancellation_document, adjustment_type,
        ref_type, ref_code, ref_header_code, ref_id, prd_ord_id, prd_ord_code,
        lot_transaction_id, CAST(NULL AS bigint) lot_history_id,
        CASE WHEN lot_transaction_id IS NOT NULL THEN CONCAT('LOT_TRANSACTION:', lot_transaction_id)
            ELSE CONCAT('INV_TRANSACTION:', inv_transaction_id) END row_key
    FROM transaction_values
    UNION ALL
    SELECT lt.id, 'TRANSFER', h.id, it.id, h.code, h.document_no, h.trans_date, h.transaction,
        CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ' ELSE 'Điều chuyển đến' END,
        (CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -1 ELSE 1 END * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END), lt.item_id, lt.site_id, lt.warehouse_id, lt.location_id, lt.lot_id, UPPER(NULLIF(TRIM(lt.unit), '')),
        (CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -1 ELSE 1 END * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END) * COALESCE(lt.quantity, 0),
        (CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -1 ELSE 1 END * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END) * COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0),
        (CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -1 ELSE 1 END * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END) * COALESCE(lt.quantity, 0) * CASE
            WHEN COALESCE(it.pricing_method, i.pricing_method) = 'NO_COST' THEN 0
            WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost, 0)
            ELSE COALESCE(lt.unit_cost_at_time, lt.unit_cost, 0) END,
        h.create_by, COALESCE(lt.reason, it.description, h.description), COALESCE(h.canceled, FALSE),
        COALESCE(h.ref_type, '') = 'DOCUMENT-CANCEL', NULL,
        COALESCE(it.ref_type, h.ref_type), COALESCE(it.ref_code, h.ref_code), it.ref_header_code,
        it.ref_id, it.prd_ord_id, it.prd_ord_code, lt.id, CAST(NULL AS bigint), CONCAT('LOT_TRANSACTION:', lt.id)
    FROM headers h
    JOIN {schema}.lot_transaction lt ON lt.company_id = h.company_id AND lt.inv_header_id = h.id
        AND lt.status IN (1, 5) AND UPPER(lt.ref_type) IN ('SOURCE', 'TARGET')
    LEFT JOIN {schema}.inv_transaction it ON it.company_id = h.company_id AND it.inv_header_id = h.id
        AND it.id = lt.inv_transaction_id AND it.status = 1
    LEFT JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = lt.item_id
    WHERE h.transaction = 'TRANSFER' AND h.trans_date >= :fromDate AND h.trans_date < :toDate
        AND (it.id IS NOT NULL OR lt.inv_transaction_id IS NULL)
    UNION ALL
    -- Tách/gộp lấy lượng PHÁT SINH, không cộng available/on_hand snapshot qua nhiều bản ghi.
    -- History 5 cái giảm, hai lô mới tăng 2 và 3 → -5+2+3=0; mỗi phía vẫn hiển thị để bàn giao.
    SELECT lh.id, 'LOT_HISTORY', h.id, it.id, h.code, h.document_no, COALESCE(lh.create_date, lh.trans_date), lh.action,
        CASE WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
            WHEN lh.action = 'SPLIT' THEN 'Lô tách mới'
            WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm' ELSE 'Gộp lô tăng' END,
        CASE WHEN lh.command = 'DECREASE' THEN -1 ELSE 1 END,
        lh.item_id, lh.site_id, lh.warehouse_id, lh.location_id, lh.lot_id, UPPER(NULLIF(TRIM(lh.unit), '')),
        CASE WHEN lh.command = 'DECREASE' THEN -ABS(COALESCE(lh.quantity, 0)) ELSE ABS(COALESCE(lh.quantity, 0)) END,
        CASE WHEN lh.command = 'DECREASE' THEN -ABS(COALESCE(lh.total_amount, lh.quantity * lh.unit_cost, 0))
            ELSE ABS(COALESCE(lh.total_amount, lh.quantity * lh.unit_cost, 0)) END,
        CASE WHEN lh.command = 'DECREASE' THEN -1 ELSE 1 END * CASE
            WHEN COALESCE(it.pricing_method, i.pricing_method) = 'NO_COST' THEN 0
            WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                THEN ABS(COALESCE(lh.quantity, 0)) * COALESCE(
                    (SELECT snapshot.standard_cost FROM {schema}.lot_transaction snapshot
                        JOIN {schema}.inv_header original ON original.company_id = snapshot.company_id
                            AND original.id = snapshot.inv_header_id AND original.status = 1
                        WHERE snapshot.company_id = h.company_id AND snapshot.lot_id = lh.lot_id
                            AND snapshot.standard_cost > 0
                        ORDER BY snapshot.create_date, snapshot.id LIMIT 1),
                    it.standard_cost, i.standard_cost, 0)
            ELSE ABS(COALESCE(lh.total_amount, lh.quantity * lh.unit_cost, 0)) END,
        COALESCE(lh.create_by, h.create_by), COALESCE(lh.description, it.description, h.description), COALESCE(h.canceled, FALSE),
        COALESCE(h.ref_type, '') = 'DOCUMENT-CANCEL', NULL,
        COALESCE(it.ref_type, h.ref_type), COALESCE(it.ref_code, h.ref_code), it.ref_header_code,
        it.ref_id, it.prd_ord_id, it.prd_ord_code, CAST(NULL AS bigint), lh.id, CONCAT('LOT_HISTORY:', lh.id)
    FROM headers h
    JOIN {schema}.lot_history lh ON lh.company_id = h.company_id AND lh.inv_header_id = h.id AND lh.status = 1
        AND lh.action IN ('SPLIT', 'MERGE') AND lh.command IN ('INCREASE', 'DECREASE')
    LEFT JOIN {schema}.inv_transaction it ON it.company_id = h.company_id AND it.inv_header_id = h.id
        AND it.id = lh.inv_transaction_id AND it.status = 1
    LEFT JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = lh.item_id
    WHERE COALESCE(lh.create_date, lh.trans_date) >= :fromDate
                    AND COALESCE(lh.create_date, lh.trans_date) < :toDate
        AND (it.id IS NOT NULL OR lh.inv_transaction_id IS NULL)
)
,
-- Một dòng = một bản ghi nguồn. Không GROUP BY hay DISTINCT làm gộp mất hai phát sinh giống nhau.
-- Ví dụ history ID 101 và 102 đều tăng 2 cái/20 đồng: trả hai dòng, mỗi dòng 2/20; totals=4/40.
-- lot_transaction_id hoặc lot_history_id chỉ rõ bảng; fallback không có lô dùng inv_transaction_id.
-- row_key gồm tên bảng + ID để UI không trùng khóa khi các bảng có cùng ID.
-- Giá dòng = tiền đã phân bổ / lượng; lượng 0 giữ tiền và trả giá NULL.
-- headerId/headerCode cùng phiếu inv_header đã JOIN tại nguồn; không JOIN thêm lần nữa.
-- transaction_code đang là h.code, giữ cho tương thích; ref_header_code là mã phiếu tham chiếu của dòng.
detailed AS (
    SELECT m.*,
        transaction_code header_code,
        quantity total_quantity,
        amount total_amount,
        amount - inventory_amount cost_variance_amount,
        amount / NULLIF(quantity, 0) total_unit_cost,
        CAST(1 AS bigint) movement_count
    FROM movements m
),
-- Thiếu tên unit, vị trí hoặc danh mục không làm mất movement như các INNER JOIN của bản cũ.
enriched AS (
    SELECT g.*, i.code item_code, i.name item_name, st.code site_code, st.name site_name,
        w.code warehouse_code, w.name warehouse, l.code location_code, l.name location_name,
        l.path_name location_path, lot.code lot_code, tx.code inv_transaction_code,
        h.status, levels.zone_id, z.code zone_code, z.name zone_name,
        levels.rack_id, r.code rack_code, r.name rack_name,
        levels.row_id, rw.code row_code, rw.name row_name,
        CASE WHEN movement_sign > 0 THEN 'INCREASE' ELSE 'DECREASE' END direction,
        (i.id IS NULL OR st.id IS NULL OR w.id IS NULL
            OR (g.location_id IS NOT NULL AND l.id IS NULL)
            OR (g.lot_id IS NOT NULL AND lot.id IS NULL)) missing_master_data
    FROM detailed g
    JOIN {schema}.inv_header h ON h.id = g.header_id AND h.company_id = :companyId
    LEFT JOIN {schema}.inv_transaction tx ON tx.id = g.inv_transaction_id AND tx.company_id = :companyId
    LEFT JOIN location_levels levels ON levels.location_id = g.location_id
    LEFT JOIN {schema}.warehouse_location z ON z.id = levels.zone_id AND z.company_id = :companyId
    LEFT JOIN {schema}.warehouse_location r ON r.id = levels.rack_id AND r.company_id = :companyId
    LEFT JOIN {schema}.warehouse_location rw ON rw.id = levels.row_id AND rw.company_id = :companyId
    LEFT JOIN {schema}.item i ON i.company_id = :companyId AND i.id = g.item_id
    LEFT JOIN {schema}.site st ON st.company_id = :companyId AND st.id = g.site_id
    LEFT JOIN {schema}.warehouse w ON w.company_id = :companyId AND w.id = g.warehouse_id
    LEFT JOIN {schema}.warehouse_location l ON l.company_id = :companyId AND l.id = g.location_id
        AND l.warehouse_id = g.warehouse_id
    LEFT JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = g.lot_id
),
-- Danh sách rỗng được repository thay sentinel -1/#: không lọc. Nếu truyền cả mã và ID thì lấy giao của hai bộ.
-- Không lọc trước phân bổ tiền: xem riêng lô 2/5 của ADJ 70 đồng vẫn là 28 đồng.
filtered AS (
    SELECT * FROM enriched e
    WHERE (-1 IN (:siteIds) OR site_id IN (:siteIds))
        AND (-1 IN (:warehouseIds) OR warehouse_id IN (:warehouseIds))
        AND (-1 IN (:locationIds) OR location_id IN (:locationIds))
        AND (-1 IN (:itemIds) OR item_id IN (:itemIds))
        AND (-1 IN (:zoneIds) OR zone_id IN (:zoneIds))
        AND ('#' IN (:zoneCodes) OR UPPER(zone_code) IN (:zoneCodes))
        AND (-1 IN (:rackIds) OR rack_id IN (:rackIds))
        AND ('#' IN (:rackCodes) OR UPPER(rack_code) IN (:rackCodes))
        AND (-1 IN (:rowIds) OR row_id IN (:rowIds))
        AND ('#' IN (:rowCodes) OR UPPER(row_code) IN (:rowCodes))
        AND (-1 IN (:cellIds) OR row_id IN (:cellIds))
        AND ('#' IN (:cellCodes) OR UPPER(row_code) IN (:cellCodes))
        AND (-1 IN (:statuses) OR status IN (:statuses))
        AND ('#' IN (:siteCodes) OR UPPER(site_code) IN (:siteCodes))
        AND ('#' IN (:warehouseCodes) OR UPPER(warehouse_code) IN (:warehouseCodes))
        AND ('#' IN (:locationCodes) OR UPPER(location_code) IN (:locationCodes))
        AND ('#' IN (:itemCodes) OR UPPER(item_code) IN (:itemCodes))
        AND ('#' IN (:lotCodes) OR UPPER(lot_code) IN (:lotCodes))
        AND ('#' IN (:transactions) OR UPPER(transaction) IN (:transactions))
        AND ('#' IN (:adjustmentTypes) OR UPPER(adjustment_type) IN (:adjustmentTypes))
        AND ('#' IN (:transactionCodes) OR UPPER(transaction_code) IN (:transactionCodes))
        AND ('#' IN (:prdOrdCodes) OR UPPER(prd_ord_code) IN (:prdOrdCodes))
        AND ('#' IN (:refHeaderCodes) OR UPPER(ref_header_code) IN (:refHeaderCodes))
        AND ('#' IN (:units) OR UPPER(unit) IN (:units))
        AND ('#' IN (:creatorIds) OR create_by IN (:creatorIds))
        AND (CAST(:canceled AS boolean) IS NULL OR canceled = CAST(:canceled AS boolean))
        AND LOWER(CONCAT_WS(' ', item_code, item_name, site_code, site_name,
            warehouse_code, warehouse, zone_code, zone_name, rack_code, rack_name, row_code, row_name,
            location_code, location_name, lot_code, transaction_code,
            document_number, inv_transaction_code, description, create_by, prd_ord_code, ref_header_code, ref_code)) LIKE :keyword
),
-- 23 dòng chi tiết khớp, trang vượt dữ liệu: totals vẫn trả 23 chứ không về 0.
-- Tổng lượng chỉ có khi cùng unit và không thiếu unit; 2 cái+3 kg → NULL/mixed_units=true.
-- Tổng tiền cộng trước làm tròn dòng; tổng các số đã làm tròn ở UI có thể chênh do làm tròn.
totals AS (
    SELECT COUNT(*) report_total_elements,
        CASE WHEN COUNT(DISTINCT COALESCE(unit, '#')) <= 1 AND COUNT(*) FILTER (WHERE unit IS NULL) = 0
            THEN COALESCE(SUM(total_quantity), 0) END report_quantity,
        CASE WHEN COUNT(DISTINCT COALESCE(unit, '#')) <= 1 AND COUNT(*) FILTER (WHERE unit IS NULL) = 0
            THEN COALESCE(SUM(CASE WHEN movement_sign > 0 THEN ABS(total_quantity) ELSE 0 END), 0) END report_increase_quantity,
        CASE WHEN COUNT(DISTINCT COALESCE(unit, '#')) <= 1 AND COUNT(*) FILTER (WHERE unit IS NULL) = 0
            THEN COALESCE(SUM(CASE WHEN movement_sign < 0 THEN ABS(total_quantity) ELSE 0 END), 0) END report_decrease_quantity,
        COALESCE(SUM(total_amount), 0) report_amount,
        COALESCE(SUM(inventory_amount), 0) report_inventory_amount,
        COALESCE(SUM(cost_variance_amount), 0) report_cost_variance_amount,
        CASE WHEN COUNT(DISTINCT COALESCE(unit, '#')) <= 1 THEN MAX(unit) END report_unit,
        (COUNT(DISTINCT COALESCE(unit, '#')) > 1 OR COUNT(*) FILTER (WHERE unit IS NULL) > 0) report_mixed_units
    FROM filtered
),
-- Sort chỉ theo enum/direction bind cho phép, không nối input vào ORDER BY.
-- ID phiếu/transaction/lô/vị trí/source là tie-break để dòng cùng lượng không nhảy giữa các trang.
numbered AS (
    SELECT e.*, ROW_NUMBER() OVER (ORDER BY
        CASE WHEN :sort = 'QUANTITY' AND :direction = 'ASC' THEN total_quantity END ASC NULLS LAST,
        CASE WHEN :sort = 'QUANTITY' AND :direction = 'DESC' THEN total_quantity END DESC NULLS LAST,
        CASE WHEN :sort = 'AMOUNT' AND :direction = 'ASC' THEN total_amount END ASC NULLS LAST,
        CASE WHEN :sort = 'AMOUNT' AND :direction = 'DESC' THEN total_amount END DESC NULLS LAST,
        CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'ASC' THEN trans_date END ASC NULLS LAST,
        CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'DESC' THEN trans_date END DESC NULLS LAST,
        CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'ASC' THEN item_code END ASC NULLS LAST,
        CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'DESC' THEN item_code END DESC NULLS LAST,
        CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'ASC' THEN transaction_code END ASC NULLS LAST,
        CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'DESC' THEN transaction_code END DESC NULLS LAST,
        trans_date DESC, header_id, inv_transaction_id NULLS FIRST, item_id, warehouse_id,
        location_id NULLS FIRST, lot_id NULLS FIRST, movement_source, movement_sign, movement_id, row_key) AS no
    FROM filtered e
),
paged AS (
    SELECT * FROM numbered ORDER BY no LIMIT :limit OFFSET :offset
)
SELECT totals.*, paged.*
FROM totals LEFT JOIN paged ON TRUE
ORDER BY paged.no

*/

-- BÀN GIAO CA V2: danh sách biến động, kế thừa cột người tạo và vị trí của bản cũ.
-- Ca = fromDate <= thời điểm < toDate. Hai ca 06–14 và 14–22 không lấy trùng giao dịch lúc 14:00.
-- Không phải tồn đầu/cuối ca và không phải số liệu PICKING/PUT_AWAY chưa ghi sổ.
-- companyId luôn ràng buộc nguồn và danh mục. GR/GI/ADJ từ transaction; chuyển kho từ lô;
-- tách/gộp từ lot_history. Chỉ phiếu approved và nguồn active/posted; không đọc draft.
-- Canceled đánh dấu gốc đã hủy; gốc vẫn thuộc ca đã phát sinh, phiếu DOCUMENT-CANCEL đảo tác động
-- ở ca của phiếu đảo. Không xóa phiếu gốc khỏi ca cũ chỉ vì bị hủy ở ca sau.
-- Giữ unit của nguồn để không gán 2 THUNG thành 2 CAI. Không tự đổi lượng/giá theo Item hiện tại.
-- NULL là thiếu giá trị, 0 là giá trị đã có; COALESCE bỏ NULL chứ không bỏ 0.
-- Giá/tiền khác nhau: 3 cái × giá xuất 120 đồng/cái = -360 đồng; giá gốc 100 → -300 đồng định giá;
-- chênh = -360 - (-300) = -60 đồng. Chênh đã nằm trong tiền chứng từ, không cộng thêm lần nữa.
-- ADJ 5 cái/70 đồng chia lô 2 và 3 → 28/42 đồng, không ghi 70 cho cả hai thành 140.
-- ADJ chỉ tiền 15 đồng, hai lô lượng 0 → 15/0 đồng theo ID lô movement tăng dần, tổng đúng 15.
-- Chỉ có lot inactive thì không dựng dòng transaction fallback giả. Không join inv_audit qua header.
-- Tách/gộp dùng create_date history (thời điểm thực hiện), fallback trans_date nếu dữ liệu cũ thiếu.
-- MERGE buildHistory có thể giữ trans_date của phiếu nhập cũ; lấy ngày đó sẽ xếp nhầm ca.
-- Ví dụ nhập lô 01/10, gộp lúc 07/10 08:00 → thuộc ca 07/10, không thuộc ca nhập 01/10.
-- Bước đọc: headers → transaction_parts/values + transfer + split/merge → movements → detailed.
-- Sau đó LEFT JOIN mã/tên → filtered → totals + paged. Tổng giữ cả khi trang vượt kết quả.
-- CELL và ROW cùng cấp ô/hàng vị trí; trả cellCode/cellName, giữ rowCode/rowName tương thích.
-- ref_header_code giữ mã phiếu nguồn từng dòng (ví dụ AUDIT), không dùng mã phiếu kho thay thế.
-- Java bổ sung tên user/unit, cây Zone/Rack/Cell, làm tròn theo công ty; không tính lại giá hiện tại.
-- Duyệt cha theo ID, cùng công ty và kho. UNION loại cặp trùng nên cây có chu trình vẫn dừng.
-- Ví dụ hàng R1 nằm trong kệ K1/khu Z1: chọn Z1 hoặc K1 vẫn lấy giao dịch ở R1.
WITH RECURSIVE md_items AS (
    SELECT id, code, name, unit, pricing_method, standard_cost
    FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'items')
        AS item(id bigint, code varchar, name varchar, unit varchar, pricing_method varchar, standard_cost numeric)
),
md_sites AS (
    SELECT id, code, name FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'sites')
        AS site(id bigint, code varchar, name varchar)
),
md_warehouses AS (
    SELECT id, code, name FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'warehouses')
        AS warehouse(id bigint, code varchar, name varchar)
),
md_locations AS (
    SELECT id, "warehouseId" warehouse_id, "parentId" parent_id, "pathName" path_name, code, name, type
    FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'locations')
        AS location(id bigint, "warehouseId" bigint, "parentId" bigint, "pathName" varchar, code varchar, name varchar, type varchar)
),
location_ancestors(location_id, ancestor_id, warehouse_id) AS (
    SELECT id, id, warehouse_id FROM md_locations
    UNION
    SELECT a.location_id, parent.id, a.warehouse_id
    FROM location_ancestors a
    JOIN md_locations node ON node.id = a.ancestor_id
        AND node.warehouse_id = a.warehouse_id
    JOIN md_locations parent ON parent.id = node.parent_id
        AND parent.warehouse_id = a.warehouse_id
),
location_levels AS (
    SELECT a.location_id,
        MIN(CASE WHEN LOWER(TRIM(n.type)) = 'zone' THEN n.id END) zone_id,
        MIN(CASE WHEN LOWER(TRIM(n.type)) = 'rack' THEN n.id END) rack_id,
        MIN(CASE WHEN LOWER(TRIM(n.type)) IN ('row', 'cell', 'bin') THEN n.id END) row_id
    FROM location_ancestors a
    JOIN md_locations n ON n.id = a.ancestor_id
        AND n.warehouse_id = a.warehouse_id
    GROUP BY a.location_id
),
headers AS (
    SELECT h.*
    FROM {schema}.inv_header h
    WHERE h.company_id = :companyId AND h.status = 1
        AND ((h.trans_date >= :fromDate AND h.trans_date < :toDate)
            OR EXISTS (
                SELECT 1 FROM {schema}.lot_history lh
                WHERE lh.company_id = h.company_id AND lh.inv_header_id = h.id AND lh.status = 1
                    AND lh.action IN ('SPLIT', 'MERGE')
                    AND COALESCE(lh.create_date, lh.trans_date) >= :fromDate
                    AND COALESCE(lh.create_date, lh.trans_date) < :toDate))
),
-- Mỗi lot_transaction là một phần giao dịch; không JOIN tất cả history của cùng hàng làm nhân dòng.
-- GR gốc có history GR vẫn được giữ dù lô tách/gộp ở ca sau.
-- Header GR clone chỉ có SPLIT/MERGE không được tính thành nhập mới thêm lần nữa.
transaction_parts AS (
    SELECT h.id header_id, it.id inv_transaction_id, COALESCE(lt.id, it.id) movement_id,
        'TRANSACTION' movement_source, h.code transaction_code, h.document_no document_number,
        h.trans_date trans_date, h.transaction,
        CASE WHEN h.transaction = 'GR' THEN 'Nhập hàng' WHEN h.transaction = 'GI' THEN 'Xuất hàng'
            WHEN h.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END transaction_type,
        CASE WHEN h.transaction IN ('GR', 'ADJ-IN') THEN 1 ELSE -1 END
            * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END movement_sign,
        it.item_id, COALESCE(lt.site_id, it.site_id) site_id,
        COALESCE(lt.warehouse_id, it.warehouse_id) warehouse_id,
        CASE WHEN lt.id IS NOT NULL THEN lt.location_id ELSE it.location_id END location_id,
        COALESCE(lt.lot_id, it.lot_id) lot_id,
        UPPER(COALESCE(NULLIF(TRIM(lt.unit), ''), NULLIF(TRIM(it.unit), ''), NULLIF(TRIM(i.unit), ''))) unit,
        COALESCE(lt.quantity, it.quantity, 0) q, COALESCE(lt.unit_cost, it.unit_cost, 0) AS source_unit_cost,
        COALESCE(lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0) original_cost,
        COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost, 0) standard_cost,
        COALESCE(it.pricing_method, i.pricing_method) pricing_method,
        it.total_amount stored_amount,
        lt.id lot_transaction_id, h.create_by, COALESCE(it.description, h.description) description,
        COALESCE(h.canceled, FALSE) canceled, COALESCE(h.ref_type, '') = 'DOCUMENT-CANCEL' cancellation_document,
        CASE WHEN h.transaction IN ('ADJ-IN', 'ADJ-OUT') THEN h.type END adjustment_type,
        COALESCE(it.ref_type, h.ref_type) ref_type, COALESCE(it.ref_code, h.ref_code) ref_code,
        COALESCE(it.ref_header_code, CASE WHEN h.ref_type = 'AUDIT' THEN h.ref_code END) ref_header_code,
        it.ref_id, it.prd_ord_id, it.prd_ord_code
    FROM headers h
    JOIN {schema}.inv_transaction it ON it.company_id = h.company_id AND it.inv_header_id = h.id AND it.status = 1
    LEFT JOIN md_items i ON i.id = it.item_id
    LEFT JOIN {schema}.lot_transaction lt
        ON lt.company_id = h.company_id AND lt.inv_header_id = h.id AND lt.inv_transaction_id = it.id
        AND lt.status IN (1, 5)
    WHERE h.transaction IN ('GR', 'GI', 'ADJ-IN', 'ADJ-OUT')
        AND h.trans_date >= :fromDate AND h.trans_date < :toDate
        AND (lt.id IS NOT NULL OR NOT EXISTS (
            SELECT 1 FROM {schema}.lot_transaction any_lot
            WHERE any_lot.company_id = h.company_id AND any_lot.inv_header_id = h.id
                AND any_lot.inv_transaction_id = it.id))
        AND NOT (h.transaction = 'GR' AND NOT EXISTS (
            SELECT 1 FROM {schema}.lot_history receipt
            WHERE receipt.company_id = h.company_id AND receipt.inv_header_id = h.id AND receipt.status = 1
                AND receipt.action = 'GR' AND receipt.inv_transaction_id = it.id) AND EXISTS (
            SELECT 1 FROM {schema}.lot_history special
            WHERE special.company_id = h.company_id AND special.inv_header_id = h.id AND special.status = 1
                AND special.action IN ('SPLIT', 'MERGE')
                AND (special.inv_transaction_id = it.id OR special.inv_transaction_id IS NULL)))
),
-- Phân bổ trước filter kho/lô: lấy riêng lô 2 cái vẫn nhận 28, không đổi thành cả 70 đồng.
-- Không có tiền transaction thì dùng q×cost. GI đã phân lô dùng giá xuất của từng lô.
allocated AS (
    SELECT p.*,
        CASE WHEN stored_amount IS NULL THEN q * source_unit_cost
            WHEN transaction = 'GI' AND lot_transaction_id IS NOT NULL
                AND SUM(q) OVER (PARTITION BY inv_transaction_id) <> 0 THEN q * source_unit_cost
            WHEN SUM(q) OVER (PARTITION BY inv_transaction_id) = 0
                THEN CASE WHEN ROW_NUMBER() OVER (PARTITION BY inv_transaction_id ORDER BY movement_id) = 1
                    THEN stored_amount ELSE 0 END
            ELSE stored_amount * q / NULLIF(SUM(q) OVER (PARTITION BY inv_transaction_id), 0)
        END part_amount
    FROM transaction_parts p
),
-- Định giá: NO_COST=0; xuất STANDARD lấy snapshot chuẩn, xuất MANUAL lấy giá gốc lúc xuất.
-- GR/ADJ nhánh thường giữ tiền phân bổ; không tự định giá bằng WAC hiện tại rồi làm đổi ca cũ.
transaction_values AS (
    SELECT a.*,
        CASE WHEN pricing_method = 'NO_COST' THEN 0
            WHEN pricing_method = 'STANDARD_COST' THEN q * standard_cost
            WHEN pricing_method = 'MANUAL_SPECIFIC_COST' AND lot_transaction_id IS NOT NULL
                AND transaction IN ('GI', 'ADJ-OUT') THEN q * original_cost
            ELSE part_amount END part_inventory_amount
    FROM allocated a
),
-- UNION ALL giữ đủ movement giống số lượng/giá. Chuyển kho SOURCE âm, TARGET dương,
-- DOCUMENT-CANCEL đảo cả hai phía; toàn cặp 4 cái×10 đồng/cái → -4/-40 và +4/+40, ròng 0.
movements AS (
    SELECT movement_id, movement_source, header_id, inv_transaction_id, transaction_code, document_number,
        trans_date, transaction, transaction_type, movement_sign,
        item_id, site_id, warehouse_id, location_id, lot_id, unit,
        movement_sign * q quantity, movement_sign * part_amount amount,
        movement_sign * part_inventory_amount inventory_amount,
        create_by, description, canceled, cancellation_document, adjustment_type,
        ref_type, ref_code, ref_header_code, ref_id, prd_ord_id, prd_ord_code,
        lot_transaction_id, CAST(NULL AS bigint) lot_history_id,
        CASE WHEN lot_transaction_id IS NOT NULL THEN CONCAT('LOT_TRANSACTION:', lot_transaction_id)
            ELSE CONCAT('INV_TRANSACTION:', inv_transaction_id) END row_key
    FROM transaction_values
    UNION ALL
    SELECT lt.id, 'TRANSFER', h.id, it.id, h.code, h.document_no, h.trans_date, h.transaction,
        CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ' ELSE 'Điều chuyển đến' END,
        (CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -1 ELSE 1 END * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END), lt.item_id, lt.site_id, lt.warehouse_id, lt.location_id, lt.lot_id, UPPER(NULLIF(TRIM(lt.unit), '')),
        (CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -1 ELSE 1 END * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END) * COALESCE(lt.quantity, 0),
        (CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -1 ELSE 1 END * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END) * COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0),
        (CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -1 ELSE 1 END * CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN -1 ELSE 1 END) * COALESCE(lt.quantity, 0) * CASE
            WHEN COALESCE(it.pricing_method, i.pricing_method) = 'NO_COST' THEN 0
            WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost, 0)
            ELSE COALESCE(lt.unit_cost_at_time, lt.unit_cost, 0) END,
        h.create_by, COALESCE(lt.reason, it.description, h.description), COALESCE(h.canceled, FALSE),
        COALESCE(h.ref_type, '') = 'DOCUMENT-CANCEL', NULL,
        COALESCE(it.ref_type, h.ref_type), COALESCE(it.ref_code, h.ref_code), it.ref_header_code,
        it.ref_id, it.prd_ord_id, it.prd_ord_code, lt.id, CAST(NULL AS bigint), CONCAT('LOT_TRANSACTION:', lt.id)
    FROM headers h
    JOIN {schema}.lot_transaction lt ON lt.company_id = h.company_id AND lt.inv_header_id = h.id
        AND lt.status IN (1, 5) AND UPPER(lt.ref_type) IN ('SOURCE', 'TARGET')
    LEFT JOIN {schema}.inv_transaction it ON it.company_id = h.company_id AND it.inv_header_id = h.id
        AND it.id = lt.inv_transaction_id AND it.status = 1
    LEFT JOIN md_items i ON i.id = lt.item_id
    WHERE h.transaction = 'TRANSFER' AND h.trans_date >= :fromDate AND h.trans_date < :toDate
        AND (it.id IS NOT NULL OR lt.inv_transaction_id IS NULL)
    UNION ALL
    -- Tách/gộp lấy lượng PHÁT SINH, không cộng available/on_hand snapshot qua nhiều bản ghi.
    -- History 5 cái giảm, hai lô mới tăng 2 và 3 → -5+2+3=0; mỗi phía vẫn hiển thị để bàn giao.
    SELECT lh.id, 'LOT_HISTORY', h.id, it.id, h.code, h.document_no, COALESCE(lh.create_date, lh.trans_date), lh.action,
        CASE WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
            WHEN lh.action = 'SPLIT' THEN 'Lô tách mới'
            WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm' ELSE 'Gộp lô tăng' END,
        CASE WHEN lh.command = 'DECREASE' THEN -1 ELSE 1 END,
        lh.item_id, lh.site_id, lh.warehouse_id, lh.location_id, lh.lot_id, UPPER(NULLIF(TRIM(lh.unit), '')),
        CASE WHEN lh.command = 'DECREASE' THEN -ABS(COALESCE(lh.quantity, 0)) ELSE ABS(COALESCE(lh.quantity, 0)) END,
        CASE WHEN lh.command = 'DECREASE' THEN -ABS(COALESCE(lh.total_amount, lh.quantity * lh.unit_cost, 0))
            ELSE ABS(COALESCE(lh.total_amount, lh.quantity * lh.unit_cost, 0)) END,
        CASE WHEN lh.command = 'DECREASE' THEN -1 ELSE 1 END * CASE
            WHEN COALESCE(it.pricing_method, i.pricing_method) = 'NO_COST' THEN 0
            WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                THEN ABS(COALESCE(lh.quantity, 0)) * COALESCE(
                    (SELECT snapshot.standard_cost FROM {schema}.lot_transaction snapshot
                        JOIN {schema}.inv_header original ON original.company_id = snapshot.company_id
                            AND original.id = snapshot.inv_header_id AND original.status = 1
                        WHERE snapshot.company_id = h.company_id AND snapshot.lot_id = lh.lot_id
                            AND snapshot.standard_cost > 0
                        ORDER BY snapshot.create_date, snapshot.id LIMIT 1),
                    it.standard_cost, i.standard_cost, 0)
            ELSE ABS(COALESCE(lh.total_amount, lh.quantity * lh.unit_cost, 0)) END,
        COALESCE(lh.create_by, h.create_by), COALESCE(lh.description, it.description, h.description), COALESCE(h.canceled, FALSE),
        COALESCE(h.ref_type, '') = 'DOCUMENT-CANCEL', NULL,
        COALESCE(it.ref_type, h.ref_type), COALESCE(it.ref_code, h.ref_code), it.ref_header_code,
        it.ref_id, it.prd_ord_id, it.prd_ord_code, CAST(NULL AS bigint), lh.id, CONCAT('LOT_HISTORY:', lh.id)
    FROM headers h
    JOIN {schema}.lot_history lh ON lh.company_id = h.company_id AND lh.inv_header_id = h.id AND lh.status = 1
        AND lh.action IN ('SPLIT', 'MERGE') AND lh.command IN ('INCREASE', 'DECREASE')
    LEFT JOIN {schema}.inv_transaction it ON it.company_id = h.company_id AND it.inv_header_id = h.id
        AND it.id = lh.inv_transaction_id AND it.status = 1
    LEFT JOIN md_items i ON i.id = lh.item_id
    WHERE COALESCE(lh.create_date, lh.trans_date) >= :fromDate
                    AND COALESCE(lh.create_date, lh.trans_date) < :toDate
        AND (it.id IS NOT NULL OR lh.inv_transaction_id IS NULL)
)
,
-- Một dòng = một bản ghi nguồn. Không GROUP BY hay DISTINCT làm gộp mất hai phát sinh giống nhau.
-- Ví dụ history ID 101 và 102 đều tăng 2 cái/20 đồng: trả hai dòng, mỗi dòng 2/20; totals=4/40.
-- lot_transaction_id hoặc lot_history_id chỉ rõ bảng; fallback không có lô dùng inv_transaction_id.
-- row_key gồm tên bảng + ID để UI không trùng khóa khi các bảng có cùng ID.
-- Giá dòng = tiền đã phân bổ / lượng; lượng 0 giữ tiền và trả giá NULL.
-- headerId/headerCode cùng phiếu inv_header đã JOIN tại nguồn; không JOIN thêm lần nữa.
-- transaction_code đang là h.code, giữ cho tương thích; ref_header_code là mã phiếu tham chiếu của dòng.
detailed AS (
    SELECT m.*,
        transaction_code header_code,
        quantity total_quantity,
        amount total_amount,
        amount - inventory_amount cost_variance_amount,
        amount / NULLIF(quantity, 0) total_unit_cost,
        CAST(1 AS bigint) movement_count
    FROM movements m
),
-- Thiếu tên unit, vị trí hoặc danh mục không làm mất movement như các INNER JOIN của bản cũ.
enriched AS (
    SELECT g.*, i.code item_code, i.name item_name, st.code site_code, st.name site_name,
        w.code warehouse_code, w.name warehouse, l.code location_code, l.name location_name,
        l.path_name location_path, lot.code lot_code, tx.code inv_transaction_code,
        h.status, levels.zone_id, z.code zone_code, z.name zone_name,
        levels.rack_id, r.code rack_code, r.name rack_name,
        levels.row_id, rw.code row_code, rw.name row_name,
        CASE WHEN movement_sign > 0 THEN 'INCREASE' ELSE 'DECREASE' END direction,
        (i.id IS NULL OR st.id IS NULL OR w.id IS NULL
            OR (g.location_id IS NOT NULL AND l.id IS NULL)
            OR (g.lot_id IS NOT NULL AND lot.id IS NULL)) missing_master_data
    FROM detailed g
    JOIN {schema}.inv_header h ON h.id = g.header_id AND h.company_id = :companyId
    LEFT JOIN {schema}.inv_transaction tx ON tx.id = g.inv_transaction_id AND tx.company_id = :companyId
    LEFT JOIN location_levels levels ON levels.location_id = g.location_id
    LEFT JOIN md_locations z ON z.id = levels.zone_id
    LEFT JOIN md_locations r ON r.id = levels.rack_id
    LEFT JOIN md_locations rw ON rw.id = levels.row_id
    LEFT JOIN md_items i ON i.id = g.item_id
    LEFT JOIN md_sites st ON st.id = g.site_id
    LEFT JOIN md_warehouses w ON w.id = g.warehouse_id
    LEFT JOIN md_locations l ON l.id = g.location_id
        AND l.warehouse_id = g.warehouse_id
    LEFT JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = g.lot_id
),
-- Danh sách rỗng được repository thay sentinel -1/#: không lọc. Nếu truyền cả mã và ID thì lấy giao của hai bộ.
-- Không lọc trước phân bổ tiền: xem riêng lô 2/5 của ADJ 70 đồng vẫn là 28 đồng.
filtered AS (
    SELECT * FROM enriched e
    WHERE (-1 IN (:siteIds) OR site_id IN (:siteIds))
        AND (-1 IN (:warehouseIds) OR warehouse_id IN (:warehouseIds))
        AND (-1 IN (:locationIds) OR location_id IN (:locationIds))
        AND (-1 IN (:itemIds) OR item_id IN (:itemIds))
        AND (-1 IN (:zoneIds) OR zone_id IN (:zoneIds))
        AND ('#' IN (:zoneCodes) OR UPPER(zone_code) IN (:zoneCodes))
        AND (-1 IN (:rackIds) OR rack_id IN (:rackIds))
        AND ('#' IN (:rackCodes) OR UPPER(rack_code) IN (:rackCodes))
        AND (-1 IN (:rowIds) OR row_id IN (:rowIds))
        AND ('#' IN (:rowCodes) OR UPPER(row_code) IN (:rowCodes))
        AND (-1 IN (:cellIds) OR row_id IN (:cellIds))
        AND ('#' IN (:cellCodes) OR UPPER(row_code) IN (:cellCodes))
        AND (-1 IN (:statuses) OR status IN (:statuses))
        AND ('#' IN (:siteCodes) OR UPPER(site_code) IN (:siteCodes))
        AND ('#' IN (:warehouseCodes) OR UPPER(warehouse_code) IN (:warehouseCodes))
        AND ('#' IN (:locationCodes) OR UPPER(location_code) IN (:locationCodes))
        AND ('#' IN (:itemCodes) OR UPPER(item_code) IN (:itemCodes))
        AND ('#' IN (:lotCodes) OR UPPER(lot_code) IN (:lotCodes))
        AND ('#' IN (:transactions) OR UPPER(transaction) IN (:transactions))
        AND ('#' IN (:adjustmentTypes) OR UPPER(adjustment_type) IN (:adjustmentTypes))
        AND ('#' IN (:transactionCodes) OR UPPER(transaction_code) IN (:transactionCodes))
        AND ('#' IN (:prdOrdCodes) OR UPPER(prd_ord_code) IN (:prdOrdCodes))
        AND ('#' IN (:refHeaderCodes) OR UPPER(ref_header_code) IN (:refHeaderCodes))
        AND ('#' IN (:units) OR UPPER(unit) IN (:units))
        AND ('#' IN (:creatorIds) OR create_by IN (:creatorIds))
        AND (CAST(:canceled AS boolean) IS NULL OR canceled = CAST(:canceled AS boolean))
        AND LOWER(CONCAT_WS(' ', item_code, item_name, site_code, site_name,
            warehouse_code, warehouse, zone_code, zone_name, rack_code, rack_name, row_code, row_name,
            location_code, location_name, lot_code, transaction_code,
            document_number, inv_transaction_code, description, create_by, prd_ord_code, ref_header_code, ref_code)) LIKE :keyword
),
-- 23 dòng chi tiết khớp, trang vượt dữ liệu: totals vẫn trả 23 chứ không về 0.
-- Tổng lượng chỉ có khi cùng unit và không thiếu unit; 2 cái+3 kg → NULL/mixed_units=true.
-- Tổng tiền cộng trước làm tròn dòng; tổng các số đã làm tròn ở UI có thể chênh do làm tròn.
totals AS (
    SELECT COUNT(*) report_total_elements,
        CASE WHEN COUNT(DISTINCT COALESCE(unit, '#')) <= 1 AND COUNT(*) FILTER (WHERE unit IS NULL) = 0
            THEN COALESCE(SUM(total_quantity), 0) END report_quantity,
        CASE WHEN COUNT(DISTINCT COALESCE(unit, '#')) <= 1 AND COUNT(*) FILTER (WHERE unit IS NULL) = 0
            THEN COALESCE(SUM(CASE WHEN movement_sign > 0 THEN ABS(total_quantity) ELSE 0 END), 0) END report_increase_quantity,
        CASE WHEN COUNT(DISTINCT COALESCE(unit, '#')) <= 1 AND COUNT(*) FILTER (WHERE unit IS NULL) = 0
            THEN COALESCE(SUM(CASE WHEN movement_sign < 0 THEN ABS(total_quantity) ELSE 0 END), 0) END report_decrease_quantity,
        COALESCE(SUM(total_amount), 0) report_amount,
        COALESCE(SUM(inventory_amount), 0) report_inventory_amount,
        COALESCE(SUM(cost_variance_amount), 0) report_cost_variance_amount,
        CASE WHEN COUNT(DISTINCT COALESCE(unit, '#')) <= 1 THEN MAX(unit) END report_unit,
        (COUNT(DISTINCT COALESCE(unit, '#')) > 1 OR COUNT(*) FILTER (WHERE unit IS NULL) > 0) report_mixed_units
    FROM filtered
),
-- Sort chỉ theo enum/direction bind cho phép, không nối input vào ORDER BY.
-- ID phiếu/transaction/lô/vị trí/source là tie-break để dòng cùng lượng không nhảy giữa các trang.
numbered AS (
    SELECT e.*, ROW_NUMBER() OVER (ORDER BY
        CASE WHEN :sort = 'QUANTITY' AND :direction = 'ASC' THEN total_quantity END ASC NULLS LAST,
        CASE WHEN :sort = 'QUANTITY' AND :direction = 'DESC' THEN total_quantity END DESC NULLS LAST,
        CASE WHEN :sort = 'AMOUNT' AND :direction = 'ASC' THEN total_amount END ASC NULLS LAST,
        CASE WHEN :sort = 'AMOUNT' AND :direction = 'DESC' THEN total_amount END DESC NULLS LAST,
        CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'ASC' THEN trans_date END ASC NULLS LAST,
        CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'DESC' THEN trans_date END DESC NULLS LAST,
        CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'ASC' THEN item_code END ASC NULLS LAST,
        CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'DESC' THEN item_code END DESC NULLS LAST,
        CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'ASC' THEN transaction_code END ASC NULLS LAST,
        CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'DESC' THEN transaction_code END DESC NULLS LAST,
        trans_date DESC, header_id, inv_transaction_id NULLS FIRST, item_id, warehouse_id,
        location_id NULLS FIRST, lot_id NULLS FIRST, movement_source, movement_sign, movement_id, row_key) AS no
    FROM filtered e
),
paged AS (
    SELECT * FROM numbered ORDER BY no LIMIT :limit OFFSET :offset
)
SELECT totals.*,
    paged.row_key,
    paged.lot_transaction_id,
    paged.lot_history_id,
    paged.no,
    paged.movement_id,
    paged.movement_source,
    paged.header_id,
    paged.header_code,
    paged.inv_transaction_id,
    paged.inv_transaction_code,
    paged.site_id,
    paged.warehouse_id,
    paged.status,
    paged.zone_id,
    paged.rack_id,
    paged.row_id,
    paged.location_id,
    paged.create_by,
    paged.item_id,
    paged.unit,
    paged.document_number,
    paged.transaction_code,
    paged.transaction,
    paged.transaction_type,
    paged.direction,
    paged.trans_date,
    paged.lot_id,
    paged.lot_code,
    paged.description,
    paged.total_quantity,
    paged.total_unit_cost,
    paged.total_amount,
    paged.inventory_amount,
    paged.cost_variance_amount,
    paged.movement_count,
    paged.canceled,
    paged.cancellation_document,
    paged.adjustment_type,
    paged.ref_type,
    paged.ref_code,
    paged.ref_header_code,
    paged.ref_id,
    paged.prd_ord_id,
    paged.prd_ord_code,
    paged.missing_master_data
FROM totals LEFT JOIN paged ON TRUE
ORDER BY paged.no
