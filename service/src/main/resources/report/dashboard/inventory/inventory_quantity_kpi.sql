-- PostgreSQL. KPI số lượng tồn kho tại thời điểm chạy SELECT; bind :companyId.
-- Bind text tùy chọn :type, :warehouse, :site; NULL/rỗng nghĩa là không lọc.
-- Chỉ item_warehouse.location_id IS NULL; lô định giá cũng location_id IS NULL.
-- Trả đúng một cột "SỐ LƯỢNG HÀNG TỒN KHO" như demo, một dòng nếu không có tồn.
-- Công thức: SUM(item_warehouse.on_hand) trên mọi stock key status=1 của tenant.
-- on_hand đã gồm lượng allocated/giữ chỗ; không cộng allocated thêm lần nữa.
-- Join kho và Item cùng tenant, chỉ lấy Item có tên; cùng phạm vi dashboard tồn.
-- Không có lọc ngày/tháng. Bộ lọc :type tìm code/tên loại HOẶC nhóm hàng.
-- Tổng các vật tư khác đơn vị đo chỉ mang ý nghĩa tổng số học, không tự quy đổi.
-- LIMIT 50000 đặt sau SUM chỉ giới hạn số dòng kết quả (luôn một dòng),
-- KHÔNG cắt 50000 stock key trước khi cộng. Không làm tròn trong SQL.
SELECT COALESCE(SUM(COALESCE(iw.on_hand, 0)), 0) AS "SỐ LƯỢNG HÀNG TỒN KHO"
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
LIMIT 50000;
