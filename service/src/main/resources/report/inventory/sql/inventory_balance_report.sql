/** Giai đoạn 2: SQL cũ đọc danh mục Kho, giữ để đối chiếu trước khi xóa.
-- BÁO CÁO NHẬP-XUẤT-TỒN
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để biết: đầu kỳ có bao nhiêu, trong kỳ tăng/giảm bao nhiêu, cuối kỳ còn bao nhiêu?
-- site=nhà máy, warehouse=kho, location=vị trí trong kho, item=hàng, unit=đơn vị tính.
-- Một nhóm tồn (bucket) là một tổ hợp nhà máy+kho+hàng+đơn vị; phạm vi LOCATION thêm vị trí.
-- Hai hàng/kho/đơn vị khác nhau phải tính riêng trước khi cộng tổng hiển thị.
-- Checkpoint là số tồn đã chốt: closing_qty/closing_amount của đúng tháng trước kỳ báo cáo.
-- Ví dụ xem tháng 9–10: lấy chốt tháng 8 làm đầu kỳ, rồi tính phát sinh tháng 9 và tháng 10 lần lượt.
-- History là nhật ký biến động: quantity là lượng tăng/giảm của lần ghi, không phải số tồn của mọi lần cộng lại.
-- INCREASE là tăng; DECREASE là giảm. ADJ-IN/ADJ-OUT là điều chỉnh tăng/giảm, không bắt buộc từ kiểm kê.
-- Dữ liệu mỗi tháng lấy từ đầu tháng, dừng trước mốc nhỏ hơn giữa đầu tháng sau và asOf.
-- Ví dụ asOf=07/10 lúc 12:00: giao dịch đúng 12:00 chưa được lấy; giao dịch trước đó mới nằm trong tập.
-- SQL chuẩn bị lượng/tiền nguồn cho từng tháng; Java tiếp tục tính giá và số dư cuối, SQL chưa là bảng cuối.
-- WAC là đơn giá bình quân: lấy tiền có thể xuất chia lượng có thể xuất trong tháng.
-- wac_export_qty là lượng giảm sẽ nhân WAC; fixed_export_qty/amount là lượng/tiền giảm giữ giá nguồn.
-- Ví dụ đầu 10 cái/100 đồng, nhập 10 cái/200 đồng, xuất bình quân 5 cái, xuất giữ giá 2 cái/40 đồng.
-- Tiền có thể xuất=100+200=300 đồng; lượng=10+10=20 cái → WAC=300/20=15 đồng/cái.
-- Tiền xuất=5 cái×15 đồng/cái+40 đồng=115 đồng; lượng xuất=5+2=7 cái.
-- Cuối còn 20-7=13 cái và 300-115=185 đồng; tháng tiếp theo dùng 13 cái/185 đồng làm đầu.
-- 40 đồng là thành tiền xuất giữ giá, không nhân lại 40 với WAC; 2 cái không nằm trong 5 cái xuất WAC.
-- Có nhiều tháng: không cộng tồn đầu/cuối từng tháng; chỉ cộng các lượng/tiền phát sinh trong kỳ.
-- Thiếu checkpoint thì đầu 0 theo chế độ mềm; có dữ liệu trả ra không chứng minh số đầu kỳ là đủ.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: số dư đầu, nhập, xuất và cuối theo site+kho+hàng+unit; scope LOCATION giữ thêm vị trí.
-- Đầu vào: kỳ tháng chuẩn hóa, checkpointMonth=fromMonth-1, asOf, scope và filter; cùng tenant companyId.
-- Nguồn: warehouse_monthly_summary closed đúng tháng trước; lượng item_warehouse_history; tiền các nhánh chứng từ/lô.
-- Luồng 1: month_series tạo dãy tháng; qty_raw lấy lượng; money_movement/amount_raw phân nhóm tiền.
-- Luồng 2: movement_raw/movement ghép và cộng theo bucket (một tổ hợp site/kho/hàng/unit/vị trí) trong từng tháng.
-- Luồng 3: checkpoint/bucket_keys/dataset ghép đầu tháng và mọi bucket có phát sinh; SQL trả toàn dataset theo tháng.
-- Luồng 4 tại Java: tính WAC tuần tự, enrich đơn vị, làm tròn/lọc/sort, tính total rồi phân trang; SQL chưa tính WAC
-- cuối.
-- Ví dụ cùng bucket/tháng: checkpoint đầu=10 cái/100 đồng, phát sinh nhập=10 cái/200 đồng, xuất WAC=5 cái.
-- 100 là tiền đầu, 200 là tiền nhập; hai số 10 là lượng đầu/lượng nhập. Tiền sẵn có=100+200=300 đồng.
-- Lượng sẵn có=10+10=20 cái; WAC (giá bình quân)=300 đồng/20 cái=15 đồng/cái; tiền xuất=5×15=75 đồng.
-- Cuối=20-5=15 cái, tiền=300-75=225 đồng; tháng sau mở đầu bằng 15 cái/225 đồng, không tính WAC gộp cả kỳ.
-- Nhánh xuất cố định: tiền xuất=lượng xuất WAC×WAC+tiền xuất cố định; không nhân lại tiền cố định bằng WAC.
-- Thiếu checkpoint dùng đầu 0 theo chế độ mềm; cuối lượng 0 thì tiền 0. Lượng/tiền ADJ có nguồn giá riêng tại CTE.

-- scope=WAREHOUSE: gom về kho; scope=LOCATION: chỉ lấy vị trí có ID và giữ khóa vị trí.
-- Không mặc định cách gom vị trí của báo cáo này giống dashboard chỉ lấy location_id IS NULL.
WITH report_params AS (
    SELECT CAST(:scope AS varchar) AS scope
),
-- Tạo dãy tháng đầy đủ từ fromMonth tới toMonth để Java định giá tuần tự.
month_series AS (
    SELECT month_start
    FROM generate_series(CAST(:fromMonth AS date), CAST(:toMonth AS date), interval '1 month') month_start
),
-- Lượng từ history active, INCREASE dương và DECREASE phân thành giảm WAC/giảm giữ giá. Chính sách GR hủy
-- loại cả phiếu gốc và phiếu đảo; cần giữ test hủy khác tháng khi thay đổi kỳ/asOf.
qty_raw AS (
    SELECT
        ms.month_start::date AS month_date,
        q.*
    FROM month_series ms
    CROSS JOIN LATERAL (
        SELECT
            h.company_id AS companyId,
            h.site_id AS siteId,
            h.warehouse_id AS warehouseId,
            h.location_id AS locationId,
            COALESCE(NULLIF(LOWER(h.location_type), ''),
                CASE WHEN h.location_id IS NULL THEN 'warehouse' ELSE 'location' END) AS locationType,
            h.item_id AS itemId,
            MAX(h.unit) AS unit,
            SUM(
                CASE WHEN h.command = 'INCREASE'
                    THEN ABS(COALESCE(h.quantity, 0))
                    ELSE 0
                END
            ) AS importQty,
            SUM(
                CASE WHEN h.command = 'DECREASE'
                    AND UPPER(COALESCE(item.pricing_method, ''))
                = 'MOVING_AVERAGE'
                    AND UPPER(COALESCE(movement_header.trans_type, '')) <> 'GI-RET'
                    AND UPPER(COALESCE(movement_header.transaction, ''))
                NOT IN ('SPLIT', 'MERGE', 'TRANSFER')
                    THEN ABS(COALESCE(h.quantity, 0))
                    ELSE 0
                END
            ) AS exportQty,
            SUM(
                CASE WHEN h.command = 'DECREASE'
                    AND (
                    UPPER(COALESCE(item.pricing_method, ''))
                    <> 'MOVING_AVERAGE'
                        OR UPPER(COALESCE(movement_header.trans_type, '')) = 'GI-RET'
                        OR UPPER(COALESCE(movement_header.transaction, ''))
                    IN ('SPLIT', 'MERGE', 'TRANSFER')
                )
                    THEN ABS(COALESCE(h.quantity, 0))
                    ELSE 0
                END
            ) AS fixedExportQty
        FROM {schema}.item_warehouse_history h
        LEFT JOIN {schema}.inv_header movement_header
            ON movement_header.company_id = h.company_id
            AND movement_header.id = h.inv_header_id
        JOIN {schema}.item item ON item.id = h.item_id
        WHERE h.company_id = :companyId
            AND h.trans_date >= ms.month_start
            AND h.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)
            AND h.status = 1
            AND (movement_header.id IS NULL OR movement_header.status = 1)
        -- GI gốc và phiếu DOCUMENT-CANCEL là một cặp triệt tiêu. Loại cả hai phía kể cả khi nằm ở hai tháng
        -- khác nhau.
            AND NOT (
            COALESCE(movement_header.transaction, '') = 'GI'
                AND (
                COALESCE(movement_header.canceled, FALSE) = TRUE
                    OR COALESCE(movement_header.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                    SELECT 1
                    FROM {schema}.inv_header cancel_pair
                    WHERE cancel_pair.company_id = movement_header.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GI'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = movement_header.code
                )
            )
        )
        -- GR gốc và phiếu DOCUMENT-CANCEL là một cặp triệt tiêu. Loại cả hai phía kể cả khi nằm ở hai tháng
        -- khác nhau.
            AND NOT (
            COALESCE(movement_header.transaction, '') = 'GR'
                AND (
                COALESCE(movement_header.canceled, FALSE) = TRUE
                    OR COALESCE(movement_header.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                    SELECT 1
                    FROM {schema}.inv_header cancel_pair
                    WHERE cancel_pair.company_id = movement_header.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GR'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = movement_header.code
                )
            )
        )
        GROUP BY
        h.company_id,
        h.site_id,
        h.warehouse_id,
        COALESCE(NULLIF(LOWER(h.location_type), ''),
                CASE WHEN h.location_id IS NULL THEN 'warehouse' ELSE 'location' END),
        h.location_id,
        h.item_id
    ) q
),
-- Gom tiền các nghiệp vụ bằng UNION ALL; giá thực, snapshot chuẩn và giá tồn gốc có nhánh riêng. ADJ nhánh
-- thường ưu tiên lượng lô×giá, không mặc định bằng stored total_amount của chứng từ.
-- Phần tiền phải phân biệt ba nguồn: thành tiền chứng từ, giá chuẩn, giá tồn gốc khi xuất thủ công.
-- STANDARD_COST=giá chuẩn đã ghi ở lớp lô/transaction; MANUAL_SPECIFIC_COST=giá xuất người dùng chọn,
-- nhưng định giá giảm tồn ở nhánh này ưu tiên unit_cost_at_time là giá tồn gốc.
-- Ví dụ xuất 3 cái giá tay 120, giá tồn gốc 100 đồng/cái: bảng kê tiền xuất 360, giảm tồn nguồn 300 đồng.
-- Tiền ADJ thường ưu tiên lượng lô×giá lô; lịch sử ADJ giữ total_amount transaction nên hai báo cáo có thể khác tiền.
-- Query loại cặp GR/GI gốc+đảo ngay cả khác tháng; thay kỳ/hủy phải đối soát chính sách này.
amount_raw AS (
    SELECT
        ms.month_start::date AS month_date,
        a.*
    FROM month_series ms
    CROSS JOIN LATERAL (
        WITH money_movement AS (

            -- 1. GR - nhập kho
            SELECT
                ih.company_id,
                it.site_id,
                it.warehouse_id,
                it.location_id AS location_id,
                it.location_type AS location_type,
                it.item_id,
                it.unit AS unit,
                FALSE AS fixed_export,
                    CASE
                        WHEN lh.command = 'DECREASE'
                        THEN - ABS(COALESCE(lh.total_amount, 0))
                        ELSE ABS(COALESCE(lh.total_amount, 0))
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.inv_transaction it
                ON it.inv_header_id = ih.id
                AND it.company_id = ih.company_id
            JOIN {schema}.lot_history lh
                ON lh.inv_transaction_id = it.id
                AND lh.action = 'GR'
                AND lh.company_id = ih.company_id
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND it.status <> 0
                AND lh.status <> 0
                AND ih.transaction = 'GR'
                AND COALESCE(ih.canceled, FALSE) = FALSE
                AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                AND NOT EXISTS (
                SELECT 1
                FROM {schema}.inv_header cancel_pair
                WHERE cancel_pair.company_id = ih.company_id
                    AND cancel_pair.status = 1
                    AND cancel_pair.transaction = 'GR'
                    AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                    AND cancel_pair.ref_code = ih.code
            )
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 2. GI của hàng tính giá bình quân; GI-RET giữ giá phiếu/lô gốc.
            SELECT
                ih.company_id,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id AS location_id,
                lt.location_type AS location_type,
                it.item_id,
                lt.unit AS unit,
                (UPPER(COALESCE(ih.trans_type, '')) = 'GI-RET') AS fixed_export,
                    CASE
                        WHEN lth.command = 'DECREASE'
                        THEN - ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        WHEN lth.command = 'INCREASE'
                        THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.inv_transaction it
                ON it.inv_header_id = ih.id
                AND it.company_id = ih.company_id
            JOIN {schema}.lot_transaction lt
                ON lt.inv_transaction_id = it.id
                AND lt.company_id = ih.company_id
            JOIN {schema}.item i
                ON i.id = it.item_id
                AND i.company_id = ih.company_id
                AND COALESCE(it.pricing_method, i.pricing_method) = 'MOVING_AVERAGE'
            JOIN {schema}.lot_history lth
                ON lth.inv_transaction_id = it.id
                AND lth.lot_id = lt.lot_id
                AND lth.action = 'GI'
                AND lth.company_id = ih.company_id
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND it.status <> 0
                AND lt.status <> 0
                AND lth.status <> 0
                AND ih.transaction = 'GI'
                AND NOT (
                COALESCE(ih.canceled, FALSE) = TRUE
                    OR COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                    SELECT 1
                    FROM {schema}.inv_header cancel_pair
                    WHERE cancel_pair.company_id = ih.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GI'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = ih.code
                )
            )
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 3. GI không tính bình quân: Standard Cost dùng snapshot xuất; FIFO/LIFO/FEFO/LOT giữ nguyên giá
            -- thực tế của lô.
            SELECT
                ih.company_id,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id AS location_id,
                lt.location_type AS location_type,
                it.item_id,
                lt.unit AS unit,
                TRUE AS fixed_export,
                    CASE
                        WHEN lth.command = 'DECREASE'
                        THEN - ABS(COALESCE(lt.quantity, 0) * COALESCE(
                            CASE
                                WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                                THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)
                                WHEN COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                ELSE price.unit_cost
                            END, 0))
                        WHEN lth.command = 'INCREASE'
                        THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(
                            CASE
                                WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                                THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)
                                WHEN COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                ELSE price.unit_cost
                            END, 0))
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.inv_transaction it
                ON it.inv_header_id = ih.id
                AND it.company_id = ih.company_id
            JOIN {schema}.lot_transaction lt
                ON lt.inv_transaction_id = it.id
                AND lt.company_id = ih.company_id
            JOIN {schema}.item i
                ON i.id = it.item_id
                AND i.company_id = ih.company_id
                AND COALESCE(it.pricing_method, i.pricing_method) <> 'MOVING_AVERAGE'
            JOIN {schema}.lot_history lth
                ON lth.inv_transaction_id = it.id
                AND lth.lot_id = lt.lot_id
                AND lth.action = 'GI'
                AND lth.company_id = ih.company_id
            LEFT JOIN LATERAL (
                SELECT lh1.unit_cost
                FROM {schema}.lot_history lh1
                WHERE lh1.company_id = ih.company_id
                    AND lh1.lot_id = lt.lot_id
                    AND lh1.item_id = it.item_id
                ORDER BY lh1.trans_date DESC
                LIMIT 1
            ) price ON TRUE
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND it.status <> 0
                AND lt.status <> 0
                AND lth.status <> 0
                AND ih.transaction = 'GI'
                AND NOT (
                COALESCE(ih.canceled, FALSE) = TRUE
                    OR COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                    SELECT 1
                    FROM {schema}.inv_header cancel_pair
                    WHERE cancel_pair.company_id = ih.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GI'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = ih.code
                )
            )
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 4. Điều chỉnh tăng/giảm; phiếu hủy đảo ngược chiều chứng từ gốc.
            SELECT
                ih.company_id,
                COALESCE(lt.site_id, it.site_id) AS site_id,
                COALESCE(lt.warehouse_id, it.warehouse_id) AS warehouse_id,
                COALESCE(lt.location_id, it.location_id) AS location_id,
                COALESCE(lt.location_type, it.location_type) AS location_type,
                it.item_id,
                COALESCE(lt.unit, it.unit) AS unit,
                (UPPER(COALESCE(it.pricing_method, item.pricing_method, ''))
                <> 'MOVING_AVERAGE') AS fixed_export,
                    CASE
                        WHEN (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                    OR (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                        THEN ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                            THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                            lt.standard_cost, it.standard_cost, item.standard_cost, 0)
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'MANUAL_SPECIFIC_COST'
                            THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                            lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0)
                            ELSE COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0)
                        END)
                        WHEN (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                    OR (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                        THEN - ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                            THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                            lt.standard_cost, it.standard_cost, item.standard_cost, 0)
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'MANUAL_SPECIFIC_COST'
                            THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                            lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0)
                            ELSE COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0)
                        END)
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.inv_transaction it
                ON it.inv_header_id = ih.id
                AND it.company_id = ih.company_id
            LEFT JOIN {schema}.lot_transaction lt
                ON lt.inv_transaction_id = it.id
                AND lt.company_id = ih.company_id
            JOIN {schema}.item item
                ON item.id = it.item_id
                AND item.company_id = ih.company_id
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND it.status <> 0
                AND (lt.id IS NULL OR lt.status <> 0)
                AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 5. Điều chuyển: SOURCE giảm, TARGET tăng và phải mang cùng giá trị. STANDARD_COST lấy snapshot
            -- được kế thừa từ lô nguồn sang lô đích.
            SELECT
                ih.company_id,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id AS location_id,
                lt.location_type AS location_type,
                lt.item_id,
                lt.unit AS unit,
                TRUE AS fixed_export,
                    CASE
                        WHEN UPPER(lt.ref_type) = 'SOURCE'
                        THEN - ABS(COALESCE(lt.quantity, 0) * COALESCE(
                            CASE
                                WHEN item.pricing_method = 'STANDARD_COST'
                                THEN COALESCE(lt.standard_cost, item.standard_cost)
                                WHEN item.pricing_method = 'MANUAL_SPECIFIC_COST'
                                THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                ELSE lt.unit_cost
                            END, 0))
                        WHEN UPPER(lt.ref_type) = 'TARGET'
                        THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(
                            CASE
                                WHEN item.pricing_method = 'STANDARD_COST'
                                THEN COALESCE(lt.standard_cost, item.standard_cost)
                                WHEN item.pricing_method = 'MANUAL_SPECIFIC_COST'
                                THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                ELSE lt.unit_cost
                            END, 0))
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.lot_transaction lt
                ON lt.inv_header_id = ih.id
                AND lt.company_id = ih.company_id
            JOIN {schema}.item item
                ON item.id = lt.item_id
                AND item.company_id = ih.company_id
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND lt.status <> 0
                AND ih.transaction = 'TRANSFER'
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 6. Tách/gộp lô giữ nguyên đúng hệ giá của lô.
            SELECT
                ih.company_id,
                lh.site_id,
                lh.warehouse_id,
                lh.location_id AS location_id,
                lh.location_type AS location_type,
                lh.item_id,
                lh.unit AS unit,
                TRUE AS fixed_export,
                    CASE
                        WHEN lh.command = 'INCREASE'
                        THEN ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                            THEN COALESCE(lh.quantity, 0) * COALESCE(
                            layer.standard_cost, it.standard_cost, item.standard_cost, 0)
                            ELSE COALESCE(lh.total_amount, 0)
                        END)
                        WHEN lh.command = 'DECREASE'
                        THEN - ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                            THEN COALESCE(lh.quantity, 0) * COALESCE(
                            layer.standard_cost, it.standard_cost, item.standard_cost, 0)
                            ELSE COALESCE(lh.total_amount, 0)
                        END)
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.lot_history lh
                ON lh.inv_header_id = ih.id
                AND lh.company_id = ih.company_id
                AND lh.action IN ('SPLIT', 'MERGE')
            LEFT JOIN {schema}.inv_transaction it
                ON it.id = lh.inv_transaction_id
                AND it.company_id = ih.company_id
            JOIN {schema}.item item
                ON item.id = lh.item_id
                AND item.company_id = ih.company_id
            LEFT JOIN LATERAL (
                SELECT lt1.standard_cost
                FROM {schema}.lot_transaction lt1
                JOIN {schema}.inv_header source_header
                    ON source_header.id = lt1.inv_header_id
                    AND source_header.company_id = lt1.company_id
                WHERE lt1.company_id = ih.company_id
                    AND lt1.lot_id = lh.lot_id
                    AND lt1.standard_cost IS NOT NULL
                    AND lt1.standard_cost > 0
                    AND source_header.status = 1
                ORDER BY lt1.create_date ASC, lt1.id ASC
                LIMIT 1
            ) layer ON TRUE
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND lh.status <> 0
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)
        )

        SELECT
            mm.company_id AS companyId,
            mm.site_id AS siteId,
            mm.warehouse_id AS warehouseId,
            mm.location_id AS locationId,
            mm.item_id AS itemId,
            MAX(mm.unit) AS unit,
            COALESCE(NULLIF(LOWER(mm.location_type), ''),
                CASE WHEN mm.location_id IS NULL THEN 'warehouse' ELSE 'location' END) AS locationType,
            SUM(
                CASE WHEN mm.amount > 0
                    THEN mm.amount
                    ELSE 0
                END
            ) AS importAmount,
            SUM(
                CASE WHEN mm.amount < 0 AND NOT mm.fixed_export
                    THEN ABS(mm.amount)
                    ELSE 0
                END
            ) AS exportAmount,
            SUM(
                CASE WHEN mm.amount < 0 AND mm.fixed_export
                    THEN ABS(mm.amount)
                    ELSE 0
                END
            ) AS fixedExportAmount
        FROM money_movement mm
        GROUP BY
        mm.company_id,
        mm.site_id,
        mm.warehouse_id,
        COALESCE(NULLIF(LOWER(mm.location_type), ''),
                CASE WHEN mm.location_id IS NULL THEN 'warehouse' ELSE 'location' END),
        mm.location_id,
        mm.item_id
    ) a
),
-- Ghép nguồn lượng và tiền theo bucket-tháng; không join detail accounting để tránh nhân số liệu.
-- FULL JOIN giữ cả nhóm chỉ có lượng và nhóm chỉ có tiền; phần không có được thay bằng 0.
-- Tiền giảm WAC từ nhánh nguồn không dùng làm kết quả cuối ở đây: Java tính lại bằng lượng giảm×WAC tháng.
-- IS NOT DISTINCT FROM coi hai giá trị NULL là cùng khóa, giúp ghép bucket không có vị trí.
movement_raw AS (
    SELECT
        COALESCE(q.month_date, a.month_date) AS month_date,
        COALESCE(q.siteId, a.siteId) AS site_id,
        COALESCE(q.warehouseId, a.warehouseId) AS warehouse_id,
        COALESCE(q.locationType, a.locationType) AS location_type,
        COALESCE(q.locationId, a.locationId) AS location_id,
        COALESCE(q.itemId, a.itemId) AS item_id,
        COALESCE(q.unit, a.unit) AS unit,
        COALESCE(q.importQty, 0) AS import_qty,
        COALESCE(q.exportQty, 0) AS wac_export_qty,
        COALESCE(q.fixedExportQty, 0) AS fixed_export_qty,
        COALESCE(a.importAmount, 0) AS import_amount,
        COALESCE(a.fixedExportAmount, 0) AS fixed_export_amount
    FROM qty_raw q
    FULL JOIN amount_raw a
        ON a.month_date = q.month_date
        AND a.siteId = q.siteId AND a.warehouseId = q.warehouseId
        AND a.itemId = q.itemId
        AND a.locationId IS NOT DISTINCT FROM q.locationId
        AND a.locationType IS NOT DISTINCT FROM q.locationType
        AND a.unit IS NOT DISTINCT FROM q.unit
),
-- Cộng bucket theo scope: kho bỏ key vị trí; LOCATION giữ vị trí có ID.
movement AS (
    SELECT
        month_date,
        site_id,
        warehouse_id,
            CASE WHEN rp.scope = 'LOCATION' THEN location_type END AS location_type,
            CASE WHEN rp.scope = 'LOCATION' THEN location_id END AS location_id,
        item_id,
        unit,
        SUM(import_qty) AS import_qty,
        SUM(wac_export_qty) AS wac_export_qty,
        SUM(fixed_export_qty) AS fixed_export_qty,
        SUM(import_amount) AS import_amount,
        SUM(fixed_export_amount) AS fixed_export_amount
    FROM movement_raw
    CROSS JOIN report_params rp
    WHERE rp.scope = 'WAREHOUSE' OR location_id IS NOT NULL
    GROUP BY month_date, site_id, warehouse_id,
        CASE WHEN rp.scope = 'LOCATION' THEN location_type END,
        CASE WHEN rp.scope = 'LOCATION' THEN location_id END,
    item_id, unit
),
-- Chỉ closing đúng checkpointMonth=fromMonth-1 và closed=true; không tự bù checkpoint xa hơn.
checkpoint AS (
    SELECT
        s.site_id,
        s.warehouse_id,
            CASE WHEN rp.scope = 'LOCATION' THEN s.location_type END AS location_type,
            CASE WHEN rp.scope = 'LOCATION' THEN s.location_id END AS location_id,
        s.item_id,
        COALESCE(s.unit, i.unit) AS unit,
        SUM(COALESCE(s.closing_qty, 0)) AS opening_qty,
        SUM(COALESCE(s.closing_amount, 0)) AS opening_amount,
        MAX(s.closed_date) AS data_closed_at
    FROM {schema}.warehouse_monthly_summary s
    JOIN {schema}.item i ON i.company_id = s.company_id AND i.id = s.item_id
    CROSS JOIN report_params rp
    WHERE s.company_id = :companyId AND s.month_date = :checkpointMonth AND s.closed = TRUE
        AND (rp.scope = 'WAREHOUSE' OR s.location_id IS NOT NULL)
    GROUP BY s.site_id, s.warehouse_id,
        CASE WHEN rp.scope = 'LOCATION' THEN s.location_type END,
        CASE WHEN rp.scope = 'LOCATION' THEN s.location_id END,
    s.item_id, COALESCE(s.unit, i.unit)
),
-- Hợp các key có checkpoint hoặc movement, bao gồm bucket phát sinh mới trong kỳ.
bucket_keys AS (
    SELECT
        site_id,
        warehouse_id,
        location_type,
        location_id,
        item_id,
        unit
    FROM checkpoint
    UNION
    SELECT
        site_id,
        warehouse_id,
        location_type,
        location_id,
        item_id,
        unit
    FROM movement
),
-- Trả opening checkpoint và movement từng tháng theo bucket; checkpoint_present chọn validation ở Java. SQL
-- chưa tính tiền giảm WAC cuối cùng và chưa cắt trang: Java phải tính xong toàn tập trước.
-- Ví dụ một bucket chỉ phát sinh tháng 10, kỳ tháng 9–10: vẫn tạo dòng tháng 9 và tháng 10.
-- opening_qty/amount từ checkpoint lặp trên từng dòng tháng, không cộng số đầu đó lại mỗi tháng.
-- Java dùng checkpoint ở tháng đầu rồi chuyển tồn cuối tháng trước sang tháng sau.
-- checkpoint_present cho biết có số chốt để chọn cách kiểm tra; số đầu được thay 0 không có nghĩa đã chốt 0.
dataset AS (
    SELECT
        ms.month_start::date AS month_date,
        k.*,
        COALESCE(c.opening_qty, 0) AS opening_qty,
        COALESCE(c.opening_amount, 0) AS opening_amount,
        COALESCE(m.import_qty, 0) AS import_qty,
        COALESCE(m.wac_export_qty, 0) AS wac_export_qty,
        COALESCE(m.fixed_export_qty, 0) AS fixed_export_qty,
        COALESCE(m.import_amount, 0) AS import_amount,
        COALESCE(m.fixed_export_amount, 0) AS fixed_export_amount,
        c.data_closed_at,
        (c.site_id IS NOT NULL) AS checkpoint_present
    FROM bucket_keys k CROSS JOIN month_series ms
    LEFT JOIN checkpoint c ON c.site_id = k.site_id AND c.warehouse_id = k.warehouse_id
        AND c.item_id = k.item_id AND c.location_id IS NOT DISTINCT FROM k.location_id
        AND c.location_type IS NOT DISTINCT FROM k.location_type AND c.unit IS NOT DISTINCT FROM k.unit
    LEFT JOIN movement m ON m.month_date = ms.month_start::date
        AND m.site_id = k.site_id AND m.warehouse_id = k.warehouse_id AND m.item_id = k.item_id
        AND m.location_id IS NOT DISTINCT FROM k.location_id
        AND m.location_type IS NOT DISTINCT FROM k.location_type AND m.unit IS NOT DISTINCT FROM k.unit
)
SELECT
    d.*,
    st.code site_code,
    st.name site_name,
    w.code warehouse_code,
    w.name warehouse_name,
    w.type warehouse_type,
    wl.code location_code,
    wl.name location_name,
    i.code item_code,
    i.name item_name,
    i.goods_type_id,
    gt.code goods_type_code,
    gt.name goods_type_name,
    i.goods_group_id,
    gg.code goods_group_code,
    gg.name goods_group_name,
    i.pricing_method,
    (SELECT MAX(iw.modified_date) FROM {schema}.item_warehouse iw
    WHERE iw.company_id = :companyId AND iw.status = 1) source_last_modified_at
FROM dataset d
LEFT JOIN {schema}.site st ON st.company_id = :companyId AND st.id = d.site_id
LEFT JOIN {schema}.warehouse w ON w.company_id = :companyId AND w.id = d.warehouse_id
LEFT JOIN {schema}.warehouse_location wl ON wl.company_id = :companyId AND wl.id = d.location_id
LEFT JOIN {schema}.item i ON i.company_id = :companyId AND i.id = d.item_id
LEFT JOIN {schema}.category gt ON gt.company_id = :companyId AND gt.id = i.goods_type_id AND gt.type = 'goods-type'
LEFT JOIN {schema}.category gg ON gg.company_id = :companyId AND gg.id = i.goods_group_id AND gg.type = 'goods-group'
WHERE (-1 IN (:siteIds) OR d.site_id IN (:siteIds))
    AND ('#' IN (:siteCodes) OR UPPER(st.code) IN (:siteCodes))
    AND (-1 IN (:warehouseIds) OR d.warehouse_id IN (:warehouseIds))
    AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
    AND ('#' IN (:warehouseTypes) OR UPPER(w.type) IN (:warehouseTypes))
    AND (:scope <> 'LOCATION' OR -1 IN (:locationIds) OR d.location_id IN (:locationIds))
    AND (:scope <> 'LOCATION' OR '#' IN (:locationCodes) OR UPPER(wl.code) IN (:locationCodes))
    AND (:scope <> 'LOCATION' OR '#' IN (:locationTypes) OR LOWER(d.location_type) IN (:locationTypes))
    AND (-1 IN (:itemIds) OR d.item_id IN (:itemIds))
    AND ('#' IN (:itemCodes) OR UPPER(i.code) IN (:itemCodes))
    AND ('#' IN (:itemNames) OR UPPER(i.name) IN (:itemNames))
    AND (-1 IN (:goodsTypeIds) OR i.goods_type_id IN (:goodsTypeIds))
    AND ('#' IN (:goodsTypeCodes) OR UPPER(gt.code) IN (:goodsTypeCodes))
    AND (-1 IN (:goodsGroupIds) OR i.goods_group_id IN (:goodsGroupIds))
    AND ('#' IN (:goodsGroupCodes) OR UPPER(gg.code) IN (:goodsGroupCodes))
    AND ('#' IN (:pricingMethods) OR UPPER(i.pricing_method) IN (:pricingMethods))
    AND ('#' IN (:units) OR UPPER(d.unit) IN (:units))
    AND (:stockOnly = FALSE OR COALESCE(i.stock, FALSE) = TRUE)
    AND (:keyword = '#' OR LOWER(CONCAT_WS(' ', st.code, st.name, w.code, w.name, wl.code, wl.name,
            i.code, i.name, gt.code, gt.name, gg.code, gg.name)) LIKE :keywordPattern)
ORDER BY d.site_id, d.warehouse_id, d.location_id NULLS FIRST, d.item_id, d.unit, d.month_date

*/

