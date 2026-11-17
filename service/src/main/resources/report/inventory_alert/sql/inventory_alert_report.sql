/** Giai đoạn 2: SQL danh mục cũ, giữ để đối chiếu ngưỡng và công thức.
-- BÁO CÁO CẢNH BÁO TỒN MIN/MAX
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để tìm hàng đang ít hơn mức tối thiểu hoặc nhiều hơn mức tối đa đã đặt trên Item.
-- min_on_hand là mức tối thiểu; max_on_hand là mức tối đa; hai số này là lượng, không phải đơn giá.
-- Nhà máy (site) có các kho; query cộng kho bạn chọn về cùng hàng+đơn vị rồi mới so ngưỡng.
-- Checkpoint là số chốt trước khoảng phát sinh; delta là phần tăng trừ phần giảm sau số chốt.
-- Ví dụ chốt 10 cái, tăng 4 cái, giảm 6 cái → tồn tại ngày xem=10+4-6=8 cái.
-- Tồn đầu 10 là số dư một mốc; 4/6 là phát sinh trong khoảng; không cộng mọi on_hand của history.
-- asOf là đầu ngày sau ngày xem do Java dựng; SQL lấy deltaStart ≤ trans_date < asOf.
-- Ví dụ xem hết 07/10: lấy trước 00:00 ngày 08/10, không lấy giao dịch đúng mốc ngày 08/10.
-- Unit là đơn vị tính của Item; conversion.rate là hệ số đổi lượng history về đơn vị đó.
-- Ví dụ 1 thùng=12 cái: tăng 2 thùng → 2×12=24 cái, rồi mới cộng với số tồn đang tính bằng cái.
-- Chỉ có tỷ lệ ngược 1 cái=1/12 thùng → dùng 1/(1/12)=12 cái/thùng; thiếu tỷ lệ hiện dùng 1.
-- Fallback là giá/hệ số thay thế khi nguồn ưu tiên NULL; không có nghĩa dữ liệu thiếu đã được xác minh đúng.
-- Ví dụ min=10 cái, max=50 cái: tồn 8 thiếu; tồn 10/50 không cảnh báo; tồn 55 vượt.
-- min hoặc max NULL là chưa đặt ngưỡng đó; vẫn kiểm tra ngưỡng còn lại nếu được đặt.
-- Query trả quantity/minimum_quantity/maximum_quantity, không có cột lượng phải mua hoặc phải xuất bớt.
-- Ví dụ quantity=8 và min=10: 10-8=2 cái chỉ minh họa thiếu, không phải một lệnh mua tự động.
-- Giá trị tiền là chỉ tiêu kèm theo; quyết định cảnh báo dùng lượng so ngưỡng, không so tiền.
-- Bộ lọc chỉ kho A có thể cảnh báo khác chọn A+B; đây là thay đổi phạm vi tổng tồn được so.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: nhận diện thiếu/vượt ngưỡng Item theo tổng các kho được chọn của một hàng+unit.
-- Đầu vào: companyId, checkpointMonth, deltaStart, asOf và filter/page; Java bắt buộc toDate và checkpoint closed phù
-- hợp.
-- Nguồn: warehouse_monthly_summary, lượng item_warehouse_history, tiền lot_history/giá site; min_on_hand/max_on_hand
-- trên Item.
-- Luồng 1: selected_sites/selected_warehouses/filtered_items chọn phạm vi; checkpoint lấy số chốt đầu delta.
-- Luồng 2: quantity_delta cộng lượng tăng-trừ giảm; lot_amount_delta/latest_average lấy tiền/giá tới hết ngày xem.
-- Luồng 3: valued_buckets định giá checkpoint+delta; item_totals cộng kho về hàng+unit trước xét ngưỡng.
-- Luồng 4: alerts giữ quantity<min hoặc quantity>max; numbered tính total/tổng tiền/lượng trước LIMIT/OFFSET.
-- Ví dụ cùng hàng/unit: min=10 cái, max=50 cái (ngưỡng Item); tồn cuối A=3 cái, B=5 cái từ checkpoint+delta.
-- Chọn A+B: tổng quantity=3+5=8 cái; 8<10 nên cảnh báo thiếu, chênh minh họa=10-8=2 cái.
-- 3 và 5 là tồn từng kho, không phải lượng nhập kỳ; 2 là khoảng thiếu tới min, không phải đơn giá/tiền.
-- Tồn đúng 10 hoặc 50 cái không cảnh báo; 55 cái vượt max 50 thì chênh minh họa 5 cái. Query trả lượng và ngưỡng.
-- Lượng quy đổi thiếu rate hiện fallback 1; tiền bình quân=quantity×giá site mới nhất, NO_COST=0, nhánh khác xem CTE.

WITH selected_sites AS (
    SELECT s.id
    FROM {schema}.site s
    WHERE s.company_id = :companyId
        AND (-1 IN (:siteIds) OR s.id IN (:siteIds))
        AND ('#' IN (:siteCodes) OR UPPER(s.code) IN (:siteCodes))
),
    -- Giới hạn các kho thuộc site được chọn trước khi lấy checkpoint/history.
    selected_warehouses AS (
    SELECT
        w.id,
        w.site_id
    FROM {schema}.warehouse w
    JOIN selected_sites site ON site.id = w.site_id
    WHERE w.company_id = :companyId
        AND (-1 IN (:warehouseIds) OR w.id IN (:warehouseIds))
        AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
    ),
    -- Hàng active và ngưỡng min/max trên Item; unit chuẩn dùng cho cộng số lượng.
    filtered_items AS (
    SELECT
        i.id,
        i.code,
        i.name,
        i.unit,
        i.pricing_method,
        i.last_cost,
        i.standard_cost,
        i.min_on_hand,
        i.max_on_hand
    FROM {schema}.item i
    LEFT JOIN {schema}.category gg
        ON gg.company_id = :companyId AND gg.id = i.goods_group_id AND gg.type = 'goods-group'
    WHERE i.company_id = :companyId AND i.status = 1
        AND (-1 IN (:itemIds) OR i.id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
        AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
        AND ('#' IN (:goodsGroupCodes) OR UPPER(gg.code) IN (:goodsGroupCodes))
        AND ('#' IN (:units) OR UPPER(i.unit) IN (:units))
    ),
    -- Cộng closing của tháng đã chốt theo kho+hàng+unit, làm cơ sở trước deltaStart.
    -- closing_qty là lượng cuối tháng chốt và là lượng đầu để cộng delta, không phải lượng nhập.
    -- closing_amount là tiền tồn đã chốt, không phải đơn giá. Chỉ lấy đúng checkpointMonth, closed=true.
    checkpoint AS (
    SELECT
        s.site_id,
        s.warehouse_id,
        s.item_id,
        i.unit,
        SUM(COALESCE(s.closing_qty, 0)) quantity,
        SUM(COALESCE(s.closing_amount, 0)) amount
    FROM {schema}.warehouse_monthly_summary s
    JOIN selected_warehouses w ON w.id = s.warehouse_id AND w.site_id = s.site_id
    JOIN filtered_items i ON i.id = s.item_id
    WHERE s.company_id = :companyId AND s.month_date = :checkpointMonth AND s.closed = TRUE
    GROUP BY s.site_id, s.warehouse_id, s.item_id, i.unit
    ),
    -- Cộng INCREASE trừ DECREASE sau checkpoint. Quy đổi trực tiếp, nghịch đảo, thiếu rate hiện fallback 1.
    -- Ví dụ lịch sử tăng 2 thùng và giảm 3 cái, 1 thùng=12 cái: delta=2×12-3=21 cái.
    -- ABS lấy độ lớn của lượng; dấu tăng/giảm do command quyết định, tránh số nguồn âm đảo dấu hai lần.
    -- Tỷ lệ trực tiếp được ưu tiên, rồi tỷ lệ ngược; chỉ chọn tỷ lệ active có rate>0.
    quantity_delta AS (
    SELECT
        h.site_id,
        h.warehouse_id,
        h.item_id,
        i.unit,
        SUM(CASE WHEN UPPER(h.command) = 'INCREASE' THEN ABS(COALESCE(h.quantity, 0)) * conversion.rate
                WHEN UPPER(h.command) = 'DECREASE' THEN - ABS(COALESCE(h.quantity, 0)) * conversion.rate
                ELSE 0 END) quantity
    FROM {schema}.item_warehouse_history h
    JOIN selected_warehouses w ON w.id = h.warehouse_id AND w.site_id = h.site_id
    JOIN filtered_items i ON i.id = h.item_id
    LEFT JOIN LATERAL (
        SELECT CASE
                    WHEN LOWER(COALESCE(h.unit, i.unit)) = LOWER(i.unit) THEN 1::numeric
                    WHEN direct_rate.rate > 0 THEN direct_rate.rate
                    WHEN reverse_rate.rate > 0 THEN 1 / reverse_rate.rate
                    ELSE 1::numeric
                END rate
        FROM (SELECT 1) seed
        LEFT JOIN LATERAL (
            SELECT exchange.rate
            FROM {schema}.item_exchange exchange
            WHERE exchange.company_id = :companyId AND exchange.item_id = h.item_id
                AND exchange.status = 1
                AND LOWER(exchange.from_unit) = LOWER(h.unit)
                AND LOWER(exchange.to_unit) = LOWER(i.unit)
            ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC
            LIMIT 1
        ) direct_rate ON TRUE
        LEFT JOIN LATERAL (
            SELECT exchange.rate
            FROM {schema}.item_exchange exchange
            WHERE exchange.company_id = :companyId AND exchange.item_id = h.item_id
                AND exchange.status = 1
                AND LOWER(exchange.from_unit) = LOWER(i.unit)
                AND LOWER(exchange.to_unit) = LOWER(h.unit)
            ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC
            LIMIT 1
        ) reverse_rate ON TRUE
    ) conversion ON TRUE
    WHERE h.company_id = :companyId AND h.status = 1
        AND h.trans_date >= :deltaStart AND h.trans_date < :asOf
    GROUP BY h.site_id, h.warehouse_id, h.item_id, i.unit
    ),
    -- Tiền history lô có dấu; STANDARD_COST dùng giá chuẩn lớp, không tiền thực chứng từ.
    lot_amount_delta AS (
    SELECT
        h.site_id,
        h.warehouse_id,
        h.item_id,
        i.unit,
        SUM(CASE WHEN UPPER(h.command) = 'INCREASE' THEN ABS(CASE
                        WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                        THEN COALESCE(h.quantity, 0) * COALESCE(
                        layer.standard_cost, tx.standard_cost, i.standard_cost, 0)
                        ELSE COALESCE(h.total_amount, 0)
                    END)
                WHEN UPPER(h.command) = 'DECREASE' THEN - ABS(CASE
                        WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                        THEN COALESCE(h.quantity, 0) * COALESCE(
                        layer.standard_cost, tx.standard_cost, i.standard_cost, 0)
                        ELSE COALESCE(h.total_amount, 0)
                    END)
                ELSE 0 END) amount
    FROM {schema}.lot_history h
    JOIN selected_warehouses w ON w.id = h.warehouse_id AND w.site_id = h.site_id
    JOIN filtered_items i ON i.id = h.item_id
    LEFT JOIN {schema}.inv_transaction tx
        ON tx.company_id = h.company_id AND tx.id = h.inv_transaction_id
    LEFT JOIN LATERAL (
        SELECT lt.standard_cost
        FROM {schema}.lot_transaction lt
        JOIN {schema}.inv_header source_header
            ON source_header.company_id = lt.company_id AND source_header.id = lt.inv_header_id
        WHERE lt.company_id = h.company_id AND lt.lot_id = h.lot_id
            AND lt.standard_cost IS NOT NULL AND lt.standard_cost > 0
            AND source_header.status = 1
        ORDER BY lt.create_date ASC, lt.id ASC
        LIMIT 1
    ) layer ON TRUE
    WHERE h.company_id = :companyId AND h.status = 1
        AND h.trans_date >= :deltaStart AND h.trans_date < :asOf
    GROUP BY h.site_id, h.warehouse_id, h.item_id, i.unit
    ),
    -- Chọn giá bình quân cuối theo create_date trước asOf, đúng site; hỗ trợ giá công ty site=0.
    latest_average AS (
    SELECT
        DISTINCT ON (h.item_id, h.site_id)
        h.item_id,
        h.site_id,
        h.average_cost
    FROM {schema}.item_site_history h
    JOIN filtered_items i ON i.id = h.item_id
    WHERE h.company_id = :companyId AND h.status = 1 AND h.create_date < :asOf
    ORDER BY h.item_id, h.site_id, h.create_date DESC, h.id DESC
    ),
    -- Giữ key có checkpoint hoặc phát sinh lượng/tiền, tránh bỏ hàng chỉ có điều chỉnh giá trị.
    bucket_keys AS (
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM checkpoint
    UNION
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM quantity_delta
    UNION
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM lot_amount_delta
    ),
    -- Lượng = checkpoint+delta. Bình quân: lượng×giá mới nhất; NO_COST=0; các nhánh còn lại cộng tiền
    -- history.
    -- Tiền bình quân=tổng lượng tại ngày xem×giá site gần nhất trước asOf;
    -- thiếu giá site → giá company site_id=0 → Item.last_cost → Item.standard_cost → 0; NO_COST thì tiền 0.
    -- Giá chuẩn/nhánh khác cộng tiền chốt+tiền lô phát sinh, thiếu tiền lô mới dùng lượng delta×giá fallback.
    -- Ví dụ chốt 10 cái/100 đồng, delta -2 cái, giá bình quân ngày xem 14 đồng/cái: lượng 8, tiền 8×14=112 đồng.
    -- 112 là định giá lại lượng còn theo giá ngày xem, không bắt buộc bằng tiền chốt 100 trừ 2×14.
    valued_buckets AS (
    SELECT
        key.item_id,
        key.unit,
        i.code item_code,
        i.name item_name,
        i.min_on_hand,
        i.max_on_hand,
        COALESCE(cp.quantity, 0) + COALESCE(q.quantity, 0) quantity,
            CASE
                WHEN UPPER(COALESCE(i.pricing_method, '')) IN ('MOVING_AVERAGE', 'AVERAGE_PERIOD')
                THEN (COALESCE(cp.quantity, 0) + COALESCE(q.quantity, 0))
            * COALESCE(site_avg.average_cost, company_avg.average_cost,
            i.last_cost, i.standard_cost, 0)
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'NO_COST' THEN 0
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                THEN COALESCE(cp.amount, 0)
            + COALESCE(lot.amount, COALESCE(q.quantity, 0) * COALESCE(i.standard_cost, 0))
                ELSE COALESCE(cp.amount, 0)
            + COALESCE(lot.amount, COALESCE(q.quantity, 0)
            * COALESCE(i.last_cost, i.standard_cost, 0))
            END amount
    FROM bucket_keys key
    JOIN filtered_items i ON i.id = key.item_id
    LEFT JOIN checkpoint cp ON cp.site_id = key.site_id AND cp.warehouse_id = key.warehouse_id
        AND cp.item_id = key.item_id AND cp.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN quantity_delta q ON q.site_id = key.site_id AND q.warehouse_id = key.warehouse_id
        AND q.item_id = key.item_id AND q.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN lot_amount_delta lot ON lot.site_id = key.site_id AND lot.warehouse_id = key.warehouse_id
        AND lot.item_id = key.item_id AND lot.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN latest_average site_avg ON site_avg.item_id = key.item_id AND site_avg.site_id = key.site_id
    LEFT JOIN latest_average company_avg ON company_avg.item_id = key.item_id AND company_avg.site_id = 0
    ),
    -- Cộng kho được chọn về hàng+unit trước so ngưỡng Item; không so min/max từng kho riêng.
    item_totals AS (
    SELECT
        item_id,
        item_code,
        item_name,
        unit,
        SUM(quantity) quantity,
        SUM(amount) amount,
        MAX(min_on_hand) minimum_quantity,
        MAX(max_on_hand) maximum_quantity
    FROM valued_buckets
    GROUP BY item_id, item_code, item_name, unit
    ),
    -- Chỉ thiếu dưới min hoặc vượt max; bằng ngưỡng không cảnh báo.
    -- Ví dụ kho A còn 3 cái, B còn 5 cái, min=10: chọn A+B → 8 cái thiếu 2; chọn A → 3 cái thiếu 7.
    -- Ngưỡng so trên tổng kho đã chọn, không tự kiểm tra riêng từng kho trong cùng kết quả.
    alerts AS (
    SELECT *
    FROM item_totals
    WHERE (minimum_quantity IS NOT NULL AND quantity < minimum_quantity)
        OR (maximum_quantity IS NOT NULL AND quantity > maximum_quantity)
    ),
    -- Tính số thứ tự và window total trên toàn tập cảnh báo trước LIMIT/OFFSET.
    -- total_elements là số hàng cảnh báo; total_quantity/amount là tổng toàn tập cảnh báo trước cắt trang.
    -- Ví dụ 23 hàng cảnh báo, limit=10/offset=10: trang có tối đa 10 dòng nhưng total_elements vẫn 23.
    -- Window total nằm trên dòng dữ liệu; trang vượt dữ liệu sẽ không có dòng mang total.
    -- Tổng lượng nhiều hàng khác unit hiện vẫn là tổng số học, không tự đổi kg và cái thành một đơn vị.
    numbered AS (
    SELECT
        ROW_NUMBER() OVER (ORDER BY UPPER(item_code), item_id, UPPER(unit)) row_no,
        alerts.*,
        COUNT(*) OVER () total_elements,
        SUM(quantity) OVER () total_quantity,
        SUM(amount) OVER () total_amount
    FROM alerts
    )
SELECT *
FROM numbered
ORDER BY row_no
LIMIT :limit OFFSET :offset

*/

