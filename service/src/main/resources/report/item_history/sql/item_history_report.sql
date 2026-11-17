/** Giai đoạn 2: SQL cũ đọc danh mục Kho, giữ để đối chiếu.
-- BÁO CÁO LỊCH SỬ HÀNG HÓA
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để trả lời: hàng đã tăng/giảm ở kho nào, vì phiếu nào, bao nhiêu lượng và tiền?
-- Một dòng kết quả có thể là một phần của phiếu; một phiếu có nhiều hàng/lô sẽ có nhiều dòng.
-- Nhà máy (site) chứa các kho; lô là nhóm hàng được quản lý riêng, có mã lô và giá nguồn.
-- inv_header là đầu phiếu; inv_transaction là dòng hàng; lot_transaction là phần dòng hàng chia theo lô.
-- lot_history lưu diễn biến của lô; master là danh mục mã/tên hàng, nhà máy, kho và lô.
-- GR=nhập, GI=xuất, ADJ-IN=điều chỉnh tăng, ADJ-OUT=điều chỉnh giảm; TRANSFER=chuyển kho.
-- DIRECT/AUDIT/INVOICE là nguồn điều chỉnh: trực tiếp/kiểm kê/hóa đơn; không chỉ lấy loại AUDIT.
-- Trong lịch sử: tăng mang dấu +, giảm mang dấu -; không dùng quy ước phiếu xuất dương của bảng kê.
-- Ví dụ chuyển 4 cái từ kho A sang B: A ghi -4 cái, B ghi +4 cái; không phải công ty nhập thêm 8 cái.
-- DOCUMENT-CANCEL là phiếu đảo tác động; canceled=true là dấu phiếu gốc đã hủy, hai trường khác nhau.
-- Bộ lọc canceled chỉ áp khi được truyền; query không tự loại mọi phiếu gốc có canceled=true.
-- ref_header_code là mã phiếu kiểm kê nguồn; ref_id là ID dòng nguồn, không phải lượng hoặc tiền.
-- Ví dụ cùng phiếu ADJ có AUD-01/dòng 101 và AUD-02/dòng 202: giữ riêng hai nguồn để truy lại đúng.
-- Ví dụ điều chỉnh chỉ tiền: transaction có 15 đồng, hai lô đều 0 cái → tổng vẫn 15 đồng.
-- SQL ghi 15 đồng một lần ở dòng lô ID nhỏ nhất, dòng còn lại 0; không suy ra giá thực từng lô.
-- Không có total_amount (NULL): hai lô 2 cái×10 đồng/cái và 3 cái×20 đồng/cái → tổng 80 đồng.
-- Có total_amount=0: giữ tiền 0; không coi 0 là thiếu tiền rồi thay bằng phép lượng×giá.
-- limit là số dòng trên trang, offset là số dòng bỏ qua; total_elements đếm dòng sau lọc trước cắt trang.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: xem biến động lượng/tiền theo phiếu, hàng, site, kho, lô và tham chiếu từng dòng.
-- Đầu vào: companyId, ngày từ/đến, bộ lọc, sort, limit/offset; ngày lọc hai đầu được bao gồm.
-- Nguồn: inv_header/inv_transaction, lot_transaction/lot_history; Item/site/kho/lô bổ sung mã và tên.
-- Luồng 1: raw_transactions lấy GR/GI/TRANSFER/SPLIT/MERGE; adjustment_movements lấy ADJ-IN/ADJ-OUT.
-- Luồng 2: ADJ không bắt buộc join inv_audit; giữ ref_header_code/ref_id để tách đúng dòng kiểm kê.
-- Luồng 3: all_movements nối ADJ bằng UNION ALL; grouped cộng lượng/tiền theo khóa và tính đơn giá nhóm.
-- Luồng 4: filtered nối master/lọc; SELECT làm tròn theo scale công ty, đếm total rồi sort/phân trang.
-- Ví dụ ADJ-IN giả lập: inv_transaction.total_amount=70 đồng; lot_transaction có hai lô 2 cái và 3 cái.
-- 5=2+3 là tổng lượng được phân bổ; 70 là tổng tiền của giao dịch, không phải đơn giá hay tiền mỗi lô.
-- Tiền lô 1=70 đồng×2 cái/5 cái=28 đồng; lô 2=70×3/5=42 đồng; tổng vẫn 70 đồng.
-- ADJ-OUT có dấu giảm: -2/-3 cái và -28/-42 đồng; DOCUMENT-CANCEL đảo dấu của điều chỉnh.
-- Đơn giá nhóm=SUM(amount)/SUM(quantity); lượng nhóm 0 trả null. LotTransaction không có total_amount.
-- Chỉ có lô inactive thì không fallback giả; tổng lượng lô 0 ghi tiền transaction một lần, xem CTE ADJ.

-- Tiền và lượng có thể làm tròn khác nhau: amount_scale là số chữ số sau dấu phẩy của tiền/giá,
-- quantity_scale là số chữ số của lượng. Thiếu cấu hình thì tiền 0 chữ số, lượng 3 chữ số.
-- Ví dụ tiền 28,4 đồng với scale=0 → 28 đồng; lượng 2,1234 cái với scale=3 → 2,123 cái.
WITH scale_config AS (
    SELECT
        COALESCE(NULLIF(config::jsonb ->> 'scale', '')::integer, 0) AS amount_scale,
        COALESCE(NULLIF(config::jsonb ->> 'ex', '')::integer, 3) AS quantity_scale
    FROM {schema}.config
    WHERE company_id = :companyId AND type = 'scale' AND status = 1
    ORDER BY create_date DESC, id DESC
    LIMIT 1
),
-- Gom các tỷ lệ quy đổi active để hiển thị; không nhân thêm tỷ lệ vào mọi movement ở đây.
item_exchange_units AS (
    SELECT
        exchange.item_id,
        JSONB_AGG(
        JSONB_BUILD_OBJECT(
            'id', exchange.id,
            'fromUnit', exchange.from_unit,
            'toUnit', exchange.to_unit,
            'rate', exchange.rate,
            'locked', COALESCE(exchange.lock, FALSE)
        ) ORDER BY exchange.from_unit, exchange.to_unit, exchange.id
        ) unit_exchanges
    FROM {schema}.item_exchange exchange
    WHERE exchange.company_id = :companyId AND exchange.status = 1
    GROUP BY exchange.item_id
),
-- Nguồn GR/GI/TRANSFER/SPLIT/MERGE hiện hữu; UNION vẫn khử projection trùng ở nhóm này.
-- Mỗi nhánh SELECT tạo các dòng biến động cùng bộ cột để ghép lại.
-- UNION ở phần này bỏ dòng trùng toàn bộ cột đầu ra; không bảo đảm giữ riêng hai phát sinh giống hệt.
-- Không áp quy tắc UNION ALL của nhánh điều chỉnh cho toàn bộ nhánh cũ nếu chưa sửa/test hành vi.
raw_transactions AS (
    -- 1. Nhập GR: lượng/tiền từ lot_history action GR; command DECREASE đảo dấu.
    SELECT
        item.id item_id,
        ih.code transaction_code,
        ih.document_no,
        ih.trans_date transaction_date,
        lot.id lot_id,
        site.id site_id,
        warehouse.id warehouse_id,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.quantity ELSE lh.quantity END quantity,
        COALESCE(lh.unit_cost, 0) unit_cost,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.total_amount ELSE lh.total_amount END amount,
        'Nhập hàng' transaction_type,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit exchange_unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    JOIN {schema}.item item ON item.id = it.item_id AND item.company_id = :companyId
    JOIN {schema}.site site ON site.id = it.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = it.warehouse_id AND warehouse.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = it.lot_id AND lot.company_id = :companyId
    JOIN {schema}.lot_history lh ON lh.lot_id = lot.id AND lh.item_id = lot.item_id
        AND lh.action = 'GR' AND lh.inv_header_id = ih.id AND lh.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GR'

    UNION

    -- 2. Xuất theo giá bình quân: ghép lot_transaction với history action GI; dấu theo command history.
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        site.id,
        warehouse.id,
            CASE WHEN lth.command = 'DECREASE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN lth.command = 'DECREASE' THEN - (lt.quantity * COALESCE(lt.unit_cost, 0))
                ELSE lt.quantity * COALESCE(lt.unit_cost, 0) END,
        'Xuất hàng',
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    LEFT JOIN {schema}.lot_transaction lt ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
    JOIN {schema}.item item ON item.id = it.item_id AND item.company_id = :companyId
        AND item.pricing_method = 'MOVING_AVERAGE'
    JOIN {schema}.lot_history lth ON lth.inv_transaction_id = it.id AND lth.lot_id = lt.lot_id
        AND lth.action = 'GI' AND lth.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    JOIN {schema}.site site ON site.id = lt.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GI'

    UNION

    -- 3. Xuất theo giá lô: ghép phát sinh lô/history và giữ giá nguồn của lần xuất.
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        site.id,
        warehouse.id,
            CASE WHEN lth.command = 'DECREASE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN lth.command = 'DECREASE' THEN - (lt.quantity * COALESCE(lt.unit_cost, 0))
                ELSE lt.quantity * COALESCE(lt.unit_cost, 0) END,
        'Xuất hàng',
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    LEFT JOIN {schema}.lot_transaction lt ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
    JOIN {schema}.item item ON item.id = it.item_id AND item.company_id = :companyId
        AND item.pricing_method <> 'MOVING_AVERAGE'
    JOIN {schema}.lot_history lth ON lth.inv_transaction_id = it.id AND lth.lot_id = lt.lot_id
        AND lth.action = 'GI' AND lth.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    JOIN {schema}.site site ON site.id = lt.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GI'

    UNION

    -- 6. Điều chuyển kho: SOURCE âm, TARGET dương để thể hiện biến động hai kho.
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        site.id,
        warehouse.id,
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN - (lt.quantity * lt.unit_cost) ELSE lt.quantity * lt.unit_cost END,
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ' ELSE 'Điều chuyển đến' END,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        NULL::varchar
    FROM {schema}.inv_header ih
    JOIN {schema}.lot_transaction lt ON lt.inv_header_id = ih.id AND lt.company_id = :companyId
    JOIN {schema}.item item ON item.id = lt.item_id AND item.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    JOIN {schema}.site site ON site.id = lt.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND lt.status <> 0
        AND ih.transaction = 'TRANSFER'

    UNION

    -- 7-8. Tách/gộp lô: đọc history SPLIT/MERGE, dấu theo tăng/giảm; không coi là nhập/xuất bán.
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        lh.trans_date,
        lot.id,
        site.id,
        warehouse.id,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.quantity ELSE lh.quantity END,
        COALESCE(lh.unit_cost, 0),
            CASE WHEN lh.command = 'DECREASE' THEN - lh.total_amount ELSE lh.total_amount END,
            CASE WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
                WHEN lh.action = 'SPLIT' THEN 'Lô tách mới'
                WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm' ELSE 'Gộp lô tăng' END,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        NULL::varchar
    FROM {schema}.inv_header ih
    JOIN {schema}.lot_master lot ON lot.inv_header_id = ih.id AND lot.company_id = :companyId
    JOIN {schema}.lot_history lh ON lh.lot_id = lot.id AND lh.item_id = lot.item_id
        AND lh.action IN ('SPLIT', 'MERGE') AND lh.company_id = :companyId
    JOIN {schema}.item item ON item.id = lh.item_id AND item.company_id = :companyId
    JOIN {schema}.site site ON site.id = lh.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = lh.warehouse_id AND warehouse.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1
        AND (lh.action = 'MERGE' OR ih.transaction = 'GR')
),
-- Gom ADJ-IN/ADJ-OUT DIRECT/AUDIT/INVOICE, không join audit qua header; ưu tiên lượng lô rồi lượng transaction.
-- q là lượng từng lô (cái), A là total_amount transaction (đồng); tiền lô=A×q/SUM(q), không phải q×giá lô.
-- Ví dụ đầu file: A=70 đồng, q1=2 cái, q2=3 cái; mẫu số 5 cái giúp phân bổ tiền 28/42 đồng, tổng vẫn 70 đồng.
-- Tổng lượng lô 0 không có cơ sở chia theo lượng: ghi tiền một lần ở lô ID nhỏ nhất, các lô còn lại tiền 0.
-- Đây là quy ước giữ tổng tiền giao dịch, không suy ra giá trị thực của từng lô; không có lô thì ghi ở dòng transaction.
-- Header/transaction phải active theo điều kiện dưới; chỉ có lô inactive thì không sinh dòng fallback giả.
adjustment_movements AS (
    -- Tham chiếu kiểm kê theo từng transaction; giữ các movement bằng nhau và phân bổ tiền theo lô.
    SELECT
        it.item_id,
        ih.code transaction_code,
        ih.document_no,
        ih.trans_date transaction_date,
        COALESCE(lt.lot_id, it.lot_id) lot_id,
        COALESCE(lt.site_id, it.site_id) site_id,
        COALESCE(lt.warehouse_id, it.warehouse_id) warehouse_id,
            CASE WHEN (ih.transaction = 'ADJ-IN') <> (COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                THEN 1 ELSE -1 END movement_sign,
        COALESCE(lt.quantity, it.base_quantity, it.quantity, 0) quantity,
        COALESCE(lt.unit_cost, it.unit_cost, 0) unit_cost,
        -- Lô chỉ lưu lượng/giá; phân bổ tiền transaction theo lượng lô để không nhân tổng tiền chứng từ.
        CASE
            WHEN it.total_amount IS NULL THEN
                COALESCE(lt.quantity, it.base_quantity, it.quantity, 0) * COALESCE(lt.unit_cost, it.unit_cost, 0)
            WHEN SUM(COALESCE(lt.quantity, it.base_quantity, it.quantity, 0)) OVER (PARTITION BY it.id) = 0 THEN
                CASE WHEN ROW_NUMBER() OVER (PARTITION BY it.id ORDER BY lt.id NULLS FIRST) = 1
                    THEN it.total_amount ELSE 0 END
            ELSE it.total_amount * COALESCE(lt.quantity, it.base_quantity, it.quantity, 0)
                / NULLIF(SUM(COALESCE(lt.quantity, it.base_quantity, it.quantity, 0)) OVER (PARTITION BY it.id), 0)
        END amount,
            CASE WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END transaction_type,
        ih.canceled,
        COALESCE(it.ref_code, ih.ref_code) ref_code,
        COALESCE(it.ref_type, ih.ref_type) ref_type,
        it.unit exchange_unit,
        COALESCE(it.ref_header_code,
            CASE WHEN ih.ref_type = 'AUDIT' THEN ih.ref_code END) ref_header_code,
        it.ref_id,
        ih.type adjustment_type
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it
        ON it.inv_header_id = ih.id AND it.company_id = :companyId AND it.status = 1
    LEFT JOIN {schema}.lot_transaction lt
        ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId AND lt.status IN (1, 5)
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
    -- Có lô nhưng toàn bộ inactive thì loại; chỉ fallback transaction khi thực sự không có phân bổ lô.
        AND (lt.id IS NOT NULL OR NOT EXISTS (
            SELECT 1 FROM {schema}.lot_transaction inactive
            WHERE inactive.inv_transaction_id = it.id AND inactive.company_id = :companyId
    ))
),
-- Ghép ADJ bằng UNION ALL để không mất hai movement hợp lệ có cùng lượng/giá.
all_movements AS (
    SELECT
        raw.*,
        NULL::varchar ref_header_code,
        NULL::bigint ref_id,
        NULL::varchar adjustment_type
    FROM raw_transactions raw
    UNION ALL
    SELECT
        item_id,
        transaction_code,
        document_no,
        transaction_date,
        lot_id,
        site_id,
        warehouse_id,
        movement_sign * quantity,
        unit_cost,
        movement_sign * amount,
        transaction_type,
        canceled,
        ref_code,
        ref_type,
        exchange_unit,
        ref_header_code,
        ref_id,
        adjustment_type
    FROM adjustment_movements
),
-- Cộng lượng/tiền theo phiếu+lô+hàng+site+kho và bộ tham chiếu kiểm kê. Đơn giá nhóm = tổng tiền/tổng lượng;
-- lượng bằng 0 trả NULL. Hai audit khác detail phải giữ riêng.
-- Ví dụ hai dòng cùng khóa: 2 cái/28 đồng và 3 cái/42 đồng → nhóm 5 cái/70 đồng,
-- đơn giá nhóm=70/5=14 đồng/cái. Khác lô, kho, ngày hoặc tham chiếu nguồn thì giữ nhóm riêng.
-- Đơn giá nhóm này là tiền đã cộng chia lượng đã cộng; không lấy trung bình 2 đơn giá bất kỳ.
grouped AS (
    SELECT
        item_id,
        transaction_code,
        document_no,
        transaction_date,
        lot_id,
        site_id,
        warehouse_id,
        transaction_type,
        canceled,
        ref_code,
        ref_type,
        exchange_unit,
        ref_header_code,
        ref_id,
        adjustment_type,
        SUM(COALESCE(quantity, 0)) quantity,
            CASE
                WHEN SUM(COALESCE(quantity, 0)) = 0 THEN NULL
                ELSE SUM(COALESCE(amount, 0)) / SUM(COALESCE(quantity, 0))
            END unit_cost,
        SUM(COALESCE(amount, 0)) amount
    FROM all_movements
    GROUP BY item_id, transaction_code, document_no, transaction_date, lot_id, site_id, warehouse_id,
    transaction_type, canceled, ref_code, ref_type, exchange_unit, ref_header_code, ref_id, adjustment_type
)
,
-- JOIN Item/site/kho yêu cầu có danh mục tương ứng; thiếu danh mục có thể làm dòng biến động bị loại.
-- LEFT JOIN lô cho phép chưa có lô vẫn có dòng; thêm bộ lọc mã lô sẽ chỉ giữ lô khớp.
-- -1 trong danh sách ID hoặc # trong danh sách mã nghĩa là không lọc theo danh sách đó.
-- fromDate/toDate là mốc thời gian: cả hai mốc được bao gồm, không tự hiểu toDate là hết ngày.
filtered AS (
    -- Nối mã/tên master, lọc ngày và danh sách/keyword sau tổng hợp; thiếu master ở inner join có thể mất
    -- dòng.
    SELECT
        grouped.*,
        item.code item_code,
        item.name item_name,
        item.unit base_unit,
        site.code site_code,
        site.name site_name,
        warehouse.code warehouse_code,
        warehouse.name warehouse_name,
        lot.code batch_number,
        COALESCE(exchange_units.unit_exchanges, '[]'::jsonb) unit_exchanges
    FROM grouped
    JOIN {schema}.item item ON item.id = grouped.item_id AND item.company_id = :companyId
    JOIN {schema}.site site ON site.id = grouped.site_id AND site.company_id = :companyId
    JOIN {schema}.warehouse warehouse ON warehouse.id = grouped.warehouse_id AND warehouse.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = grouped.lot_id AND lot.company_id = :companyId
    LEFT JOIN item_exchange_units exchange_units ON exchange_units.item_id = grouped.item_id
    WHERE (CAST(:fromDate AS timestamp) IS NULL OR grouped.transaction_date >= CAST(:fromDate AS timestamp))
        AND (CAST(:toDate AS timestamp) IS NULL OR grouped.transaction_date <= CAST(:toDate AS timestamp))
        AND (-1 IN (:itemIds) OR grouped.item_id IN (:itemIds))
        AND (-1 IN (:siteIds) OR grouped.site_id IN (:siteIds))
        AND (-1 IN (:warehouseIds) OR grouped.warehouse_id IN (:warehouseIds))
        AND ('#' IN (:transactionTypes) OR grouped.transaction_type IN (:transactionTypes))
        AND ('#' IN (:transactionCodes) OR grouped.transaction_code IN (:transactionCodes))
        AND ('#' IN (:batchNumbers) OR lot.code IN (:batchNumbers))
        AND (CAST(:canceled AS boolean) IS NULL OR grouped.canceled = CAST(:canceled AS boolean))
        AND LOWER(CONCAT_WS(' ', item.code, item.name, site.code, site.name, warehouse.code,
            warehouse.name, lot.code, grouped.transaction_code, grouped.document_no)) LIKE :keyword
)
SELECT
    item_id,
    item_code,
    item_name,
    site_id,
    site_code,
    site_name,
    warehouse_id,
    warehouse_code,
    warehouse_name,
    transaction_type,
    lot_id,
    batch_number,
    transaction_code,
    document_no document_number,
    transaction_date,
    ROUND(grouped.quantity, COALESCE(scale_config.quantity_scale, 3)) quantity,
    ROUND(grouped.unit_cost, COALESCE(scale_config.amount_scale, 0)) unit_cost,
    ROUND(grouped.amount, COALESCE(scale_config.amount_scale, 0)) amount,
    canceled,
    ref_code,
    ref_type,
    base_unit,
    exchange_unit,
    unit_exchanges,
    ref_header_code,
    ref_id,
    adjustment_type,
    COUNT(*) OVER () total_elements
FROM filtered grouped
LEFT JOIN scale_config ON TRUE
ORDER BY
    CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'ASC' THEN transaction_date END ASC,
    CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'DESC' THEN transaction_date END DESC,
    CASE WHEN :sort = 'QUANTITY' AND :direction = 'ASC' THEN grouped.quantity END ASC,
    CASE WHEN :sort = 'QUANTITY' AND :direction = 'DESC' THEN grouped.quantity END DESC,
    CASE WHEN :sort = 'AMOUNT' AND :direction = 'ASC' THEN grouped.amount END ASC,
    CASE WHEN :sort = 'AMOUNT' AND :direction = 'DESC' THEN grouped.amount END DESC,
    CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'ASC' THEN item_code END ASC,
    CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'DESC' THEN item_code END DESC,
    CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'ASC' THEN transaction_code END ASC,
    CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'DESC' THEN transaction_code END DESC,
transaction_date DESC, transaction_code, item_id, warehouse_id, lot_id, ref_header_code, ref_id
LIMIT :limit OFFSET :offset

*/

