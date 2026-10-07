-- TỶ LỆ LƯỢNG TỒN TRÊN LƯỢNG BÁN
-- Phạm vi, công thức và các ràng buộc:
-- PostgreSQL. Tỷ lệ số lượng tồn hiện tại / số lượng thực xuất bán ròng lũy kế.
-- Bind text tùy chọn :type (loại hoặc nhóm hàng), :warehouse, :site; NULL/rỗng bỏ lọc.
-- Chỉ doanh số làm biến động item_warehouse cấp kho (history.location_id IS NULL).
-- Tồn chỉ lấy item_warehouse.location_id IS NULL; SQL tỷ lệ này không định giá lô.
-- Bind :companyId. Trả đúng "Nhóm sản phẩm", "Tỷ lệ tồn kho" theo demo.
-- Tử số: SUM(item_warehouse.on_hand) status=1 tại lúc chạy query.
-- Mẫu số: GI-SO + GI-POS + SI đã duyệt trừ SR đã duyệt, mọi thời gian.
-- Phiếu nguồn đã hủy và chứng từ đảo DOCUMENT-CANCEL không được tính.
-- Tỷ lệ dạng số thập phân: 0.5 nghĩa là tồn bằng 50% lượng đã bán;
-- không nhân 100. Không bán hoặc bán ròng bằng 0 => NULL, không chia 0.
-- Mẫu số âm do lượng trả lớn hơn lượng bán được giữ nguyên để lộ dữ liệu;
-- không ép âm về 0. Legacy thiếu đơn vị cơ sở rõ ràng => tỷ lệ NULL.
-- Nhóm là goods_group_id hiện tại của Item; nhóm trùng tên khác ID vẫn tách.
-- :type tìm code/tên loại hoặc nhóm hàng; giới hạn 10000 nhóm.
-- Xếp tỷ lệ giảm dần, NULL cuối. Không làm tròn trong SQL.
-- Cộng số lượng nhiều Item khác đơn vị cơ sở chỉ là tổng số học;
-- tỷ lệ nhóm chỉ có nghĩa nghiệp vụ khi các Item cùng đơn vị hoặc đã chuẩn hóa.
--
-- Nguồn: item_warehouse cho lượng tồn; inv_header/inv_transaction và history cấp kho cho lượng bán/trả.
-- Luồng xử lý:
-- stock cộng on_hand cấp kho hiện tại theo nhóm; sale_lines/sales lấy bán ròng mọi thời gian cùng bộ lọc.
-- Nguồn bán: header approved, transaction active và history cấp kho; GI-SO/GI-POS/SI dấu +, SR dấu -, loại hủy.
-- SELECT ghép theo goods_group_id → inventory_quantity/sale_quantity → sort tỷ lệ, tối đa 10000 nhóm.
-- Mẫu số 0 hoặc thiếu lượng bán/đơn vị trả null; không coi tỷ lệ này là vòng quay tồn theo tháng.
-- Ví dụ giả lập và ý nghĩa số liệu:
-- inventory_quantity=4 cái là lượng hiện còn; xuất bán=10 cái, SR trả=2 cái nên sale_quantity=10-2=8 cái.
-- Tỷ lệ=4 cái/8 cái=0,5 (hết đơn vị lượng); nghĩa là tồn bằng 50% lượng bán ròng khi BI nhân 100.
-- 4 không phải tiền tồn và 8 không phải doanh thu; bán ròng 0 thì null, không chia 0/ép tỷ lệ thành 0.
-- Ví dụ các hàng cùng đơn vị cái; nhóm chứa nhiều unit chưa chuẩn hóa không có cùng ý nghĩa so sánh.

WITH stock AS (
    SELECT
        i.goods_group_id,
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
    GROUP BY i.goods_group_id
),
-- Chọn dòng bán/trả approved có history cấp kho; ưu tiên base quantity đúng đơn vị Item.
sale_lines AS (
    SELECT
        i.goods_group_id,
            CASE
                WHEN it.base_quantity IS NOT NULL AND it.base_unit = i.unit
                THEN it.base_quantity
                WHEN it.base_quantity IS NULL AND it.unit = i.unit
                THEN it.quantity
                ELSE NULL
            END AS base_quantity,
            CASE WHEN h.trans_type = 'SR' THEN -1 ELSE 1 END AS direction
    FROM scm_inv_service.inv_header h
    JOIN scm_inv_service.inv_transaction it
        ON it.company_id = h.company_id AND it.inv_header_id = h.id
        AND it.status = 1
    JOIN scm_inv_service.item i
        ON i.company_id = it.company_id AND i.id = it.item_id
    JOIN scm_inv_service.warehouse w
        ON w.company_id = h.company_id AND w.id = it.warehouse_id
    JOIN scm_inv_service.site st
        ON st.company_id = h.company_id AND st.id = it.site_id
    LEFT JOIN scm_inv_service.category gt
        ON gt.company_id = i.company_id AND gt.id = i.goods_type_id AND gt.type = 'goods-type'
    LEFT JOIN scm_inv_service.category gfilter
        ON gfilter.company_id = i.company_id AND gfilter.id = i.goods_group_id
        AND gfilter.type = 'goods-group'
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND EXISTS (
        SELECT 1 FROM scm_inv_service.item_warehouse_history wh
        WHERE wh.company_id = h.company_id AND wh.inv_transaction_id = it.id
            AND wh.status = 1 AND wh.location_id IS NULL
            AND wh.site_id = it.site_id AND wh.warehouse_id = it.warehouse_id
    )
        AND (NULLIF(BTRIM(CAST(:type AS text)), '') IS NULL
            OR gt.code ILIKE '%' || :type || '%' OR gt.name ILIKE '%' || :type || '%'
            OR gfilter.code ILIKE '%' || :type || '%' OR gfilter.name ILIKE '%' || :type || '%')
        AND (NULLIF(BTRIM(CAST(:warehouse AS text)), '') IS NULL
            OR w.code ILIKE '%' || :warehouse || '%' OR w.name ILIKE '%' || :warehouse || '%')
        AND (NULLIF(BTRIM(CAST(:site AS text)), '') IS NULL
            OR st.code ILIKE '%' || :site || '%' OR st.name ILIKE '%' || :site || '%')
        AND COALESCE(h.canceled, FALSE) = FALSE
        AND h.ref_type IS DISTINCT FROM 'DOCUMENT-CANCEL'
        AND ((h.transaction = 'GI' AND h.trans_type IN ('GI-SO', 'GI-POS', 'SI'))
            OR (h.transaction = 'GR' AND h.trans_type = 'SR'))
),
-- Cộng lượng bán ròng theo nhóm, trả hàng mang dấu âm; không có bộ lọc thời gian trong query này.
sales AS (
    SELECT
        goods_group_id,
            CASE WHEN COUNT(*) FILTER (WHERE base_quantity IS NULL) > 0 THEN NULL
                ELSE SUM(direction * base_quantity) END AS sale_quantity
    FROM sale_lines
    GROUP BY goods_group_id
)
SELECT
    gg.name AS "Nhóm sản phẩm",
    stock.inventory_quantity / NULLIF(sales.sale_quantity, 0) AS "Tỷ lệ tồn kho"
FROM stock
LEFT JOIN sales ON sales.goods_group_id IS NOT DISTINCT FROM stock.goods_group_id
LEFT JOIN scm_inv_service.category gg
    ON gg.company_id = :companyId AND gg.id = stock.goods_group_id
    AND gg.type = 'goods-group'
ORDER BY "Tỷ lệ tồn kho" DESC NULLS LAST, stock.goods_group_id
LIMIT 10000;
