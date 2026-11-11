/** Giai đoạn 2: SQL JOIN danh mục cũ, giữ để đối chiếu công thức.
-- BÁO CÁO TỔNG HỢP KHO THEO THÁNG ĐÃ CHỐT
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để xem số nhập–xuất–tồn của các tháng đã chốt, theo cách gom bạn chọn.
-- Checkpoint là bảng số liệu đã chốt tháng; closed=true mới được đọc, không tính lại chứng từ ở đây.
-- opening=đầu tháng, import=nhập trong tháng, export=xuất trong tháng, closing=cuối tháng.
-- qty là số lượng; amount là số tiền; unit là đơn vị lượng, không phải đơn vị tiền.
-- Ví dụ opening_qty=100 cái khác opening_amount=1.000 đồng: không cộng 100 với 1.000.
-- groupBy là các chiều muốn giữ: MONTH=tháng, SITE=nhà máy, WAREHOUSE=kho, LOCATION=vị trí, ITEM=hàng.
-- Ví dụ giữ ITEM+WAREHOUSE thì cùng hàng nhưng khác kho vẫn là hai nhóm; bỏ WAREHOUSE thì cộng các kho.
-- Dù bỏ ITEM khỏi nhóm, SQL vẫn tách unit; không gộp lượng cái và kg vào một dòng cùng đơn vị.
-- Có MONTH: trả riêng từng tháng; không có MONTH: trả tổng hợp cả khoảng tháng.
-- Khi bỏ MONTH, đầu lấy tháng đầu có dữ liệu trong nhóm; cuối lấy tháng cuối có dữ liệu trong nhóm.
-- Nếu chọn tháng 8–10 mà nhóm chỉ có dữ liệu tháng 9, đầu/cuối là tháng 9, không tự tạo chốt tháng 8/10.
-- Ví dụ giá cuối: closing_amount=850 đồng, closing_qty=85 cái → average_cost=850/85=10 đồng/cái.
-- 850 là tiền của toàn lượng còn, 85 là lượng còn; 10 là giá mỗi cái, không phải tiền của cả kho.
-- closing_qty=0 thì average_cost=0 theo query; không thực hiện phép chia cho 0.
-- limit/offset cắt dòng tổng hợp sau groupBy; total_rows đếm dòng tổng hợp, không đếm phiếu nhập/xuất.
-- Chốt sai hoặc thiếu thì báo cáo đọc sai/thiếu tương ứng; xem báo cáo không tự sửa hay rebuild số chốt.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: đọc checkpoint đã closed, gom theo groupBy; không tính phát sinh realtime hay tự rebuild số chốt.
-- Đầu vào: companyId, fromMonth/toMonth, groupBy, filter và limit/offset; Java chọn tháng closed mới nhất nếu thiếu
-- kỳ.
-- Nguồn: warehouse_monthly_summary (các cột opening/import/export/closing qty/amount) và master data.
-- Luồng 1: monthly_group lọc tháng closed và cộng trong tháng theo dimensions; unit luôn thuộc khóa gom.
-- Luồng 2: report_rows giữ MONTH thì từng tháng; bỏ MONTH lấy đầu tháng đầu, cộng nhập/xuất, lấy cuối tháng cuối có
-- dữ liệu.
-- Luồng 3: SELECT tính giá cuối=closing_amount/closing_qty (lượng 0 giá 0), total trước paging; Java bổ sung
-- tên/scale.
-- Ví dụ cùng hàng/unit: tháng 8 đầu 100 cái, nhập 20 cái, xuất 10 cái, cuối 100+20-10=110 cái.
-- Tháng 9 đầu 110 cái, nhập 5 cái, xuất 30 cái, cuối 110+5-30=85 cái; các số này đều là số lượng.
-- Bỏ MONTH: đầu=100 cái, nhập=20+5=25 cái, xuất=10+30=40 cái, cuối=85 cái; kiểm tra 100+25-40=85.
-- 100 là đầu tháng đầu; 85 là cuối tháng cuối. Không cộng số dư 100+110 hoặc 110+85 như cộng phát sinh.
-- Tiền đầu/cuối chọn tương tự từ cột amount; tiền nhập/xuất cộng cả kỳ. Giữ MONTH trả riêng hai dòng.

-- Bước này cộng các dòng chốt trong CÙNG tháng theo chiều được chọn; chưa cộng số dư qua nhiều tháng.
-- Ví dụ cùng hàng/unit tháng 8: kho A cuối 30 cái, B cuối 80 cái; bỏ WAREHOUSE → cuối tháng 8 là 110 cái.
-- Chỉ lấy month_date từ fromMonth đến toMonth và closed=true; chưa chốt thì không có số realtime thay thế.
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
-- Có MONTH giữ từng tháng; bỏ MONTH lấy opening_qty/amount tháng đầu, cộng import/export, lấy closing tháng cuối.
-- Số dư là tại một mốc, phát sinh là trong khoảng: chỉ cộng phát sinh; ví dụ đầu file giải thích 100/110/85 cái.
-- Ví dụ tiền tháng 8: đầu 1.000, nhập 200, xuất 100, cuối 1.100 đồng;
-- tháng 9: đầu 1.100, nhập 50, xuất 300, cuối 850 đồng.
-- Bỏ MONTH → đầu 1.000, nhập 200+50=250, xuất 100+300=400, cuối 850 đồng.
-- Kiểm tra 1.000+250-400=850 đồng; không lấy đầu 1.000+1.100 hay cuối 1.100+850.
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

*/