-- BÁO CÁO NHẬP-XUẤT-TỒN
--
-- CÁCH ĐỌC BÁO CÁO NÀY
-- Bạn dùng báo cáo để biết: đầu kỳ có bao nhiêu, trong kỳ tăng/giảm bao nhiêu, cuối kỳ còn bao nhiêu?
-- site=nhà máy, warehouse=kho, location=vị trí trong kho, item=hàng, unit=đơn vị tính.
-- Một nhóm tồn (bucket) là một tổ hợp nhà máy+kho+hàng+đơn vị; phạm vi LOCATION thêm vị trí.
-- Hai hàng/kho/đơn vị khác nhau phải tính riêng trước khi cộng tổng hiển thị.
-- Checkpoint là số tồn đã chốt: closing_qty/closing_amount của đúng tháng trước kỳ báo cáo.
-- Ví dụ xem tháng 9–10: lấy chốt tháng 8 làm đầu kỳ, rồi tính phát sinh tháng 9 và tháng 10 lần lượt.
-- History là nhật ký biến động: quantity là lượng tăng/giảm của lần ghi, không phải số tồn của mọi lần cộng lại.
-- INCREASE là tăng; DECREASE là giảm. ADJ-IN/ADJ-OUT là điều chỉnh tăng/giảm, không bắt buộc từ kiểm kê.
-- Dữ liệu mỗi tháng lấy từ đầu tháng, dừng trước mốc nhỏ hơn giữa đầu tháng sau và asOf.
-- Ví dụ asOf=07/10 lúc 12:00: giao dịch đúng 12:00 chưa được lấy; giao dịch trước đó mới nằm trong tập.
-- SQL chuẩn bị lượng/tiền nguồn cho từng tháng; Java tiếp tục tính giá và số dư cuối, SQL chưa là bảng cuối.
-- WAC là đơn giá bình quân: lấy tiền có thể xuất chia lượng có thể xuất trong tháng.
-- wac_export_qty là lượng giảm sẽ nhân WAC; fixed_export_qty/amount là lượng/tiền giảm giữ giá nguồn.
-- Ví dụ đầu 10 cái/100 đồng, nhập 10 cái/200 đồng, xuất bình quân 5 cái, xuất giữ giá 2 cái/40 đồng.
-- Tiền có thể xuất=100+200=300 đồng; lượng=10+10=20 cái → WAC=300/20=15 đồng/cái.
-- Tiền xuất=5 cái×15 đồng/cái+40 đồng=115 đồng; lượng xuất=5+2=7 cái.
-- Cuối còn 20-7=13 cái và 300-115=185 đồng; tháng tiếp theo dùng 13 cái/185 đồng làm đầu.
-- 40 đồng là thành tiền xuất giữ giá, không nhân lại 40 với WAC; 2 cái không nằm trong 5 cái xuất WAC.
-- Có nhiều tháng: không cộng tồn đầu/cuối từng tháng; chỉ cộng các lượng/tiền phát sinh trong kỳ.
-- Thiếu checkpoint thì đầu 0 theo chế độ mềm; có dữ liệu trả ra không chứng minh số đầu kỳ là đủ.
--
-- companyId là công ty được phép xem; {schema} được repository thay bằng schema của datasource.
-- Các khối tên AS (...) trong WITH là từng bước tính (CTE), không phải bảng dữ liệu cần tạo thêm.
-- NULL nghĩa là chưa có giá trị; 0 là một giá trị đã có. COALESCE chọn giá trị đầu tiên khác NULL.
--
-- LUỒNG KỸ THUẬT VÀ VÍ DỤ ĐỐI CHIẾU
-- Ví dụ dùng số giả lập: lượng tính bằng cái, tiền bằng đồng, đơn giá đồng/cái; cùng đơn vị mới cộng lượng.
-- Mục đích: số dư đầu, nhập, xuất và cuối theo site+kho+hàng+unit; scope LOCATION giữ thêm vị trí.
-- Đầu vào: kỳ tháng chuẩn hóa, checkpointMonth=fromMonth-1, asOf, scope và filter; cùng tenant companyId.
-- Nguồn: warehouse_monthly_summary closed đúng tháng trước; lượng item_warehouse_history; tiền các nhánh chứng từ/lô.
-- Luồng 1: month_series tạo dãy tháng; qty_raw lấy lượng; money_movement/amount_raw phân nhóm tiền.
-- Luồng 2: movement_raw/movement ghép và cộng theo bucket (một tổ hợp site/kho/hàng/unit/vị trí) trong từng tháng.
-- Luồng 3: checkpoint/bucket_keys/dataset ghép đầu tháng và mọi bucket có phát sinh; SQL trả toàn dataset theo tháng.
-- Luồng 4 tại Java: tính WAC tuần tự, enrich đơn vị, làm tròn/lọc/sort, tính total rồi phân trang; SQL chưa tính WAC
-- cuối.
-- Ví dụ cùng bucket/tháng: checkpoint đầu=10 cái/100 đồng, phát sinh nhập=10 cái/200 đồng, xuất WAC=5 cái.
-- 100 là tiền đầu, 200 là tiền nhập; hai số 10 là lượng đầu/lượng nhập. Tiền sẵn có=100+200=300 đồng.
-- Lượng sẵn có=10+10=20 cái; WAC (giá bình quân)=300 đồng/20 cái=15 đồng/cái; tiền xuất=5×15=75 đồng.
-- Cuối=20-5=15 cái, tiền=300-75=225 đồng; tháng sau mở đầu bằng 15 cái/225 đồng, không tính WAC gộp cả kỳ.
-- Nhánh xuất cố định: tiền xuất=lượng xuất WAC×WAC+tiền xuất cố định; không nhân lại tiền cố định bằng WAC.
-- Thiếu checkpoint dùng đầu 0 theo chế độ mềm; cuối lượng 0 thì tiền 0. Lượng/tiền ADJ có nguồn giá riêng tại CTE.

