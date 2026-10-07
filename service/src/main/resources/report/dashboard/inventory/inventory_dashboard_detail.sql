-- PostgreSQL. CƠ CHẾ DASHBOARD TỒN KHO:
-- Bind text tùy chọn :type, :warehouse, :site; NULL/rỗng nghĩa là không lọc.
-- Chỉ item_warehouse.location_id IS NULL; lô định giá cũng location_id IS NULL.
-- Thời điểm: số dư hiện tại lúc chạy SELECT từ bảng master item_warehouse/lot_master.
-- Không có tham số ngày, tháng hay checkpoint; không trả tồn cuối một kỳ quá khứ.
-- Phạm vi: đúng :companyId, stock status=1, Item có tên; không lọc warehouse.type.
-- Không lọc tồn > 0: dòng tồn bằng 0 hoặc âm (nếu dữ liệu sai) vẫn được hiển thị.
-- Cấp tính: chỉ item_warehouse.location_id IS NULL theo site + kho + vật tư + đơn vị.
-- Kho/vật tư trùng tên nhưng khác ID vẫn là các dòng riêng.
-- Bảng chi tiết: xếp số lượng tồn giảm dần, cùng số lượng thì theo ID kho, ID vật tư;
-- lấy 100 dòng đầu, không phân trang. KPI: cộng toàn bộ dòng đủ điều kiện,
-- không chỉ 100 dòng trong bảng chi tiết; trả một dòng kể cả khi không có tồn.
-- Hai SQL chạy riêng; khi có giao dịch kho giữa hai lần chạy, KPI và bảng có thể lệch.
-- CÔNG THỨC CÁC CHỈ TIÊU:
-- 1. Tồn theo site/kho/vật tư/đơn vị = SUM(item_warehouse.on_hand)
--    trên các stock key status=1. allocated là lượng giữ chỗ, vẫn nằm trong on_hand.
-- 2. Giá trị theo cùng stock key:
--    NO_COST          = 0
--    MOVING_AVERAGE   = tồn * WAC hiện tại tại site
--    AVERAGE_PERIOD   = tồn * WAC hiện tại tại site (chỉ là số tạm thời trước chốt kỳ)
--    STANDARD_COST    = SUM(lot.available * standard_cost snapshot của cost layer)
--    FIFO/LIFO/FEFO/LOT/MANUAL_SPECIFIC_COST
--                     = SUM(lot.available * lot.unit_cost gốc)
--    Lô còn tồn được tính một lần; giá xuất tay/variance không làm đổi giá trị tồn.
--    Để đối soát, SUM(lot.available) theo stock key phải bằng SUM(iw.on_hand).
-- 3. Chi tiết = SUM(số lượng, giá trị) theo ID kho + ID vật tư.
--    KPI = SUM(số lượng, giá trị) trên mọi dòng stock đủ điều kiện, trước LIMIT 100.
--    Không làm tròn trong SQL. Tổng số lượng khác đơn vị đo chỉ mang tính tổng số học.
-- Fallback cho dữ liệu cũ thiếu giá: site WAC -> company WAC -> item.last_cost
-- -> item.standard_cost -> 0; Standard Cost lot snapshot -> transaction snapshot
-- -> item.standard_cost -> 0; không có lô thì dùng số lượng * giá fallback.
-- Các fallback là ước tính, cần đối soát dữ liệu lô/giá trước khi dùng làm số kế toán.
-- Bind :companyId từ tenant được phân quyền; không bỏ điều kiện này.
-- Có thể thêm bộ lọc kho/vật tư trong stock; phải áp dụng giống nhau cho cả hai query.
-- Dữ liệu tồn/lô phải đã chuẩn hóa về đơn vị cơ sở của Item theo luồng Inventory.
-- Không áp bộ lọc type='Sản xuất bưởi' của bảng demo vào warehouse.type.
WITH stock AS (
    -- Chỉ bucket cấp kho; không cộng bucket vị trí vào kho.
    -- on_hand bao gồm lượng đã allocated; available không phải tồn vật lý.
    SELECT
        iw.company_id,
        iw.site_id,
        iw.warehouse_id,
        iw.item_id,
        COALESCE(iw.unit, i.unit) AS unit,
        w.name AS warehouse,
        i.name AS item_name,
        UPPER(i.pricing_method) AS pricing_method,
        i.last_cost,
        i.standard_cost,
        SUM(COALESCE(iw.on_hand, 0)) AS inventory_quantity
    FROM scm_inv_service.item_warehouse iw
    JOIN scm_inv_service.warehouse w
        ON w.company_id = iw.company_id AND w.id = iw.warehouse_id
    JOIN scm_inv_service.item i
        ON i.company_id = iw.company_id AND i.id = iw.item_id
    JOIN scm_inv_service.site st
        ON st.company_id = iw.company_id AND st.id = iw.site_id
    LEFT JOIN scm_inv_service.category gt
        ON gt.company_id = i.company_id AND gt.id = i.goods_type_id AND gt.type = 'goods-type'
    LEFT JOIN scm_inv_service.category gfilter
        ON gfilter.company_id = i.company_id AND gfilter.id = i.goods_group_id
        AND gfilter.type = 'goods-group'
    WHERE iw.company_id = :companyId
        AND iw.status = 1
        AND iw.location_id IS NULL
        AND (NULLIF(BTRIM(CAST(:type AS text)), '') IS NULL
            OR gt.code ILIKE '%' || :type || '%' OR gt.name ILIKE '%' || :type || '%'
            OR gfilter.code ILIKE '%' || :type || '%' OR gfilter.name ILIKE '%' || :type || '%')
        AND (NULLIF(BTRIM(CAST(:warehouse AS text)), '') IS NULL
            OR w.code ILIKE '%' || :warehouse || '%' OR w.name ILIKE '%' || :warehouse || '%')
        AND (NULLIF(BTRIM(CAST(:site AS text)), '') IS NULL
            OR st.code ILIKE '%' || :site || '%' OR st.name ILIKE '%' || :site || '%')
        AND i.name IS NOT NULL
    GROUP BY iw.company_id, iw.site_id, iw.warehouse_id, iw.item_id,
    COALESCE(iw.unit, i.unit), w.name, i.name,
    i.pricing_method, i.last_cost, i.standard_cost
),
lot_valuation AS (
    -- Định giá từng cost layer còn tồn. Standard Cost lấy snapshot dương sớm nhất
    -- của lô; các phương pháp theo lô dùng giá gốc, kể cả xuất giá thủ công.
    SELECT
        s.company_id,
        s.site_id,
        s.warehouse_id,
        s.item_id,
        s.unit,
        SUM(l.available * CASE
                WHEN s.pricing_method = 'STANDARD_COST' THEN COALESCE(
                (SELECT lt.standard_cost
                    FROM scm_inv_service.lot_transaction lt
                    JOIN scm_inv_service.inv_header ih
                        ON ih.company_id = lt.company_id AND ih.id = lt.inv_header_id
                    WHERE lt.company_id = l.company_id AND lt.lot_id = l.id
                        AND lt.standard_cost > 0 AND ih.status = 1
                    ORDER BY lt.create_date, lt.id
                    LIMIT 1),
                tx.standard_cost, s.standard_cost, 0)
                ELSE COALESCE(l.unit_cost, 0)
            END) AS inventory_value
    FROM stock s
    JOIN scm_inv_service.lot_master l
        ON l.company_id = s.company_id AND l.site_id = s.site_id
        AND l.warehouse_id = s.warehouse_id AND l.item_id = s.item_id
        AND COALESCE(l.unit, s.unit) IS NOT DISTINCT FROM s.unit
    LEFT JOIN scm_inv_service.inv_transaction tx
        ON tx.company_id = l.company_id AND tx.id = l.inv_transaction_id
    WHERE l.status = 1 AND l.location_id IS NULL AND l.available > 0
        AND s.pricing_method NOT IN ('NO_COST', 'MOVING_AVERAGE', 'AVERAGE_PERIOD')
    GROUP BY s.company_id, s.site_id, s.warehouse_id, s.item_id, s.unit
),
inventory AS (
    -- Áp dụng giá bình quân site cho WAC và định giá lô cho các phương pháp còn lại.
    SELECT
        s.*,
            CASE
                WHEN s.pricing_method = 'NO_COST' THEN 0
                WHEN s.pricing_method IN ('MOVING_AVERAGE', 'AVERAGE_PERIOD')
                THEN s.inventory_quantity * COALESCE(
            site_cost.average_cost, company_cost.average_cost, s.last_cost, s.standard_cost, 0)
                WHEN s.pricing_method = 'STANDARD_COST'
                THEN COALESCE(lv.inventory_value, s.inventory_quantity * COALESCE(s.standard_cost, 0))
                ELSE COALESCE(lv.inventory_value, s.inventory_quantity * COALESCE(s.last_cost, 0))
            END AS inventory_value
    FROM stock s
    LEFT JOIN lot_valuation lv
        ON lv.company_id = s.company_id AND lv.site_id = s.site_id
        AND lv.warehouse_id = s.warehouse_id AND lv.item_id = s.item_id
        AND lv.unit IS NOT DISTINCT FROM s.unit
    LEFT JOIN scm_inv_service.item_site site_cost
        ON site_cost.company_id = s.company_id AND site_cost.site_id = s.site_id
        AND site_cost.item_id = s.item_id AND site_cost.status = 1
        AND COALESCE(site_cost.unit, s.unit) IS NOT DISTINCT FROM s.unit
    LEFT JOIN scm_inv_service.item_site company_cost
        ON company_cost.company_id = s.company_id AND company_cost.site_id = 0
        AND company_cost.item_id = s.item_id AND company_cost.status = 1
        AND COALESCE(company_cost.unit, s.unit) IS NOT DISTINCT FROM s.unit
)
SELECT
    warehouse AS "Kho",
    item_name AS "Vật tư/hàng hóa",
    SUM(inventory_quantity) AS "Số lượng tồn kho",
    SUM(inventory_value) AS "Giá trị tồn kho"
FROM inventory
-- Giữ riêng các mã kho/vật tư trùng tên, dù dashboard chỉ hiển thị tên.
GROUP BY warehouse_id, item_id, warehouse, item_name
ORDER BY "Số lượng tồn kho" DESC, warehouse_id, item_id
LIMIT 100;
