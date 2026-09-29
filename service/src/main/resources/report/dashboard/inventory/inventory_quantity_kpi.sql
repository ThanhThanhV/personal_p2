-- PostgreSQL. KPI số lượng tồn kho tại thời điểm chạy SELECT; bind :companyId.
-- Trả đúng một cột "SỐ LƯỢNG HÀNG TỒN KHO" như demo, một dòng nếu không có tồn.
-- Công thức: SUM(item_warehouse.on_hand) trên mọi stock key status=1 của tenant.
-- on_hand đã gồm lượng allocated/giữ chỗ; không cộng allocated thêm lần nữa.
-- Join kho và Item cùng tenant, chỉ lấy Item có tên; cùng phạm vi dashboard tồn.
-- Không có lọc ngày/tháng. type='Sản xuất bưởi' chỉ thuộc bảng demo.
-- Tổng các vật tư khác đơn vị đo chỉ mang ý nghĩa tổng số học, không tự quy đổi.
-- LIMIT 50000 đặt sau SUM chỉ giới hạn số dòng kết quả (luôn một dòng),
-- KHÔNG cắt 50000 stock key trước khi cộng. Không làm tròn trong SQL.
SELECT COALESCE(SUM(COALESCE(iw.on_hand, 0)), 0) AS "SỐ LƯỢNG HÀNG TỒN KHO"
FROM scm_inv_service.item_warehouse iw
JOIN scm_inv_service.warehouse w
  ON w.company_id = iw.company_id AND w.id = iw.warehouse_id
JOIN scm_inv_service.item i
  ON i.company_id = iw.company_id AND i.id = iw.item_id
WHERE iw.company_id = :companyId
  AND iw.status = 1
  AND i.name IS NOT NULL
LIMIT 50000;
