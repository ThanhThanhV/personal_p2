/** Giai đoạn 2: SQL JOIN danh mục cũ, giữ để đối chiếu snapshot và công thức giá.
-- BÁO CÁO TỒN CUỐI THEO SNAPSHOT
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để trả lời: tại thời điểm xem, mỗi kho còn bao nhiêu hàng và số tiền tương ứng?
-- Snapshot là số tồn được ghi lại sau một lần biến động; chỉ lấy bản ghi cuối trước thời điểm xem.
-- Stock key là một dòng tồn được quản lý riêng, nhận diện bằng item_warehouse_id.
-- Ví dụ cùng key có on_hand 100 cái → 120 cái → 90 cái: tồn cuối=90 cái, không cộng thành 310 cái.
-- Nếu key vị trí A còn 30 cái, key vị trí B còn 60 cái trong cùng kho/hàng/unit: cộng hai key cuối thành 90.
-- Nhà máy (site) có các kho; mỗi nhóm định giá phải cùng nhà máy, hàng và đơn vị tính.
-- toExclusive là mốc dừng không lấy chính mốc đó; muốn hết ngày phải dùng đầu ngày kế tiếp do service dựng.
-- latest_warehouse_history chọn lượng cuối; latest_site_cost chọn giá ghi nhận trước mốc xem.
-- Không lấy on_hand hiện tại của bảng master để suy ngược tồn của một ngày quá khứ.
-- Giá bình quân WAC ở đây là tổng tiền nhà máy chia tổng lượng nhà máy của hàng+unit.
-- Phải định giá nhà máy trước khi lọc kho; chọn kho A không được làm mất kho B trong cơ sở tính giá.
-- Ví dụ tiền toàn nhà máy=1 đồng, lượng=3 cái; A=1 cái, B=2 cái → giá=1/3 đồng/cái.
-- Nếu tiền làm tròn 0 chữ số: A≈0,333→0 đồng; B≈0,667→1 đồng; tổng vẫn 1 đồng.
-- Khi làm tròn nhiều kho khiến tổng lệch tiền nhà máy, Java dồn phần dư vào kho còn lượng lớn nhất.
-- STANDARD_COST là giá chuẩn: lấy lượng cuối còn dương từng lô nhân snapshot giá chuẩn của lô.
-- Các nhánh giá của báo cáo này theo CASE bên dưới; không mặc định cùng cách định giá dashboard/NXT.
-- SQL trả lượng/tiền nguồn và tổng nhà máy; Java phân bổ, lọc kho/hàng, sắp xếp rồi cắt trang.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: tồn kho tại một thời điểm, định giá toàn site trước khi hiển thị kho được chọn.
-- Đầu vào: companyId, toExclusive (cận thời gian không bao gồm), bộ lọc site/kho/hàng; service xác định ngày xem.
-- Nguồn: on_hand mới nhất của item_warehouse_history; giá item_site_history; giá chuẩn theo history/lớp lô.
-- Luồng 1: selected_warehouse_sites xác định site liên quan; latest_warehouse_history chọn snapshot cuối mỗi stock
-- key.
-- Luồng 2: warehouse_closing cộng lượng snapshot theo kho+hàng+unit; không SUM mọi on_hand qua các lần history.
-- Luồng 3: latest_standard_lot/standard_warehouse_valuation định giá chuẩn; latest_site_cost chọn giá site trước mốc.
-- Luồng 4: site_valuation cộng toàn site; SQL trả đủ kho; Java phân bổ WAC, xử lý dư làm tròn rồi
-- lọc/sort/total/page.
-- Ví dụ nhánh bình quân: snapshot kho A on_hand=2 cái, B=3 cái; giá site từ history=14 đồng/cái.
-- Tổng site=2+3=5 cái; site_closing_amount=5×14=70 đồng. 70 là tiền tồn site, không phải giá mỗi cái.
-- Java WAC=70 đồng/5 cái=14 đồng/cái; A=2×14=28 đồng, B=3×14=42 đồng; tổng phân bổ=70 đồng.
-- Lọc riêng A vẫn dùng cả A+B để định giá, A nhận 28 đồng. Nhánh STANDARD_COST dùng giá chuẩn từng lớp lô.
-- Làm tròn tiền kho có dư thì Java dồn vào kho lượng khác 0 lớn nhất; lượng âm bị từ chối tại service.

WITH selected_warehouse_sites AS (
    SELECT DISTINCT w.site_id
    FROM {schema}.warehouse w
    WHERE w.company_id = :companyId
        AND (-1 IN (:warehouseIds) OR w.id IN (:warehouseIds))
        AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
        AND ('#' IN (:warehouseTypes) OR UPPER(w.type) IN (:warehouseTypes))
),
-- 1. Lấy snapshot lũy kế cuối cùng của từng stock key tại thời điểm báo cáo. DISTINCT ON tránh phải cộng lại
-- toàn bộ giao dịch trong nhiều năm. DISTINCT ON stock key lấy on_hand cuối trước thời điểm xem; không SUM
-- tất cả on_hand lịch sử.
-- DISTINCT ON giữ đúng một bản ghi cho mỗi item_warehouse_id.
-- Ưu tiên trans_date mới nhất, cùng ngày giờ thì id lớn hơn; chỉ lấy trước toExclusive, status=1.
-- Đây là lấy số dư cuối, không cộng quantity phát sinh hoặc cộng mọi on_hand của cùng key.
latest_warehouse_history AS (
    SELECT
        DISTINCT ON (h.item_warehouse_id)
        h.item_warehouse_id,
        h.site_id,
        h.warehouse_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
        COALESCE(h.on_hand, 0) AS closing_qty
    FROM {schema}.item_warehouse_history h
    JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = h.item_id
    LEFT JOIN {schema}.site st ON st.company_id = h.company_id AND st.id = h.site_id
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND h.trans_date < :toExclusive
        AND (-1 IN (:siteIds) OR h.site_id IN (:siteIds))
        AND ('#' IN (:siteCodes) OR UPPER(st.code) IN (:siteCodes))
        AND (-1 IN (:itemIds) OR h.item_id IN (:itemIds))
        AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
        AND ('#' IN (:itemNames) OR UPPER(i.name) IN (:itemNames))
        AND (
        (-1 IN (:warehouseIds) AND '#' IN (:warehouseCodes) AND '#' IN (:warehouseTypes))
            OR h.site_id IN (SELECT site_id FROM selected_warehouse_sites)
    )
    ORDER BY h.item_warehouse_id, h.trans_date DESC, h.id DESC
),
-- Cộng stock key/vị trí về site+kho+hàng+unit, giữ lượng cuối thực tế.
warehouse_closing AS (
    -- Một kho có thể có nhiều vị trí con; cộng mọi stock key về cấp kho.
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit,
        SUM(closing_qty) AS raw_closing_qty
    FROM latest_warehouse_history
    GROUP BY site_id, warehouse_id, item_id, unit
),
-- Lấy available cuối mỗi lô và giá chuẩn snapshot; không định giá lại mọi lô bằng Item hiện tại.
-- Lượng còn lấy available ở history cuối của lô; giá chuẩn ưu tiên snapshot dương đầu tiên
-- trong lot_transaction thuộc phiếu status=1, rồi transaction.standard_cost → Item.standard_cost → 0.
-- Ví dụ lô L1 còn 2 cái giá chuẩn 9, L2 còn 3 cái giá chuẩn 12 đồng/cái → tiền chuẩn=2×9+3×12=54 đồng.
latest_standard_lot AS (
    -- STANDARD_COST phải định giá theo snapshot của từng lô còn tồn tại thời điểm báo cáo, không lấy
    -- item.standard_cost hiện tại để định giá lại các lô cũ.
    SELECT
        DISTINCT ON (h.lot_id)
        h.lot_id,
        h.site_id,
        h.warehouse_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
        COALESCE(h.available, 0) AS available,
        COALESCE(layer.standard_cost, tx.standard_cost, i.standard_cost, 0) AS standard_cost
    FROM {schema}.lot_history h
    JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = h.item_id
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
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
        AND h.trans_date < :toExclusive
    ORDER BY h.lot_id, h.trans_date DESC, h.id DESC
),
-- Tiền chuẩn kho = SUM(available dương×giá chuẩn của từng lô).
standard_warehouse_valuation AS (
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit,
        SUM(available * standard_cost) AS amount
    FROM latest_standard_lot
    WHERE available > 0
    GROUP BY site_id, warehouse_id, item_id, unit
),
-- Giá tại thời điểm xem theo site+hàng+unit; bình quân đọc average_cost history.
-- Mốc giá dùng ngày giao dịch của phiếu nguồn; không có thì dùng create_date của history giá.
-- MOVING_AVERAGE dùng average_cost; STANDARD_COST dùng standard_cost;
-- nhánh còn lại dùng last_cost rồi average_cost. Nguồn NULL được thay theo CASE, không dùng bảng giá hiện tại.
latest_site_cost AS (
    -- Giá vốn lấy tại cấp nhà máy, hàng hóa và đơn vị tính đúng tại toDate. Không lấy giá riêng từng kho vì
    -- nghiệp vụ MOVING_AVERAGE đang tính chung toàn nhà máy.
    SELECT
        DISTINCT ON (h.site_id, h.item_id, COALESCE(h.unit, i.unit))
        h.site_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
            CASE
                WHEN UPPER(COALESCE(i.pricing_method, 'MOVING_AVERAGE')) = 'STANDARD_COST' THEN COALESCE(h.standard_cost, 0)
                WHEN UPPER(COALESCE(i.pricing_method, 'MOVING_AVERAGE')) = 'MOVING_AVERAGE'
                THEN COALESCE(h.average_cost, 0)
                ELSE COALESCE(h.last_cost, h.average_cost, 0)
            END AS valuation_cost
    FROM {schema}.item_site_history h
    JOIN {schema}.item i ON i.company_id = h.company_id AND i.id = h.item_id
    LEFT JOIN {schema}.inv_header ih ON ih.company_id = h.company_id AND ih.id = h.inv_header_id
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND COALESCE(ih.trans_date, h.create_date) < :toExclusive
    ORDER BY h.site_id, h.item_id, COALESCE(h.unit, i.unit),
    COALESCE(ih.trans_date, h.create_date) DESC, h.id DESC
),
-- Tính tổng lượng/tiền site trước filter kho cuối cùng; Java dùng WAC site để phân bổ và xử lý phần dư làm
-- tròn.
-- Ví dụ kho A còn 2 cái, B còn 3 cái, giá site 14 đồng/cái: lượng toàn site 5 cái, tiền 70 đồng.
-- SQL vẫn trả đủ hai kho trong cơ sở định giá dù người xem chỉ yêu cầu hiển thị A.
-- Java nhận 5 cái/70 đồng để tính giá 14 và tiền kho A 28 đồng sau phân bổ.
site_valuation AS (
    -- Tính tổng số lượng và tổng giá trị chuẩn của toàn nhà máy trước khi lọc kho.
    SELECT
        wc.site_id,
        wc.item_id,
        wc.unit,
        SUM(wc.raw_closing_qty) AS site_closing_qty,
        SUM(CASE
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                THEN COALESCE(swv.amount,
                wc.raw_closing_qty * COALESCE(sc.valuation_cost, i.standard_cost, 0))
                ELSE wc.raw_closing_qty * COALESCE(sc.valuation_cost, 0)
            END) AS site_closing_amount,
        COALESCE(sc.valuation_cost, 0) AS valuation_cost
    FROM warehouse_closing wc
    JOIN {schema}.item i ON i.company_id = :companyId AND i.id = wc.item_id
    LEFT JOIN latest_site_cost sc
        ON sc.site_id = wc.site_id AND sc.item_id = wc.item_id AND sc.unit IS NOT DISTINCT FROM wc.unit
    LEFT JOIN standard_warehouse_valuation swv
        ON swv.site_id = wc.site_id AND swv.warehouse_id = wc.warehouse_id
        AND swv.item_id = wc.item_id AND swv.unit IS NOT DISTINCT FROM wc.unit
    GROUP BY wc.site_id, wc.item_id, wc.unit, sc.valuation_cost
)
-- 4. Trả đủ master data. Bộ lọc kho được áp dụng ở service sau bước phân bổ WAC.
SELECT
    wc.site_id,
    st.code AS site_code,
    st.name AS site_name,
    wc.warehouse_id,
    w.code AS warehouse_code,
    w.name AS warehouse_name,
    w.type AS warehouse_type,
    wc.item_id,
    i.code AS item_code,
    i.name AS item_name,
    i.goods_type_id,
    gt.code AS goods_type_code,
    gt.name AS goods_type_name,
    i.goods_group_id,
    gg.code AS goods_group_code,
    gg.name AS goods_group_name,
    i.pricing_method,
    i.stock,
    wc.unit,
    wc.raw_closing_qty,
        CASE WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
            THEN COALESCE(swv.amount, wc.raw_closing_qty * sv.valuation_cost)
            ELSE wc.raw_closing_qty * sv.valuation_cost
        END AS raw_closing_amount,
    sv.site_closing_qty,
    sv.site_closing_amount
FROM warehouse_closing wc
JOIN site_valuation sv
    ON sv.site_id = wc.site_id AND sv.item_id = wc.item_id AND sv.unit IS NOT DISTINCT FROM wc.unit
LEFT JOIN {schema}.site st ON st.company_id = :companyId AND st.id = wc.site_id
LEFT JOIN {schema}.warehouse w ON w.company_id = :companyId AND w.id = wc.warehouse_id
JOIN {schema}.item i ON i.company_id = :companyId AND i.id = wc.item_id
LEFT JOIN standard_warehouse_valuation swv
    ON swv.site_id = wc.site_id AND swv.warehouse_id = wc.warehouse_id
    AND swv.item_id = wc.item_id AND swv.unit IS NOT DISTINCT FROM wc.unit
LEFT JOIN {schema}.category gt
    ON gt.company_id = :companyId AND gt.id = i.goods_type_id AND gt.type = 'goods-type'
LEFT JOIN {schema}.category gg
    ON gg.company_id = :companyId AND gg.id = i.goods_group_id AND gg.type = 'goods-group'
ORDER BY wc.site_id, wc.item_id, wc.unit, wc.warehouse_id

*/