-- BÁO CÁO CẢNH BÁO TỒN MIN/MAX
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để tìm hàng đang ít hơn mức tối thiểu hoặc nhiều hơn mức tối đa đã đặt trên Item.
-- min_on_hand là mức tối thiểu; max_on_hand là mức tối đa; hai số này là lượng, không phải đơn giá.
-- Nhà máy (site) có các kho; query cộng kho bạn chọn về cùng hàng+đơn vị rồi mới so ngưỡng.
-- Checkpoint là số chốt trước khoảng phát sinh; delta là phần tăng trừ phần giảm sau số chốt.
-- Ví dụ chốt 10 cái, tăng 4 cái, giảm 6 cái → tồn tại ngày xem=10+4-6=8 cái.
-- Tồn đầu 10 là số dư một mốc; 4/6 là phát sinh trong khoảng; không cộng mọi on_hand của history.
-- asOf là đầu ngày sau ngày xem do Java dựng; SQL lấy deltaStart ≤ trans_date < asOf.
-- Ví dụ xem hết 07/10: lấy trước 00:00 ngày 08/10, không lấy giao dịch đúng mốc ngày 08/10.
-- Unit là đơn vị tính của Item; conversion.rate là hệ số đổi lượng history về đơn vị đó.
-- Ví dụ 1 thùng=12 cái: tăng 2 thùng → 2×12=24 cái, rồi mới cộng với số tồn đang tính bằng cái.
-- Chỉ có tỷ lệ ngược 1 cái=1/12 thùng → dùng 1/(1/12)=12 cái/thùng; thiếu tỷ lệ hiện dùng 1.
-- Fallback là giá/hệ số thay thế khi nguồn ưu tiên NULL; không có nghĩa dữ liệu thiếu đã được xác minh đúng.
-- Ví dụ min=10 cái, max=50 cái: tồn 8 thiếu; tồn 10/50 không cảnh báo; tồn 55 vượt.
-- min hoặc max NULL là chưa đặt ngưỡng đó; vẫn kiểm tra ngưỡng còn lại nếu được đặt.
-- Query trả quantity/minimum_quantity/maximum_quantity, không có cột lượng phải mua hoặc phải xuất bớt.
-- Ví dụ quantity=8 và min=10: 10-8=2 cái chỉ minh họa thiếu, không phải một lệnh mua tự động.
-- Giá trị tiền là chỉ tiêu kèm theo; quyết định cảnh báo dùng lượng so ngưỡng, không so tiền.
-- Bộ lọc chỉ kho A có thể cảnh báo khác chọn A+B; đây là thay đổi phạm vi tổng tồn được so.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: nhận diện thiếu/vượt ngưỡng Item theo tổng các kho được chọn của một hàng+unit.
-- Đầu vào: companyId, checkpointMonth, deltaStart, asOf và filter/page; Java bắt buộc toDate và checkpoint closed phù
-- hợp.
-- Nguồn: warehouse_monthly_summary, lượng item_warehouse_history, tiền lot_history/giá site; min_on_hand/max_on_hand
-- trên Item.
-- Luồng 1: selected_sites/selected_warehouses/filtered_items chọn phạm vi; checkpoint lấy số chốt đầu delta.
-- Luồng 2: quantity_delta cộng lượng tăng-trừ giảm; lot_amount_delta/latest_average lấy tiền/giá tới hết ngày xem.
-- Luồng 3: valued_buckets định giá checkpoint+delta; item_totals cộng kho về hàng+unit trước xét ngưỡng.
-- Luồng 4: alerts giữ quantity<min hoặc quantity>max; numbered tính total/tổng tiền/lượng trước LIMIT/OFFSET.
-- Ví dụ cùng hàng/unit: min=10 cái, max=50 cái (ngưỡng Item); tồn cuối A=3 cái, B=5 cái từ checkpoint+delta.
-- Chọn A+B: tổng quantity=3+5=8 cái; 8<10 nên cảnh báo thiếu, chênh minh họa=10-8=2 cái.
-- 3 và 5 là tồn từng kho, không phải lượng nhập kỳ; 2 là khoảng thiếu tới min, không phải đơn giá/tiền.
-- Tồn đúng 10 hoặc 50 cái không cảnh báo; 55 cái vượt max 50 thì chênh minh họa 5 cái. Query trả lượng và ngưỡng.
-- Lượng quy đổi thiếu rate hiện fallback 1; tiền bình quân=quantity×giá site mới nhất, NO_COST=0, nhánh khác xem CTE.

