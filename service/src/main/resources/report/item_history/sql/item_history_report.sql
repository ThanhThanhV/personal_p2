-- Báo cáo lịch sử hàng hóa V2; repository load trực tiếp resource này.
WITH scale_config AS (
    SELECT
        COALESCE(NULLIF(config::jsonb ->> 'scale', '')::integer, 0) AS amount_scale,
        COALESCE(NULLIF(config::jsonb ->> 'ex', '')::integer, 3) AS quantity_scale
    FROM {schema}.config
    WHERE company_id = :companyId AND type = 'scale' AND status = 1
    ORDER BY create_date DESC, id DESC
    LIMIT 1
),
item_exchange_units AS (
    SELECT
        exchange.item_id,
        JSONB_AGG(
        JSONB_BUILD_OBJECT(
            'id', exchange.id,
            'fromUnit', exchange.from_unit,
            'toUnit', exchange.to_unit,
            'rate', exchange.rate,
            'locked', COALESCE(exchange.lock, FALSE)
        ) ORDER BY exchange.from_unit, exchange.to_unit, exchange.id
        ) unit_exchanges
    FROM {schema}.item_exchange exchange
    WHERE exchange.company_id = :companyId AND exchange.status = 1
    GROUP BY exchange.item_id
),
raw_transactions AS (
    -- 1. Goods receipt
    SELECT
        item.id item_id,
        ih.code transaction_code,
        ih.document_no,
        ih.trans_date transaction_date,
        lot.id lot_id,
        site.id site_id,
        warehouse.id warehouse_id,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.quantity ELSE lh.quantity END quantity,
        COALESCE(lh.unit_cost, 0) unit_cost,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.total_amount ELSE lh.total_amount END amount,
        'Nhập hàng' transaction_type,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit exchange_unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    JOIN {schema}.item item ON item.id = it.item_id AND item.company_id = :companyId
    JOIN {schema}.site site ON site.id = it.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = it.warehouse_id AND warehouse.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = it.lot_id AND lot.company_id = :companyId
    JOIN {schema}.lot_history lh ON lh.lot_id = lot.id AND lh.item_id = lot.item_id
        AND lh.action = 'GR' AND lh.inv_header_id = ih.id AND lh.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GR'

    UNION

    -- 2. Goods issue, average-cost items
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        site.id,
        warehouse.id,
            CASE WHEN lth.command = 'DECREASE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN lth.command = 'DECREASE' THEN - (lt.quantity * COALESCE(lt.unit_cost, 0))
                ELSE lt.quantity * COALESCE(lt.unit_cost, 0) END,
        'Xuất hàng',
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    LEFT JOIN {schema}.lot_transaction lt ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
    JOIN {schema}.item item ON item.id = it.item_id AND item.company_id = :companyId
        AND item.pricing_method = 'MOVING_AVERAGE'
    JOIN {schema}.lot_history lth ON lth.inv_transaction_id = it.id AND lth.lot_id = lt.lot_id
        AND lth.action = 'GI' AND lth.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    JOIN {schema}.site site ON site.id = lt.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GI'

    UNION

    -- 3. Goods issue, lot-cost items
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        site.id,
        warehouse.id,
            CASE WHEN lth.command = 'DECREASE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN lth.command = 'DECREASE' THEN - (lt.quantity * COALESCE(lt.unit_cost, 0))
                ELSE lt.quantity * COALESCE(lt.unit_cost, 0) END,
        'Xuất hàng',
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    LEFT JOIN {schema}.lot_transaction lt ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
    JOIN {schema}.item item ON item.id = it.item_id AND item.company_id = :companyId
        AND item.pricing_method <> 'MOVING_AVERAGE'
    JOIN {schema}.lot_history lth ON lth.inv_transaction_id = it.id AND lth.lot_id = lt.lot_id
        AND lth.action = 'GI' AND lth.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    JOIN {schema}.site site ON site.id = lt.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GI'

    UNION

    -- 6. Warehouse transfer
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        site.id,
        warehouse.id,
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN - (lt.quantity * lt.unit_cost) ELSE lt.quantity * lt.unit_cost END,
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ' ELSE 'Điều chuyển đến' END,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        NULL::varchar
    FROM {schema}.inv_header ih
    JOIN {schema}.lot_transaction lt ON lt.inv_header_id = ih.id AND lt.company_id = :companyId
    JOIN {schema}.item item ON item.id = lt.item_id AND item.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    JOIN {schema}.site site ON site.id = lt.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND lt.status <> 0
        AND ih.transaction = 'TRANSFER'

    UNION

    -- 7-8. Lot split and merge
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        lh.trans_date,
        lot.id,
        site.id,
        warehouse.id,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.quantity ELSE lh.quantity END,
        COALESCE(lh.unit_cost, 0),
            CASE WHEN lh.command = 'DECREASE' THEN - lh.total_amount ELSE lh.total_amount END,
            CASE WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
                WHEN lh.action = 'SPLIT' THEN 'Lô tách mới'
                WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm' ELSE 'Gộp lô tăng' END,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        NULL::varchar
    FROM {schema}.inv_header ih
    JOIN {schema}.lot_master lot ON lot.inv_header_id = ih.id AND lot.company_id = :companyId
    JOIN {schema}.lot_history lh ON lh.lot_id = lot.id AND lh.item_id = lot.item_id
        AND lh.action IN ('SPLIT', 'MERGE') AND lh.company_id = :companyId
    JOIN {schema}.item item ON item.id = lh.item_id AND item.company_id = :companyId
    JOIN {schema}.site site ON site.id = lh.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = lh.warehouse_id AND warehouse.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1
        AND (lh.action = 'MERGE' OR ih.transaction = 'GR')
),
adjustment_movements AS (
    /* AUDIT references belong to each transaction. Keep equal movements and read each lot amount once. */
    SELECT
        it.item_id,
        ih.code transaction_code,
        ih.document_no,
        ih.trans_date transaction_date,
        COALESCE(lt.lot_id, it.lot_id) lot_id,
        COALESCE(lt.site_id, it.site_id) site_id,
        COALESCE(lt.warehouse_id, it.warehouse_id) warehouse_id,
            CASE WHEN (ih.transaction = 'ADJ-IN') <> (COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                THEN 1 ELSE -1 END movement_sign,
        COALESCE(lt.quantity, it.base_quantity, it.quantity, 0) quantity,
        COALESCE(lt.unit_cost, it.unit_cost, 0) unit_cost,
        COALESCE(lt.total_amount,
        it.total_amount * COALESCE(lt.quantity, it.base_quantity, it.quantity, 0)
        / NULLIF(SUM(COALESCE(lt.quantity, it.base_quantity, it.quantity, 0))
            OVER (PARTITION BY it.id), 0),
        it.total_amount, COALESCE(lt.quantity, it.base_quantity, it.quantity, 0)
        * COALESCE(lt.unit_cost, it.unit_cost, 0)) amount,
            CASE WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END transaction_type,
        ih.canceled,
        COALESCE(it.ref_code, ih.ref_code) ref_code,
        COALESCE(it.ref_type, ih.ref_type) ref_type,
        it.unit exchange_unit,
        COALESCE(it.ref_header_code,
            CASE WHEN ih.ref_type = 'AUDIT' THEN ih.ref_code END) ref_header_code,
        it.ref_id,
        ih.type adjustment_type
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it
        ON it.inv_header_id = ih.id AND it.company_id = :companyId AND it.status = 1
    LEFT JOIN {schema}.lot_transaction lt
        ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId AND lt.status IN (1, 5)
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
    /* An inactive lot movement is not an approved transaction without lot allocations. */
        AND (lt.id IS NOT NULL OR NOT EXISTS (
            SELECT 1 FROM {schema}.lot_transaction inactive
            WHERE inactive.inv_transaction_id = it.id AND inactive.company_id = :companyId
    ))
),
all_movements AS (
    SELECT
        raw.*,
        NULL::varchar ref_header_code,
        NULL::bigint ref_id,
        NULL::varchar adjustment_type
    FROM raw_transactions raw
    UNION ALL
    SELECT
        item_id,
        transaction_code,
        document_no,
        transaction_date,
        lot_id,
        site_id,
        warehouse_id,
        movement_sign * quantity,
        unit_cost,
        movement_sign * amount,
        transaction_type,
        canceled,
        ref_code,
        ref_type,
        exchange_unit,
        ref_header_code,
        ref_id,
        adjustment_type
    FROM adjustment_movements
),
grouped AS (
    SELECT
        item_id,
        transaction_code,
        document_no,
        transaction_date,
        lot_id,
        site_id,
        warehouse_id,
        transaction_type,
        canceled,
        ref_code,
        ref_type,
        exchange_unit,
        ref_header_code,
        ref_id,
        adjustment_type,
        SUM(COALESCE(quantity, 0)) quantity,
            CASE
                WHEN SUM(COALESCE(quantity, 0)) = 0 THEN NULL
                ELSE SUM(COALESCE(amount, 0)) / SUM(COALESCE(quantity, 0))
            END unit_cost,
        SUM(COALESCE(amount, 0)) amount
    FROM all_movements
    GROUP BY item_id, transaction_code, document_no, transaction_date, lot_id, site_id, warehouse_id,
    transaction_type, canceled, ref_code, ref_type, exchange_unit, ref_header_code, ref_id, adjustment_type
)
,
filtered AS (
    SELECT
        grouped.*,
        item.code item_code,
        item.name item_name,
        item.unit base_unit,
        site.code site_code,
        site.name site_name,
        warehouse.code warehouse_code,
        warehouse.name warehouse_name,
        lot.code batch_number,
        COALESCE(exchange_units.unit_exchanges, '[]'::jsonb) unit_exchanges
    FROM grouped
    JOIN {schema}.item item ON item.id = grouped.item_id AND item.company_id = :companyId
    JOIN {schema}.site site ON site.id = grouped.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = grouped.warehouse_id AND warehouse.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = grouped.lot_id AND lot.company_id = :companyId
    LEFT JOIN item_exchange_units exchange_units ON exchange_units.item_id = grouped.item_id
    WHERE (CAST(:fromDate AS timestamp) IS NULL OR grouped.transaction_date >= CAST(:fromDate AS timestamp))
        AND (CAST(:toDate AS timestamp) IS NULL OR grouped.transaction_date <= CAST(:toDate AS timestamp))
        AND (-1 IN (:itemIds) OR grouped.item_id IN (:itemIds))
        AND (-1 IN (:siteIds) OR grouped.site_id IN (:siteIds))
        AND (-1 IN (:warehouseIds) OR grouped.warehouse_id IN (:warehouseIds))
        AND ('#' IN (:transactionTypes) OR grouped.transaction_type IN (:transactionTypes))
        AND ('#' IN (:transactionCodes) OR grouped.transaction_code IN (:transactionCodes))
        AND ('#' IN (:batchNumbers) OR lot.code IN (:batchNumbers))
        AND (CAST(:canceled AS boolean) IS NULL OR grouped.canceled = CAST(:canceled AS boolean))
        AND LOWER(CONCAT_WS(' ', item.code, item.name, site.code, site.name, warehouse.code,
            warehouse.name, lot.code, grouped.transaction_code, grouped.document_no)) LIKE :keyword
)
SELECT
    item_id,
    item_code,
    item_name,
    site_id,
    site_code,
    site_name,
    warehouse_id,
    warehouse_code,
    warehouse_name,
    transaction_type,
    lot_id,
    batch_number,
    transaction_code,
    document_no document_number,
    transaction_date,
    ROUND(grouped.quantity, COALESCE(scale_config.quantity_scale, 3)) quantity,
    ROUND(grouped.unit_cost, COALESCE(scale_config.amount_scale, 0)) unit_cost,
    ROUND(grouped.amount, COALESCE(scale_config.amount_scale, 0)) amount,
    canceled,
    ref_code,
    ref_type,
    base_unit,
    exchange_unit,
    unit_exchanges,
    ref_header_code,
    ref_id,
    adjustment_type,
    COUNT(*) OVER () total_elements
FROM filtered grouped
LEFT JOIN scale_config ON TRUE
ORDER BY
    CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'ASC' THEN transaction_date END ASC,
    CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'DESC' THEN transaction_date END DESC,
    CASE WHEN :sort = 'QUANTITY' AND :direction = 'ASC' THEN grouped.quantity END ASC,
    CASE WHEN :sort = 'QUANTITY' AND :direction = 'DESC' THEN grouped.quantity END DESC,
    CASE WHEN :sort = 'AMOUNT' AND :direction = 'ASC' THEN grouped.amount END ASC,
    CASE WHEN :sort = 'AMOUNT' AND :direction = 'DESC' THEN grouped.amount END DESC,
    CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'ASC' THEN item_code END ASC,
    CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'DESC' THEN item_code END DESC,
    CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'ASC' THEN transaction_code END ASC,
    CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'DESC' THEN transaction_code END DESC,
transaction_date DESC, transaction_code, item_id, warehouse_id, lot_id, ref_header_code, ref_id
LIMIT :limit OFFSET :offset
