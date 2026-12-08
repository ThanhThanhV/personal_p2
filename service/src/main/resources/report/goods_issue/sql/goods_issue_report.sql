/** Giai đoạn 2: SQL cũ đọc danh mục Kho, giữ để đối chiếu.
-- BẢNG KÊ PHIẾU XUẤT
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để xem từng phiếu xuất, hàng trên phiếu và các lô đã xuất của từng hàng.
-- Ba cấp dữ liệu: đầu phiếu (header) → dòng hàng (transaction) → các phần xuất theo lô (lots).
-- Nhà máy (site) chứa các kho; LSX là lệnh sản xuất; TK là tài khoản Nợ/Có.
-- GI=phiếu xuất, ADJ-OUT=điều chỉnh giảm; TRANSFER chỉ lấy SOURCE là phía xuất của chuyển kho.
-- GI-RET là loại xuất trả: chỉ được chọn khi includeReturns=true; không bật thì bỏ loại này.
-- Header status=1, transaction status=1 và lô status 1/5 được lấy theo các điều kiện bên dưới.
-- Ngày lọc là document_date của phiếu; không mặc định giống ngày trans_date của lịch sử hàng hóa.
-- Lọc hàng A chọn các phiếu có A, rồi trả đủ dòng hàng/lô hợp lệ trên mỗi phiếu được chọn.
-- limit=10 là tối đa 10 phiếu, không giới hạn 10 lô; total_elements đếm phiếu khớp trước cắt trang.
-- Khác lịch sử hàng hóa: phiếu xuất bình thường trả lượng và tiền dương, phiếu đảo trả âm.
-- canceled đánh dấu phiếu gốc đã hủy; DOCUMENT-CANCEL là phiếu đảo, không phải cùng một cờ.
-- Tiền xuất (amount) theo giá xuất; tiền giảm tồn (inventory_amount) theo giá gốc ghi lúc xuất.
-- cost_variance_amount là phần chênh giữa hai số tiền; unit_cost là giá mỗi đơn vị, không phải tổng tiền.
-- Ví dụ hai lô cùng đơn vị: L1 2 cái giá xuất 10, giá gốc 8; L2 3 cái giá xuất 20, giá gốc 15 đồng/cái.
-- Tổng lượng=2+3=5 cái; tiền xuất=2×10+3×20=80 đồng; tiền giảm tồn=2×8+3×15=61 đồng.
-- Chênh=80-61=19 đồng; 19 đã nằm trong 80, không cộng lại thành 99 đồng.
-- Hai giá xuất 10 và 20 khác nhau → mixed_lot_costs=true; xem giá từng lô, không lấy một giá nhân 5.
-- quantity_matched/amount_matched so độ lớn transaction và tổng lô với sai số <0,000001.
-- Ví dụ lượng khớp nhưng tiền lệch: transaction 5 cái/70 đồng, lô 5 cái/80 đồng → true/false.
-- accounting_status chỉ kiểm tra Nợ/Có; hai bên cùng 80 đồng vẫn có thể khác transaction 70 đồng.
-- Có tổng lô bằng 0 vẫn ưu tiên 0; không tự thay bằng tiền transaction khác 0. Đây là giới hạn hiện tại.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: phiếu → transaction → lô, phân biệt tiền xuất, tiền giảm tồn gốc và chênh lệch giá.
-- Đầu vào: companyId, ngày document_date/bộ lọc/page; GI-RET chỉ có khi includeReturns=true.
-- Nguồn: header đã duyệt GI/ADJ-OUT/TRANSFER, transaction active; lô status 1/5, chuyển kho lấy SOURCE.
-- Luồng 1: candidate_headers/matching_headers lọc phiếu; report_totals/page_header_ids đếm và cắt trang phiếu.
-- Luồng 2: page_transactions lấy đủ dòng; lot_rows/lot_summary gom lượng/tiền các lô của mỗi transaction.
-- Luồng 3: account_summary gom Nợ/Có riêng; transaction_rows chọn dữ liệu lô, thiếu lô mới fallback transaction.
-- Luồng 4: header_totals/result_rows cộng phiếu; SELECT trả detail và đối soát lượng/tiền/TK, sai số 0,000001.
-- Ví dụ một lô: quantity=3 cái, unit_cost=120 đồng/cái (giá xuất), unit_cost_at_time=100 đồng/cái (giá tồn gốc).
-- Tiền xuất amount=3 cái×120 đồng/cái=360 đồng; tiền giảm tồn inventory_amount=3×100=300 đồng.
-- Chênh lệch cost_variance_amount=360-300=60 đồng; 60 là phần lệch đã nằm trong 360, không cộng lại.
-- DOCUMENT-CANCEL: lượng -3 cái, tiền xuất -360 đồng, tiền tồn -300 đồng, chênh lệch -60 đồng.
-- LSX/ref lấy transaction; adjustmentType lấy header ADJ-OUT. Lô lượng 0 có thể ghi đè tiền transaction, xem CTE.

WITH candidate_headers AS MATERIALIZED (
    SELECT ih.*
    FROM {schema}.inv_header ih
    WHERE ih.company_id = :companyId AND ih.status = 1
        AND ih.transaction IN ('GI', 'ADJ-OUT', 'TRANSFER')
        AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
        AND ('#' IN (:transactionTypeCodes) OR UPPER(ih.trans_code) IN (:transactionTypeCodes))
        AND ('#' IN (:transactionTypes) OR UPPER(ih.trans_type) IN (:transactionTypes))
        AND (:includeReturns OR ih.transaction <> 'GI' OR UPPER(COALESCE(ih.trans_type, '')) <> 'GI-RET')
        AND (CAST(:fromDocumentDate AS timestamp) IS NULL
            OR ih.document_date >= CAST(:fromDocumentDate AS timestamp))
        AND (CAST(:toDocumentDate AS timestamp) IS NULL
            OR ih.document_date <= CAST(:toDocumentDate AS timestamp))
        AND ('#' IN (:documentNumbers) OR ih.document_no IN (:documentNumbers))
        AND ('#' IN (:documentCodes) OR ih.code IN (:documentCodes))
        AND (CAST(:canceled AS boolean) IS NULL
            OR COALESCE(ih.canceled, FALSE) = CAST(:canceled AS boolean))
),
-- Xét filter trên transaction/lô/TK để chọn phiếu, không quyết định cắt detail của phiếu.
-- EXISTS có nghĩa là chỉ cần có một dòng lô/TK khớp; không ghép tất cả lô/TK vào để nhân dòng hàng.
-- -1 trong danh sách ID hoặc # trong danh sách mã bỏ bộ lọc đó; canceled=NULL không loại riêng phiếu đã hủy.
matching_headers AS MATERIALIZED (
    SELECT
        DISTINCT ih.id,
        ih.document_date,
        ih.code
    FROM candidate_headers ih
    JOIN {schema}.inv_transaction it
        ON it.company_id = :companyId AND it.inv_header_id = ih.id AND it.status = 1
    LEFT JOIN {schema}.item item ON item.company_id = :companyId AND item.id = it.item_id
    LEFT JOIN {schema}.site site ON site.company_id = :companyId AND site.id = it.site_id
    LEFT JOIN {schema}.warehouse warehouse
        ON warehouse.company_id = :companyId AND warehouse.id = it.warehouse_id
    WHERE (-1 IN (:siteIds) OR it.site_id IN (:siteIds))
        AND (-1 IN (:itemIds) OR it.item_id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR item.code IN (:itemCodes))
        AND (-1 IN (:warehouseIds) OR it.warehouse_id IN (:warehouseIds))
        AND (-1 IN (:goodsTypeIds) OR item.goods_type_id IN (:goodsTypeIds))
        AND (-1 IN (:goodsGroupIds) OR item.goods_group_id IN (:goodsGroupIds))
        AND ('#' IN (:units) OR it.unit IN (:units))
        AND ('#' IN (:lotCodes) OR EXISTS (
            SELECT 1
            FROM {schema}.lot_transaction lt
            JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = lt.lot_id
            WHERE lt.company_id = :companyId AND lt.inv_transaction_id = it.id
                AND lt.status IN (1, 5) AND lot.code IN (:lotCodes)
                AND (ih.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE')
    ))
        AND ('#' IN (:materialAccounts) OR EXISTS (
            SELECT 1 FROM {schema}.inv_accounting account
            WHERE account.company_id = :companyId AND account.inv_transaction_id = it.id
                AND account.status = 1 AND account.type = 'CREDIT'
                AND account.accounting IN (:materialAccounts)
    ))
        AND ('#' IN (:counterpartAccounts) OR EXISTS (
            SELECT 1 FROM {schema}.inv_accounting account
            WHERE account.company_id = :companyId AND account.inv_transaction_id = it.id
                AND account.status = 1 AND account.type = 'DEBIT'
                AND account.accounting IN (:counterpartAccounts)
    ))
        AND (:allKeywords OR LOWER(CONCAT_WS(' ', ih.code, ih.document_no, ih.invoice_no, ih.description,
                it.code, it.description, item.code, item.name, site.code, site.name,
                warehouse.code, warehouse.name)) LIKE :keyword
            OR EXISTS (
            SELECT 1 FROM {schema}.lot_transaction lt
            JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = lt.lot_id
            WHERE lt.company_id = :companyId AND lt.inv_transaction_id = it.id
                AND lt.status IN (1, 5) AND LOWER(lot.code) LIKE :keyword
                AND (ih.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE')
    ))
),
-- Tổng số header khớp, độc lập số transaction/lô.
-- Ví dụ 23 phiếu khớp, limit=10 và offset=10: trả tối đa 10 phiếu, total_elements vẫn 23.
-- Số phiếu khác số transaction và số lô; SELECT cuối vẫn giữ tổng khi trang không có chi tiết.
report_totals AS (
    SELECT COUNT(*) total_elements FROM matching_headers
),
-- Cắt trang phiếu trước bước gom transactions/lots/accounts.
page_header_ids AS MATERIALIZED (
    SELECT matched.id header_id
    FROM matching_headers matched
    ORDER BY matched.document_date DESC, matched.code DESC, matched.id DESC
    LIMIT :limit OFFSET :offset
),
-- Lấy đủ transaction active của phiếu trong trang và snapshot LSX/ref; stored_amount phục vụ đối soát.
page_transactions AS MATERIALIZED (
    SELECT
        ih.id header_id,
        ih.transaction,
        ih.trans_type,
        ih.code document_code,
            CASE WHEN ih.transaction = 'ADJ-OUT' THEN ih.type END adjustment_type,
        ih.document_no,
        ih.invoice_no,
        ih.document_date,
        ih.description header_description,
        ih.ref_type,
        ih.ref_code,
        COALESCE(ih.canceled, FALSE) canceled,
        it.id inv_transaction_id,
        it.code transaction_code,
        it.item_id,
        it.site_id,
        it.to_site_id,
        it.warehouse_id,
        it.location_id,
        it.unit,
        it.pricing_method,
        it.quantity requested_quantity,
        it.unit_cost transaction_unit_cost,
        it.cost_variance_amount stored_cost_variance_amount,
        COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0)) stored_amount,
        it.description transaction_description,
        it.prd_ord_id,
        it.prd_ord_code,
        COALESCE(it.ref_type, ih.ref_type) line_ref_type,
        COALESCE(it.ref_code, ih.ref_code) line_ref_code,
        COALESCE(it.ref_header_code, CASE WHEN ih.ref_type = 'AUDIT' THEN ih.ref_code END) ref_header_code,
        it.ref_id,
        item.code item_code,
        item.name item_name,
        item.goods_type_id,
        item.goods_group_id,
        goods_type.code goods_type_code,
        goods_type.name goods_type_name,
        goods_group.code goods_group_code,
        goods_group.name goods_group_name,
        site.code site_code,
        site.name site_name,
        warehouse.code warehouse_code,
        warehouse.name warehouse_name,
        location.code location_code,
        location.name location_name
    FROM page_header_ids page
    JOIN candidate_headers ih ON ih.id = page.header_id
    JOIN {schema}.inv_transaction it
        ON it.company_id = :companyId AND it.inv_header_id = ih.id AND it.status = 1
    LEFT JOIN {schema}.item item ON item.company_id = :companyId AND item.id = it.item_id
    LEFT JOIN {schema}.category goods_type
        ON goods_type.company_id = :companyId AND goods_type.id = item.goods_type_id
    LEFT JOIN {schema}.category goods_group
        ON goods_group.company_id = :companyId AND goods_group.id = item.goods_group_id
    LEFT JOIN {schema}.site site ON site.company_id = :companyId AND site.id = it.site_id
    LEFT JOIN {schema}.warehouse warehouse
        ON warehouse.company_id = :companyId AND warehouse.id = it.warehouse_id
    LEFT JOIN {schema}.warehouse_location location
        ON location.company_id = :companyId AND location.id = it.location_id
),
-- Lô status 1/5; TRANSFER chỉ SOURCE. Giá xuất và giá gốc unit_cost_at_time được giữ riêng.
-- Giá xuất ưu tiên lt.unit_cost → giá transaction → giá lô → 0.
-- Giá gốc ưu tiên lt.unit_cost_at_time → lt.unit_cost → giá lô → 0; giá bằng 0 vẫn được giữ.
-- Các giá này nhân lượng từng lô; không lấy total_amount từ lot_transaction vì bảng này không có cột đó.
lot_rows AS MATERIALIZED (
    SELECT
        tx.header_id,
        tx.inv_transaction_id,
        lt.id lot_transaction_id,
        lt.lot_id,
        lot.code lot_code,
        lt.site_id,
        site.code site_code,
        site.name site_name,
        lt.warehouse_id,
        warehouse.code warehouse_code,
        warehouse.name warehouse_name,
        lt.location_id,
        location.code location_code,
        location.name location_name,
        COALESCE(lt.unit, tx.unit, lot.unit) unit,
            CASE WHEN tx.ref_type = 'DOCUMENT-CANCEL' THEN - COALESCE(lt.quantity, 0)
                ELSE COALESCE(lt.quantity, 0) END quantity,
        COALESCE(lt.unit_cost, tx.transaction_unit_cost, lot.unit_cost, 0) unit_cost,
        COALESCE(lt.unit_cost_at_time, lt.unit_cost, lot.unit_cost, 0) original_unit_cost
    FROM page_transactions tx
    JOIN {schema}.lot_transaction lt
        ON lt.company_id = :companyId AND lt.inv_transaction_id = tx.inv_transaction_id
        AND lt.status IN (1, 5)
    -- TRANSFER có cả SOURCE/TARGET trên cùng inv_transaction; bảng kê xuất chỉ lấy SOURCE để không nhân đôi
    -- số lượng và giá trị theo các cặp lô.
        AND (tx.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE')
    LEFT JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = lt.lot_id
    LEFT JOIN {schema}.site site ON site.company_id = :companyId AND site.id = lt.site_id
    LEFT JOIN {schema}.warehouse warehouse
        ON warehouse.company_id = :companyId AND warehouse.id = lt.warehouse_id
    LEFT JOIN {schema}.warehouse_location location
        ON location.company_id = :companyId AND location.id = lt.location_id
),
-- q là quantity từng lô (cái); giá xuất là unit_cost, giá tồn gốc là original_unit_cost (đồng/cái).
-- amount=SUM(q×giá xuất), inventory_amount=SUM(q×giá tồn gốc); cost_variance_amount=amount-inventory_amount.
-- Lô 3 cái, giá xuất 120 đồng/cái, giá gốc 100 đồng/cái: xuất 360 đồng, giảm tồn 300 đồng, lệch 60 đồng.
-- Nhiều lô thì cộng từng tiền lô, không nhân tổng lượng với giá một lô bất kỳ; khác giá bật mixed_lot_costs.
lot_summary AS MATERIALIZED (
    SELECT
        inv_transaction_id,
        SUM(quantity) quantity,
        SUM(quantity * unit_cost) amount,
        SUM(quantity * original_unit_cost) inventory_amount,
        SUM(quantity * (unit_cost - original_unit_cost)) cost_variance_amount,
            CASE WHEN COUNT(DISTINCT unit_cost) = 1 THEN MAX(unit_cost) ELSE NULL END unit_cost,
        COUNT(DISTINCT unit_cost) > 1 mixed_lot_costs,
        JSONB_AGG(JSONB_BUILD_OBJECT(
            'lotTransactionId', lot_transaction_id, 'lotId', lot_id, 'lotCode', lot_code,
            'siteId', site_id, 'siteCode', site_code, 'siteName', site_name,
            'warehouseId', warehouse_id, 'warehouseCode', warehouse_code, 'warehouseName', warehouse_name,
            'locationId', location_id, 'locationCode', location_code, 'locationName', location_name,
            'unit', unit, 'quantity', quantity, 'unitCost', unit_cost,
            'originalUnitCost', original_unit_cost,
            'amount', quantity * unit_cost,
            'inventoryAmount', quantity * original_unit_cost,
            'costVarianceAmount', quantity * (unit_cost - original_unit_cost)
        ) ORDER BY lot_transaction_id)::text lots
    FROM lot_rows
    GROUP BY inv_transaction_id
),
-- Gom accounting riêng với lô để tránh tích số dòng; giữ cả ref_type của Nợ/Có active.
account_summary AS MATERIALIZED (
    SELECT
        account.inv_transaction_id,
        COALESCE(JSONB_AGG(JSONB_BUILD_OBJECT(
                'accountingId', account.id, 'accountCode', account.accounting, 'segmentId', account.segment_id,
                'refType', account.ref_type, 'amount', account.amount, 'description', account.description
            ) ORDER BY account.id) FILTER (WHERE account.type = 'DEBIT'), '[]'::jsonb)::text debit_accounts,
        COALESCE(JSONB_AGG(JSONB_BUILD_OBJECT(
                'accountingId', account.id, 'accountCode', account.accounting, 'segmentId', account.segment_id,
                'refType', account.ref_type, 'amount', account.amount, 'description', account.description
            ) ORDER BY account.id) FILTER (WHERE account.type = 'CREDIT'), '[]'::jsonb)::text credit_accounts,
        COUNT(*) FILTER (WHERE account.type = 'DEBIT') debit_count,
        COUNT(*) FILTER (WHERE account.type = 'CREDIT') credit_count,
        COALESCE(SUM(account.amount) FILTER (WHERE account.type = 'DEBIT'), 0) debit_total,
        COALESCE(SUM(account.amount) FILTER (WHERE account.type = 'CREDIT'), 0) credit_total
    FROM {schema}.inv_accounting account
    JOIN page_transactions tx ON tx.inv_transaction_id = account.inv_transaction_id
    WHERE account.company_id = :companyId AND account.status = 1
        AND account.type IN ('DEBIT', 'CREDIT')
    GROUP BY account.inv_transaction_id
),
-- Có lot summary thì ưu tiên lot; không có mới fallback transaction. Giá trị 0 không phải NULL: điều chỉnh
-- legacy lượng 0 có thể ghi đè stored_amount khác 0, cần đối soát riêng.
transaction_rows AS MATERIALIZED (
    SELECT
        tx.*,
        COALESCE(lot.quantity,
            CASE WHEN tx.ref_type = 'DOCUMENT-CANCEL' THEN - COALESCE(tx.requested_quantity, 0)
                ELSE COALESCE(tx.requested_quantity, 0) END) quantity,
        COALESCE(lot.amount,
            CASE WHEN tx.ref_type = 'DOCUMENT-CANCEL' THEN - COALESCE(tx.stored_amount, 0)
                ELSE COALESCE(tx.stored_amount, 0) END) amount,
        COALESCE(lot.inventory_amount,
        COALESCE(lot.amount,
                CASE WHEN tx.ref_type = 'DOCUMENT-CANCEL' THEN - COALESCE(tx.stored_amount, 0)
                    ELSE COALESCE(tx.stored_amount, 0) END)
        - COALESCE(tx.stored_cost_variance_amount, 0)) inventory_amount,
        COALESCE(lot.cost_variance_amount, tx.stored_cost_variance_amount, 0) cost_variance_amount,
        COALESCE(lot.unit_cost, tx.transaction_unit_cost, 0) unit_cost,
        COALESCE(lot.mixed_lot_costs, FALSE) mixed_lot_costs,
        COALESCE(lot.lots, '[]') lots,
        COALESCE(account.debit_accounts, '[]') debit_accounts,
        COALESCE(account.credit_accounts, '[]') credit_accounts,
        COALESCE(account.debit_count, 0) debit_count,
        COALESCE(account.credit_count, 0) credit_count,
        COALESCE(account.debit_total, 0) debit_total,
        COALESCE(account.credit_total, 0) credit_total
    FROM page_transactions tx
    LEFT JOIN lot_summary lot ON lot.inv_transaction_id = tx.inv_transaction_id
    LEFT JOIN account_summary account ON account.inv_transaction_id = tx.inv_transaction_id
),
-- Tổng tiền mọi transaction; nhiều đơn vị thì không trả tổng lượng chung.
-- Một transaction có hai lô vẫn chỉ cộng tổng transaction một lần vào phiếu.
-- Ví dụ dòng A tổng 80 đồng và dòng B tổng 50 đồng → phiếu 130 đồng, không cộng lại tiền trong mảng lots.
-- Nếu transaction khác unit thì tổng lượng phiếu NULL và mixed_units=true; tổng tiền vẫn được cộng.
header_totals AS MATERIALIZED (
    SELECT
        header_id,
        COUNT(*) transaction_count,
            CASE WHEN COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(unit)), ''), '#')) = 1
                THEN SUM(quantity) ELSE NULL END total_quantity,
        COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(unit)), ''), '#')) > 1 mixed_units,
        SUM(amount) total_amount
    FROM transaction_rows
    GROUP BY header_id
),
-- Nối tổng header vào từng transaction; bước cuối xét matched/accounting với tolerance 0,000001.
-- Tổng phiếu lặp lại trên các dòng hàng để Java ghép thành một phiếu; không SUM tổng phiếu thêm lần nữa.
-- BALANCED=cân Nợ/Có; MULTIPLE_ACCOUNTS=cân nhưng có nhiều dòng TK; UNBALANCED=lệch;
-- MISSING=thiếu Nợ hoặc Có; NOT_APPLICABLE=chuyển kho trong cùng nhà máy không cần xét ở đây.
result_rows AS (
    SELECT
        tx.*,
        totals.transaction_count,
        totals.total_quantity,
        totals.mixed_units,
        totals.total_amount
    FROM transaction_rows tx
    JOIN header_totals totals ON totals.header_id = tx.header_id
)
-- Ví dụ requested_quantity transaction=3 cái, SUM(quantity lô)=3 cái: chênh lượng 0 nên quantity_matched=true.
-- Stored_amount transaction=360 đồng, SUM(tiền lô)=360 đồng: chênh tiền 0 nên amount_matched=true.
-- Tiền transaction 360 đồng nhưng tiền lô 300 đồng: chênh 60 đồng, amount_matched=false.
-- Tổng Nợ/Có accounting cùng 360 đồng vẫn BALANCED riêng: cân Nợ/Có không chứng minh transaction khớp lô.
-- Sai số lượng/tiền so theo trị tuyệt đối phải <0,000001; bằng ngưỡng là lệch. Cùng site TRANSFER: NOT_APPLICABLE.
SELECT
    result.*,
    ABS(ABS(COALESCE(result.requested_quantity, 0)) - ABS(result.quantity)) < 0.000001 quantity_matched,
    ABS(ABS(COALESCE(result.stored_amount, 0)) - ABS(result.amount)) < 0.000001 amount_matched,
        CASE WHEN result.transaction = 'TRANSFER'
        AND COALESCE(result.to_site_id, result.site_id) = result.site_id
            THEN 'NOT_APPLICABLE'
            WHEN result.debit_count = 0 OR result.credit_count = 0 THEN 'MISSING'
            WHEN ABS(result.debit_total - result.credit_total) >= 0.000001 THEN 'UNBALANCED'
            WHEN result.debit_count > 1 OR result.credit_count > 1 THEN 'MULTIPLE_ACCOUNTS'
            ELSE 'BALANCED' END accounting_status,
    NOT (result.transaction = 'TRANSFER'
        AND COALESCE(result.to_site_id, result.site_id) = result.site_id)
    AND result.debit_count > 0 AND result.credit_count > 0
    AND ABS(result.debit_total - result.credit_total) < 0.000001 accounting_balanced,
    totals.total_elements
FROM report_totals totals
LEFT JOIN result_rows result ON TRUE
ORDER BY result.document_date DESC, result.document_code DESC, result.header_id DESC,
result.item_code, result.inv_transaction_id

*/

