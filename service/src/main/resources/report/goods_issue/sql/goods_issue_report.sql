-- Bảng kê phiếu xuất: một statement, phân trang inv_header trước khi gom transactions/lots/accounts.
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
report_totals AS (
    SELECT COUNT(*) total_elements FROM matching_headers
),
page_header_ids AS MATERIALIZED (
    SELECT matched.id header_id
    FROM matching_headers matched
    ORDER BY matched.document_date DESC, matched.code DESC, matched.id DESC
    LIMIT :limit OFFSET :offset
),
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
    -- TRANSFER có cả SOURCE/TARGET trên cùng inv_transaction; bảng kê xuất chỉ
    -- lấy SOURCE để không nhân đôi số lượng và giá trị theo các cặp lô.
        AND (tx.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE')
    LEFT JOIN {schema}.lot_master lot ON lot.company_id = :companyId AND lot.id = lt.lot_id
    LEFT JOIN {schema}.site site ON site.company_id = :companyId AND site.id = lt.site_id
    LEFT JOIN {schema}.warehouse warehouse
        ON warehouse.company_id = :companyId AND warehouse.id = lt.warehouse_id
    LEFT JOIN {schema}.warehouse_location location
        ON location.company_id = :companyId AND location.id = lt.location_id
),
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
