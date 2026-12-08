/** Giai đoạn 2: SQL cũ đọc danh mục Kho, giữ để đối chiếu.
-- BẢNG KÊ PHIẾU NHẬP
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để xem danh sách phiếu nhập và toàn bộ hàng nằm trên từng phiếu.
-- Đầu phiếu (header) có mã/ngày phiếu; chi tiết (detail) chứa hàng, lượng, giá, kho và tham chiếu nguồn.
-- Nhà máy (site) chứa các kho; LSX là lệnh sản xuất; TK là tài khoản hạch toán Nợ/Có.
-- GR=nhập thông thường, ADJ-IN=điều chỉnh tăng; TRANSFER chỉ lấy phía nhận (TARGET) làm dòng nhập.
-- SOURCE là phía xuất của chuyển kho, dùng tìm kho nguồn; không cộng SOURCE thêm vào lượng nhập.
-- Header status=1 mới được xét; GR/ADJ-IN cần transaction status=1, chuyển kho nhận lô status 1 hoặc 5.
-- Bộ lọc ngày dùng document_date (ngày chứng từ), không dùng trans_date (ngày giao dịch).
-- Một dòng hàng khớp bộ lọc là phiếu được chọn, sau đó lấy lại mọi chi tiết hợp lệ của phiếu.
-- Ví dụ phiếu P có A và B, phiếu Q chỉ có B: lọc A chọn P, trả cả A+B của P; không chọn Q.
-- size/limit=1 nghĩa là một phiếu, không phải một dòng hàng; total_elements là tổng phiếu khớp.
-- Tiền GR/ADJ-IN ưu tiên total_amount của transaction; thiếu (NULL) mới dùng quantity×unit_cost.
-- Ví dụ quantity=2 cái, unit_cost=10 đồng/cái, total_amount=25 đồng → lấy 25 đồng, không thay bằng 20.
-- Chuyển kho chưa có tiền transaction ở nhánh này: tiền nhập=quantity TARGET×unit_cost TARGET.
-- Phiếu nhập bình thường mang lượng/tiền dương; phiếu đảo DOCUMENT-CANCEL đổi dấu thành âm.
-- Phiếu gốc canceled=true vẫn có thể được chọn nếu bộ lọc canceled không loại nó.
-- prd_ord_code là mã LSX của từng dòng; ref_header_code/ref_id lần tới phiếu/dòng kiểm kê nguồn.
-- Không gán một mã LSX hoặc kiểm kê ở đầu phiếu cho tất cả dòng nếu nguồn từng dòng khác nhau.
-- Kết quả hạch toán: BALANCED=cân Nợ/Có, UNBALANCED=lệch, MISSING=thiếu một bên,
-- MULTIPLE_ACCOUNTS=có nhiều mã TK dù cân, NOT_APPLICABLE=không cần xét với dòng này.
-- Kiểm tra cân Nợ/Có không đồng nghĩa đã kiểm tra tổng hạch toán bằng tiền nhập của dòng.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: mỗi phiếu là một nhóm, gồm đầy đủ detail, LSX/tham chiếu và thông tin Nợ/Có.
-- Đầu vào: companyId, bộ lọc ngày document_date/dòng/tài khoản và page; chỉ header đã duyệt.
-- Nguồn: GR/ADJ-IN từ inv_transaction; TRANSFER từ lô TARGET, tra SOURCE cùng tenant/header/ref_code.
-- Luồng 1: candidate_headers → filter_lines → matching_headers chọn phiếu có ít nhất một dòng khớp.
-- Luồng 2: report_totals đếm số phiếu; page_header_ids cắt trang phiếu; receipt_lines lấy lại đủ detail.
-- Luồng 3: header_totals cộng detail; account_transaction_ids/account_by_code/account_summary gom TK riêng.
-- Luồng 4: result_rows nối mã/tên, LSX/ref transaction nguồn, adjustmentType header và kết quả đối soát.
-- Ví dụ phiếu P: dòng A quantity=2 cái/total_amount=20 đồng, dòng B=3 cái/45 đồng (tiền transaction).
-- Lọc A vẫn lấy P với cả A+B: tổng lượng=2+3=5 cái; tổng tiền=20+45=65 đồng.
-- size=1 là một phiếu trên trang; không có nghĩa chỉ trả một detail hay tổng tiền chỉ tính A.
-- Nếu unit dòng B là kg: không cộng 2 cái với 3 kg; tổng lượng=null/mixedUnits=true, tiền vẫn 65 đồng.
-- Hủy đảo dấu lượng/tiền. Accounting active ref_type NULL gom một lần mỗi transaction; cùng site không đối soát.

-- Chỉ chọn đầu phiếu đủ điều kiện, chưa cộng lượng/tiền và chưa tải mọi chi tiết.
-- -1 trong danh sách ID hoặc # trong danh sách mã bỏ bộ lọc đó; canceled=NULL nghĩa là không lọc cờ hủy.
-- Ngày chứng từ nhận mốc từ request; so >=from và <=to, không tự mở rộng một mốc 00:00 thành hết ngày.
WITH candidate_headers AS (
    SELECT ih.*
    FROM {schema}.inv_header ih
    WHERE ih.company_id = :companyId AND ih.status = 1
        AND ih.transaction IN ('GR', 'ADJ-IN', 'TRANSFER')
        AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
        AND ('#' IN (:transactionTypeCodes) OR ih.trans_code IN (:transactionTypeCodes))
        AND (CAST(:fromDocumentDate AS timestamp) IS NULL
            OR ih.document_date >= CAST(:fromDocumentDate AS timestamp))
        AND (CAST(:toDocumentDate AS timestamp) IS NULL
            OR ih.document_date <= CAST(:toDocumentDate AS timestamp))
        AND ('#' IN (:documentNumbers) OR ih.document_no IN (:documentNumbers))
        AND ('#' IN (:documentCodes) OR ih.code IN (:documentCodes))
        AND (CAST(:canceled AS boolean) IS NULL
            OR COALESCE(ih.canceled, FALSE) = CAST(:canceled AS boolean))
),
-- Dựng dòng để xét filter: transaction nhập hoặc lô TARGET; tìm SOURCE cùng ref_code để xác định kho xuất.
filter_lines AS NOT MATERIALIZED (
    SELECT
        ih.id header_id,
        ih.transaction,
        it.id movement_id,
        it.id inv_transaction_id,
        it.item_id,
        it.site_id,
        it.warehouse_id,
        it.location_id,
        NULL::bigint transfer_warehouse_id,
        it.lot_id,
        it.unit,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(it.quantity, 0) ELSE it.quantity END quantity,
        it.unit_cost,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0))
                ELSE COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0)) END amount,
        TRUE requires_accounting,
        it.description
    FROM candidate_headers ih
    JOIN {schema}.inv_transaction it
        ON it.inv_header_id = ih.id AND it.company_id = :companyId AND it.status = 1
    WHERE ih.transaction IN ('GR', 'ADJ-IN')

    UNION ALL

    SELECT
        ih.id,
        ih.transaction,
        target.id,
        target.inv_transaction_id,
        target.item_id,
        target.site_id,
        target.warehouse_id,
        target.location_id,
        source.warehouse_id,
        target.lot_id,
        target.unit,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(target.quantity, 0) ELSE target.quantity END,
        target.unit_cost,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - (COALESCE(target.quantity, 0) * COALESCE(target.unit_cost, 0))
                ELSE COALESCE(target.quantity, 0) * COALESCE(target.unit_cost, 0) END,
        (source.site_id IS DISTINCT FROM target.site_id) requires_accounting,
        target.reason
    FROM candidate_headers ih
    JOIN {schema}.lot_transaction target
        ON target.inv_header_id = ih.id AND target.company_id = :companyId
        AND target.status IN (1, 5) AND target.ref_type = 'target'
    LEFT JOIN LATERAL (
        SELECT
            candidate.site_id,
            candidate.warehouse_id
        FROM {schema}.lot_transaction candidate
        WHERE candidate.inv_header_id = target.inv_header_id AND candidate.company_id = :companyId
            AND candidate.status IN (1, 5) AND candidate.ref_code = target.ref_code
            AND candidate.ref_type = 'source'
        ORDER BY candidate.id
        LIMIT 1
    ) source ON TRUE
    WHERE ih.transaction = 'TRANSFER'
),
-- Một dòng khớp là chọn cả phiếu. EXISTS tài khoản tránh nhân dòng khi một transaction có nhiều TK.
matching_headers AS (
    SELECT
        DISTINCT ih.id,
        ih.document_date,
        ih.code
    FROM candidate_headers ih
    JOIN filter_lines line ON line.header_id = ih.id
    JOIN {schema}.item item ON item.id = line.item_id AND item.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = line.lot_id AND lot.company_id = :companyId
    JOIN {schema}.warehouse warehouse
        ON warehouse.id = line.warehouse_id AND warehouse.company_id = :companyId
    LEFT JOIN {schema}.warehouse transfer_warehouse
        ON transfer_warehouse.id = line.transfer_warehouse_id AND transfer_warehouse.company_id = :companyId
    WHERE (-1 IN (:siteIds) OR line.site_id IN (:siteIds))
        AND (-1 IN (:itemIds) OR line.item_id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR item.code IN (:itemCodes))
        AND (-1 IN (:warehouseIds) OR line.warehouse_id IN (:warehouseIds))
        AND (-1 IN (:transferWarehouseIds) OR line.transfer_warehouse_id IN (:transferWarehouseIds))
        AND (-1 IN (:goodsTypeIds) OR item.goods_type_id IN (:goodsTypeIds))
        AND (-1 IN (:goodsGroupIds) OR item.goods_group_id IN (:goodsGroupIds))
        AND ('#' IN (:units) OR line.unit IN (:units))
        AND ('#' IN (:lotCodes) OR lot.code IN (:lotCodes))
        AND ('#' IN (:materialAccounts) OR EXISTS (
            SELECT 1 FROM {schema}.inv_accounting account
            WHERE account.company_id = :companyId AND account.status = 1
                AND account.inv_transaction_id = line.inv_transaction_id
                AND account.ref_type IS NULL AND account.type = 'DEBIT'
                AND account.accounting IN (:materialAccounts)
    ))
        AND ('#' IN (:counterpartAccounts) OR EXISTS (
            SELECT 1 FROM {schema}.inv_accounting account
            WHERE account.company_id = :companyId AND account.status = 1
                AND account.inv_transaction_id = line.inv_transaction_id
                AND account.ref_type IS NULL AND account.type = 'CREDIT'
                AND account.accounting IN (:counterpartAccounts)
    ))
        AND (:allKeywords OR LOWER(CONCAT_WS(' ', ih.code, ih.document_no, ih.invoice_no, ih.description,
                item.code, item.name, lot.code, warehouse.code, warehouse.name,
                transfer_warehouse.code, transfer_warehouse.name)) LIKE :keyword)
),
-- Đếm toàn bộ phiếu phù hợp trước LIMIT; không đếm số detail.
-- Ví dụ 23 phiếu khớp, limit=10 và offset=10: trang này có tối đa 10 phiếu, total_elements vẫn 23.
-- Nếu trang vượt số phiếu, SELECT cuối LEFT JOIN kết quả vẫn giữ total của tập phiếu khớp.
report_totals AS (
    SELECT COUNT(*) total_elements
    FROM matching_headers
),
-- Cắt trang theo header trước khi nạp detail để không cắt mất một phần phiếu.
page_header_ids AS (
    SELECT matched.id header_id
    FROM matching_headers matched
    ORDER BY matched.document_date DESC, matched.code DESC, matched.id DESC
    LIMIT :limit OFFSET :offset
),
-- Lấy lại TẤT CẢ detail của header trong trang; không áp lại filter hàng/lô để cắt bớt phiếu.
receipt_lines AS MATERIALIZED (
    SELECT
        ih.id header_id,
        ih.transaction,
        it.id movement_id,
        it.id inv_transaction_id,
        it.item_id,
        it.site_id,
        it.warehouse_id,
        it.location_id,
        NULL::bigint transfer_warehouse_id,
        it.lot_id,
        it.unit,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(it.quantity, 0) ELSE it.quantity END quantity,
        it.unit_cost,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0))
                ELSE COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0)) END amount,
        TRUE requires_accounting,
        it.description
    FROM page_header_ids page
    JOIN candidate_headers ih ON ih.id = page.header_id AND ih.transaction IN ('GR', 'ADJ-IN')
    JOIN {schema}.inv_transaction it
        ON it.inv_header_id = ih.id AND it.company_id = :companyId AND it.status = 1

    UNION ALL

    SELECT
        ih.id,
        ih.transaction,
        target.id,
        target.inv_transaction_id,
        target.item_id,
        target.site_id,
        target.warehouse_id,
        target.location_id,
        source.warehouse_id,
        target.lot_id,
        target.unit,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(target.quantity, 0) ELSE target.quantity END,
        target.unit_cost,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - (COALESCE(target.quantity, 0) * COALESCE(target.unit_cost, 0))
                ELSE COALESCE(target.quantity, 0) * COALESCE(target.unit_cost, 0) END,
        (source.site_id IS DISTINCT FROM target.site_id) requires_accounting,
        target.reason
    FROM page_header_ids page
    JOIN candidate_headers ih ON ih.id = page.header_id
        AND ih.transaction = 'TRANSFER'
    JOIN {schema}.lot_transaction target
        ON target.inv_header_id = ih.id AND target.company_id = :companyId
        AND target.status IN (1, 5) AND target.ref_type = 'target'
    LEFT JOIN LATERAL (
        SELECT
            candidate.site_id,
            candidate.warehouse_id
        FROM {schema}.lot_transaction candidate
        WHERE candidate.inv_header_id = target.inv_header_id AND candidate.company_id = :companyId
            AND candidate.status IN (1, 5) AND candidate.ref_code = target.ref_code
            AND candidate.ref_type = 'source'
        ORDER BY candidate.id
        LIMIT 1
    ) source ON TRUE
),
-- Tiền phiếu = SUM(amount). Chỉ cộng lượng khi cùng unit; nhiều unit trả NULL và mixed_units=true.
-- Ví dụ một phiếu có 2 cái/20 đồng và 3 kg/45 đồng: tiền tổng 65 đồng,
-- nhưng total_quantity=NULL vì 2 cái+3 kg không phải 5 của cùng đơn vị; mixed_units=true.
-- Tổng phiếu được gắn vào mỗi dòng chi tiết để Java dựng phiếu: không SUM lại total_amount trên các dòng đó.
header_totals AS (
    SELECT
        line.header_id,
        COUNT(*) detail_count,
            CASE WHEN COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(unit)), ''), '#')) = 1
                THEN SUM(COALESCE(quantity, 0)) ELSE NULL END total_quantity,
        COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(unit)), ''), '#')) > 1 mixed_units,
        SUM(COALESCE(amount, 0)) total_amount
    FROM receipt_lines line
    GROUP BY line.header_id
),
-- Metadata phiếu; adjustment_type chỉ lấy ih.type với ADJ-IN; phân biệt canceled và phiếu đảo.
page_headers AS (
    SELECT
        ih.id header_id,
        ih.transaction,
            CASE WHEN ih.transaction = 'ADJ-IN' THEN ih.type END adjustment_type,
        ih.code document_code,
        ih.document_no document_number,
        ih.invoice_no gl_document_number,
        ih.document_date,
        ih.description header_description,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN TRUE ELSE FALSE END cancellation_document,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN ih.ref_code ELSE NULL END canceled_document_code,
        COALESCE(ih.canceled, FALSE) canceled,
        totals.detail_count,
        totals.total_quantity,
        totals.mixed_units,
        totals.total_amount
    FROM page_header_ids page
    JOIN candidate_headers ih ON ih.id = page.header_id
    JOIN header_totals totals ON totals.header_id = ih.id
),
-- Khử trùng transaction ID trước join accounting; nhiều TARGET không được nhân một cặp Nợ/Có.
account_transaction_ids AS (
    -- TRANSFER có thể có nhiều TARGET lot cho cùng một inv_transaction. Khử trùng ID trước khi join
    -- accounting để một cặp Nợ/Có không bị nhân theo số cặp lô.
    SELECT DISTINCT inv_transaction_id
    FROM receipt_lines
    WHERE inv_transaction_id IS NOT NULL
),
-- Chỉ TK active, ref_type NULL; gom transaction+mã TK+bên Nợ/Có trước dựng mảng.
account_by_code AS (
    SELECT
        accounting.inv_transaction_id,
        accounting.accounting account_code,
        accounting.type account_type,
        SUM(COALESCE(accounting.amount, 0)) amount
    FROM {schema}.inv_accounting accounting
    JOIN account_transaction_ids line ON line.inv_transaction_id = accounting.inv_transaction_id
    WHERE accounting.company_id = :companyId AND accounting.status = 1
        AND accounting.ref_type IS NULL AND accounting.type IN ('DEBIT', 'CREDIT')
    GROUP BY accounting.inv_transaction_id, accounting.accounting, accounting.type
),
-- DEBIT là TK vật tư, CREDIT là đối ứng; gom mảng và tổng để xét thiếu/cân bằng/nhiều TK.
-- Ví dụ một transaction có Nợ TK 152 là 20+45 đồng, Có TK 331 là 65 đồng.
-- Gom cùng mã TK trước → mỗi bên một mã, tổng Nợ/Có đều 65; không nhân hạch toán theo số lô TARGET.
-- Đối soát nhập dùng bằng nhau chính xác; không có sai số cho phép như bảng kê xuất.
account_summary AS MATERIALIZED (
    SELECT
        inv_transaction_id,
        COALESCE(JSONB_AGG(JSONB_BUILD_OBJECT('accountCode', account_code, 'amount', amount)
            ORDER BY account_code) FILTER (WHERE account_type = 'DEBIT'), '[]'::jsonb)::text
        material_accounts,
        COALESCE(JSONB_AGG(JSONB_BUILD_OBJECT('accountCode', account_code, 'amount', amount)
            ORDER BY account_code) FILTER (WHERE account_type = 'CREDIT'), '[]'::jsonb)::text
        counterpart_accounts,
        COUNT(*) FILTER (WHERE account_type = 'DEBIT') debit_count,
        COUNT(*) FILTER (WHERE account_type = 'CREDIT') credit_count,
        COALESCE(SUM(amount) FILTER (WHERE account_type = 'DEBIT'), 0) debit_total,
        COALESCE(SUM(amount) FILTER (WHERE account_type = 'CREDIT'), 0) credit_total
    FROM account_by_code
    GROUP BY inv_transaction_id
),
-- Nối nguồn transaction theo tenant/header để lấy LSX/ref snapshot từng detail. TRANSFER cùng site không yêu
-- cầu accounting; audit legacy mới fallback mã header. Mảng TK không cộng lại theo từng TARGET.
-- Ví dụ accounting của một transaction có tổng Nợ 65 đồng/tổng Có 65 đồng và cùng nguồn liên quan hai TARGET.
-- 2 TARGET là hai dòng lô đích, không phải hai bộ hạch toán: khử trùng transaction để tránh 2×65=130 đồng mỗi bên.
-- Mỗi bên một TK, Nợ=65 đồng/Có=65 đồng: BALANCED; Nợ=65/Có=64 đồng chênh 1 đồng: UNBALANCED.
-- Thiếu dòng Nợ hoặc Có thì MISSING. So tiền nhập yêu cầu bằng nhau chính xác, không dùng tolerance của báo cáo xuất.
-- Nhập kiểm kê: refType=AUDIT, refHeaderCode=AUD-01, refId=detail ID; refCode có thể null.
result_rows AS (
    SELECT
        header.*,
        line.movement_id,
        line.inv_transaction_id,
        source_transaction.prd_ord_id,
        source_transaction.prd_ord_code,
        COALESCE(source_transaction.ref_type, source_header.ref_type) line_ref_type,
        COALESCE(source_transaction.ref_code, source_header.ref_code) line_ref_code,
        COALESCE(source_transaction.ref_header_code,
            CASE WHEN source_header.ref_type = 'AUDIT' THEN source_header.ref_code END) ref_header_code,
        source_transaction.ref_id,
        item.id item_id,
        item.code item_code,
        item.name item_name,
        line.site_id,
        site.code site_code,
        site.name site_name,
        item.goods_type_id,
        goods_type.code goods_type_code,
        goods_type.name goods_type_name,
        item.goods_group_id,
        goods_group.code goods_group_code,
        goods_group.name goods_group_name,
        lot.id lot_id,
        lot.code lot_code,
        line.unit,
        line.quantity,
        line.unit_cost,
        line.amount,
        warehouse.id warehouse_id,
        warehouse.code warehouse_code,
        warehouse.name warehouse_name,
        line.location_id,
        location.code location_code,
        location.name location_name,
        transfer_warehouse.id transfer_warehouse_id,
        transfer_warehouse.code transfer_warehouse_code,
        transfer_warehouse.name transfer_warehouse_name,
        line.description detail_description,
        COALESCE(account.material_accounts, '[]') material_accounts,
        COALESCE(account.counterpart_accounts, '[]') counterpart_accounts,
            CASE
                WHEN NOT line.requires_accounting OR line.inv_transaction_id IS NULL THEN 'NOT_APPLICABLE'
                WHEN COALESCE(account.debit_count, 0) = 0 OR COALESCE(account.credit_count, 0) = 0 THEN 'MISSING'
                WHEN account.debit_total <> account.credit_total THEN 'UNBALANCED'
                WHEN account.debit_count > 1 OR account.credit_count > 1 THEN 'MULTIPLE_ACCOUNTS'
                ELSE 'BALANCED'
            END accounting_status,
            CASE WHEN line.requires_accounting AND line.inv_transaction_id IS NOT NULL
            AND COALESCE(account.debit_count, 0) > 0 AND COALESCE(account.credit_count, 0) > 0
            AND account.debit_total = account.credit_total
                THEN TRUE ELSE FALSE END accounting_balanced
    FROM page_headers header
    JOIN receipt_lines line ON line.header_id = header.header_id
    LEFT JOIN {schema}.inv_transaction source_transaction
        ON source_transaction.id = line.inv_transaction_id AND source_transaction.inv_header_id = header.header_id
        AND source_transaction.company_id = :companyId AND source_transaction.status = 1
    JOIN candidate_headers source_header ON source_header.id = header.header_id
    JOIN {schema}.item item ON item.id = line.item_id AND item.company_id = :companyId
    LEFT JOIN {schema}.site site ON site.id = line.site_id AND site.company_id = :companyId
    LEFT JOIN {schema}.category goods_type
        ON goods_type.id = item.goods_type_id AND goods_type.company_id = :companyId
    LEFT JOIN {schema}.category goods_group
        ON goods_group.id = item.goods_group_id AND goods_group.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = line.lot_id AND lot.company_id = :companyId
    JOIN {schema}.warehouse warehouse
        ON warehouse.id = line.warehouse_id AND warehouse.company_id = :companyId
    LEFT JOIN {schema}.warehouse_location location
        ON location.id = line.location_id AND location.company_id = :companyId
    LEFT JOIN {schema}.warehouse transfer_warehouse
        ON transfer_warehouse.id = line.transfer_warehouse_id AND transfer_warehouse.company_id = :companyId
    LEFT JOIN account_summary account ON account.inv_transaction_id = line.inv_transaction_id
)
SELECT
    result.*,
    totals.total_elements
FROM report_totals totals
LEFT JOIN result_rows result ON TRUE
ORDER BY result.document_date DESC, result.document_code DESC, result.header_id DESC,
result.item_code, result.movement_id

*/

