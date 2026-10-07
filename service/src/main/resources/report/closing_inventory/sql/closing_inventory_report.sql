-- 0. Khi người dùng lọc kho, chỉ xác định các nhà máy liên quan tại đây.
-- Các CTE sau vẫn phải lấy mọi kho anh em trong nhà máy để tính đúng WAC.
WITH selected_warehouse_sites AS (
    SELECT DISTINCT w.site_id
    FROM {schema}.warehouse w
    WHERE w.company_id = :companyId
        AND (-1 IN (:warehouseIds) OR w.id IN (:warehouseIds))
        AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
        AND ('#' IN (:warehouseTypes) OR UPPER(w.type) IN (:warehouseTypes))
),
-- 1. Lấy snapshot lũy kế cuối cùng của từng stock key tại thời điểm báo cáo.
-- DISTINCT ON tránh phải cộng lại toàn bộ giao dịch trong nhiều năm.
latest_warehouse_history AS (
    SELECT
        DISTINCT ON (h.item_warehouse_id)
        h.item_warehouse_id,
        h.site_id,
        h.warehouse_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
        COALESCE(h.on_hand, 0) AS closing_qty
    FROM {schema}.item_warehouse_history h
    JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = h.item_id
    LEFT JOIN {schema}.site st ON st.company_id = h.company_id AND st.id = h.site_id
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND h.trans_date < :toExclusive
        AND (-1 IN (:siteIds) OR h.site_id IN (:siteIds))
        AND ('#' IN (:siteCodes) OR UPPER(st.code) IN (:siteCodes))
        AND (-1 IN (:itemIds) OR h.item_id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
        AND ('#' IN (:itemNames) OR UPPER(i.name) IN (:itemNames))
        AND (
        (-1 IN (:warehouseIds) AND '#' IN (:warehouseCodes) AND '#' IN (:warehouseTypes))
            OR h.site_id IN (SELECT site_id FROM selected_warehouse_sites)
    )
    ORDER BY h.item_warehouse_id, h.trans_date DESC, h.id DESC
),
warehouse_closing AS (
    -- Một kho có thể có nhiều vị trí con; cộng mọi stock key về cấp kho.
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit,
        SUM(closing_qty) AS raw_closing_qty
    FROM latest_warehouse_history
    GROUP BY site_id, warehouse_id, item_id, unit
),
latest_standard_lot AS (
    -- STANDARD_COST phải định giá theo snapshot của từng lô còn tồn tại thời điểm báo cáo,
    -- không lấy item.standard_cost hiện tại để định giá lại các lô cũ.
    SELECT
        DISTINCT ON (h.lot_id)
        h.lot_id,
        h.site_id,
        h.warehouse_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
        COALESCE(h.available, 0) AS available,
        COALESCE(layer.standard_cost, tx.standard_cost, i.standard_cost, 0) AS standard_cost
    FROM {schema}.lot_history h
    JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = h.item_id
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
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
        AND h.trans_date < :toExclusive
    ORDER BY h.lot_id, h.trans_date DESC, h.id DESC
),
standard_warehouse_valuation AS (
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit,
        SUM(available * standard_cost) AS amount
    FROM latest_standard_lot
    WHERE available > 0
    GROUP BY site_id, warehouse_id, item_id, unit
),
latest_site_cost AS (
    -- Giá vốn lấy tại cấp nhà máy, hàng hóa và đơn vị tính đúng tại toDate.
    -- Không lấy giá riêng từng kho vì nghiệp vụ MOVING_AVERAGE đang tính chung toàn nhà máy.
    SELECT
        DISTINCT ON (h.site_id, h.item_id, COALESCE(h.unit, i.unit))
        h.site_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
            CASE
                WHEN UPPER(COALESCE(i.pricing_method, 'MOVING_AVERAGE')) = 'STANDARD_COST' THEN COALESCE(h.standard_cost, 0)
                WHEN UPPER(COALESCE(i.pricing_method, 'MOVING_AVERAGE')) = 'MOVING_AVERAGE'
                THEN COALESCE(h.average_cost, 0)
                ELSE COALESCE(h.last_cost, h.average_cost, 0)
            END AS valuation_cost
    FROM {schema}.item_site_history h
    JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = h.item_id
    LEFT JOIN {schema}.inv_header ih ON ih.company_id = h.company_id AND ih.id = h.inv_header_id
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND COALESCE(ih.trans_date, h.create_date) < :toExclusive
    ORDER BY h.site_id, h.item_id, COALESCE(h.unit, i.unit),
    COALESCE(ih.trans_date, h.create_date) DESC, h.id DESC
),
site_valuation AS (
    -- Tính tổng số lượng và tổng giá trị chuẩn của toàn nhà máy trước khi lọc kho.
    SELECT
        wc.site_id,
        wc.item_id,
        wc.unit,
        SUM(wc.raw_closing_qty) AS site_closing_qty,
        SUM(CASE
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                THEN COALESCE(swv.amount,
                wc.raw_closing_qty * COALESCE(sc.valuation_cost, i.standard_cost, 0))
                ELSE wc.raw_closing_qty * COALESCE(sc.valuation_cost, 0)
            END) AS site_closing_amount,
        COALESCE(sc.valuation_cost, 0) AS valuation_cost
    FROM warehouse_closing wc
    JOIN {schema}.item i ON i.company_id = :companyId AND i.id = wc.item_id
    LEFT JOIN latest_site_cost sc
        ON sc.site_id = wc.site_id AND sc.item_id = wc.item_id AND sc.unit IS NOT DISTINCT FROM wc.unit
    LEFT JOIN standard_warehouse_valuation swv
        ON swv.site_id = wc.site_id AND swv.warehouse_id = wc.warehouse_id
        AND swv.item_id = wc.item_id AND swv.unit IS NOT DISTINCT FROM wc.unit
    GROUP BY wc.site_id, wc.item_id, wc.unit, sc.valuation_cost
)
-- 4. Trả đủ master data. Bộ lọc kho được áp dụng ở service sau bước phân bổ WAC.
SELECT
    wc.site_id,
    st.code AS site_code,
    st.name AS site_name,
    wc.warehouse_id,
    w.code AS warehouse_code,
    w.name AS warehouse_name,
    w.type AS warehouse_type,
    wc.item_id,
    i.code AS item_code,
    i.name AS item_name,
    i.goods_type_id,
    gt.code AS goods_type_code,
    gt.name AS goods_type_name,
    i.goods_group_id,
    gg.code AS goods_group_code,
    gg.name AS goods_group_name,
    i.pricing_method,
    i.stock,
    wc.unit,
    wc.raw_closing_qty,
        CASE WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
            THEN COALESCE(swv.amount, wc.raw_closing_qty * sv.valuation_cost)
            ELSE wc.raw_closing_qty * sv.valuation_cost
        END AS raw_closing_amount,
    sv.site_closing_qty,
    sv.site_closing_amount
FROM warehouse_closing wc
JOIN site_valuation sv
    ON sv.site_id = wc.site_id AND sv.item_id = wc.item_id AND sv.unit IS NOT DISTINCT FROM wc.unit
LEFT JOIN {schema}.site st ON st.company_id = :companyId AND st.id = wc.site_id
LEFT JOIN {schema}.warehouse w ON w.company_id = :companyId AND w.id = wc.warehouse_id
JOIN {schema}.item i ON i.company_id = :companyId AND i.id = wc.item_id
LEFT JOIN standard_warehouse_valuation swv
    ON swv.site_id = wc.site_id AND swv.warehouse_id = wc.warehouse_id
    AND swv.item_id = wc.item_id AND swv.unit IS NOT DISTINCT FROM wc.unit
LEFT JOIN {schema}.category gt
    ON gt.company_id = :companyId AND gt.id = i.goods_type_id AND gt.type = 'goods-type'
LEFT JOIN {schema}.category gg
    ON gg.company_id = :companyId AND gg.id = i.goods_group_id AND gg.type = 'goods-group'
ORDER BY wc.site_id, wc.item_id, wc.unit, wc.warehouse_id
