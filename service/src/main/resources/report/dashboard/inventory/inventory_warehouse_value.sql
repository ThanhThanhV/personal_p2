-- PostgreSQL. Giá trị tồn kho hiện tại theo kho; bind :companyId được phân quyền.
-- Trả đúng hai cột demo: warehouse và "SUM(inventory_value)".
-- Đây là GIÁ TRỊ theo kho, không phải phần trăm. Biểu đồ tròn tự tính tỷ trọng:
-- giá trị của kho / tổng giá trị của các kho đang hiển thị.
-- Khi có hơn 100 kho, LIMIT 100 làm mẫu số biểu đồ chỉ gồm top 100,
-- không phải tổng của mọi kho; muốn tỷ lệ trên toàn bộ kho phải đổi contract.
-- Lấy số dư item_warehouse/lot_master lúc chạy query; không chốt ngày/tháng.
-- Chỉ lấy stock status=1 của :companyId và Item có tên; không lọc warehouse.type.
-- Không áp type='Sản xuất bưởi' vì đó chỉ là trường của bảng demo.
-- on_hand đã gồm lượng allocated/giữ chỗ, không cộng allocated lần nữa.
-- NO_COST=0; MOVING_AVERAGE/AVERAGE_PERIOD=on_hand*WAC site hiện tại;
-- AVERAGE_PERIOD là giá tạm thời trước chốt kỳ.
-- STANDARD_COST=SUM(lot.available*snapshot giá chuẩn của cost layer).
-- Các phương pháp theo lô khác=SUM(lot.available*lot.unit_cost gốc).
-- Giá xuất thủ công không định giá lại lượng hàng còn tồn.
-- Fallback giá của dữ liệu cũ giống dashboard tồn kho hiện có và chỉ là ước tính;
-- cần đối soát lô/giá trước khi dùng làm số kế toán. Không làm tròn trong SQL.
-- Gộp vị trí trước khi join lô để tránh nhân dòng. Kho trùng tên nhưng khác ID
-- là hai dòng riêng; xếp giá trị giảm dần rồi theo ID kho, lấy tối đa 100 dòng.
WITH stock AS (
    SELECT iw.company_id, iw.site_id, iw.warehouse_id, iw.item_id,
           COALESCE(iw.unit, i.unit) AS unit,
           w.name AS warehouse,
           UPPER(i.pricing_method) AS pricing_method,
           i.last_cost, i.standard_cost,
           SUM(COALESCE(iw.on_hand, 0)) AS inventory_quantity
    FROM scm_inv_service.item_warehouse iw
    JOIN scm_inv_service.warehouse w
      ON w.company_id = iw.company_id AND w.id = iw.warehouse_id
    JOIN scm_inv_service.item i
      ON i.company_id = iw.company_id AND i.id = iw.item_id
    WHERE iw.company_id = :companyId
      AND iw.status = 1
      AND i.name IS NOT NULL
    GROUP BY iw.company_id, iw.site_id, iw.warehouse_id, iw.item_id,
             COALESCE(iw.unit, i.unit), w.name,
             i.pricing_method, i.last_cost, i.standard_cost
),
lot_valuation AS (
    SELECT s.company_id, s.site_id, s.warehouse_id, s.item_id, s.unit,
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
    WHERE l.status = 1 AND l.available > 0
      AND s.pricing_method NOT IN ('NO_COST', 'MOVING_AVERAGE', 'AVERAGE_PERIOD')
    GROUP BY s.company_id, s.site_id, s.warehouse_id, s.item_id, s.unit
),
inventory AS (
    SELECT s.company_id, s.warehouse_id, s.warehouse,
           CASE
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
SELECT warehouse AS "warehouse",
       SUM(inventory_value) AS "SUM(inventory_value)"
FROM inventory
GROUP BY warehouse_id, warehouse
ORDER BY "SUM(inventory_value)" DESC, warehouse_id
LIMIT 100;