-- BẢNG KÊ PHIẾU NHẬP
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để xem danh sách phiếu nhập và toàn bộ hàng nằm trên từng phiếu.
-- Đầu phiếu (header) có mã/ngày phiếu; chi tiết (detail) chứa hàng, lượng, giá, kho và tham chiếu nguồn.
-- Nhà máy (site) chứa các kho; LSX là lệnh sản xuất; TK là tài khoản hạch toán Nợ/Có.
-- GR=nhập thông thường, ADJ-IN=điều chỉnh tăng; TRANSFER chỉ lấy phía nhận (TARGET) làm dòng nhập.
-- SOURCE là phía xuất của chuyển kho, dùng tìm kho nguồn; không cộng SOURCE thêm vào lượng nhập.
-- Header status=1 mới được xét; GR/ADJ-IN cần transaction status<>0, chuyển kho nhận lô status 1 hoặc 5.
-- Bộ lọc ngày dùng document_date (ngày chứng từ), không dùng trans_date (ngày giao dịch).
-- Một dòng hàng khớp bộ lọc là phiếu được chọn, sau đó lấy lại mọi chi tiết hợp lệ của phiếu.
-- Ví dụ phiếu P có A và B, phiếu Q chỉ có B: lọc A chọn P, trả cả A+B của P; không chọn Q.
-- size/limit=1 nghĩa là một phiếu, không phải một dòng hàng; total_elements là tổng phiếu khớp.
-- Tiền GR/ADJ-IN ưu tiên total_amount của transaction; thiếu (NULL) mới dùng quantity×unit_cost.
-- Ví dụ quantity=2 cái, unit_cost=10 đồng/cái, total_amount=25 đồng → lấy 25 đồng, không thay bằng 20.
-- Chuyển kho chưa có tiền transaction ở nhánh này: tiền nhập=quantity TARGET×unit_cost TARGET.
-- Phiếu nhập bình thường mang lượng/tiền dương; phiếu đảo DOCUMENT-CANCEL đổi dấu thành âm.
-- Phiếu gốc canceled=true vẫn có thể được chọn nếu bộ lọc canceled không loại nó.
-- prd_ord_code là mã LSX của từng dòng; ref_header_code/ref_id lần tới phiếu/dòng kiểm kê nguồn.
-- Không gán một mã LSX hoặc kiểm kê ở đầu phiếu cho tất cả dòng nếu nguồn từng dòng khác nhau.
-- Kết quả hạch toán: BALANCED=cân Nợ/Có, UNBALANCED=lệch, MISSING=thiếu một bên,
-- MULTIPLE_ACCOUNTS=có nhiều mã TK dù cân, NOT_APPLICABLE=không cần xét với dòng này.
-- Kiểm tra cân Nợ/Có không đồng nghĩa đã kiểm tra tổng hạch toán bằng tiền nhập của dòng.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: mỗi phiếu là một nhóm, gồm đầy đủ detail, LSX/tham chiếu và thông tin Nợ/Có.
-- Đầu vào: companyId, bộ lọc ngày document_date/dòng/tài khoản và page; chỉ header đã duyệt.
-- Nguồn: GR/ADJ-IN từ inv_transaction; TRANSFER từ lô TARGET, tra SOURCE cùng tenant/header/ref_code.
-- Luồng 1: candidate_headers → filter_lines → matching_headers chọn phiếu có ít nhất một dòng khớp.
-- Luồng 2: report_totals đếm số phiếu; page_header_ids cắt trang phiếu; receipt_lines lấy lại đủ detail.
-- Luồng 3: header_totals cộng detail; account_transaction_ids/account_by_code/account_summary gom TK riêng.
-- Luồng 4: result_rows nối mã/tên, LSX/ref transaction nguồn, adjustmentType header và kết quả đối soát.
-- Ví dụ phiếu P: dòng A quantity=2 cái/total_amount=20 đồng, dòng B=3 cái/45 đồng (tiền transaction).
-- Lọc A vẫn lấy P với cả A+B: tổng lượng=2+3=5 cái; tổng tiền=20+45=65 đồng.
-- size=1 là một phiếu trên trang; không có nghĩa chỉ trả một detail hay tổng tiền chỉ tính A.
-- Nếu unit dòng B là kg: không cộng 2 cái với 3 kg; tổng lượng=null/mixedUnits=true, tiền vẫn 65 đồng.
-- Hủy đảo dấu lượng/tiền. Accounting active ref_type NULL gom một lần mỗi transaction; cùng site không đối soát.