WITH md_items AS (
    SELECT * FROM jsonb_to_recordset(CAST(:catalog AS jsonb)) AS i(
        id bigint, code text, unit text, pricing_method text, last_cost numeric, standard_cost numeric,
        min_on_hand numeric, max_on_hand numeric, status integer, goods_group_id bigint,
        goods_group_code text, exchanges jsonb
    )
), md_exchanges AS (
    SELECT i.id AS item_id, e.*
    FROM md_items i
    CROSS JOIN LATERAL jsonb_to_recordset(i.exchanges) AS e(
        id bigint, from_unit text, to_unit text, rate numeric, status integer, modified_date timestamptz
    )
), selected_warehouses AS (
    SELECT * FROM jsonb_to_recordset(CAST(:warehouses AS jsonb)) AS w(id bigint, site_id bigint)
),
    -- Hàng active và ngưỡng min/max trên Item; unit chuẩn dùng cho cộng số lượng.
    filtered_items AS (
    SELECT
        i.id,
        i.code,
        i.unit,
        i.pricing_method,
        i.last_cost,
        i.standard_cost,
        i.min_on_hand,
        i.max_on_hand
    FROM md_items i
    WHERE i.status = 1
        AND (-1 IN (:itemIds) OR i.id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
        AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
        AND ('#' IN (:goodsGroupCodes) OR UPPER(i.goods_group_code) IN (:goodsGroupCodes))
        AND ('#' IN (:units) OR UPPER(i.unit) IN (:units))
    ),
    -- Cộng closing của tháng đã chốt theo kho+hàng+unit, làm cơ sở trước deltaStart.
    -- closing_qty là lượng cuối tháng chốt và là lượng đầu để cộng delta, không phải lượng nhập.
    -- closing_amount là tiền tồn đã chốt, không phải đơn giá. Chỉ lấy đúng checkpointMonth, closed=true.
    checkpoint AS (
    SELECT
        s.site_id,
        s.warehouse_id,
        s.item_id,
        i.unit,
        SUM(COALESCE(s.closing_qty, 0)) quantity,
        SUM(COALESCE(s.closing_amount, 0)) amount
    FROM {schema}.warehouse_monthly_summary s
    JOIN selected_warehouses w ON w.id = s.warehouse_id AND w.site_id = s.site_id
    JOIN filtered_items i ON i.id = s.item_id
    WHERE s.company_id = :companyId AND s.month_date = :checkpointMonth AND s.closed = TRUE
    GROUP BY s.site_id, s.warehouse_id, s.item_id, i.unit
    ),
    -- Cộng INCREASE trừ DECREASE sau checkpoint. Quy đổi trực tiếp, nghịch đảo, thiếu rate hiện fallback 1.
    -- Ví dụ lịch sử tăng 2 thùng và giảm 3 cái, 1 thùng=12 cái: delta=2×12-3=21 cái.
    -- ABS lấy độ lớn của lượng; dấu tăng/giảm do command quyết định, tránh số nguồn âm đảo dấu hai lần.
    -- Tỷ lệ trực tiếp được ưu tiên, rồi tỷ lệ ngược; chỉ chọn tỷ lệ active có rate>0.
    quantity_delta AS (
    SELECT
        h.site_id,
        h.warehouse_id,
        h.item_id,
        i.unit,
        SUM(CASE WHEN UPPER(h.command) = 'INCREASE' THEN ABS(COALESCE(h.quantity, 0)) * conversion.rate
                WHEN UPPER(h.command) = 'DECREASE' THEN - ABS(COALESCE(h.quantity, 0)) * conversion.rate
                ELSE 0 END) quantity
    FROM {schema}.item_warehouse_history h
    JOIN selected_warehouses w ON w.id = h.warehouse_id AND w.site_id = h.site_id
    JOIN filtered_items i ON i.id = h.item_id
    LEFT JOIN LATERAL (
        SELECT CASE
                    WHEN LOWER(COALESCE(h.unit, i.unit)) = LOWER(i.unit) THEN 1::numeric
                    WHEN direct_rate.rate > 0 THEN direct_rate.rate
                    WHEN reverse_rate.rate > 0 THEN 1 / reverse_rate.rate
                    ELSE 1::numeric
                END rate
        FROM (SELECT 1) seed
        LEFT JOIN LATERAL (
            SELECT exchange.rate
            FROM md_exchanges exchange
            WHERE exchange.item_id = h.item_id
                AND exchange.status = 1
                AND LOWER(exchange.from_unit) = LOWER(h.unit)
                AND LOWER(exchange.to_unit) = LOWER(i.unit)
            ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC
            LIMIT 1
        ) direct_rate ON TRUE
        LEFT JOIN LATERAL (
            SELECT exchange.rate
            FROM md_exchanges exchange
            WHERE exchange.item_id = h.item_id
                AND exchange.status = 1
                AND LOWER(exchange.from_unit) = LOWER(i.unit)
                AND LOWER(exchange.to_unit) = LOWER(h.unit)
            ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC
            LIMIT 1
        ) reverse_rate ON TRUE
    ) conversion ON TRUE
    WHERE h.company_id = :companyId AND h.status = 1
        AND h.trans_date >= :deltaStart AND h.trans_date < :asOf
    GROUP BY h.site_id, h.warehouse_id, h.item_id, i.unit
    ),
    -- Tiền history lô có dấu; STANDARD_COST dùng giá chuẩn lớp, không tiền thực chứng từ.
    lot_amount_delta AS (
    SELECT
        h.site_id,
        h.warehouse_id,
        h.item_id,
        i.unit,
        SUM(CASE WHEN UPPER(h.command) = 'INCREASE' THEN ABS(CASE
                        WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                        THEN COALESCE(h.quantity, 0) * COALESCE(
                        layer.standard_cost, tx.standard_cost, i.standard_cost, 0)
                        ELSE COALESCE(h.total_amount, 0)
                    END)
                WHEN UPPER(h.command) = 'DECREASE' THEN - ABS(CASE
                        WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                        THEN COALESCE(h.quantity, 0) * COALESCE(
                        layer.standard_cost, tx.standard_cost, i.standard_cost, 0)
                        ELSE COALESCE(h.total_amount, 0)
                    END)
                ELSE 0 END) amount
    FROM {schema}.lot_history h
    JOIN selected_warehouses w ON w.id = h.warehouse_id AND w.site_id = h.site_id
    JOIN filtered_items i ON i.id = h.item_id
    LEFT JOIN {schema}.inv_transaction tx
        ON tx.company_id = h.company_id AND tx.id = h.inv_transaction_id
    LEFT JOIN LATERAL (
        SELECT lt.standard_cost
        FROM {schema}.lot_transaction lt
        JOIN {schema}.inv_header source_header
            ON source_header.company_id = lt.company_id AND source_header.id = lt.inv_header_id
        WHERE lt.company_id = h.company_id AND lt.lot_id = h.lot_id
            AND lt.standard_cost IS NOT NULL AND lt.standard_cost > 0
            AND source_header.status = 1
        ORDER BY lt.create_date ASC, lt.id ASC
        LIMIT 1
    ) layer ON TRUE
    WHERE h.company_id = :companyId AND h.status = 1
        AND h.trans_date >= :deltaStart AND h.trans_date < :asOf
    GROUP BY h.site_id, h.warehouse_id, h.item_id, i.unit
    ),
    -- Chọn giá bình quân cuối theo create_date trước asOf, đúng site; hỗ trợ giá công ty site=0.
    latest_average AS (
    SELECT
        DISTINCT ON (h.item_id, h.site_id)
        h.item_id,
        h.site_id,
        h.average_cost
    FROM {schema}.item_site_history h
    JOIN filtered_items i ON i.id = h.item_id
    WHERE h.company_id = :companyId AND h.status = 1 AND h.create_date < :asOf
    ORDER BY h.item_id, h.site_id, h.create_date DESC, h.id DESC
    ),
    -- Giữ key có checkpoint hoặc phát sinh lượng/tiền, tránh bỏ hàng chỉ có điều chỉnh giá trị.
    bucket_keys AS (
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM checkpoint
    UNION
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM quantity_delta
    UNION
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit
    FROM lot_amount_delta
    ),
    -- Lượng = checkpoint+delta. Bình quân: lượng×giá mới nhất; NO_COST=0; các nhánh còn lại cộng tiền
    -- history.
    -- Tiền bình quân=tổng lượng tại ngày xem×giá site gần nhất trước asOf;
    -- thiếu giá site → giá company site_id=0 → Item.last_cost → Item.standard_cost → 0; NO_COST thì tiền 0.
    -- Giá chuẩn/nhánh khác cộng tiền chốt+tiền lô phát sinh, thiếu tiền lô mới dùng lượng delta×giá fallback.
    -- Ví dụ chốt 10 cái/100 đồng, delta -2 cái, giá bình quân ngày xem 14 đồng/cái: lượng 8, tiền 8×14=112 đồng.
    -- 112 là định giá lại lượng còn theo giá ngày xem, không bắt buộc bằng tiền chốt 100 trừ 2×14.
    valued_buckets AS (
    SELECT
        key.item_id,
        key.unit,
        i.code item_code,
        i.min_on_hand,
        i.max_on_hand,
        COALESCE(cp.quantity, 0) + COALESCE(q.quantity, 0) quantity,
            CASE
                WHEN UPPER(COALESCE(i.pricing_method, '')) IN ('MOVING_AVERAGE', 'AVERAGE_PERIOD')
                THEN (COALESCE(cp.quantity, 0) + COALESCE(q.quantity, 0))
            * COALESCE(site_avg.average_cost, company_avg.average_cost,
            i.last_cost, i.standard_cost, 0)
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'NO_COST' THEN 0
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                THEN COALESCE(cp.amount, 0)
            + COALESCE(lot.amount, COALESCE(q.quantity, 0) * COALESCE(i.standard_cost, 0))
                ELSE COALESCE(cp.amount, 0)
            + COALESCE(lot.amount, COALESCE(q.quantity, 0)
            * COALESCE(i.last_cost, i.standard_cost, 0))
            END amount
    FROM bucket_keys key
    JOIN filtered_items i ON i.id = key.item_id
    LEFT JOIN checkpoint cp ON cp.site_id = key.site_id AND cp.warehouse_id = key.warehouse_id
        AND cp.item_id = key.item_id AND cp.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN quantity_delta q ON q.site_id = key.site_id AND q.warehouse_id = key.warehouse_id
        AND q.item_id = key.item_id AND q.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN lot_amount_delta lot ON lot.site_id = key.site_id AND lot.warehouse_id = key.warehouse_id
        AND lot.item_id = key.item_id AND lot.unit IS NOT DISTINCT FROM key.unit
    LEFT JOIN latest_average site_avg ON site_avg.item_id = key.item_id AND site_avg.site_id = key.site_id
    LEFT JOIN latest_average company_avg ON company_avg.item_id = key.item_id AND company_avg.site_id = 0
    ),
    -- Cộng kho được chọn về hàng+unit trước so ngưỡng Item; không so min/max từng kho riêng.
    item_totals AS (
    SELECT
        item_id,
        item_code,
        unit,
        SUM(quantity) quantity,
        SUM(amount) amount,
        MAX(min_on_hand) minimum_quantity,
        MAX(max_on_hand) maximum_quantity
    FROM valued_buckets
    GROUP BY item_id, item_code, unit
    ),
    -- Chỉ thiếu dưới min hoặc vượt max; bằng ngưỡng không cảnh báo.
    -- Ví dụ kho A còn 3 cái, B còn 5 cái, min=10: chọn A+B → 8 cái thiếu 2; chọn A → 3 cái thiếu 7.
    -- Ngưỡng so trên tổng kho đã chọn, không tự kiểm tra riêng từng kho trong cùng kết quả.
    alerts AS (
    SELECT *
    FROM item_totals
    WHERE (minimum_quantity IS NOT NULL AND quantity < minimum_quantity)
        OR (maximum_quantity IS NOT NULL AND quantity > maximum_quantity)
    ),
    -- Tính số thứ tự và window total trên toàn tập cảnh báo trước LIMIT/OFFSET.
    -- total_elements là số hàng cảnh báo; total_quantity/amount là tổng toàn tập cảnh báo trước cắt trang.
    -- Ví dụ 23 hàng cảnh báo, limit=10/offset=10: trang có tối đa 10 dòng nhưng total_elements vẫn 23.
    -- Window total nằm trên dòng dữ liệu; trang vượt dữ liệu sẽ không có dòng mang total.
    -- Tổng lượng nhiều hàng khác unit hiện vẫn là tổng số học, không tự đổi kg và cái thành một đơn vị.
    numbered AS (
    SELECT
        ROW_NUMBER() OVER (ORDER BY UPPER(item_code), item_id, UPPER(unit)) row_no,
        alerts.*,
        COUNT(*) OVER () total_elements,
        SUM(quantity) OVER () total_quantity,
        SUM(amount) OVER () total_amount
    FROM alerts
    )
SELECT
    row_no,
    item_id,
    unit,
    quantity,
    minimum_quantity,
    maximum_quantity,
    amount,
    total_elements,
    total_quantity,
    total_amount
FROM numbered
ORDER BY row_no
LIMIT :limit OFFSET :offset
