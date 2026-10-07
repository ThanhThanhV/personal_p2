-- KPI GIÁ TRỊ TỒN
-- Phạm vi, công thức và các ràng buộc:
-- PostgreSQL. KPI giá trị tồn kho tại thời điểm chạy SELECT; bind :companyId.
-- Bind text tùy chọn :type, :warehouse, :site; NULL/rỗng nghĩa là không lọc.
-- Chỉ item_warehouse.location_id IS NULL; lô định giá cũng location_id IS NULL.
-- Trả đúng một cột "SUM(inventory_value)" như demo, một dòng kể cả khi không có tồn.
-- Giá trị = SUM giá trị on_hand của tất cả site/kho/vật tư/đơn vị thuộc tenant.
-- on_hand đã gồm hàng allocated; không cộng giá trị giữ chỗ lần thứ hai.
-- NO_COST=0; MOVING_AVERAGE/AVERAGE_PERIOD=on_hand*WAC site hiện tại;
-- AVERAGE_PERIOD là giá tạm trước chốt kỳ. STANDARD_COST dùng snapshot theo lô;
-- các phương pháp theo lô khác dùng giá gốc lot_master.unit_cost.
-- Fallback cho dữ liệu cũ thiếu giá giống inventory_dashboard_total.sql và chỉ
-- là ước tính, cần đối soát trước khi dùng làm số kế toán. Không làm tròn SQL.
-- Chỉ lấy item_warehouse.status=1 và Item có tên; không lọc warehouse.type.
-- Bộ lọc :type tìm code/tên loại HOẶC nhóm hàng.
-- LIMIT 50000 đặt sau SUM chỉ giới hạn số dòng kết quả (luôn một dòng),
-- KHÔNG cắt 50000 bản ghi tồn trước khi cộng. Không có lọc ngày/tháng.
--
-- Nguồn: item_warehouse cho lượng; item_site/Item cho giá bình quân; lot_master/lot_transaction cho giá theo lô.
-- Luồng xử lý:
-- stock gom on_hand cấp kho → lot_valuation định giá lô còn tồn → inventory chọn giá theo phương pháp Item.
-- Bình quân=on_hand×giá item_site (fallback site=0/Item); chuẩn=lượng lô×giá chuẩn snapshot; theo lô=lượng×giá lô.
-- NO_COST cho tiền 0; không cộng allocated thêm vào on_hand. Tồn dùng location_id IS NULL, không cộng vị trí con.
-- SELECT SUM(inventory_value) toàn tập lọc → một dòng KPI; LIMIT sau SUM không giới hạn các bucket đầu vào.
-- Ví dụ giả lập và ý nghĩa số liệu:
-- Bucket A (một tổ hợp site/kho/hàng/unit): on_hand=5 cái, giá bình quân site=14 đồng/cái.
-- Tiền A=5×14=70 đồng; bucket B đã định giá được 30 đồng, nên KPI=70+30=100 đồng.
-- 70 và 30 đều là tiền tồn, không cộng giá 14 trực tiếp vào chúng; ví dụ áp dụng nhánh giá bình quân.

WITH stock AS (
    -- Chỉ bucket cấp kho; không cộng bucket vị trí vào kho.
    SELECT
        iw.company_id,
        iw.site_id,
        iw.warehouse_id,
        iw.item_id,
        COALESCE(iw.unit, i.unit) AS unit,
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
    COALESCE(iw.unit, i.unit), i.pricing_method,
    i.last_cost, i.standard_cost
),
-- Định giá lô còn hàng của đúng company/site/kho/hàng/unit: status=1, location_id IS NULL, available>0.
-- STANDARD_COST: chọn lot_transaction.standard_cost>0 thuộc header.status=1,
-- sắp create_date rồi id tăng dần để lấy snapshot đầu tiên; thiếu thì dùng
-- inv_transaction.standard_cost gắn với lô → Item.standard_cost → 0.
-- Theo lô: dùng lot_master.unit_cost (NULL thành 0), không dùng giá xuất thủ công.
-- Ví dụ giả lập: L1 còn 2 cái giá 10 đồng/cái, L2 còn 3 cái giá 20 đồng/cái.
-- Tiền tồn theo lô=2×10+3×20=80 đồng; 2/3 là lượng còn, 10/20 là giá gốc từng lô.
-- Nếu hai lô có snapshot chuẩn 9 và 12 đồng/cái thì nhánh chuẩn=2×9+3×12=54 đồng.
lot_valuation AS (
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
-- Chọn giá cho từng bucket company/site/kho/hàng/unit trước khi cộng kho/nhóm/KPI.
-- NO_COST: tiền 0. MOVING_AVERAGE/AVERAGE_PERIOD: on_hand×giá bình quân;
-- ưu tiên item_site.average_cost đúng site → site_id=0 → Item.last_cost → Item.standard_cost → 0.
-- item_site cần status=1 và cùng unit; giá bình quân là giá theo site, không phải riêng từng kho.
-- COALESCE chỉ bỏ NULL: giá 0 vẫn được chọn, không tự tìm giá khác dương hơn.
-- STANDARD_COST: dùng tiền lô; không có lô phù hợp thì on_hand×COALESCE(Item.standard_cost,0).
-- Nhánh theo lô còn lại: dùng tiền lô; không có lô thì on_hand×COALESCE(Item.last_cost,0).
-- Có tiền lô bằng 0 vẫn giữ 0; có lô nhưng tổng lượng lệch on_hand không tự bù phần chênh.
-- Ví dụ fallback: tồn 5 cái, thiếu giá site, giá site_id=0 là 14 đồng/cái → tiền=5×14=70 đồng.
-- Giá fallback là ước tính; đối soát lượng lô với on_hand và nguồn giá trước khi dùng kế toán.
inventory AS (
    SELECT CASE
                WHEN s.pricing_method = 'NO_COST' THEN 0
                WHEN s.pricing_method IN ('MOVING_AVERAGE', 'AVERAGE_PERIOD')
                THEN s.inventory_quantity * COALESCE(
            site_cost.average_cost, company_cost.average_cost,
            s.last_cost, s.standard_cost, 0)
                WHEN s.pricing_method = 'STANDARD_COST'
                THEN COALESCE(lv.inventory_value,
            s.inventory_quantity * COALESCE(s.standard_cost, 0))
                ELSE COALESCE(lv.inventory_value,
            s.inventory_quantity * COALESCE(s.last_cost, 0))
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
SELECT COALESCE(SUM(inventory_value), 0) AS "SUM(inventory_value)"
FROM inventory
LIMIT 50000;