-- BÁO CÁO TỔNG HỢP KHO THEO THÁNG ĐÃ CHỐT
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để xem số nhập–xuất–tồn của các tháng đã chốt, theo cách gom bạn chọn.
-- Checkpoint là bảng số liệu đã chốt tháng; closed=true mới được đọc, không tính lại chứng từ ở đây.
-- opening=đầu tháng, import=nhập trong tháng, export=xuất trong tháng, closing=cuối tháng.
-- qty là số lượng; amount là số tiền; unit là đơn vị lượng, không phải đơn vị tiền.
-- Ví dụ opening_qty=100 cái khác opening_amount=1.000 đồng: không cộng 100 với 1.000.
-- groupBy là các chiều muốn giữ: MONTH=tháng, SITE=nhà máy, WAREHOUSE=kho, LOCATION=vị trí, ITEM=hàng.
-- Ví dụ giữ ITEM+WAREHOUSE thì cùng hàng nhưng khác kho vẫn là hai nhóm; bỏ WAREHOUSE thì cộng các kho.
-- Dù bỏ ITEM khỏi nhóm, SQL vẫn tách unit; không gộp lượng cái và kg vào một dòng cùng đơn vị.
-- Có MONTH: trả riêng từng tháng; không có MONTH: trả tổng hợp cả khoảng tháng.
-- Khi bỏ MONTH, đầu lấy tháng đầu có dữ liệu trong nhóm; cuối lấy tháng cuối có dữ liệu trong nhóm.
-- Nếu chọn tháng 8–10 mà nhóm chỉ có dữ liệu tháng 9, đầu/cuối là tháng 9, không tự tạo chốt tháng 8/10.
-- Ví dụ giá cuối: closing_amount=850 đồng, closing_qty=85 cái → average_cost=850/85=10 đồng/cái.
-- 850 là tiền của toàn lượng còn, 85 là lượng còn; 10 là giá mỗi cái, không phải tiền của cả kho.
-- closing_qty=0 thì average_cost=0 theo query; không thực hiện phép chia cho 0.
-- limit/offset cắt dòng tổng hợp sau groupBy; total_rows đếm dòng tổng hợp, không đếm phiếu nhập/xuất.
-- Chốt sai hoặc thiếu thì báo cáo đọc sai/thiếu tương ứng; xem báo cáo không tự sửa hay rebuild số chốt.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: đọc checkpoint đã closed, gom theo groupBy; không tính phát sinh realtime hay tự rebuild số chốt.
-- Đầu vào: companyId, fromMonth/toMonth, groupBy, filter và limit/offset; Java chọn tháng closed mới nhất nếu thiếu
-- kỳ.
-- Nguồn: warehouse_monthly_summary (các cột opening/import/export/closing qty/amount) và cấu hình đơn vị tạm từ MD; mã/tên được service map theo batch.
-- Luồng 1: monthly_group lọc tháng closed và cộng trong tháng theo dimensions; unit luôn thuộc khóa gom.
-- Luồng 2: report_rows giữ MONTH thì từng tháng; bỏ MONTH lấy đầu tháng đầu, cộng nhập/xuất, lấy cuối tháng cuối có
-- dữ liệu.
-- Luồng 3: SELECT tính giá cuối=closing_amount/closing_qty (lượng 0 giá 0), total trước paging; Java bổ sung
-- tên/scale.
-- Ví dụ cùng hàng/unit: tháng 8 đầu 100 cái, nhập 20 cái, xuất 10 cái, cuối 100+20-10=110 cái.
-- Tháng 9 đầu 110 cái, nhập 5 cái, xuất 30 cái, cuối 110+5-30=85 cái; các số này đều là số lượng.
-- Bỏ MONTH: đầu=100 cái, nhập=20+5=25 cái, xuất=10+30=40 cái, cuối=85 cái; kiểm tra 100+25-40=85.
-- 100 là đầu tháng đầu; 85 là cuối tháng cuối. Không cộng số dư 100+110 hoặc 110+85 như cộng phát sinh.
-- Tiền đầu/cuối chọn tương tự từ cột amount; tiền nhập/xuất cộng cả kỳ. Giữ MONTH trả riêng hai dòng.