-- Chỉ chọn đầu phiếu đủ điều kiện, chưa cộng lượng/tiền và chưa tải mọi chi tiết.
-- -1 trong danh sách ID hoặc # trong danh sách mã bỏ bộ lọc đó; canceled=NULL nghĩa là không lọc cờ hủy.
-- Ngày chứng từ nhận mốc từ request; so >=from và <=to, không tự mở rộng một mốc 00:00 thành hết ngày.
WITH candidate_headers AS (
    SELECT ih.*
    FROM {schema}.inv_header ih
    WHERE ih.company_id = :companyId AND ih.status = 1
        AND ih.transaction IN ('GR', 'ADJ-IN', 'TRANSFER')
        AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
        AND ('#' IN (:transactionTypeCodes) OR ih.trans_code IN (:transactionTypeCodes))
        AND (CAST(:fromDocumentDate AS timestamp) IS NULL
            OR ih.document_date >= CAST(:fromDocumentDate AS timestamp))
        AND (CAST(:toDocumentDate AS timestamp) IS NULL
            OR ih.document_date <= CAST(:toDocumentDate AS timestamp))
        AND ('#' IN (:documentNumbers) OR ih.document_no IN (:documentNumbers))
        AND ('#' IN (:documentCodes) OR ih.code IN (:documentCodes))
        AND (CAST(:canceled AS boolean) IS NULL
            OR COALESCE(ih.canceled, FALSE) = CAST(:canceled AS boolean))
),
-- Dựng dòng để xét filter: transaction nhập hoặc lô TARGET; tìm SOURCE cùng ref_code để xác định kho xuất.
filter_lines AS NOT MATERIALIZED (
    SELECT
        ih.id header_id,
        ih.transaction,
        it.id movement_id,
        it.id inv_transaction_id,
        it.item_id,
        it.site_id,
        it.warehouse_id,
        it.location_id,
        NULL::bigint transfer_warehouse_id,
        it.lot_id,
        it.unit,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(it.quantity, 0) ELSE it.quantity END quantity,
        it.unit_cost,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0))
                ELSE COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0)) END amount,
        TRUE requires_accounting,
        it.description
    FROM candidate_headers ih
    JOIN {schema}.inv_transaction it
        ON it.inv_header_id = ih.id AND it.company_id = :companyId AND it.status <> 0
    WHERE ih.transaction IN ('GR', 'ADJ-IN')

    UNION ALL

    SELECT
        ih.id,
        ih.transaction,
        target.id,
        target.inv_transaction_id,
        target.item_id,
        target.site_id,
        target.warehouse_id,
        target.location_id,
        source.warehouse_id,
        target.lot_id,
        target.unit,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(target.quantity, 0) ELSE target.quantity END,
        target.unit_cost,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - (COALESCE(target.quantity, 0) * COALESCE(target.unit_cost, 0))
                ELSE COALESCE(target.quantity, 0) * COALESCE(target.unit_cost, 0) END,
        (source.site_id IS DISTINCT FROM target.site_id) requires_accounting,
        target.reason
    FROM candidate_headers ih
    JOIN {schema}.lot_transaction target
        ON target.inv_header_id = ih.id AND target.company_id = :companyId
        AND target.status IN (1, 5) AND target.ref_type = 'target'
    LEFT JOIN LATERAL (
        SELECT
            candidate.site_id,
            candidate.warehouse_id
        FROM {schema}.lot_transaction candidate
        WHERE candidate.inv_header_id = target.inv_header_id AND candidate.company_id = :companyId
            AND candidate.status IN (1, 5) AND candidate.ref_code = target.ref_code
            AND candidate.ref_type = 'source'
        ORDER BY candidate.id
        LIMIT 1
    ) source ON TRUE
    WHERE ih.transaction = 'TRANSFER'
),
-- Một dòng khớp là chọn cả phiếu. EXISTS tài khoản tránh nhân dòng khi một transaction có nhiều TK.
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
matching_headers AS (
    SELECT
        DISTINCT ih.id,
        ih.document_date,
        ih.code
    FROM candidate_headers ih
    JOIN filter_lines line ON line.header_id = ih.id
    LEFT JOIN md_items item ON item.id = line.item_id
    LEFT JOIN {schema}.lot_master lot ON lot.id = line.lot_id AND lot.company_id = :companyId
    LEFT JOIN md_warehouses warehouse
        ON warehouse.id = line.warehouse_id
    LEFT JOIN md_warehouses transfer_warehouse
        ON transfer_warehouse.id = line.transfer_warehouse_id
    WHERE (-1 IN (:siteIds) OR line.site_id IN (:siteIds))
        AND (-1 IN (:itemIds) OR line.item_id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR item.code IN (:itemCodes))
        AND (-1 IN (:warehouseIds) OR line.warehouse_id IN (:warehouseIds))
        AND (-1 IN (:transferWarehouseIds) OR line.transfer_warehouse_id IN (:transferWarehouseIds))
        AND (-1 IN (:goodsTypeIds) OR item.goods_type_id IN (:goodsTypeIds))
        AND (-1 IN (:goodsGroupIds) OR item.goods_group_id IN (:goodsGroupIds))
        AND ('#' IN (:units) OR line.unit IN (:units))
        AND ('#' IN (:lotCodes) OR lot.code IN (:lotCodes))
        AND ('#' IN (:materialAccounts) OR EXISTS (
            SELECT 1 FROM {schema}.inv_accounting account
            WHERE account.company_id = :companyId AND account.status = 1
                AND account.inv_transaction_id = line.inv_transaction_id
                AND account.ref_type IS NULL AND account.type = 'DEBIT'
                AND account.accounting IN (:materialAccounts)
    ))
        AND ('#' IN (:counterpartAccounts) OR EXISTS (
            SELECT 1 FROM {schema}.inv_accounting account
            WHERE account.company_id = :companyId AND account.status = 1
                AND account.inv_transaction_id = line.inv_transaction_id
                AND account.ref_type IS NULL AND account.type = 'CREDIT'
                AND account.accounting IN (:counterpartAccounts)
    ))
        AND (:allKeywords OR LOWER(CONCAT_WS(' ', ih.code, ih.document_no, ih.invoice_no, ih.description,
                item.code, item.name, lot.code, warehouse.code, warehouse.name,
                transfer_warehouse.code, transfer_warehouse.name)) LIKE :keyword)
),
-- Đếm toàn bộ phiếu phù hợp trước LIMIT; không đếm số detail.
-- Ví dụ 23 phiếu khớp, limit=10 và offset=10: trang này có tối đa 10 phiếu, total_elements vẫn 23.
-- Nếu trang vượt số phiếu, SELECT cuối LEFT JOIN kết quả vẫn giữ total của tập phiếu khớp.
report_totals AS (
    SELECT COUNT(*) total_elements
    FROM matching_headers
),
-- Cắt trang theo header trước khi nạp detail để không cắt mất một phần phiếu.
page_header_ids AS (
    SELECT matched.id header_id
    FROM matching_headers matched
    ORDER BY matched.document_date DESC, matched.code DESC, matched.id DESC
    LIMIT :limit OFFSET :offset
),
-- Lấy lại TẤT CẢ detail của header trong trang; không áp lại filter hàng/lô để cắt bớt phiếu.
receipt_lines AS MATERIALIZED (
    SELECT
        ih.id header_id,
        ih.transaction,
        it.id movement_id,
        it.id inv_transaction_id,
        it.item_id,
        it.site_id,
        it.warehouse_id,
        it.location_id,
        NULL::bigint transfer_warehouse_id,
        it.lot_id,
        it.unit,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(it.quantity, 0) ELSE it.quantity END quantity,
        it.unit_cost,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0))
                ELSE COALESCE(it.total_amount, COALESCE(it.quantity, 0) * COALESCE(it.unit_cost, 0)) END amount,
        TRUE requires_accounting,
        it.description
    FROM page_header_ids page
    JOIN candidate_headers ih ON ih.id = page.header_id AND ih.transaction IN ('GR', 'ADJ-IN')
    JOIN {schema}.inv_transaction it
        ON it.inv_header_id = ih.id AND it.company_id = :companyId AND it.status <> 0
        AND (-1 IN (:itemIds) OR it.item_id IN (:itemIds))

    UNION ALL

    SELECT
        ih.id,
        ih.transaction,
        target.id,
        target.inv_transaction_id,
        target.item_id,
        target.site_id,
        target.warehouse_id,
        target.location_id,
        source.warehouse_id,
        target.lot_id,
        target.unit,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - COALESCE(target.quantity, 0) ELSE target.quantity END,
        target.unit_cost,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                THEN - (COALESCE(target.quantity, 0) * COALESCE(target.unit_cost, 0))
                ELSE COALESCE(target.quantity, 0) * COALESCE(target.unit_cost, 0) END,
        (source.site_id IS DISTINCT FROM target.site_id) requires_accounting,
        target.reason
    FROM page_header_ids page
    JOIN candidate_headers ih ON ih.id = page.header_id
        AND ih.transaction = 'TRANSFER'
    JOIN {schema}.lot_transaction target
        ON target.inv_header_id = ih.id AND target.company_id = :companyId
        AND target.status IN (1, 5) AND target.ref_type = 'target'
        AND (-1 IN (:itemIds) OR target.item_id IN (:itemIds))
    LEFT JOIN LATERAL (
        SELECT
            candidate.site_id,
            candidate.warehouse_id
        FROM {schema}.lot_transaction candidate
        WHERE candidate.inv_header_id = target.inv_header_id AND candidate.company_id = :companyId
            AND candidate.status IN (1, 5) AND candidate.ref_code = target.ref_code
            AND candidate.ref_type = 'source'
        ORDER BY candidate.id
        LIMIT 1
    ) source ON TRUE
),
-- Tiền phiếu = SUM(amount). Chỉ cộng lượng khi cùng unit; nhiều unit trả NULL và mixed_units=true.
-- Ví dụ một phiếu có 2 cái/20 đồng và 3 kg/45 đồng: tiền tổng 65 đồng,
-- nhưng total_quantity=NULL vì 2 cái+3 kg không phải 5 của cùng đơn vị; mixed_units=true.
-- Tổng phiếu được gắn vào mỗi dòng chi tiết để Java dựng phiếu: không SUM lại total_amount trên các dòng đó.
header_totals AS (
    SELECT
        line.header_id,
        COUNT(*) detail_count,
            CASE WHEN COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(unit)), ''), '#')) = 1
                THEN SUM(COALESCE(quantity, 0)) ELSE NULL END total_quantity,
        COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(unit)), ''), '#')) > 1 mixed_units,
        SUM(COALESCE(amount, 0)) total_amount
    FROM receipt_lines line
    GROUP BY line.header_id
),
-- Metadata phiếu; adjustment_type chỉ lấy ih.type với ADJ-IN; phân biệt canceled và phiếu đảo.
page_headers AS (
    SELECT
        ih.id header_id,
        ih.transaction,
            CASE WHEN ih.transaction = 'ADJ-IN' THEN ih.type END adjustment_type,
        ih.code document_code,
        ih.document_no document_number,
        ih.invoice_no gl_document_number,
        ih.document_date,
        ih.description header_description,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN TRUE ELSE FALSE END cancellation_document,
            CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN ih.ref_code ELSE NULL END canceled_document_code,
        COALESCE(ih.canceled, FALSE) canceled,
        totals.detail_count,
        totals.total_quantity,
        totals.mixed_units,
        totals.total_amount
    FROM page_header_ids page
    JOIN candidate_headers ih ON ih.id = page.header_id
    JOIN header_totals totals ON totals.header_id = ih.id
),
-- Khử trùng transaction ID trước join accounting; nhiều TARGET không được nhân một cặp Nợ/Có.
account_transaction_ids AS (
    -- TRANSFER có thể có nhiều TARGET lot cho cùng một inv_transaction. Khử trùng ID trước khi join
    -- accounting để một cặp Nợ/Có không bị nhân theo số cặp lô.
    SELECT DISTINCT inv_transaction_id
    FROM receipt_lines
    WHERE inv_transaction_id IS NOT NULL
),
-- Chỉ TK active, ref_type NULL; gom transaction+mã TK+bên Nợ/Có trước dựng mảng.
account_by_code AS (
    SELECT
        accounting.inv_transaction_id,
        accounting.accounting account_code,
        accounting.type account_type,
        SUM(COALESCE(accounting.amount, 0)) amount
    FROM {schema}.inv_accounting accounting
    JOIN account_transaction_ids line ON line.inv_transaction_id = accounting.inv_transaction_id
    WHERE accounting.company_id = :companyId AND accounting.status = 1
        AND accounting.ref_type IS NULL AND accounting.type IN ('DEBIT', 'CREDIT')
    GROUP BY accounting.inv_transaction_id, accounting.accounting, accounting.type
),
-- DEBIT là TK vật tư, CREDIT là đối ứng; gom mảng và tổng để xét thiếu/cân bằng/nhiều TK.
-- Ví dụ một transaction có Nợ TK 152 là 20+45 đồng, Có TK 331 là 65 đồng.
-- Gom cùng mã TK trước → mỗi bên một mã, tổng Nợ/Có đều 65; không nhân hạch toán theo số lô TARGET.
-- Đối soát nhập dùng bằng nhau chính xác; không có sai số cho phép như bảng kê xuất.
account_summary AS MATERIALIZED (
    SELECT
        inv_transaction_id,
        COALESCE(JSONB_AGG(JSONB_BUILD_OBJECT('accountCode', account_code, 'amount', amount)
            ORDER BY account_code) FILTER (WHERE account_type = 'DEBIT'), '[]'::jsonb)::text
        material_accounts,
        COALESCE(JSONB_AGG(JSONB_BUILD_OBJECT('accountCode', account_code, 'amount', amount)
            ORDER BY account_code) FILTER (WHERE account_type = 'CREDIT'), '[]'::jsonb)::text
        counterpart_accounts,
        COUNT(*) FILTER (WHERE account_type = 'DEBIT') debit_count,
        COUNT(*) FILTER (WHERE account_type = 'CREDIT') credit_count,
        COALESCE(SUM(amount) FILTER (WHERE account_type = 'DEBIT'), 0) debit_total,
        COALESCE(SUM(amount) FILTER (WHERE account_type = 'CREDIT'), 0) credit_total
    FROM account_by_code
    GROUP BY inv_transaction_id
),
-- Nối nguồn transaction theo tenant/header để lấy LSX/ref snapshot từng detail. TRANSFER cùng site không yêu
-- cầu accounting; audit legacy mới fallback mã header. Mảng TK không cộng lại theo từng TARGET.
-- Ví dụ accounting của một transaction có tổng Nợ 65 đồng/tổng Có 65 đồng và cùng nguồn liên quan hai TARGET.
-- 2 TARGET là hai dòng lô đích, không phải hai bộ hạch toán: khử trùng transaction để tránh 2×65=130 đồng mỗi bên.
-- Mỗi bên một TK, Nợ=65 đồng/Có=65 đồng: BALANCED; Nợ=65/Có=64 đồng chênh 1 đồng: UNBALANCED.
-- Thiếu dòng Nợ hoặc Có thì MISSING. So tiền nhập yêu cầu bằng nhau chính xác, không dùng tolerance của báo cáo xuất.
-- Nhập kiểm kê: refType=AUDIT, refHeaderCode=AUD-01, refId=detail ID; refCode có thể null.
result_rows AS (
    SELECT
        header.*,
        line.movement_id,
        line.inv_transaction_id,
        source_transaction.prd_ord_id,
        source_transaction.prd_ord_code,
        COALESCE(source_transaction.ref_type, source_header.ref_type) line_ref_type,
        COALESCE(source_transaction.ref_code, source_header.ref_code) line_ref_code,
        COALESCE(source_transaction.ref_header_code,
            CASE WHEN source_header.ref_type = 'AUDIT' THEN source_header.ref_code END) ref_header_code,
        source_transaction.ref_id,
        line.item_id,
        line.site_id,
        lot.id lot_id,
        lot.code lot_code,
        line.unit,
        line.quantity,
        line.unit_cost,
        line.amount,
        line.warehouse_id,
        line.location_id,
        line.transfer_warehouse_id,
        line.description detail_description,
        COALESCE(account.material_accounts, '[]') material_accounts,
        COALESCE(account.counterpart_accounts, '[]') counterpart_accounts,
            CASE
                WHEN NOT line.requires_accounting OR line.inv_transaction_id IS NULL THEN 'NOT_APPLICABLE'
                WHEN COALESCE(account.debit_count, 0) = 0 OR COALESCE(account.credit_count, 0) = 0 THEN 'MISSING'
                WHEN account.debit_total <> account.credit_total THEN 'UNBALANCED'
                WHEN account.debit_count > 1 OR account.credit_count > 1 THEN 'MULTIPLE_ACCOUNTS'
                ELSE 'BALANCED'
            END accounting_status,
            CASE WHEN line.requires_accounting AND line.inv_transaction_id IS NOT NULL
            AND COALESCE(account.debit_count, 0) > 0 AND COALESCE(account.credit_count, 0) > 0
            AND account.debit_total = account.credit_total
                THEN TRUE ELSE FALSE END accounting_balanced
    FROM page_headers header
    JOIN receipt_lines line ON line.header_id = header.header_id
    LEFT JOIN {schema}.inv_transaction source_transaction
        ON source_transaction.id = line.inv_transaction_id AND source_transaction.inv_header_id = header.header_id
        AND source_transaction.company_id = :companyId AND source_transaction.status <> 0
    JOIN candidate_headers source_header ON source_header.id = header.header_id
    LEFT JOIN {schema}.lot_master lot ON lot.id = line.lot_id AND lot.company_id = :companyId
    LEFT JOIN account_summary account ON account.inv_transaction_id = line.inv_transaction_id
)
SELECT
    result.*,
    totals.total_elements
FROM report_totals totals
LEFT JOIN result_rows result ON TRUE
ORDER BY result.document_date DESC, result.document_code DESC, result.header_id DESC,
result.movement_id
