-- Bảng kê phiếu nhập trong một statement:
-- 1) chuẩn hóa dòng nhận kho, 2) gom tài khoản, 3) lọc/phân trang header, 4) trả toàn bộ detail của trang.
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
report_totals AS (
    SELECT COUNT(*) total_elements
    FROM matching_headers
),
page_header_ids AS (
    SELECT matched.id header_id
    FROM matching_headers matched
    ORDER BY matched.document_date DESC, matched.code DESC, matched.id DESC
    LIMIT :limit OFFSET :offset
),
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
account_transaction_ids AS (
    -- TRANSFER có thể có nhiều TARGET lot cho cùng một inv_transaction. Khử trùng
    -- ID trước khi join accounting để một cặp Nợ/Có không bị nhân theo số cặp lô.
    SELECT DISTINCT inv_transaction_id
    FROM receipt_lines
    WHERE inv_transaction_id IS NOT NULL
),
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