-- scope=WAREHOUSE: gom về kho; scope=LOCATION: chỉ lấy vị trí có ID và giữ khóa vị trí.
-- Không mặc định cách gom vị trí của báo cáo này giống dashboard chỉ lấy location_id IS NULL.
WITH report_params AS (
    SELECT CAST(:scope AS varchar) AS scope
),
-- Cấu hình MD được nạp theo lô trong cùng request; không đọc bảng danh mục Kho.
md_items AS (
    SELECT id, unit, pricing_method, standard_cost
    FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
        AS item(id bigint, unit varchar, pricing_method varchar, standard_cost numeric)
),
-- Tạo dãy tháng đầy đủ từ fromMonth tới toMonth để Java định giá tuần tự.
month_series AS (
    SELECT month_start
    FROM generate_series(CAST(:fromMonth AS date), CAST(:toMonth AS date), interval '1 month') month_start
),
-- Lượng từ history active, INCREASE dương và DECREASE phân thành giảm WAC/giảm giữ giá. Chính sách GR hủy
-- loại cả phiếu gốc và phiếu đảo; cần giữ test hủy khác tháng khi thay đổi kỳ/asOf.
qty_raw AS (
    SELECT
        ms.month_start::date AS month_date,
        q.*
    FROM month_series ms
    CROSS JOIN LATERAL (
        SELECT
            h.company_id AS companyId,
            h.site_id AS siteId,
            h.warehouse_id AS warehouseId,
            h.location_id AS locationId,
            COALESCE(NULLIF(LOWER(h.location_type), ''),
                CASE WHEN h.location_id IS NULL THEN 'warehouse' ELSE 'location' END) AS locationType,
            h.item_id AS itemId,
            MAX(h.unit) AS unit,
            SUM(
                CASE WHEN h.command = 'INCREASE'
                    THEN ABS(COALESCE(h.quantity, 0))
                    ELSE 0
                END
            ) AS importQty,
            SUM(
                CASE WHEN h.command = 'DECREASE'
                    AND UPPER(COALESCE(item.pricing_method, ''))
                = 'MOVING_AVERAGE'
                    AND UPPER(COALESCE(movement_header.trans_type, '')) <> 'GI-RET'
                    AND UPPER(COALESCE(movement_header.transaction, ''))
                NOT IN ('SPLIT', 'MERGE', 'TRANSFER')
                    THEN ABS(COALESCE(h.quantity, 0))
                    ELSE 0
                END
            ) AS exportQty,
            SUM(
                CASE WHEN h.command = 'DECREASE'
                    AND (
                    UPPER(COALESCE(item.pricing_method, ''))
                    <> 'MOVING_AVERAGE'
                        OR UPPER(COALESCE(movement_header.trans_type, '')) = 'GI-RET'
                        OR UPPER(COALESCE(movement_header.transaction, ''))
                    IN ('SPLIT', 'MERGE', 'TRANSFER')
                )
                    THEN ABS(COALESCE(h.quantity, 0))
                    ELSE 0
                END
            ) AS fixedExportQty
        FROM {schema}.item_warehouse_history h
        LEFT JOIN {schema}.inv_header movement_header
            ON movement_header.company_id = h.company_id
            AND movement_header.id = h.inv_header_id
        JOIN md_items item ON item.id = h.item_id
        WHERE h.company_id = :companyId
            AND h.trans_date >= ms.month_start
            AND h.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)
            AND h.status = 1
            AND (movement_header.id IS NULL OR movement_header.status = 1)
        -- GI gốc và phiếu DOCUMENT-CANCEL là một cặp triệt tiêu. Loại cả hai phía kể cả khi nằm ở hai tháng
        -- khác nhau.
            AND NOT (
            COALESCE(movement_header.transaction, '') = 'GI'
                AND (
                COALESCE(movement_header.canceled, FALSE) = TRUE
                    OR COALESCE(movement_header.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                    SELECT 1
                    FROM {schema}.inv_header cancel_pair
                    WHERE cancel_pair.company_id = movement_header.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GI'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = movement_header.code
                )
            )
        )
        -- GR gốc và phiếu DOCUMENT-CANCEL là một cặp triệt tiêu. Loại cả hai phía kể cả khi nằm ở hai tháng
        -- khác nhau.
            AND NOT (
            COALESCE(movement_header.transaction, '') = 'GR'
                AND (
                COALESCE(movement_header.canceled, FALSE) = TRUE
                    OR COALESCE(movement_header.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                    SELECT 1
                    FROM {schema}.inv_header cancel_pair
                    WHERE cancel_pair.company_id = movement_header.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GR'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = movement_header.code
                )
            )
        )
        GROUP BY
        h.company_id,
        h.site_id,
        h.warehouse_id,
        COALESCE(NULLIF(LOWER(h.location_type), ''),
                CASE WHEN h.location_id IS NULL THEN 'warehouse' ELSE 'location' END),
        h.location_id,
        h.item_id
    ) q
),
-- Gom tiền các nghiệp vụ bằng UNION ALL; giá thực, snapshot chuẩn và giá tồn gốc có nhánh riêng. ADJ nhánh
-- thường ưu tiên lượng lô×giá, không mặc định bằng stored total_amount của chứng từ.
-- Phần tiền phải phân biệt ba nguồn: thành tiền chứng từ, giá chuẩn, giá tồn gốc khi xuất thủ công.
-- STANDARD_COST=giá chuẩn đã ghi ở lớp lô/transaction; MANUAL_SPECIFIC_COST=giá xuất người dùng chọn,
-- nhưng định giá giảm tồn ở nhánh này ưu tiên unit_cost_at_time là giá tồn gốc.
-- Ví dụ xuất 3 cái giá tay 120, giá tồn gốc 100 đồng/cái: bảng kê tiền xuất 360, giảm tồn nguồn 300 đồng.
-- Tiền ADJ thường ưu tiên lượng lô×giá lô; lịch sử ADJ giữ total_amount transaction nên hai báo cáo có thể khác tiền.
-- Query loại cặp GR/GI gốc+đảo ngay cả khác tháng; thay kỳ/hủy phải đối soát chính sách này.
amount_raw AS (
    SELECT
        ms.month_start::date AS month_date,
        a.*
    FROM month_series ms
    CROSS JOIN LATERAL (
        WITH money_movement AS (

            -- 1. GR - nhập kho
            SELECT
                ih.company_id,
                it.site_id,
                it.warehouse_id,
                it.location_id AS location_id,
                it.location_type AS location_type,
                it.item_id,
                it.unit AS unit,
                FALSE AS fixed_export,
                    CASE
                        WHEN lh.command = 'DECREASE'
                        THEN - ABS(COALESCE(lh.total_amount, 0))
                        ELSE ABS(COALESCE(lh.total_amount, 0))
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.inv_transaction it
                ON it.inv_header_id = ih.id
                AND it.company_id = ih.company_id
            JOIN {schema}.lot_history lh
                ON lh.inv_transaction_id = it.id
                AND lh.action = 'GR'
                AND lh.company_id = ih.company_id
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND it.status <> 0
                AND lh.status <> 0
                AND ih.transaction = 'GR'
                AND COALESCE(ih.canceled, FALSE) = FALSE
                AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                AND NOT EXISTS (
                SELECT 1
                FROM {schema}.inv_header cancel_pair
                WHERE cancel_pair.company_id = ih.company_id
                    AND cancel_pair.status = 1
                    AND cancel_pair.transaction = 'GR'
                    AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                    AND cancel_pair.ref_code = ih.code
            )
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 2. GI của hàng tính giá bình quân; GI-RET giữ giá phiếu/lô gốc.
            SELECT
                ih.company_id,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id AS location_id,
                lt.location_type AS location_type,
                it.item_id,
                lt.unit AS unit,
                (UPPER(COALESCE(ih.trans_type, '')) = 'GI-RET') AS fixed_export,
                    CASE
                        WHEN lth.command = 'DECREASE'
                        THEN - ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        WHEN lth.command = 'INCREASE'
                        THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0))
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.inv_transaction it
                ON it.inv_header_id = ih.id
                AND it.company_id = ih.company_id
            JOIN {schema}.lot_transaction lt
                ON lt.inv_transaction_id = it.id
                AND lt.company_id = ih.company_id
            JOIN md_items i
                ON i.id = it.item_id
                AND COALESCE(it.pricing_method, i.pricing_method) = 'MOVING_AVERAGE'
            JOIN {schema}.lot_history lth
                ON lth.inv_transaction_id = it.id
                AND lth.lot_id = lt.lot_id
                AND lth.action = 'GI'
                AND lth.company_id = ih.company_id
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND it.status <> 0
                AND lt.status <> 0
                AND lth.status <> 0
                AND ih.transaction = 'GI'
                AND NOT (
                COALESCE(ih.canceled, FALSE) = TRUE
                    OR COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                    SELECT 1
                    FROM {schema}.inv_header cancel_pair
                    WHERE cancel_pair.company_id = ih.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GI'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = ih.code
                )
            )
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 3. GI không tính bình quân: Standard Cost dùng snapshot xuất; FIFO/LIFO/FEFO/LOT giữ nguyên giá
            -- thực tế của lô.
            SELECT
                ih.company_id,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id AS location_id,
                lt.location_type AS location_type,
                it.item_id,
                lt.unit AS unit,
                TRUE AS fixed_export,
                    CASE
                        WHEN lth.command = 'DECREASE'
                        THEN - ABS(COALESCE(lt.quantity, 0) * COALESCE(
                            CASE
                                WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                                THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)
                                WHEN COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                ELSE price.unit_cost
                            END, 0))
                        WHEN lth.command = 'INCREASE'
                        THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(
                            CASE
                                WHEN COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'
                                THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)
                                WHEN COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'
                                THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                ELSE price.unit_cost
                            END, 0))
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.inv_transaction it
                ON it.inv_header_id = ih.id
                AND it.company_id = ih.company_id
            JOIN {schema}.lot_transaction lt
                ON lt.inv_transaction_id = it.id
                AND lt.company_id = ih.company_id
            JOIN md_items i
                ON i.id = it.item_id
                AND COALESCE(it.pricing_method, i.pricing_method) <> 'MOVING_AVERAGE'
            JOIN {schema}.lot_history lth
                ON lth.inv_transaction_id = it.id
                AND lth.lot_id = lt.lot_id
                AND lth.action = 'GI'
                AND lth.company_id = ih.company_id
            LEFT JOIN LATERAL (
                SELECT lh1.unit_cost
                FROM {schema}.lot_history lh1
                WHERE lh1.company_id = ih.company_id
                    AND lh1.lot_id = lt.lot_id
                    AND lh1.item_id = it.item_id
                ORDER BY lh1.trans_date DESC
                LIMIT 1
            ) price ON TRUE
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND it.status <> 0
                AND lt.status <> 0
                AND lth.status <> 0
                AND ih.transaction = 'GI'
                AND NOT (
                COALESCE(ih.canceled, FALSE) = TRUE
                    OR COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL'
                    OR EXISTS (
                    SELECT 1
                    FROM {schema}.inv_header cancel_pair
                    WHERE cancel_pair.company_id = ih.company_id
                        AND cancel_pair.status = 1
                        AND cancel_pair.transaction = 'GI'
                        AND cancel_pair.ref_type = 'DOCUMENT-CANCEL'
                        AND cancel_pair.ref_code = ih.code
                )
            )
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 4. Điều chỉnh tăng/giảm; phiếu hủy đảo ngược chiều chứng từ gốc.
            SELECT
                ih.company_id,
                COALESCE(lt.site_id, it.site_id) AS site_id,
                COALESCE(lt.warehouse_id, it.warehouse_id) AS warehouse_id,
                COALESCE(lt.location_id, it.location_id) AS location_id,
                COALESCE(lt.location_type, it.location_type) AS location_type,
                it.item_id,
                COALESCE(lt.unit, it.unit) AS unit,
                (UPPER(COALESCE(it.pricing_method, item.pricing_method, ''))
                <> 'MOVING_AVERAGE') AS fixed_export,
                    CASE
                        WHEN (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                    OR (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                        THEN ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                            THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                            lt.standard_cost, it.standard_cost, item.standard_cost, 0)
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'MANUAL_SPECIFIC_COST'
                            THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                            lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0)
                            ELSE COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0)
                        END)
                        WHEN (ih.transaction = 'ADJ-OUT' AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL')
                    OR (ih.transaction = 'ADJ-IN' AND COALESCE(ih.ref_type, '') = 'DOCUMENT-CANCEL')
                        THEN - ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                            THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                            lt.standard_cost, it.standard_cost, item.standard_cost, 0)
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'MANUAL_SPECIFIC_COST'
                            THEN COALESCE(lt.quantity, it.quantity, 0) * COALESCE(
                            lt.unit_cost_at_time, lt.unit_cost, it.unit_cost, 0)
                            ELSE COALESCE(lt.quantity * lt.unit_cost, it.total_amount, 0)
                        END)
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.inv_transaction it
                ON it.inv_header_id = ih.id
                AND it.company_id = ih.company_id
            LEFT JOIN {schema}.lot_transaction lt
                ON lt.inv_transaction_id = it.id
                AND lt.company_id = ih.company_id
            JOIN md_items item
                ON item.id = it.item_id
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND it.status <> 0
                AND (lt.id IS NULL OR lt.status <> 0)
                AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 5. Điều chuyển: SOURCE giảm, TARGET tăng và phải mang cùng giá trị. STANDARD_COST lấy snapshot
            -- được kế thừa từ lô nguồn sang lô đích.
            SELECT
                ih.company_id,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id AS location_id,
                lt.location_type AS location_type,
                lt.item_id,
                lt.unit AS unit,
                TRUE AS fixed_export,
                    CASE
                        WHEN UPPER(lt.ref_type) = 'SOURCE'
                        THEN - ABS(COALESCE(lt.quantity, 0) * COALESCE(
                            CASE
                                WHEN item.pricing_method = 'STANDARD_COST'
                                THEN COALESCE(lt.standard_cost, item.standard_cost)
                                WHEN item.pricing_method = 'MANUAL_SPECIFIC_COST'
                                THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                ELSE lt.unit_cost
                            END, 0))
                        WHEN UPPER(lt.ref_type) = 'TARGET'
                        THEN ABS(COALESCE(lt.quantity, 0) * COALESCE(
                            CASE
                                WHEN item.pricing_method = 'STANDARD_COST'
                                THEN COALESCE(lt.standard_cost, item.standard_cost)
                                WHEN item.pricing_method = 'MANUAL_SPECIFIC_COST'
                                THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)
                                ELSE lt.unit_cost
                            END, 0))
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.lot_transaction lt
                ON lt.inv_header_id = ih.id
                AND lt.company_id = ih.company_id
            JOIN md_items item
                ON item.id = lt.item_id
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND lt.status <> 0
                AND ih.transaction = 'TRANSFER'
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)

            UNION ALL

            -- 6. Tách/gộp lô giữ nguyên đúng hệ giá của lô.
            SELECT
                ih.company_id,
                lh.site_id,
                lh.warehouse_id,
                lh.location_id AS location_id,
                lh.location_type AS location_type,
                lh.item_id,
                lh.unit AS unit,
                TRUE AS fixed_export,
                    CASE
                        WHEN lh.command = 'INCREASE'
                        THEN ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                            THEN COALESCE(lh.quantity, 0) * COALESCE(
                            layer.standard_cost, it.standard_cost, item.standard_cost, 0)
                            ELSE COALESCE(lh.total_amount, 0)
                        END)
                        WHEN lh.command = 'DECREASE'
                        THEN - ABS(CASE
                            WHEN COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'
                            THEN COALESCE(lh.quantity, 0) * COALESCE(
                            layer.standard_cost, it.standard_cost, item.standard_cost, 0)
                            ELSE COALESCE(lh.total_amount, 0)
                        END)
                        ELSE 0
                    END AS amount
            FROM {schema}.inv_header ih
            JOIN {schema}.lot_history lh
                ON lh.inv_header_id = ih.id
                AND lh.company_id = ih.company_id
                AND lh.action IN ('SPLIT', 'MERGE')
            LEFT JOIN {schema}.inv_transaction it
                ON it.id = lh.inv_transaction_id
                AND it.company_id = ih.company_id
            JOIN md_items item
                ON item.id = lh.item_id
            LEFT JOIN LATERAL (
                SELECT lt1.standard_cost
                FROM {schema}.lot_transaction lt1
                JOIN {schema}.inv_header source_header
                    ON source_header.id = lt1.inv_header_id
                    AND source_header.company_id = lt1.company_id
                WHERE lt1.company_id = ih.company_id
                    AND lt1.lot_id = lh.lot_id
                    AND lt1.standard_cost IS NOT NULL
                    AND lt1.standard_cost > 0
                    AND source_header.status = 1
                ORDER BY lt1.create_date ASC, lt1.id ASC
                LIMIT 1
            ) layer ON TRUE
            WHERE ih.company_id = :companyId
                AND ih.status = 1
                AND lh.status <> 0
                AND ih.trans_date >= ms.month_start
                AND ih.trans_date < LEAST(ms.month_start + interval '1 month', :asOf)
        )

        SELECT
            mm.company_id AS companyId,
            mm.site_id AS siteId,
            mm.warehouse_id AS warehouseId,
            mm.location_id AS locationId,
            mm.item_id AS itemId,
            MAX(mm.unit) AS unit,
            COALESCE(NULLIF(LOWER(mm.location_type), ''),
                CASE WHEN mm.location_id IS NULL THEN 'warehouse' ELSE 'location' END) AS locationType,
            SUM(
                CASE WHEN mm.amount > 0
                    THEN mm.amount
                    ELSE 0
                END
            ) AS importAmount,
            SUM(
                CASE WHEN mm.amount < 0 AND NOT mm.fixed_export
                    THEN ABS(mm.amount)
                    ELSE 0
                END
            ) AS exportAmount,
            SUM(
                CASE WHEN mm.amount < 0 AND mm.fixed_export
                    THEN ABS(mm.amount)
                    ELSE 0
                END
            ) AS fixedExportAmount
        FROM money_movement mm
        GROUP BY
        mm.company_id,
        mm.site_id,
        mm.warehouse_id,
        COALESCE(NULLIF(LOWER(mm.location_type), ''),
                CASE WHEN mm.location_id IS NULL THEN 'warehouse' ELSE 'location' END),
        mm.location_id,
        mm.item_id
    ) a
),
-- Ghép nguồn lượng và tiền theo bucket-tháng; không join detail accounting để tránh nhân số liệu.
-- FULL JOIN giữ cả nhóm chỉ có lượng và nhóm chỉ có tiền; phần không có được thay bằng 0.
-- Tiền giảm WAC từ nhánh nguồn không dùng làm kết quả cuối ở đây: Java tính lại bằng lượng giảm×WAC tháng.
-- IS NOT DISTINCT FROM coi hai giá trị NULL là cùng khóa, giúp ghép bucket không có vị trí.
movement_raw AS (
    SELECT
        COALESCE(q.month_date, a.month_date) AS month_date,
        COALESCE(q.siteId, a.siteId) AS site_id,
        COALESCE(q.warehouseId, a.warehouseId) AS warehouse_id,
        COALESCE(q.locationType, a.locationType) AS location_type,
        COALESCE(q.locationId, a.locationId) AS location_id,
        COALESCE(q.itemId, a.itemId) AS item_id,
        COALESCE(q.unit, a.unit) AS unit,
        COALESCE(q.importQty, 0) AS import_qty,
        COALESCE(q.exportQty, 0) AS wac_export_qty,
        COALESCE(q.fixedExportQty, 0) AS fixed_export_qty,
        COALESCE(a.importAmount, 0) AS import_amount,
        COALESCE(a.fixedExportAmount, 0) AS fixed_export_amount
    FROM qty_raw q
    FULL JOIN amount_raw a
        ON a.month_date = q.month_date
        AND a.siteId = q.siteId AND a.warehouseId = q.warehouseId
        AND a.itemId = q.itemId
        AND a.locationId IS NOT DISTINCT FROM q.locationId
        AND a.locationType IS NOT DISTINCT FROM q.locationType
        AND a.unit IS NOT DISTINCT FROM q.unit
),
-- Cộng bucket theo scope: kho bỏ key vị trí; LOCATION giữ vị trí có ID.
movement AS (
    SELECT
        month_date,
        site_id,
        warehouse_id,
            CASE WHEN rp.scope = 'LOCATION' THEN location_type END AS location_type,
            CASE WHEN rp.scope = 'LOCATION' THEN location_id END AS location_id,
        item_id,
        unit,
        SUM(import_qty) AS import_qty,
        SUM(wac_export_qty) AS wac_export_qty,
        SUM(fixed_export_qty) AS fixed_export_qty,
        SUM(import_amount) AS import_amount,
        SUM(fixed_export_amount) AS fixed_export_amount
    FROM movement_raw
    CROSS JOIN report_params rp
    WHERE rp.scope = 'WAREHOUSE' OR location_id IS NOT NULL
    GROUP BY month_date, site_id, warehouse_id,
        CASE WHEN rp.scope = 'LOCATION' THEN location_type END,
        CASE WHEN rp.scope = 'LOCATION' THEN location_id END,
    item_id, unit
),
-- Chỉ closing đúng checkpointMonth=fromMonth-1 và closed=true; không tự bù checkpoint xa hơn.
checkpoint AS (
    SELECT
        s.site_id,
        s.warehouse_id,
            CASE WHEN rp.scope = 'LOCATION' THEN s.location_type END AS location_type,
            CASE WHEN rp.scope = 'LOCATION' THEN s.location_id END AS location_id,
        s.item_id,
        COALESCE(s.unit, i.unit) AS unit,
        SUM(COALESCE(s.closing_qty, 0)) AS opening_qty,
        SUM(COALESCE(s.closing_amount, 0)) AS opening_amount,
        MAX(s.closed_date) AS data_closed_at
    FROM {schema}.warehouse_monthly_summary s
    JOIN md_items i ON i.id = s.item_id
    CROSS JOIN report_params rp
    WHERE s.company_id = :companyId AND s.month_date = :checkpointMonth AND s.closed = TRUE
        AND (rp.scope = 'WAREHOUSE' OR s.location_id IS NOT NULL)
    GROUP BY s.site_id, s.warehouse_id,
        CASE WHEN rp.scope = 'LOCATION' THEN s.location_type END,
        CASE WHEN rp.scope = 'LOCATION' THEN s.location_id END,
    s.item_id, COALESCE(s.unit, i.unit)
),
-- Hợp các key có checkpoint hoặc movement, bao gồm bucket phát sinh mới trong kỳ.
bucket_keys AS (
    SELECT
        site_id,
        warehouse_id,
        location_type,
        location_id,
        item_id,
        unit
    FROM checkpoint
    UNION
    SELECT
        site_id,
        warehouse_id,
        location_type,
        location_id,
        item_id,
        unit
    FROM movement
),
-- Trả opening checkpoint và movement từng tháng theo bucket; checkpoint_present chọn validation ở Java. SQL
-- chưa tính tiền giảm WAC cuối cùng và chưa cắt trang: Java phải tính xong toàn tập trước.
-- Ví dụ một bucket chỉ phát sinh tháng 10, kỳ tháng 9–10: vẫn tạo dòng tháng 9 và tháng 10.
-- opening_qty/amount từ checkpoint lặp trên từng dòng tháng, không cộng số đầu đó lại mỗi tháng.
-- Java dùng checkpoint ở tháng đầu rồi chuyển tồn cuối tháng trước sang tháng sau.
-- checkpoint_present cho biết có số chốt để chọn cách kiểm tra; số đầu được thay 0 không có nghĩa đã chốt 0.
dataset AS (
    SELECT
        ms.month_start::date AS month_date,
        k.*,
        COALESCE(c.opening_qty, 0) AS opening_qty,
        COALESCE(c.opening_amount, 0) AS opening_amount,
        COALESCE(m.import_qty, 0) AS import_qty,
        COALESCE(m.wac_export_qty, 0) AS wac_export_qty,
        COALESCE(m.fixed_export_qty, 0) AS fixed_export_qty,
        COALESCE(m.import_amount, 0) AS import_amount,
        COALESCE(m.fixed_export_amount, 0) AS fixed_export_amount,
        c.data_closed_at,
        (c.site_id IS NOT NULL) AS checkpoint_present
    FROM bucket_keys k CROSS JOIN month_series ms
    LEFT JOIN checkpoint c ON c.site_id = k.site_id AND c.warehouse_id = k.warehouse_id
        AND c.item_id = k.item_id AND c.location_id IS NOT DISTINCT FROM k.location_id
        AND c.location_type IS NOT DISTINCT FROM k.location_type AND c.unit IS NOT DISTINCT FROM k.unit
    LEFT JOIN movement m ON m.month_date = ms.month_start::date
        AND m.site_id = k.site_id AND m.warehouse_id = k.warehouse_id AND m.item_id = k.item_id
        AND m.location_id IS NOT DISTINCT FROM k.location_id
        AND m.location_type IS NOT DISTINCT FROM k.location_type AND m.unit IS NOT DISTINCT FROM k.unit
)
SELECT
    d.*,
    (SELECT MAX(iw.modified_date) FROM {schema}.item_warehouse iw
    WHERE iw.company_id = :companyId AND iw.status = 1) source_last_modified_at
FROM dataset d
WHERE (-1 IN (:siteIds) OR d.site_id IN (:siteIds))
    AND (-1 IN (:warehouseIds) OR d.warehouse_id IN (:warehouseIds))
    AND (:scope <> 'LOCATION' OR -1 IN (:locationIds) OR d.location_id IN (:locationIds))
    AND (:scope <> 'LOCATION' OR '#' IN (:locationTypes) OR LOWER(d.location_type) IN (:locationTypes))
    AND (-1 IN (:itemIds) OR d.item_id IN (:itemIds))
    AND ('#' IN (:units) OR UPPER(d.unit) IN (:units))
ORDER BY d.site_id, d.warehouse_id, d.location_id NULLS FIRST, d.item_id, d.unit, d.month_date