-- BÁO CÁO LỊCH SỬ HÀNG HÓA
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để trả lời: hàng đã tăng/giảm ở kho nào, vì phiếu nào, bao nhiêu lượng và tiền?
-- Một dòng kết quả có thể là một phần của phiếu; một phiếu có nhiều hàng/lô sẽ có nhiều dòng.
-- Nhà máy (site) chứa các kho; lô là nhóm hàng được quản lý riêng, có mã lô và giá nguồn.
-- inv_header là đầu phiếu; inv_transaction là dòng hàng; lot_transaction là phần dòng hàng chia theo lô.
-- lot_history lưu diễn biến của lô; master là danh mục mã/tên hàng, nhà máy, kho và lô.
-- GR=nhập, GI=xuất, ADJ-IN=điều chỉnh tăng, ADJ-OUT=điều chỉnh giảm; TRANSFER=chuyển kho.
-- DIRECT/AUDIT/INVOICE là nguồn điều chỉnh: trực tiếp/kiểm kê/hóa đơn; không chỉ lấy loại AUDIT.
-- Trong lịch sử: tăng mang dấu +, giảm mang dấu -; không dùng quy ước phiếu xuất dương của bảng kê.
-- Ví dụ chuyển 4 cái từ kho A sang B: A ghi -4 cái, B ghi +4 cái; không phải công ty nhập thêm 8 cái.
-- DOCUMENT-CANCEL là phiếu đảo tác động; canceled=true là dấu phiếu gốc đã hủy, hai trường khác nhau.
-- Bộ lọc canceled chỉ áp khi được truyền; query không tự loại mọi phiếu gốc có canceled=true.
-- ref_header_code là mã phiếu kiểm kê nguồn; ref_id là ID dòng nguồn, không phải lượng hoặc tiền.
-- Ví dụ cùng phiếu ADJ có AUD-01/dòng 101 và AUD-02/dòng 202: giữ riêng hai nguồn để truy lại đúng.
-- Ví dụ điều chỉnh chỉ tiền: transaction có 15 đồng, hai lô đều 0 cái → tổng vẫn 15 đồng.
-- SQL ghi 15 đồng một lần ở dòng lô ID nhỏ nhất, dòng còn lại 0; không suy ra giá thực từng lô.
-- Không có total_amount (NULL): hai lô 2 cái×10 đồng/cái và 3 cái×20 đồng/cái → tổng 80 đồng.
-- Có total_amount=0: giữ tiền 0; không coi 0 là thiếu tiền rồi thay bằng phép lượng×giá.
-- limit là số dòng trên trang, offset là số dòng bỏ qua; total_elements đếm dòng sau lọc trước cắt trang.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: xem biến động lượng/tiền theo phiếu, hàng, site, kho, lô và tham chiếu từng dòng.
-- Đầu vào: companyId, ngày từ/đến, bộ lọc, sort, limit/offset; ngày lọc hai đầu được bao gồm.
-- Nguồn: inv_header/inv_transaction, lot_transaction/lot_history; Item/site/kho/lô bổ sung mã và tên.
-- Luồng 1: raw_transactions lấy GR/GI/TRANSFER/SPLIT/MERGE; adjustment_movements lấy ADJ-IN/ADJ-OUT.
-- Luồng 2: ADJ không bắt buộc join inv_audit; giữ ref_header_code/ref_id để tách đúng dòng kiểm kê.
-- Luồng 3: all_movements nối ADJ bằng UNION ALL; grouped cộng lượng/tiền theo khóa và tính đơn giá nhóm.
-- Luồng 4: filtered nối master/lọc; SELECT làm tròn theo scale công ty, đếm total rồi sort/phân trang.
-- Ví dụ ADJ-IN giả lập: inv_transaction.total_amount=70 đồng; lot_transaction có hai lô 2 cái và 3 cái.
-- 5=2+3 là tổng lượng được phân bổ; 70 là tổng tiền của giao dịch, không phải đơn giá hay tiền mỗi lô.
-- Tiền lô 1=70 đồng×2 cái/5 cái=28 đồng; lô 2=70×3/5=42 đồng; tổng vẫn 70 đồng.
-- ADJ-OUT có dấu giảm: -2/-3 cái và -28/-42 đồng; DOCUMENT-CANCEL đảo dấu của điều chỉnh.
-- Đơn giá nhóm=SUM(amount)/SUM(quantity); lượng nhóm 0 trả null. LotTransaction không có total_amount.
-- Chỉ có lô inactive thì không fallback giả; tổng lượng lô 0 ghi tiền transaction một lần, xem CTE ADJ.

