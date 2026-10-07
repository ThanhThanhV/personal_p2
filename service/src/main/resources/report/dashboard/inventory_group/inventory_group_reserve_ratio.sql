-- TỶ LỆ GIÁ TRỊ GIỮ CHỖ THEO NHÓM
-- Phạm vi, công thức và các ràng buộc:
-- PostgreSQL. Dashboard tồn kho tại thời điểm chạy query; bind :companyId.
-- Bind text tùy chọn :type, :warehouse, :site; NULL/rỗng nghĩa là không lọc.
-- Chỉ item_warehouse.location_id IS NULL; lô định giá cũng location_id IS NULL.
-- Không phải báo cáo chốt ngày/tháng hoặc lịch sử: đọc số dư on_hand hiện tại.
-- "Nhóm sản phẩm" = item.goods_group_id -> category.name (type='goods-group').
-- Giá trị tồn = SUM(giá trị on_hand), là số tiền theo đơn vị giá đang lưu,
-- không phải số lượng; cùng công thức định giá với dashboard tồn kho.
-- "Dự phòng hàng tồn kho" ở phạm vi service kho = GIÁ TRỊ HÀNG ĐANG GIỮ CHỖ,
-- không phải dự phòng giảm giá hàng tồn kho kế toán.
-- Mỗi bucket site/kho/vật tư/đơn vị: reserve = inventory_value * allocated / on_hand.
-- allocated gồm SO + GI + transfer và vẫn nằm trong on_hand; không cộng lại tồn.
-- Giá trị giữ chỗ theo lô là giá phân bổ bình quân của bucket vì SO/GI có thể
-- chưa chỉ định lô. Dữ liệu allocated âm/vượt on_hand làm chỉ tiêu nhóm trả NULL.
-- Hiện đọc số dư lúc chạy, chưa có lọc ngày; :type tìm loại hoặc nhóm hàng.
-- Các nhóm trùng tên nhưng khác ID là dòng riêng; chưa gán nhóm trả tên NULL.
-- "% Dự phòng hàng  tồn kho" = SUM(giá trị giữ chỗ) / SUM(giá trị tồn).
-- Trả dạng số thập phân (0.2 = 20%), không nhân 100; NULL nếu mẫu số bằng 0.
-- Sắp xếp tỷ lệ giảm dần, NULL cuối cùng; tối đa 10000 nhóm.
--
-- Nguồn: item_warehouse cho lượng; item_site/Item cho giá bình quân; lot_master/lot_transaction cho giá theo lô.
-- Luồng xử lý:
-- stock gom on_hand cấp kho → lot_valuation định giá lô còn tồn → valued_stock chọn giá theo phương pháp Item.
-- Bình quân=on_hand×giá item_site (fallback site=0/Item); chuẩn=lượng lô×giá chuẩn snapshot; theo lô=lượng×giá lô.
-- NO_COST cho tiền 0; không cộng allocated thêm vào on_hand. Tồn dùng location_id IS NULL, không cộng vị trí con.
-- inventory tính tiền giữ chỗ từng bucket → SELECT SUM(tiền giữ chỗ)/SUM(tiền tồn) theo goods_group_id.
-- Allocation invalid hoặc tổng tiền tồn bằng 0 trả null; tỷ lệ là số thập phân, tối đa 10000 nhóm.
-- Ví dụ giả lập và ý nghĩa số liệu:
-- Bucket A tiền tồn=100 đồng/tiền giữ chỗ=30 đồng; B tiền tồn=300 đồng/tiền giữ chỗ=60 đồng.
-- 30/100=30% và 60/300=20% là tỷ lệ riêng A/B; tổng giữ chỗ=90 đồng, tổng tồn=400 đồng.
-- Tỷ lệ nhóm=90 đồng/400 đồng=0,225 (không còn đơn vị tiền), tương đương 22,5% khi BI nhân 100.
-- Không lấy (30%+20%)/2=25% vì giá trị tồn A/B khác nhau; đây không phải dự phòng giảm giá kế toán.

WITH stock AS (
    -- Chỉ bucket cấp kho; không cộng bucket vị trí vào kho. on_hand bao gồm lượng đã allocated; available
    -- không phải tồn vật lý.
    SELECT
        iw.company_id,
        iw.site_id,
        iw.warehouse_id,
        iw.item_id,
        COALESCE(iw.unit, i.unit) AS unit,
        i.goods_group_id,
        w.name AS warehouse,
        i.name AS item_name,
        UPPER(i.pricing_method) AS pricing_method,
        i.last_cost,
        i.standard_cost,
        SUM(COALESCE(iw.on_hand, 0)) AS inventory_quantity,
        SUM(COALESCE(iw.allocated, 0)) AS allocated_quantity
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
    COALESCE(iw.unit, i.unit), i.goods_group_id, w.name, i.name,
    i.pricing_method, i.last_cost, i.standard_cost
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
    -- Định giá từng cost layer còn tồn. Standard Cost lấy snapshot dương sớm nhất của lô; các phương pháp
    -- theo lô dùng giá gốc, kể cả xuất giá thủ công.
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
valued_stock AS (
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
),
-- Giữ chỗ được phân bổ từ tiền tồn cùng bucket: inventory_value×allocated/on_hand.
-- Tồn âm, giữ chỗ âm hoặc giữ chỗ vượt tồn → NULL và invalid_allocation=1.
-- Tồn=0/giữ chỗ=0 → tiền giữ chỗ 0; chỉ cần một bucket invalid thì chỉ tiêu giữ chỗ nhóm NULL.
-- Ví dụ tồn 10 cái, giữ 3 cái, tiền tồn 100 đồng → 100×3/10=30 đồng giữ chỗ.
-- 3/10 là tỷ phần lượng; 30 đồng vẫn nằm trong 100 đồng tồn, không cộng/trừ thêm lần nữa.
inventory AS (
    SELECT
        v.goods_group_id,
        gg.name AS product_group,
        v.inventory_value,
        -- Giá trị lượng đã giữ = tỷ lệ allocated/on_hand của giá trị tồn cùng bucket. Không thể gán giá lô cụ
        -- thể cho mọi allocation GI/SO, nên đây là giá phân bổ.
            CASE
                WHEN v.inventory_quantity < 0 OR v.allocated_quantity < 0
            OR v.allocated_quantity > v.inventory_quantity THEN NULL
                WHEN v.inventory_quantity = 0 THEN 0
                ELSE v.inventory_value * v.allocated_quantity / v.inventory_quantity
            END AS inventory_reserve,
            CASE WHEN v.inventory_quantity < 0 OR v.allocated_quantity < 0
            OR v.allocated_quantity > v.inventory_quantity
                THEN 1 ELSE 0 END AS invalid_allocation
    FROM valued_stock v
    LEFT JOIN scm_inv_service.category gg
        ON gg.company_id = v.company_id AND gg.id = v.goods_group_id
        AND gg.type = 'goods-group'
)
SELECT
    product_group AS "Nhóm sản phẩm",
        CASE WHEN SUM(invalid_allocation) > 0 THEN NULL
            ELSE SUM(inventory_reserve) / NULLIF(SUM(inventory_value), 0) END
    AS "% Dự phòng hàng  tồn kho"
FROM inventory
GROUP BY goods_group_id, product_group
ORDER BY "% Dự phòng hàng  tồn kho" DESC NULLS LAST, goods_group_id
LIMIT 10000;