-- BÁO CÁO TỒN CUỐI THEO SNAPSHOT
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để trả lời: tại thời điểm xem, mỗi kho còn bao nhiêu hàng và số tiền tương ứng?
-- Snapshot là số tồn được ghi lại sau một lần biến động; chỉ lấy bản ghi cuối trước thời điểm xem.
-- Stock key là một dòng tồn được quản lý riêng, nhận diện bằng item_warehouse_id.
-- Ví dụ cùng key có on_hand 100 cái → 120 cái → 90 cái: tồn cuối=90 cái, không cộng thành 310 cái.
-- Nếu key vị trí A còn 30 cái, key vị trí B còn 60 cái trong cùng kho/hàng/unit: cộng hai key cuối thành 90.
-- Nhà máy (site) có các kho; mỗi nhóm định giá phải cùng nhà máy, hàng và đơn vị tính.
-- toExclusive là mốc dừng không lấy chính mốc đó; muốn hết ngày phải dùng đầu ngày kế tiếp do service dựng.
-- latest_warehouse_history chọn lượng cuối; latest_site_cost chọn giá ghi nhận trước mốc xem.
-- Không lấy on_hand hiện tại của bảng master để suy ngược tồn của một ngày quá khứ.
-- Giá bình quân WAC ở đây là tổng tiền nhà máy chia tổng lượng nhà máy của hàng+unit.
-- Phải định giá nhà máy trước khi lọc kho; chọn kho A không được làm mất kho B trong cơ sở tính giá.
-- Ví dụ tiền toàn nhà máy=1 đồng, lượng=3 cái; A=1 cái, B=2 cái → giá=1/3 đồng/cái.
-- Nếu tiền làm tròn 0 chữ số: A≈0,333→0 đồng; B≈0,667→1 đồng; tổng vẫn 1 đồng.
-- Khi làm tròn nhiều kho khiến tổng lệch tiền nhà máy, Java dồn phần dư vào kho còn lượng lớn nhất.
-- STANDARD_COST là giá chuẩn: lấy lượng cuối còn dương từng lô nhân snapshot giá chuẩn của lô.
-- Các nhánh giá của báo cáo này theo CASE bên dưới; không mặc định cùng cách định giá dashboard/NXT.
-- SQL trả lượng/tiền nguồn và tổng nhà máy; Java phân bổ, lọc kho/hàng, sắp xếp rồi cắt trang.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: tồn kho tại một thời điểm, định giá toàn site trước khi hiển thị kho được chọn.
-- Đầu vào: companyId, toExclusive (cận thời gian không bao gồm), bộ lọc site/kho/hàng; service xác định ngày xem.
-- Nguồn: on_hand mới nhất của item_warehouse_history; giá item_site_history; giá chuẩn theo history/lớp lô.
-- Luồng 1: selected_warehouse_sites xác định site liên quan; latest_warehouse_history chọn snapshot cuối mỗi stock
-- key.
-- Luồng 2: warehouse_closing cộng lượng snapshot theo kho+hàng+unit; không SUM mọi on_hand qua các lần history.
-- Luồng 3: latest_standard_lot/standard_warehouse_valuation định giá chuẩn; latest_site_cost chọn giá site trước mốc.
-- Luồng 4: site_valuation cộng toàn site; SQL trả đủ kho; Java phân bổ WAC, xử lý dư làm tròn rồi
-- lọc/sort/total/page.
-- Ví dụ nhánh bình quân: snapshot kho A on_hand=2 cái, B=3 cái; giá site từ history=14 đồng/cái.
-- Tổng site=2+3=5 cái; site_closing_amount=5×14=70 đồng. 70 là tiền tồn site, không phải giá mỗi cái.
-- Java WAC=70 đồng/5 cái=14 đồng/cái; A=2×14=28 đồng, B=3×14=42 đồng; tổng phân bổ=70 đồng.
-- Lọc riêng A vẫn dùng cả A+B để định giá, A nhận 28 đồng. Nhánh STANDARD_COST dùng giá chuẩn từng lớp lô.
-- Làm tròn tiền kho có dư thì Java dồn vào kho lượng khác 0 lớn nhất; lượng âm bị từ chối tại service.

