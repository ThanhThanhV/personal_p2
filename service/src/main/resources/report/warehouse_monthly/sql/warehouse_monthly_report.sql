-- Báo cáo checkpoint nhập-xuất-tồn theo tháng V2.
-- Thay {schema} khi copy chạy trực tiếp; các giá trị còn lại là named parameters của repository.
WITH monthly_group AS (
    SELECT
        s.month_date,
            CASE WHEN 'SITE' IN (:groupBy) THEN s.site_id END AS site_id,
            CASE WHEN 'SITE' IN (:groupBy) THEN st.code END AS site_code,
            CASE WHEN 'SITE' IN (:groupBy) THEN st.name END AS site_name,
            CASE WHEN 'WAREHOUSE' IN (:groupBy) THEN s.warehouse_id END AS warehouse_id,
            CASE WHEN 'WAREHOUSE' IN (:groupBy) THEN w.code END AS warehouse_code,
            CASE WHEN 'WAREHOUSE' IN (:groupBy) THEN w.name END AS warehouse_name,
            CASE WHEN 'WAREHOUSE' IN (:groupBy) THEN w.type END AS warehouse_type,
            CASE WHEN 'LOCATION' IN (:groupBy) THEN s.location_type END AS location_type,
            CASE WHEN 'LOCATION' IN (:groupBy) THEN s.location_id END AS location_id,
            CASE WHEN 'LOCATION' IN (:groupBy) THEN wl.code END AS location_code,
            CASE WHEN 'LOCATION' IN (:groupBy) THEN wl.name END AS location_name,
            CASE WHEN 'ITEM' IN (:groupBy) THEN s.item_id END AS item_id,
            CASE WHEN 'ITEM' IN (:groupBy) THEN i.code END AS item_code,
            CASE WHEN 'ITEM' IN (:groupBy) THEN i.name END AS item_name,
            CASE WHEN 'ITEM' IN (:groupBy) THEN i.goods_type_id END AS goods_type_id,
            CASE WHEN 'ITEM' IN (:groupBy) THEN gt.code END AS goods_type_code,
            CASE WHEN 'ITEM' IN (:groupBy) THEN gt.name END AS goods_type_name,
            CASE WHEN 'ITEM' IN (:groupBy) THEN i.goods_group_id END AS goods_group_id,
            CASE WHEN 'ITEM' IN (:groupBy) THEN gg.code END AS goods_group_code,
            CASE WHEN 'ITEM' IN (:groupBy) THEN gg.name END AS goods_group_name,
        COALESCE(s.unit, i.unit) AS unit,
        SUM(s.opening_qty) AS opening_qty,
        SUM(s.opening_amount) AS opening_amount,
        SUM(s.import_qty) AS import_qty,
        SUM(s.import_amount) AS import_amount,
        SUM(s.export_qty) AS export_qty,
        SUM(s.export_amount) AS export_amount,
        SUM(s.closing_qty) AS closing_qty,
        SUM(s.closing_amount) AS closing_amount
    FROM {schema}.warehouse_monthly_summary s
    JOIN {schema}.item i ON i.company_id = s.company_id AND i.id = s.item_id
    LEFT JOIN {schema}.site st ON st.company_id = s.company_id AND st.id = s.site_id
    LEFT JOIN {schema}.warehouse w ON w.company_id = s.company_id AND w.id = s.warehouse_id
    LEFT JOIN {schema}.warehouse_location wl ON wl.company_id = s.company_id AND wl.id = s.location_id
    LEFT JOIN {schema}.category gt
        ON gt.company_id = i.company_id AND gt.id = i.goods_type_id AND gt.type = 'goods-type'
    LEFT JOIN {schema}.category gg
        ON gg.company_id = i.company_id AND gg.id = i.goods_group_id AND gg.type = 'goods-group'
    WHERE s.company_id = :companyId
        AND s.month_date >= :fromMonth
        AND s.month_date <= :toMonth
        AND s.closed = TRUE
        AND (-1 IN (:siteIds) OR s.site_id IN (:siteIds))
        AND (-1 IN (:warehouseIds) OR s.warehouse_id IN (:warehouseIds))
        AND ('#' IN (:locationTypes) OR LOWER(s.location_type) IN (:locationTypes))
        AND (-1 IN (:locationIds) OR s.location_id IN (:locationIds))
        AND (-1 IN (:itemIds) OR s.item_id IN (:itemIds))
    GROUP BY 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22
),
report_rows AS (
    SELECT
            CASE WHEN 'MONTH' IN (:groupBy) THEN month_date END AS month_date,
        site_id,
        site_code,
        site_name,
        warehouse_id,
        warehouse_code,
        warehouse_name,
        warehouse_type,
        location_type,
        location_id,
        location_code,
        location_name,
        item_id,
        item_code,
        item_name,
        goods_type_id,
        goods_type_code,
        goods_type_name,
        goods_group_id,
        goods_group_code,
        goods_group_name,
        unit,
            CASE WHEN 'MONTH' IN (:groupBy)
                THEN SUM(opening_qty)
                ELSE (ARRAY_AGG(opening_qty ORDER BY month_date))[1]
            END AS opening_qty,
            CASE WHEN 'MONTH' IN (:groupBy)
                THEN SUM(opening_amount)
                ELSE (ARRAY_AGG(opening_amount ORDER BY month_date))[1]
            END AS opening_amount,
        SUM(import_qty) AS import_qty,
        SUM(import_amount) AS import_amount,
        SUM(export_qty) AS export_qty,
        SUM(export_amount) AS export_amount,
            CASE WHEN 'MONTH' IN (:groupBy)
                THEN SUM(closing_qty)
                ELSE (ARRAY_AGG(closing_qty ORDER BY month_date DESC))[1]
            END AS closing_qty,
            CASE WHEN 'MONTH' IN (:groupBy)
                THEN SUM(closing_amount)
                ELSE (ARRAY_AGG(closing_amount ORDER BY month_date DESC))[1]
            END AS closing_amount
    FROM monthly_group
    GROUP BY 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22
)
SELECT
    month_date,
    site_id,
    site_code,
    site_name,
    warehouse_id,
    warehouse_code,
    warehouse_name,
    warehouse_type,
    location_type,
    location_id,
    location_code,
    location_name,
    item_id,
    item_code,
    item_name,
    goods_type_id,
    goods_type_code,
    goods_type_name,
    goods_group_id,
    goods_group_code,
    goods_group_name,
    unit,
    opening_qty,
    opening_amount,
    import_qty,
    import_amount,
    export_qty,
    export_amount,
    closing_qty,
    closing_amount,
        CASE WHEN closing_qty = 0 THEN 0 ELSE closing_amount / closing_qty END AS average_cost,
    COUNT(*) OVER () AS total_rows
FROM report_rows
ORDER BY month_date NULLS FIRST, site_id NULLS FIRST, warehouse_id NULLS FIRST,
location_type NULLS FIRST, location_id NULLS FIRST, item_id NULLS FIRST, unit
LIMIT :limit OFFSET :offset