-- Bước này cộng các dòng chốt trong CÙNG tháng theo chiều được chọn; chưa cộng số dư qua nhiều tháng.
-- Ví dụ cùng hàng/unit tháng 8: kho A cuối 30 cái, B cuối 80 cái; bỏ WAREHOUSE → cuối tháng 8 là 110 cái.
-- Chỉ lấy month_date từ fromMonth đến toMonth và closed=true; chưa chốt thì không có số realtime thay thế.
WITH md_units AS (
    SELECT * FROM jsonb_to_recordset(CAST(:catalog AS jsonb)) AS i(id bigint, unit text)
), monthly_group AS (
    SELECT
        s.month_date,
        CASE WHEN 'SITE' IN (:groupBy) THEN s.site_id END AS site_id,
        CASE WHEN 'WAREHOUSE' IN (:groupBy) THEN s.warehouse_id END AS warehouse_id,
        CASE WHEN 'LOCATION' IN (:groupBy) THEN s.location_type END AS location_type,
        CASE WHEN 'LOCATION' IN (:groupBy) THEN s.location_id END AS location_id,
        CASE WHEN 'ITEM' IN (:groupBy) THEN s.item_id END AS item_id,
        COALESCE(s.unit, md.unit) AS unit,
        SUM(s.opening_qty) AS opening_qty,
        SUM(s.opening_amount) AS opening_amount,
        SUM(s.import_qty) AS import_qty,
        SUM(s.import_amount) AS import_amount,
        SUM(s.export_qty) AS export_qty,
        SUM(s.export_amount) AS export_amount,
        SUM(s.closing_qty) AS closing_qty,
        SUM(s.closing_amount) AS closing_amount
    FROM {schema}.warehouse_monthly_summary s
    LEFT JOIN md_units md ON md.id = s.item_id
    WHERE s.company_id = :companyId
        AND s.month_date >= :fromMonth
        AND s.month_date <= :toMonth
        AND s.closed = TRUE
        AND (-1 IN (:siteIds) OR s.site_id IN (:siteIds))
        AND (-1 IN (:warehouseIds) OR s.warehouse_id IN (:warehouseIds))
        AND ('#' IN (:locationTypes) OR LOWER(s.location_type) IN (:locationTypes))
        AND (-1 IN (:locationIds) OR s.location_id IN (:locationIds))
        AND (-1 IN (:itemIds) OR s.item_id IN (:itemIds))
    GROUP BY 1, 2, 3, 4, 5, 6, 7
),
-- Có MONTH giữ từng tháng; bỏ MONTH lấy opening_qty/amount tháng đầu, cộng import/export, lấy closing tháng cuối.
-- Số dư là tại một mốc, phát sinh là trong khoảng: chỉ cộng phát sinh; ví dụ đầu file giải thích 100/110/85 cái.
-- Ví dụ tiền tháng 8: đầu 1.000, nhập 200, xuất 100, cuối 1.100 đồng;
-- tháng 9: đầu 1.100, nhập 50, xuất 300, cuối 850 đồng.
-- Bỏ MONTH → đầu 1.000, nhập 200+50=250, xuất 100+300=400, cuối 850 đồng.
-- Kiểm tra 1.000+250-400=850 đồng; không lấy đầu 1.000+1.100 hay cuối 1.100+850.
report_rows AS (
    SELECT
        CASE WHEN 'MONTH' IN (:groupBy) THEN month_date END AS month_date,
        site_id,
        warehouse_id,
        location_type,
        location_id,
        item_id,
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
    GROUP BY 1, 2, 3, 4, 5, 6, 7
)
SELECT
    month_date,
    site_id,
    warehouse_id,
    location_type,
    location_id,
    item_id,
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
