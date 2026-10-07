-- SỐ LƯỢNG BÁN RÒNG THEO NHÓM
-- Phạm vi, công thức và các ràng buộc:
-- PostgreSQL. Số lượng THỰC XUẤT bán theo nhóm sản phẩm; bind :companyId.
-- Bind text tùy chọn :type (loại hoặc nhóm hàng), :warehouse, :site; NULL/rỗng bỏ lọc.
-- Chỉ doanh số làm biến động item_warehouse cấp kho (history.location_id IS NULL).
-- Không phải doanh thu tiền hoặc số lượng trên đơn đặt hàng chưa xuất.
-- Theo demo không lọc ngày: tính lũy kế mọi phiếu đã duyệt đến lúc chạy query.
-- GI-SO, GI-POS, SI cộng lượng xuất; SR trừ lượng hàng bán trả lại.
-- Loại phiếu nguồn đã hủy và chứng từ đảo DOCUMENT-CANCEL để tránh đếm đôi.
-- Dùng base_quantity theo đơn vị cơ sở của Item; legacy thiếu base_quantity
-- chỉ dùng quantity khi unit đúng bằng đơn vị cơ sở, nếu không trả NULL cho nhóm.
-- Nhóm là goods_group_id hiện tại của Item (không phải snapshot lúc bán).
-- Nhóm trùng tên nhưng khác ID là dòng riêng; chưa gán nhóm trả tên NULL.
-- Bộ lọc :type tìm code/tên loại HOẶC nhóm hàng. Không làm tròn trong SQL.
-- Xếp số lượng bán ròng giảm dần, NULL cuối, tối đa 10000 nhóm.
-- Cộng số lượng nhiều Item khác đơn vị cơ sở chỉ là tổng số học;
-- cần quy đổi về đơn vị chung nếu dùng tỷ lệ nhóm để ra quyết định nghiệp vụ.
--
-- Nguồn: inv_header/inv_transaction là bán/trả; item_warehouse_history xác nhận biến động cấp kho; Item xác định unit/nhóm.
-- Luồng xử lý:
-- sale_lines lấy inv_header approved và transaction active có item_warehouse_history location_id IS NULL.
-- Chọn GI với trans_type GI-SO/GI-POS/SI (+), GR với SR (-); loại header canceled/DOCUMENT-CANCEL.
-- Quy đổi hiển thị: ưu tiên base_quantity đúng Item.unit; thiếu base thì chỉ dùng quantity nếu unit đúng.
-- sales cộng direction×base_quantity theo goods_group_id → nối tên nhóm → sort lượng và lấy tối đa 10000 nhóm.
-- Ví dụ giả lập và ý nghĩa số liệu:
-- Giao dịch bán GI-SO=6 cái, GI-POS=4 cái, trả SR=2 cái, tất cả quy về đơn vị cái của Item.
-- 6/4 là lượng đã xuất bán, 2 là lượng khách trả: sale_quantity=(+1×6)+(+1×4)+(-1×2)=8 cái.
-- +1/-1 là hệ số dấu của bán/trả, không phải đơn giá; 8 là lượng bán ròng lũy kế, không phải doanh thu.
-- Dòng thiếu căn cứ đơn vị làm lượng nhóm null; không có lọc kỳ fromDate/toDate trong query này.

WITH sale_lines AS (
    SELECT
        i.goods_group_id,
        it.item_id,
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
    s.sale_quantity AS "Số lượng bán"
FROM sales s
LEFT JOIN scm_inv_service.category gg
    ON gg.company_id = :companyId AND gg.id = s.goods_group_id
    AND gg.type = 'goods-group'
ORDER BY "Số lượng bán" DESC NULLS LAST, s.goods_group_id
LIMIT 10000;