-- BẢNG KÊ PHIẾU XUẤT
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để xem từng phiếu xuất, hàng trên phiếu và các lô đã xuất của từng hàng.
-- Ba cấp dữ liệu: đầu phiếu (header) → dòng hàng (transaction) → các phần xuất theo lô (lots).
-- Nhà máy (site) chứa các kho; LSX là lệnh sản xuất; TK là tài khoản Nợ/Có.
-- GI=phiếu xuất, ADJ-OUT=điều chỉnh giảm; TRANSFER chỉ lấy SOURCE là phía xuất của chuyển kho.
-- GI-RET là loại xuất trả: chỉ được chọn khi includeReturns=true; không bật thì bỏ loại này.
-- Header status=1, transaction status=1 và lô status 1/5 được lấy theo các điều kiện bên dưới.
-- Ngày lọc là document_date của phiếu; không mặc định giống ngày trans_date của lịch sử hàng hóa.
-- Lọc hàng A chọn các phiếu có A, rồi trả đủ dòng hàng/lô hợp lệ trên mỗi phiếu được chọn.
-- limit=10 là tối đa 10 phiếu, không giới hạn 10 lô; total_elements đếm phiếu khớp trước cắt trang.
-- Khác lịch sử hàng hóa: phiếu xuất bình thường trả lượng và tiền dương, phiếu đảo trả âm.
-- canceled đánh dấu phiếu gốc đã hủy; DOCUMENT-CANCEL là phiếu đảo, không phải cùng một cờ.
-- Tiền xuất (amount) theo giá xuất; tiền giảm tồn (inventory_amount) theo giá gốc ghi lúc xuất.
-- cost_variance_amount là phần chênh giữa hai số tiền; unit_cost là giá mỗi đơn vị, không phải tổng tiền.
-- Ví dụ hai lô cùng đơn vị: L1 2 cái giá xuất 10, giá gốc 8; L2 3 cái giá xuất 20, giá gốc 15 đồng/cái.
-- Tổng lượng=2+3=5 cái; tiền xuất=2×10+3×20=80 đồng; tiền giảm tồn=2×8+3×15=61 đồng.
-- Chênh=80-61=19 đồng; 19 đã nằm trong 80, không cộng lại thành 99 đồng.
-- Hai giá xuất 10 và 20 khác nhau → mixed_lot_costs=true; xem giá từng lô, không lấy một giá nhân 5.
-- quantity_matched/amount_matched so độ lớn transaction và tổng lô với sai số <0,000001.
-- Ví dụ lượng khớp nhưng tiền lệch: transaction 5 cái/70 đồng, lô 5 cái/80 đồng → true/false.
-- accounting_status chỉ kiểm tra Nợ/Có; hai bên cùng 80 đồng vẫn có thể khác transaction 70 đồng.
-- Có tổng lô bằng 0 vẫn ưu tiên 0; không tự thay bằng tiền transaction khác 0. Đây là giới hạn hiện tại.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: phiếu → transaction → lô, phân biệt tiền xuất, tiền giảm tồn gốc và chênh lệch giá.
-- Đầu vào: companyId, ngày document_date/bộ lọc/page; GI-RET chỉ có khi includeReturns=true.
-- Nguồn: header đã duyệt GI/ADJ-OUT/TRANSFER, transaction active; lô status 1/5, chuyển kho lấy SOURCE.
-- Luồng 1: candidate_headers/matching_headers lọc phiếu; report_totals/page_header_ids đếm và cắt trang phiếu.
-- Luồng 2: page_transactions lấy đủ dòng; lot_rows/lot_summary gom lượng/tiền các lô của mỗi transaction.
-- Luồng 3: account_summary gom Nợ/Có riêng; transaction_rows chọn dữ liệu lô, thiếu lô mới fallback transaction.
-- Luồng 4: header_totals/result_rows cộng phiếu; SELECT trả detail và đối soát lượng/tiền/TK, sai số 0,000001.
-- Ví dụ một lô: quantity=3 cái, unit_cost=120 đồng/cái (giá xuất), unit_cost_at_time=100 đồng/cái (giá tồn gốc).
-- Tiền xuất amount=3 cái×120 đồng/cái=360 đồng; tiền giảm tồn inventory_amount=3×100=300 đồng.
-- Chênh lệch cost_variance_amount=360-300=60 đồng; 60 là phần lệch đã nằm trong 360, không cộng lại.
-- DOCUMENT-CANCEL: lượng -3 cái, tiền xuất -360 đồng, tiền tồn -300 đồng, chênh lệch -60 đồng.
-- LSX/ref lấy transaction; adjustmentType lấy header ADJ-OUT. Lô lượng 0 có thể ghi đè tiền transaction, xem CTE.