WITH md_items AS (
    SELECT * FROM jsonb_to_recordset(CAST(:catalog AS jsonb)) AS i(
        id bigint, unit text, pricing_method text, standard_cost numeric
    )
),
-- 1. Lấy snapshot lũy kế cuối cùng của từng stock key tại thời điểm báo cáo. DISTINCT ON tránh phải cộng lại
-- toàn bộ giao dịch trong nhiều năm. DISTINCT ON stock key lấy on_hand cuối trước thời điểm xem; không SUM
-- tất cả on_hand lịch sử.
-- DISTINCT ON giữ đúng một bản ghi cho mỗi item_warehouse_id.
-- Ưu tiên trans_date mới nhất, cùng ngày giờ thì id lớn hơn; chỉ lấy trước toExclusive, status=1.
-- Đây là lấy số dư cuối, không cộng quantity phát sinh hoặc cộng mọi on_hand của cùng key.
latest_warehouse_history AS (
    SELECT
        DISTINCT ON (h.item_warehouse_id)
        h.item_warehouse_id,
        h.site_id,
        h.warehouse_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
        COALESCE(h.on_hand, 0) AS closing_qty
    FROM {schema}.item_warehouse_history h
    JOIN md_items i ON i.id = h.item_id
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND h.trans_date < :toExclusive
        AND (-1 IN (:siteIds) OR h.site_id IN (:siteIds))
        AND (-1 IN (:itemIds) OR h.item_id IN (:itemIds))
        AND (:allWarehouses OR h.site_id IN (:warehouseSiteIds))
    ORDER BY h.item_warehouse_id, h.trans_date DESC, h.id DESC
),
-- Cộng stock key/vị trí về site+kho+hàng+unit, giữ lượng cuối thực tế.
warehouse_closing AS (
    -- Một kho có thể có nhiều vị trí con; cộng mọi stock key về cấp kho.
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit,
        SUM(closing_qty) AS raw_closing_qty
    FROM latest_warehouse_history
    GROUP BY site_id, warehouse_id, item_id, unit
),
-- Lấy available cuối mỗi lô và giá chuẩn snapshot; không định giá lại mọi lô bằng Item hiện tại.
-- Lượng còn lấy available ở history cuối của lô; giá chuẩn ưu tiên snapshot dương đầu tiên
-- trong lot_transaction thuộc phiếu status=1, rồi transaction.standard_cost → Item.standard_cost → 0.
-- Ví dụ lô L1 còn 2 cái giá chuẩn 9, L2 còn 3 cái giá chuẩn 12 đồng/cái → tiền chuẩn=2×9+3×12=54 đồng.
latest_standard_lot AS (
    -- STANDARD_COST phải định giá theo snapshot của từng lô còn tồn tại thời điểm báo cáo, không lấy
    -- item.standard_cost hiện tại để định giá lại các lô cũ.
    SELECT
        DISTINCT ON (h.lot_id)
        h.lot_id,
        h.site_id,
        h.warehouse_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
        COALESCE(h.available, 0) AS available,
        COALESCE(layer.standard_cost, tx.standard_cost, i.standard_cost, 0) AS standard_cost
    FROM {schema}.lot_history h
    JOIN md_items i ON i.id = h.item_id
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
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
        AND h.trans_date < :toExclusive
    ORDER BY h.lot_id, h.trans_date DESC, h.id DESC
),
-- Tiền chuẩn kho = SUM(available dương×giá chuẩn của từng lô).
standard_warehouse_valuation AS (
    SELECT
        site_id,
        warehouse_id,
        item_id,
        unit,
        SUM(available * standard_cost) AS amount
    FROM latest_standard_lot
    WHERE available > 0
    GROUP BY site_id, warehouse_id, item_id, unit
),
-- Giá tại thời điểm xem theo site+hàng+unit; bình quân đọc average_cost history.
-- Mốc giá dùng ngày giao dịch của phiếu nguồn; không có thì dùng create_date của history giá.
-- MOVING_AVERAGE dùng average_cost; STANDARD_COST dùng standard_cost;
-- nhánh còn lại dùng last_cost rồi average_cost. Nguồn NULL được thay theo CASE, không dùng bảng giá hiện tại.
latest_site_cost AS (
    -- Giá vốn lấy tại cấp nhà máy, hàng hóa và đơn vị tính đúng tại toDate. Không lấy giá riêng từng kho vì
    -- nghiệp vụ MOVING_AVERAGE đang tính chung toàn nhà máy.
    SELECT
        DISTINCT ON (h.site_id, h.item_id, COALESCE(h.unit, i.unit))
        h.site_id,
        h.item_id,
        COALESCE(h.unit, i.unit) AS unit,
            CASE
                WHEN UPPER(COALESCE(i.pricing_method, 'MOVING_AVERAGE')) = 'STANDARD_COST' THEN COALESCE(h.standard_cost, 0)
                WHEN UPPER(COALESCE(i.pricing_method, 'MOVING_AVERAGE')) = 'MOVING_AVERAGE'
                THEN COALESCE(h.average_cost, 0)
                ELSE COALESCE(h.last_cost, h.average_cost, 0)
            END AS valuation_cost
    FROM {schema}.item_site_history h
    JOIN md_items i ON i.id = h.item_id
    LEFT JOIN {schema}.inv_header ih ON ih.company_id = h.company_id AND ih.id = h.inv_header_id
    WHERE h.company_id = :companyId
        AND h.status = 1
        AND COALESCE(ih.trans_date, h.create_date) < :toExclusive
    ORDER BY h.site_id, h.item_id, COALESCE(h.unit, i.unit),
    COALESCE(ih.trans_date, h.create_date) DESC, h.id DESC
),
-- Tính tổng lượng/tiền site trước filter kho cuối cùng; Java dùng WAC site để phân bổ và xử lý phần dư làm
-- tròn.
-- Ví dụ kho A còn 2 cái, B còn 3 cái, giá site 14 đồng/cái: lượng toàn site 5 cái, tiền 70 đồng.
-- SQL vẫn trả đủ hai kho trong cơ sở định giá dù người xem chỉ yêu cầu hiển thị A.
-- Java nhận 5 cái/70 đồng để tính giá 14 và tiền kho A 28 đồng sau phân bổ.
site_valuation AS (
    -- Tính tổng số lượng và tổng giá trị chuẩn của toàn nhà máy trước khi lọc kho.
    SELECT
        wc.site_id,
        wc.item_id,
        wc.unit,
        SUM(wc.raw_closing_qty) AS site_closing_qty,
        SUM(CASE
                WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
                THEN COALESCE(swv.amount,
                wc.raw_closing_qty * COALESCE(sc.valuation_cost, i.standard_cost, 0))
                ELSE wc.raw_closing_qty * COALESCE(sc.valuation_cost, 0)
            END) AS site_closing_amount,
        COALESCE(sc.valuation_cost, 0) AS valuation_cost
    FROM warehouse_closing wc
    JOIN md_items i ON i.id = wc.item_id
    LEFT JOIN latest_site_cost sc
        ON sc.site_id = wc.site_id AND sc.item_id = wc.item_id AND sc.unit IS NOT DISTINCT FROM wc.unit
    LEFT JOIN standard_warehouse_valuation swv
        ON swv.site_id = wc.site_id AND swv.warehouse_id = wc.warehouse_id
        AND swv.item_id = wc.item_id AND swv.unit IS NOT DISTINCT FROM wc.unit
    GROUP BY wc.site_id, wc.item_id, wc.unit, sc.valuation_cost
)
-- 4. Trả số lượng/giá trị theo ID; service bổ sung master data qua SDK MD. Bộ lọc kho được áp dụng ở service sau bước phân bổ WAC.
SELECT
    wc.site_id,
    wc.warehouse_id,
    wc.item_id,
    wc.unit,
    wc.raw_closing_qty,
        CASE WHEN UPPER(COALESCE(i.pricing_method, '')) = 'STANDARD_COST'
            THEN COALESCE(swv.amount, wc.raw_closing_qty * sv.valuation_cost)
            ELSE wc.raw_closing_qty * sv.valuation_cost
        END AS raw_closing_amount,
    sv.site_closing_qty,
    sv.site_closing_amount
FROM warehouse_closing wc
JOIN site_valuation sv
    ON sv.site_id = wc.site_id AND sv.item_id = wc.item_id AND sv.unit IS NOT DISTINCT FROM wc.unit
JOIN md_items i ON i.id = wc.item_id
LEFT JOIN standard_warehouse_valuation swv
    ON swv.site_id = wc.site_id AND swv.warehouse_id = wc.warehouse_id
    AND swv.item_id = wc.item_id AND swv.unit IS NOT DISTINCT FROM wc.unit
ORDER BY wc.site_id, wc.item_id, wc.unit, wc.warehouse_id
