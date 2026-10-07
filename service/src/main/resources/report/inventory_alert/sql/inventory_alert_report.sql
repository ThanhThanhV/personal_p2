-- Cảnh báo tồn tại một ngày: checkpoint tháng gần nhất + biến động sau checkpoint.
-- Lọc cảnh báo, tính tổng và phân trang đều thực hiện tại PostgreSQL.
WITH selected_sites AS (
    SELECT s.id
    FROM {schema}.site s
    WHERE s.company_id = :companyId
        AND (-1 IN (:siteIds) OR s.id IN (:siteIds))
        AND ('#' IN (:siteCodes) OR UPPER(s.code) IN (:siteCodes))
),
    selected_warehouses AS (
    SELECT
        w.id,
        w.site_id
    FROM {schema}.warehouse w
    JOIN selected_sites site ON site.id = w.site_id
    WHERE w.company_id = :companyId
        AND (-1 IN (:warehouseIds) OR w.id IN (:warehouseIds))
        AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
    ),
    filtered_items AS (
    SELECT
        i.id,
        i.code,
        i.name,
        i.unit,
        i.pricing_method,
        i.last_cost,
        i.standard_cost,
        i.min_on_hand,
        i.max_on_hand
    FROM {schema}.item i
    LEFT JOIN {schema}.category gg
        ON gg.company_id = :companyId AND gg.id = i.goods_group_id AND gg.type = 'goods-group'
    WHERE i.company_id = :companyId AND i.status = 1
        AND (-1 IN (:itemIds) OR i.id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
        AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
        AND ('#' IN (:goodsGroupCodes) OR UPPER(gg.code) IN (:goodsGroupCodes))
        AND ('#' IN (:units) OR UPPER(i.unit) IN (:units))
    ),
    checkpoint AS (
    SELECT
        s.site_id,
        s.warehouse_id,
        s.item_id,
        i.unit,
        SUM(COALESCE(s.closing_qty, 0)) quantity,
        SUM(COALESCE(s.closing_amount, 0)) amount
    FROM {schema}.warehouse_monthly_summary s
    JOIN selected_warehouses w ON w.id = s.warehouse_id AND w.site_id = s.site_id
    JOIN filtered_items i ON i.id = s.item_id
    WHERE s.company_id = :companyId AND s.month_date = :checkpointMonth AND s.closed = TRUE
    GROUP BY s.site_id, s.warehouse_id, s.item_id, i.unit
    ),
    quantity_delta AS (
    SELECT
        h.site_id,
        h.warehouse_id,
        h.item_id,
        i.unit,
        SUM(CASE WHEN UPPER(h.command) = 'INCREASE' THEN ABS(COALESCE(h.quantity, 0)) * conversion.rate
                WHEN UPPER(h.command) = 'DECREASE' THEN - ABS(COALESCE(h.quantity, 0)) * conversion.rate
                ELSE 0 END) quantity
    FROM {schema}.item_warehouse_history h
    JOIN selected_warehouses w ON w.id = h.warehouse_id AND w.site_id = h.site_id
    JOIN filtered_items i ON i.id = h.item_id
    LEFT JOIN LATERAL (
        SELECT CASE
                    WHEN LOWER(COALESCE(h.unit, i.unit)) = LOWER(i.unit) THEN 1::numeric
                    WHEN direct_rate.rate > 0 THEN direct_rate.rate
                    WHEN reverse_rate.rate > 0 THEN 1 / reverse_rate.rate
                    ELSE 1::numeric
                END rate
        FROM (SELECT 1) seed
        LEFT JOIN LATERAL (
            SELECT exchange.rate
            FROM {schema}.item_exchange exchange
            WHERE exchange.company_id = :companyId AND exchange.item_id = h.item_id
                AND exchange.status = 1
                AND LOWER(exchange.from_unit) = LOWER(h.unit)
                AND LOWER(exchange.to_unit) = LOWER(i.unit)
            ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC
            LIMIT 1
        ) direct_rate ON TRUE
        LEFT JOIN LATERAL (
            SELECT exchange.rate
            FROM {schema}.item_exchange exchange
            WHERE exchange.company_id = :companyId AND exchange.item_id = h.item_id
                AND exchange.status = 1
                AND LOWER(exchange.from_unit) = LOWER(i.unit)
                AND LOWER(exchange.to_unit) = LOWER(h.unit)
            ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC
            LIMIT 1
        ) reverse_rate ON TRUE
    ) conversion ON TRUE
    WHERE h.company_id = :companyId AND h.status = 1
        AND h.trans_date >= :deltaStart AND h.trans_date < :asOf
    GROUP BY h.site_id, h.warehouse_id, h.item_id, i.unit
    ),
    lot_amount_delta AS (
    SELECT
        h.site_id,
        h.warehouse_id,
        h.item_id,
        i.unit,
        SUM(CASE WHEN UPPER(h.command) = 'INCREASE' THEN ABS(CASE
                        WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                        THEN COALESCE(h.quantity, 0) * COALESCE(
                        layer.standard_cost, tx.standard_cost, i.standard_cost, 0)
                        ELSE COALESCE(h.total_amount, 0)
                    END)
                WHEN UPPER(h.command) = 'DECREASE' THEN - ABS(CASE
                        WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                        THEN COALESCE(h.quantity, 0) * COALESCE(
                        layer.standard_cost, tx.standard_cost, i.standard_cost, 0)
                        ELSE COALESCE(h.total_amount, 0)
                    END)
                ELSE 0 END) amount
    FROM {schema}.lot_history h
    JOIN selected_warehouses w ON w.id = h.warehouse_id AND w.site_id = h.site_id
    JOIN filtered_items i ON i.id = h.item_id
    LEFT JOIN {schema}.inv_transaction tx
        ON tx.company_id = h.company_id AND tx.id = h.inv_transaction_id
    LEFT JOIN LATERAL (
        SELECT lt.standard_cost
        FROM {schema}.lot_transaction lt
        JOIN {schema}.inv_header source_header
            ON source_header.company_id = lt.company_id AND source_header.id = lt.inv_header_id
        WHERE lt.company_id = h.company_id AND lt.lot_id = h.lot_id
            AND lt.standard_cost IS NOT NULL AND lt.standard_cost > 0
            AND source_header.status = 1
        ORDER BY lt.create_date ASC, lt.id ASC
        LIMIT 1
    ) layer ON TRUE
    WHERE h.company_id = :companyId AND h.status = 1
        AND h.trans_date >= :deltaStart AND h.trans_date < :asOf
    GROUP BY h.site_id, h.warehouse_id, h.item_id, i.unit
    ),
    latest_average AS (
    SELECT
        DISTINCT ON (h.item_id, h.site_id)
        h.item_id,
        h.site_id,
        h.average_cost
    FROM {schema}.item_site_history h
    JOIN filtered_items i ON i.id = h.item_id
    WHERE h.company_id = :companyId AND h.status = 1 AND h.create_date < :asOf
    ORDER BY h.item_id, h.site_id, h.create_date DESC, h.id DESC
    ),
    bucket_keys AS (
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM checkpoint
    UNION
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM quantity_delta
    UNION
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM lot_amount_delta
    ),
    valued_buckets AS (
    SELECT
        key.item_id,
        key.unit,
        i.code item_code,
        i.name item_name,
        i.min_on_hand,
        i.max_on_hand,
        COALESCE(cp.quantity, 0) + COALESCE(q.quantity, 0) quantity,
            CASE
                WHEN UPPER(COALESCE(i.pricing_method, '')) IN ('MOVING_AVERAGE', 'AVERAGE_PERIOD')
                THEN (COALESCE(cp.quantity, 0) + COALESCE(q.quantity, 0))
            * COALESCE(site_avg.average_cost, company_avg.average_cost,
            i.last_cost, i.standard_cost, 0)
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'NO_COST' THEN 0
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                THEN COALESCE(cp.amount, 0)
            + COALESCE(lot.amount, COALESCE(q.quantity, 0) * COALESCE(i.standard_cost, 0))
                ELSE COALESCE(cp.amount, 0)
            + COALESCE(lot.amount, COALESCE(q.quantity, 0)
            * COALESCE(i.last_cost, i.standard_cost, 0))
            END amount
    FROM bucket_keys key
    JOIN filtered_items i ON i.id = key.item_id
    LEFT JOIN checkpoint cp ON cp.site_id = key.site_id AND cp.warehouse_id = key.warehouse_id
        AND cp.item_id = key.item_id AND cp.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN quantity_delta q ON q.site_id = key.site_id AND q.warehouse_id = key.warehouse_id
        AND q.item_id = key.item_id AND q.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN lot_amount_delta lot ON lot.site_id = key.site_id AND lot.warehouse_id = key.warehouse_id
        AND lot.item_id = key.item_id AND lot.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN latest_average site_avg ON site_avg.item_id = key.item_id AND site_avg.site_id = key.site_id
    LEFT JOIN latest_average company_avg ON company_avg.item_id = key.item_id AND company_avg.site_id = 0
    ),
    item_totals AS (
    SELECT
        item_id,
        item_code,
        item_name,
        unit,
        SUM(quantity) quantity,
        SUM(amount) amount,
        MAX(min_on_hand) minimum_quantity,
        MAX(max_on_hand) maximum_quantity
    FROM valued_buckets
    GROUP BY item_id, item_code, item_name, unit
    ),
    alerts AS (
    SELECT *
    FROM item_totals
    WHERE (minimum_quantity IS NOT NULL AND quantity < minimum_quantity)
        OR (maximum_quantity IS NOT NULL AND quantity > maximum_quantity)
    ),
    numbered AS (
    SELECT
        ROW_NUMBER() OVER (ORDER BY UPPER(item_code), item_id, UPPER(unit)) row_no,
        alerts.*,
        COUNT(*) OVER () total_elements,
        SUM(quantity) OVER () total_quantity,
        SUM(amount) OVER () total_amount
    FROM alerts
    )
SELECT *
FROM numbered
ORDER BY row_no
LIMIT :limit OFFSET :offset