-- Tiền và lượng có thể làm tròn khác nhau: amount_scale là số chữ số sau dấu phẩy của tiền/giá,
-- quantity_scale là số chữ số của lượng. Thiếu cấu hình thì tiền 0 chữ số, lượng 3 chữ số.
-- Ví dụ tiền 28,4 đồng với scale=0 → 28 đồng; lượng 2,1234 cái với scale=3 → 2,123 cái.
WITH scale_config AS (
    SELECT
        COALESCE(NULLIF(config::jsonb ->> 'scale', '')::integer, 0) AS amount_scale,
        COALESCE(NULLIF(config::jsonb ->> 'ex', '')::integer, 3) AS quantity_scale
    FROM {schema}.config
    WHERE company_id = :companyId AND type = 'scale' AND status = 1
    ORDER BY create_date DESC, id DESC
    LIMIT 1
),
-- Metadata MD chỉ phục vụ cấu hình giá, tìm kiếm/sort; tên mã trả về được map ở Java.
md_items AS (
    SELECT id, code, name, unit, pricing_method
    FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'items')
        AS item(id bigint, code varchar, name varchar, unit varchar, pricing_method varchar)
),
md_sites AS (
    SELECT id, code, name FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'sites')
        AS site(id bigint, code varchar, name varchar)
),
md_warehouses AS (
    SELECT id, code, name FROM jsonb_to_recordset(CAST(:catalog AS jsonb) -> 'warehouses')
        AS warehouse(id bigint, code varchar, name varchar)
),
-- Nguồn GR/GI/TRANSFER/SPLIT/MERGE hiện hữu; UNION vẫn khử projection trùng ở nhóm này.
-- Mỗi nhánh SELECT tạo các dòng biến động cùng bộ cột để ghép lại.
-- UNION ở phần này bỏ dòng trùng toàn bộ cột đầu ra; không bảo đảm giữ riêng hai phát sinh giống hệt.
-- Không áp quy tắc UNION ALL của nhánh điều chỉnh cho toàn bộ nhánh cũ nếu chưa sửa/test hành vi.
raw_transactions AS (
    -- 1. Nhập GR: lượng/tiền từ lot_history action GR; command DECREASE đảo dấu.
    SELECT
        item.id item_id,
        ih.code transaction_code,
        ih.document_no,
        ih.trans_date transaction_date,
        lot.id lot_id,
        it.site_id site_id,
        it.warehouse_id warehouse_id,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.quantity ELSE lh.quantity END quantity,
        COALESCE(lh.unit_cost, 0) unit_cost,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.total_amount ELSE lh.total_amount END amount,
        'Nhập hàng' transaction_type,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit exchange_unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    JOIN md_items item ON item.id = it.item_id
    LEFT JOIN {schema}.lot_master lot ON lot.id = it.lot_id AND lot.company_id = :companyId
    JOIN {schema}.lot_history lh ON lh.lot_id = lot.id AND lh.item_id = lot.item_id
        AND lh.action = 'GR' AND lh.inv_header_id = ih.id AND lh.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GR'

    UNION

    -- 2. Xuất theo giá bình quân: ghép lot_transaction với history action GI; dấu theo command history.
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        lt.site_id,
        lt.warehouse_id,
            CASE WHEN lth.command = 'DECREASE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN lth.command = 'DECREASE' THEN - (lt.quantity * COALESCE(lt.unit_cost, 0))
                ELSE lt.quantity * COALESCE(lt.unit_cost, 0) END,
        'Xuất hàng',
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    LEFT JOIN {schema}.lot_transaction lt ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
    JOIN md_items item ON item.id = it.item_id
        AND item.pricing_method = 'MOVING_AVERAGE'
    JOIN {schema}.lot_history lth ON lth.inv_transaction_id = it.id AND lth.lot_id = lt.lot_id
        AND lth.action = 'GI' AND lth.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GI'

    UNION

    -- 3. Xuất theo giá lô: ghép phát sinh lô/history và giữ giá nguồn của lần xuất.
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        lt.site_id,
        lt.warehouse_id,
            CASE WHEN lth.command = 'DECREASE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN lth.command = 'DECREASE' THEN - (lt.quantity * COALESCE(lt.unit_cost, 0))
                ELSE lt.quantity * COALESCE(lt.unit_cost, 0) END,
        'Xuất hàng',
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        it.unit
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it ON it.inv_header_id = ih.id AND it.company_id = :companyId
    LEFT JOIN {schema}.lot_transaction lt ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId
    JOIN md_items item ON item.id = it.item_id
        AND item.pricing_method <> 'MOVING_AVERAGE'
    JOIN {schema}.lot_history lth ON lth.inv_transaction_id = it.id AND lth.lot_id = lt.lot_id
        AND lth.action = 'GI' AND lth.company_id = :companyId
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction = 'GI'

    UNION

    -- 6. Điều chuyển kho: SOURCE âm, TARGET dương để thể hiện biến động hai kho.
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        ih.trans_date,
        lot.id,
        lt.site_id,
        lt.warehouse_id,
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN - lt.quantity ELSE lt.quantity END,
        COALESCE(lt.unit_cost, 0),
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN - (lt.quantity * lt.unit_cost) ELSE lt.quantity * lt.unit_cost END,
            CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ' ELSE 'Điều chuyển đến' END,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        NULL::varchar
    FROM {schema}.inv_header ih
    JOIN {schema}.lot_transaction lt ON lt.inv_header_id = ih.id AND lt.company_id = :companyId
    JOIN md_items item ON item.id = lt.item_id
    LEFT JOIN {schema}.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = :companyId
    WHERE ih.company_id = :companyId AND ih.status = 1 AND lt.status <> 0
        AND ih.transaction = 'TRANSFER'

    UNION

    -- 7-8. Tách/gộp lô: đọc history SPLIT/MERGE, dấu theo tăng/giảm; không coi là nhập/xuất bán.
    SELECT
        item.id,
        ih.code,
        ih.document_no,
        lh.trans_date,
        lot.id,
        lh.site_id,
        lh.warehouse_id,
            CASE WHEN lh.command = 'DECREASE' THEN - lh.quantity ELSE lh.quantity END,
        COALESCE(lh.unit_cost, 0),
            CASE WHEN lh.command = 'DECREASE' THEN - lh.total_amount ELSE lh.total_amount END,
            CASE WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
                WHEN lh.action = 'SPLIT' THEN 'Lô tách mới'
                WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm' ELSE 'Gộp lô tăng' END,
        ih.canceled,
        ih.ref_code,
        ih.ref_type,
        NULL::varchar
    FROM {schema}.inv_header ih
    JOIN {schema}.lot_master lot ON lot.inv_header_id = ih.id AND lot.company_id = :companyId
    JOIN {schema}.lot_history lh ON lh.lot_id = lot.id AND lh.item_id = lot.item_id
        AND lh.action IN ('SPLIT', 'MERGE') AND lh.company_id = :companyId
    JOIN md_items item ON item.id = lh.item_id
    WHERE ih.company_id = :companyId AND ih.status = 1
        AND (lh.action = 'MERGE' OR ih.transaction = 'GR')
),
-- Gom ADJ-IN/ADJ-OUT DIRECT/AUDIT/INVOICE, không join audit qua header; ưu tiên lượng lô rồi lượng transaction.
-- q là lượng từng lô (cái), A là total_amount transaction (đồng); tiền lô=A×q/SUM(q), không phải q×giá lô.
-- Ví dụ đầu file: A=70 đồng, q1=2 cái, q2=3 cái; mẫu số 5 cái giúp phân bổ tiền 28/42 đồng, tổng vẫn 70 đồng.
-- Tổng lượng lô 0 không có cơ sở chia theo lượng: ghi tiền một lần ở lô ID nhỏ nhất, các lô còn lại tiền 0.
-- Đây là quy ước giữ tổng tiền giao dịch, không suy ra giá trị thực của từng lô; không có lô thì ghi ở dòng transaction.
-- Header/transaction phải active theo điều kiện dưới; chỉ có lô inactive thì không sinh dòng fallback giả.
adjustment_movements AS (
    -- Tham chiếu kiểm kê theo từng transaction; giữ các movement bằng nhau và phân bổ tiền theo lô.
    SELECT
        it.item_id,
        ih.code transaction_code,
        ih.document_no,
        ih.trans_date transaction_date,
        COALESCE(lt.lot_id, it.lot_id) lot_id,
        COALESCE(lt.site_id, it.site_id) site_id,
        COALESCE(lt.warehouse_id, it.warehouse_id) warehouse_id,
            CASE WHEN (ih.transaction = 'ADJ-IN') <> (COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                THEN 1 ELSE -1 END movement_sign,
        COALESCE(lt.quantity, it.base_quantity, it.quantity, 0) quantity,
        COALESCE(lt.unit_cost, it.unit_cost, 0) unit_cost,
        -- Lô chỉ lưu lượng/giá; phân bổ tiền transaction theo lượng lô để không nhân tổng tiền chứng từ.
        CASE
            WHEN it.total_amount IS NULL THEN
                COALESCE(lt.quantity, it.base_quantity, it.quantity, 0) * COALESCE(lt.unit_cost, it.unit_cost, 0)
            WHEN SUM(COALESCE(lt.quantity, it.base_quantity, it.quantity, 0)) OVER (PARTITION BY it.id) = 0 THEN
                CASE WHEN ROW_NUMBER() OVER (PARTITION BY it.id ORDER BY lt.id NULLS FIRST) = 1
                    THEN it.total_amount ELSE 0 END
            ELSE it.total_amount * COALESCE(lt.quantity, it.base_quantity, it.quantity, 0)
                / NULLIF(SUM(COALESCE(lt.quantity, it.base_quantity, it.quantity, 0)) OVER (PARTITION BY it.id), 0)
        END amount,
            CASE WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END transaction_type,
        ih.canceled,
        COALESCE(it.ref_code, ih.ref_code) ref_code,
        COALESCE(it.ref_type, ih.ref_type) ref_type,
        it.unit exchange_unit,
        COALESCE(it.ref_header_code,
            CASE WHEN ih.ref_type = 'AUDIT' THEN ih.ref_code END) ref_header_code,
        it.ref_id,
        ih.type adjustment_type
    FROM {schema}.inv_header ih
    JOIN {schema}.inv_transaction it
        ON it.inv_header_id = ih.id AND it.company_id = :companyId AND it.status = 1
    LEFT JOIN {schema}.lot_transaction lt
        ON lt.inv_transaction_id = it.id AND lt.company_id = :companyId AND lt.status IN (1, 5)
    WHERE ih.company_id = :companyId AND ih.status = 1 AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
    -- Có lô nhưng toàn bộ inactive thì loại; chỉ fallback transaction khi thực sự không có phân bổ lô.
        AND (lt.id IS NOT NULL OR NOT EXISTS (
            SELECT 1 FROM {schema}.lot_transaction inactive
            WHERE inactive.inv_transaction_id = it.id AND inactive.company_id = :companyId
    ))
),
-- Ghép ADJ bằng UNION ALL để không mất hai movement hợp lệ có cùng lượng/giá.
all_movements AS (
    SELECT
        raw.*,
        NULL::varchar ref_header_code,
        NULL::bigint ref_id,
        NULL::varchar adjustment_type
    FROM raw_transactions raw
    UNION ALL
    SELECT
        item_id,
        transaction_code,
        document_no,
        transaction_date,
        lot_id,
        site_id,
        warehouse_id,
        movement_sign * quantity,
        unit_cost,
        movement_sign * amount,
        transaction_type,
        canceled,
        ref_code,
        ref_type,
        exchange_unit,
        ref_header_code,
        ref_id,
        adjustment_type
    FROM adjustment_movements
),
-- Cộng lượng/tiền theo phiếu+lô+hàng+site+kho và bộ tham chiếu kiểm kê. Đơn giá nhóm = tổng tiền/tổng lượng;
-- lượng bằng 0 trả NULL. Hai audit khác detail phải giữ riêng.
-- Ví dụ hai dòng cùng khóa: 2 cái/28 đồng và 3 cái/42 đồng → nhóm 5 cái/70 đồng,
-- đơn giá nhóm=70/5=14 đồng/cái. Khác lô, kho, ngày hoặc tham chiếu nguồn thì giữ nhóm riêng.
-- Đơn giá nhóm này là tiền đã cộng chia lượng đã cộng; không lấy trung bình 2 đơn giá bất kỳ.
grouped AS (
    SELECT
        item_id,
        transaction_code,
        document_no,
        transaction_date,
        lot_id,
        site_id,
        warehouse_id,
        transaction_type,
        canceled,
        ref_code,
        ref_type,
        exchange_unit,
        ref_header_code,
        ref_id,
        adjustment_type,
        SUM(COALESCE(quantity, 0)) quantity,
            CASE
                WHEN SUM(COALESCE(quantity, 0)) = 0 THEN NULL
                ELSE SUM(COALESCE(amount, 0)) / SUM(COALESCE(quantity, 0))
            END unit_cost,
        SUM(COALESCE(amount, 0)) amount
    FROM all_movements
    GROUP BY item_id, transaction_code, document_no, transaction_date, lot_id, site_id, warehouse_id,
    transaction_type, canceled, ref_code, ref_type, exchange_unit, ref_header_code, ref_id, adjustment_type
)
,
-- Item dùng cấu hình MD; site/kho chỉ dùng metadata MD cho tìm kiếm trước phân trang.
-- LEFT JOIN lô cho phép chưa có lô vẫn có dòng; thêm bộ lọc mã lô sẽ chỉ giữ lô khớp.
-- -1 trong danh sách ID hoặc # trong danh sách mã nghĩa là không lọc theo danh sách đó.
-- fromDate/toDate là mốc thời gian: cả hai mốc được bao gồm, không tự hiểu toDate là hết ngày.
filtered AS (
    -- MD cung cấp cấu hình giá và metadata tìm kiếm/sort; chỉ trả cột nghiệp vụ để Java map.
    SELECT
        grouped.*,
        item.code item_code,
        lot.code batch_number
    FROM grouped
    JOIN md_items item ON item.id = grouped.item_id
    LEFT JOIN md_sites site ON site.id = grouped.site_id
    LEFT JOIN md_warehouses warehouse ON warehouse.id = grouped.warehouse_id
    LEFT JOIN {schema}.lot_master lot ON lot.id = grouped.lot_id AND lot.company_id = :companyId
    WHERE (CAST(:fromDate AS timestamp) IS NULL OR grouped.transaction_date >= CAST(:fromDate AS timestamp))
        AND (CAST(:toDate AS timestamp) IS NULL OR grouped.transaction_date <= CAST(:toDate AS timestamp))
        AND (-1 IN (:itemIds) OR grouped.item_id IN (:itemIds))
        AND (-1 IN (:siteIds) OR grouped.site_id IN (:siteIds))
        AND (-1 IN (:warehouseIds) OR grouped.warehouse_id IN (:warehouseIds))
        AND ('#' IN (:transactionTypes) OR grouped.transaction_type IN (:transactionTypes))
        AND ('#' IN (:transactionCodes) OR grouped.transaction_code IN (:transactionCodes))
        AND ('#' IN (:batchNumbers) OR lot.code IN (:batchNumbers))
        AND (CAST(:canceled AS boolean) IS NULL OR grouped.canceled = CAST(:canceled AS boolean))
        AND LOWER(CONCAT_WS(' ', item.code, item.name, site.code, site.name, warehouse.code,
            warehouse.name, lot.code, grouped.transaction_code, grouped.document_no)) LIKE :keyword
)
SELECT
    item_id,
    site_id,
    warehouse_id,
    transaction_type,
    lot_id,
    batch_number,
    transaction_code,
    document_no document_number,
    transaction_date,
    ROUND(grouped.quantity, COALESCE(scale_config.quantity_scale, 3)) quantity,
    ROUND(grouped.unit_cost, COALESCE(scale_config.amount_scale, 0)) unit_cost,
    ROUND(grouped.amount, COALESCE(scale_config.amount_scale, 0)) amount,
    canceled,
    ref_code,
    ref_type,
    exchange_unit,
    ref_header_code,
    ref_id,
    adjustment_type,
    COUNT(*) OVER () total_elements
FROM filtered grouped
LEFT JOIN scale_config ON TRUE
ORDER BY
    CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'ASC' THEN transaction_date END ASC,
    CASE WHEN :sort = 'TRANSACTION_DATE' AND :direction = 'DESC' THEN transaction_date END DESC,
    CASE WHEN :sort = 'QUANTITY' AND :direction = 'ASC' THEN grouped.quantity END ASC,
    CASE WHEN :sort = 'QUANTITY' AND :direction = 'DESC' THEN grouped.quantity END DESC,
    CASE WHEN :sort = 'AMOUNT' AND :direction = 'ASC' THEN grouped.amount END ASC,
    CASE WHEN :sort = 'AMOUNT' AND :direction = 'DESC' THEN grouped.amount END DESC,
    CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'ASC' THEN item_code END ASC,
    CASE WHEN :sort = 'ITEM_CODE' AND :direction = 'DESC' THEN item_code END DESC,
    CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'ASC' THEN transaction_code END ASC,
    CASE WHEN :sort = 'TRANSACTION_CODE' AND :direction = 'DESC' THEN transaction_code END DESC,
transaction_date DESC, transaction_code, item_id, warehouse_id, lot_id, ref_header_code, ref_id
LIMIT :limit OFFSET :offset