WITH candidate_headers AS MATERIALIZED (
    SELECT ih.*
    FROM {schema}.inv_header ih
    WHERE ih.company_id = :companyId AND ih.status = 1
        AND ih.transaction IN ('GI', 'ADJ-OUT', 'TRANSFER')
        AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
        AND ('#' IN (:transactionTypeCodes) OR UPPER(ih.trans_code) IN (:transactionTypeCodes))
        AND ('#' IN (:transactionTypes) OR UPPER(ih.trans_type) IN (:transactionTypes))
        AND (:includeReturns OR ih.transaction <> 'GI' OR UPPER(COALESCE(ih.trans_type, '')) <> 'GI-RET')
        AND (CAST(:fromDocumentDate AS timestamp) IS NULL
            OR ih.document_date >= CAST(:fromDocumentDate AS timestamp))
        AND (CAST(:toDocumentDate AS timestamp) IS NULL
            OR ih.document_date <= CAST(:toDocumentDate AS timestamp))
        AND ('#' IN (:documentNumbers) OR ih.document_no IN (:documentNumbers))
        AND ('#' IN (:documentCodes) OR ih.code IN (:documentCodes))
        AND (CAST(:canceled AS boolean) IS NULL
            OR COALESCE(ih.canceled, FALSE) = CAST(:canceled AS boolean))
),
-- Xét filter trên transaction/lô/TK để chọn phiếu, không quyết định cắt detail của phiếu.
-- EXISTS có nghĩa là chỉ cần có một dòng lô/TK khớp; không ghép tất cả lô/TK vào để nhân dòng hàng.
-- -1 trong danh sách ID hoặc # trong danh sách mã bỏ bộ lọc đó; canceled=NULL không loại riêng phiếu đã hủy.
md_items AS (
    SELECT id, code, name, goods_type_id, goods_group_id
    FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'items')
        AS item(id bigint, code varchar, name varchar, goods_type_id bigint, goods_group_id bigint)
),
md_sites AS (
    SELECT id, code, name
    FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'sites')
        AS site(id bigint, code varchar, name varchar)
),
md_warehouses AS (
    SELECT id, code, name
    FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'warehouses')
        AS warehouse(id bigint, code varchar, name varchar)
),
matching_headers AS MATERIALIZED (
    SELECT
        DISTINCT ih.id,
        ih.document_date,
        ih.code
    FROM candidate_headers ih
    JOIN {schema}.inv_transaction it
        ON it.company_id = :companyId AND it.inv_header_id = ih.id AND it.status = 1
    LEFT JOIN md_items item ON item.id = it.item_id
    LEFT JOIN md_sites site ON site.id = it.site_id
    LEFT JOIN md_warehouses warehouse
        ON warehouse.id = it.warehouse_id
    WHERE (-1 IN (:siteIds) OR it.site_id IN (:siteIds))
        AND (-1 IN (:itemIds) OR it.item_id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR item.code IN (:itemCodes))
        AND (-1 IN (:warehouseIds) OR it.warehouse_id IN (:warehouseIds))
        AND (-1 IN (:goodsTypeIds) OR item.goods_type_id IN (:goodsTypeIds))
        AND (-1 IN (:goodsGroupIds) OR item.goods_group_id IN (:goodsGroupIds))
        AND ('#' IN (:units) OR it.unit IN (:units))
        AND ('#' IN (:lotCodes) OR EXISTS (
            SELECT 1
            FROM {schema}.lot_transaction lt
            JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = lt.lot_id
            WHERE lt.company_id = :companyId AND lt.inv_transaction_id = it.id
                AND lt.status IN (1, 5) AND lot.code IN (:lotCodes)
                AND (ih.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE')
    ))
        AND ('#' IN (:materialAccounts) OR EXISTS (
            SELECT 1 FROM {schema}.inv_accounting account
            WHERE account.company_id = :companyId AND account.inv_transaction_id = it.id
                AND account.status = 1 AND account.type = 'CREDIT'
                AND account.accounting IN (:materialAccounts)
    ))
        AND ('#' IN (:counterpartAccounts) OR EXISTS (
            SELECT 1 FROM {schema}.inv_accounting account
            WHERE account.company_id = :companyId AND account.inv_transaction_id = it.id
                AND account.status = 1 AND account.type = 'DEBIT'
                AND account.accounting IN (:counterpartAccounts)
    ))
        AND (:allKeywords OR LOWER(CONCAT_WS(' ', ih.code, ih.document_no, ih.invoice_no, ih.description,
                it.code, it.description, item.code, item.name, site.code, site.name,
                warehouse.code, warehouse.name)) LIKE :keyword
            OR EXISTS (
            SELECT 1 FROM {schema}.lot_transaction lt
            JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = lt.lot_id
            WHERE lt.company_id = :companyId AND lt.inv_transaction_id = it.id
                AND lt.status IN (1, 5) AND LOWER(lot.code) LIKE :keyword
                AND (ih.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE')
    ))
),
-- Tổng số header khớp, độc lập số transaction/lô.
-- Ví dụ 23 phiếu khớp, limit=10 và offset=10: trả tối đa 10 phiếu, total_elements vẫn 23.
-- Số phiếu khác số transaction và số lô; SELECT cuối vẫn giữ tổng khi trang không có chi tiết.
report_totals AS (
    SELECT COUNT(*) total_elements FROM matching_headers
),
-- Cắt trang phiếu trước bước gom transactions/lots/accounts.
page_header_ids AS MATERIALIZED (
    SELECT matched.id header_id
    FROM matching_headers matched
    ORDER BY matched.document_date DESC, matched.code DESC, matched.id DESC
    LIMIT :limit OFFSET :offset
),
-- Lấy đủ transaction active của phiếu trong trang và snapshot LSX/ref; stored_amount phục vụ đối soát.
page_transactions AS MATERIALIZED (
    SELECT
        ih.id header_id,
        ih.transaction,
        ih.trans_type,
        ih.code document_code,
            CASE WHEN ih.transaction = 'ADJ-OUT' THEN ih.type END adjustment_type,
        ih.document_no,
        ih.invoice_no,
        ih.document_date,
        ih.description header_description,
        ih.ref_type,
        ih.ref_code,
        COALESCE(ih.canceled, FALSE) canceled,
        it.id inv_transaction_id,
        it.code transaction_code,
        it.item_id,
        it.site_id,
        it.to_site_id,
        it.warehouse_id,
        it.location_id,
        it.unit,
        it.pricing_method,
        it.quantity requested_quantity,
        it.unit_cost transaction_unit_cost,
        it.cost_variance_amount stored_cost_variance_amount,
        COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0)) stored_amount,
        it.description transaction_description,
        it.prd_ord_id,
        it.prd_ord_code,
        COALESCE(it.ref_type, ih.ref_type) line_ref_type,
        COALESCE(it.ref_code, ih.ref_code) line_ref_code,
        COALESCE(it.ref_header_code, CASE WHEN ih.ref_type = 'AUDIT' THEN ih.ref_code END) ref_header_code,
        it.ref_id
    FROM page_header_ids page
    JOIN candidate_headers ih ON ih.id = page.header_id
    JOIN {schema}.inv_transaction it
        ON it.company_id = :companyId AND it.inv_header_id = ih.id AND it.status = 1
        AND (-1 IN (:itemIds) OR it.item_id IN (:itemIds))
),
-- Lô status 1/5; TRANSFER chỉ SOURCE. Giá xuất và giá gốc unit_cost_at_time được giữ riêng.
-- Giá xuất ưu tiên lt.unit_cost → giá transaction → giá lô → 0.
-- Giá gốc ưu tiên lt.unit_cost_at_time → lt.unit_cost → giá lô → 0; giá bằng 0 vẫn được giữ.
-- Các giá này nhân lượng từng lô; không lấy total_amount từ lot_transaction vì bảng này không có cột đó.
lot_rows AS MATERIALIZED (
    SELECT
        tx.header_id,
        tx.inv_transaction_id,
        lt.id lot_transaction_id,
        lt.lot_id,
        lot.code lot_code,
        lt.site_id,
        lt.warehouse_id,
        lt.location_id,
        COALESCE(lt.unit, tx.unit, lot.unit) unit,
            CASE WHEN tx.ref_type = 'DOCUMENT-CANCEL' THEN - COALESCE(lt.quantity, 0)
                ELSE COALESCE(lt.quantity, 0) END quantity,
        COALESCE(lt.unit_cost, tx.transaction_unit_cost, lot.unit_cost, 0) unit_cost,
        COALESCE(lt.unit_cost_at_time, lt.unit_cost, lot.unit_cost, 0) original_unit_cost
    FROM page_transactions tx
    JOIN {schema}.lot_transaction lt
        ON lt.company_id = :companyId AND lt.inv_transaction_id = tx.inv_transaction_id
        AND lt.status IN (1, 5)
    -- TRANSFER có cả SOURCE/TARGET trên cùng inv_transaction; bảng kê xuất chỉ lấy SOURCE để không nhân đôi
    -- số lượng và giá trị theo các cặp lô.
        AND (tx.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE')
    LEFT JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = lt.lot_id
),
-- q là quantity từng lô (cái); giá xuất là unit_cost, giá tồn gốc là original_unit_cost (đồng/cái).
-- amount=SUM(q×giá xuất), inventory_amount=SUM(q×giá tồn gốc); cost_variance_amount=amount-inventory_amount.
-- Lô 3 cái, giá xuất 120 đồng/cái, giá gốc 100 đồng/cái: xuất 360 đồng, giảm tồn 300 đồng, lệch 60 đồng.
-- Nhiều lô thì cộng từng tiền lô, không nhân tổng lượng với giá một lô bất kỳ; khác giá bật mixed_lot_costs.
lot_summary AS MATERIALIZED (
    SELECT
        inv_transaction_id,
        SUM(quantity) quantity,
        SUM(quantity * unit_cost) amount,
        SUM(quantity * original_unit_cost) inventory_amount,
        SUM(quantity * (unit_cost - original_unit_cost)) cost_variance_amount,
            CASE WHEN COUNT(DISTINCT unit_cost) = 1 THEN MAX(unit_cost) ELSE NULL END unit_cost,
        COUNT(DISTINCT unit_cost) > 1 mixed_lot_costs,
        JSONB_AGG(JSONB_BUILD_OBJECT(
            'lotTransactionId', lot_transaction_id, 'lotId', lot_id, 'lotCode', lot_code,
            'siteId', site_id,
            'warehouseId', warehouse_id,
            'locationId', location_id,
            'unit', unit, 'quantity', quantity, 'unitCost', unit_cost,
            'originalUnitCost', original_unit_cost,
            'amount', quantity * unit_cost,
            'inventoryAmount', quantity * original_unit_cost,
            'costVarianceAmount', quantity * (unit_cost - original_unit_cost)
        ) ORDER BY lot_transaction_id)::text lots
    FROM lot_rows
    GROUP BY inv_transaction_id
),
-- Gom accounting riêng với lô để tránh tích số dòng; giữ cả ref_type của Nợ/Có active.
account_summary AS MATERIALIZED (
    SELECT
        account.inv_transaction_id,
        COALESCE(JSONB_AGG(JSONB_BUILD_OBJECT(
                'accountingId', account.id, 'accountCode', account.accounting, 'segmentId', account.segment_id,
                'refType', account.ref_type, 'amount', account.amount, 'description', account.description
            ) ORDER BY account.id) FILTER (WHERE account.type = 'DEBIT'), '[]'::jsonb)::text debit_accounts,
        COALESCE(JSONB_AGG(JSONB_BUILD_OBJECT(
                'accountingId', account.id, 'accountCode', account.accounting, 'segmentId', account.segment_id,
                'refType', account.ref_type, 'amount', account.amount, 'description', account.description
            ) ORDER BY account.id) FILTER (WHERE account.type = 'CREDIT'), '[]'::jsonb)::text credit_accounts,
        COUNT(*) FILTER (WHERE account.type = 'DEBIT') debit_count,
        COUNT(*) FILTER (WHERE account.type = 'CREDIT') credit_count,
        COALESCE(SUM(account.amount) FILTER (WHERE account.type = 'DEBIT'), 0) debit_total,
        COALESCE(SUM(account.amount) FILTER (WHERE account.type = 'CREDIT'), 0) credit_total
    FROM {schema}.inv_accounting account
    JOIN page_transactions tx ON tx.inv_transaction_id = account.inv_transaction_id
    WHERE account.company_id = :companyId AND account.status = 1
        AND account.type IN ('DEBIT', 'CREDIT')
    GROUP BY account.inv_transaction_id
),
-- Có lot summary thì ưu tiên lot; không có mới fallback transaction. Giá trị 0 không phải NULL: điều chỉnh
-- legacy lượng 0 có thể ghi đè stored_amount khác 0, cần đối soát riêng.
transaction_rows AS MATERIALIZED (
    SELECT
        tx.*,
        COALESCE(lot.quantity,
            CASE WHEN tx.ref_type = 'DOCUMENT-CANCEL' THEN - COALESCE(tx.requested_quantity, 0)
                ELSE COALESCE(tx.requested_quantity, 0) END) quantity,
        COALESCE(lot.amount,
            CASE WHEN tx.ref_type = 'DOCUMENT-CANCEL' THEN - COALESCE(tx.stored_amount, 0)
                ELSE COALESCE(tx.stored_amount, 0) END) amount,
        COALESCE(lot.inventory_amount,
        COALESCE(lot.amount,
                CASE WHEN tx.ref_type = 'DOCUMENT-CANCEL' THEN - COALESCE(tx.stored_amount, 0)
                    ELSE COALESCE(tx.stored_amount, 0) END)
        - COALESCE(tx.stored_cost_variance_amount, 0)) inventory_amount,
        COALESCE(lot.cost_variance_amount, tx.stored_cost_variance_amount, 0) cost_variance_amount,
        COALESCE(lot.unit_cost, tx.transaction_unit_cost, 0) unit_cost,
        COALESCE(lot.mixed_lot_costs, FALSE) mixed_lot_costs,
        COALESCE(lot.lots, '[]') lots,
        COALESCE(account.debit_accounts, '[]') debit_accounts,
        COALESCE(account.credit_accounts, '[]') credit_accounts,
        COALESCE(account.debit_count, 0) debit_count,
        COALESCE(account.credit_count, 0) credit_count,
        COALESCE(account.debit_total, 0) debit_total,
        COALESCE(account.credit_total, 0) credit_total
    FROM page_transactions tx
    LEFT JOIN lot_summary lot ON lot.inv_transaction_id = tx.inv_transaction_id
    LEFT JOIN account_summary account ON account.inv_transaction_id = tx.inv_transaction_id
),
-- Tổng tiền mọi transaction; nhiều đơn vị thì không trả tổng lượng chung.
-- Một transaction có hai lô vẫn chỉ cộng tổng transaction một lần vào phiếu.
-- Ví dụ dòng A tổng 80 đồng và dòng B tổng 50 đồng → phiếu 130 đồng, không cộng lại tiền trong mảng lots.
-- Nếu transaction khác unit thì tổng lượng phiếu NULL và mixed_units=true; tổng tiền vẫn được cộng.
header_totals AS MATERIALIZED (
    SELECT
        header_id,
        COUNT(*) transaction_count,
            CASE WHEN COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(unit)), ''), '#')) = 1
                THEN SUM(quantity) ELSE NULL END total_quantity,
        COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(unit)), ''), '#')) > 1 mixed_units,
        SUM(amount) total_amount
    FROM transaction_rows
    GROUP BY header_id
),
-- Nối tổng header vào từng transaction; bước cuối xét matched/accounting với tolerance 0,000001.
-- Tổng phiếu lặp lại trên các dòng hàng để Java ghép thành một phiếu; không SUM tổng phiếu thêm lần nữa.
-- BALANCED=cân Nợ/Có; MULTIPLE_ACCOUNTS=cân nhưng có nhiều dòng TK; UNBALANCED=lệch;
-- MISSING=thiếu Nợ hoặc Có; NOT_APPLICABLE=chuyển kho trong cùng nhà máy không cần xét ở đây.
result_rows AS (
    SELECT
        tx.*,
        totals.transaction_count,
        totals.total_quantity,
        totals.mixed_units,
        totals.total_amount
    FROM transaction_rows tx
    JOIN header_totals totals ON totals.header_id = tx.header_id
)
-- Ví dụ requested_quantity transaction=3 cái, SUM(quantity lô)=3 cái: chênh lượng 0 nên quantity_matched=true.
-- Stored_amount transaction=360 đồng, SUM(tiền lô)=360 đồng: chênh tiền 0 nên amount_matched=true.
-- Tiền transaction 360 đồng nhưng tiền lô 300 đồng: chênh 60 đồng, amount_matched=false.
-- Tổng Nợ/Có accounting cùng 360 đồng vẫn BALANCED riêng: cân Nợ/Có không chứng minh transaction khớp lô.
-- Sai số lượng/tiền so theo trị tuyệt đối phải <0,000001; bằng ngưỡng là lệch. Cùng site TRANSFER: NOT_APPLICABLE.
SELECT
    result.*,
    ABS(ABS(COALESCE(result.requested_quantity, 0)) - ABS(result.quantity)) < 0.000001 quantity_matched,
    ABS(ABS(COALESCE(result.stored_amount, 0)) - ABS(result.amount)) < 0.000001 amount_matched,
        CASE WHEN result.transaction = 'TRANSFER'
        AND COALESCE(result.to_site_id, result.site_id) = result.site_id
            THEN 'NOT_APPLICABLE'
            WHEN result.debit_count = 0 OR result.credit_count = 0 THEN 'MISSING'
            WHEN ABS(result.debit_total - result.credit_total) >= 0.000001 THEN 'UNBALANCED'
            WHEN result.debit_count > 1 OR result.credit_count > 1 THEN 'MULTIPLE_ACCOUNTS'
            ELSE 'BALANCED' END accounting_status,
    NOT (result.transaction = 'TRANSFER'
        AND COALESCE(result.to_site_id, result.site_id) = result.site_id)
    AND result.debit_count > 0 AND result.credit_count > 0
    AND ABS(result.debit_total - result.credit_total) < 0.000001 accounting_balanced,
    totals.total_elements
FROM report_totals totals
LEFT JOIN result_rows result ON TRUE
ORDER BY result.document_date DESC, result.document_code DESC, result.header_id DESC,
result.inv_transaction_id
