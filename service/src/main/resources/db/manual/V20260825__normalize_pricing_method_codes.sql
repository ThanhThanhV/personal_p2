BEGIN;

-- Quy hoạch phương pháp tính giá của hàng hóa về bộ mã chính thức.
UPDATE scm_inv_service.item
SET pricing_method = CASE UPPER(TRIM(pricing_method))
    WHEN 'SC' THEN 'STANDARD_COST'
    WHEN 'AVERAGE' THEN 'MOVING_AVERAGE'
    WHEN 'AVG' THEN 'MOVING_AVERAGE'
    WHEN 'MONTH_AVERAGE' THEN 'AVERAGE_PERIOD'
    WHEN 'MONTHLY_AVERAGE' THEN 'AVERAGE_PERIOD'
    WHEN 'PERIODIC_AVERAGE' THEN 'AVERAGE_PERIOD'
    ELSE UPPER(TRIM(pricing_method))
END
WHERE pricing_method IS NOT NULL;

-- Giữ nguyên ý nghĩa snapshot lịch sử, chỉ đổi mã cũ sang mã chính thức tương ứng.
UPDATE scm_inv_service.inv_transaction
SET pricing_method = CASE UPPER(TRIM(pricing_method))
    WHEN 'SC' THEN 'STANDARD_COST'
    WHEN 'AVERAGE' THEN 'MOVING_AVERAGE'
    WHEN 'AVG' THEN 'MOVING_AVERAGE'
    WHEN 'MONTH_AVERAGE' THEN 'AVERAGE_PERIOD'
    WHEN 'MONTHLY_AVERAGE' THEN 'AVERAGE_PERIOD'
    WHEN 'PERIODIC_AVERAGE' THEN 'AVERAGE_PERIOD'
    ELSE UPPER(TRIM(pricing_method))
END
WHERE pricing_method IS NOT NULL;

-- Chỉ transaction chưa có snapshot mới lấy phương pháp hiện tại của Item.
UPDATE scm_inv_service.inv_transaction tx
SET pricing_method = item.pricing_method
FROM scm_inv_service.item item
WHERE item.company_id = tx.company_id
  AND item.id = tx.item_id
  AND tx.pricing_method IS NULL;

-- Chuẩn hóa dữ liệu cấu hình và kết quả định giá kỳ nếu các bảng đã tồn tại.
UPDATE scm_inv_service.pricing_config_method
SET pricing_method = CASE UPPER(TRIM(pricing_method))
    WHEN 'SC' THEN 'STANDARD_COST'
    WHEN 'AVERAGE' THEN 'MOVING_AVERAGE'
    WHEN 'AVG' THEN 'MOVING_AVERAGE'
    WHEN 'MONTH_AVERAGE' THEN 'AVERAGE_PERIOD'
    WHEN 'MONTHLY_AVERAGE' THEN 'AVERAGE_PERIOD'
    WHEN 'PERIODIC_AVERAGE' THEN 'AVERAGE_PERIOD'
    ELSE UPPER(TRIM(pricing_method))
END
WHERE pricing_method IS NOT NULL;

UPDATE scm_inv_service.pricing_period_balance
SET pricing_method = CASE UPPER(TRIM(pricing_method))
    WHEN 'SC' THEN 'STANDARD_COST'
    WHEN 'AVERAGE' THEN 'MOVING_AVERAGE'
    WHEN 'AVG' THEN 'MOVING_AVERAGE'
    WHEN 'MONTH_AVERAGE' THEN 'AVERAGE_PERIOD'
    WHEN 'MONTHLY_AVERAGE' THEN 'AVERAGE_PERIOD'
    WHEN 'PERIODIC_AVERAGE' THEN 'AVERAGE_PERIOD'
    ELSE UPPER(TRIM(pricing_method))
END
WHERE pricing_method IS NOT NULL;

COMMIT;

-- Sau khi chạy, kết quả truy vấn này phải rỗng.
SELECT source_table, pricing_method, record_count
FROM (
    SELECT 'item' AS source_table, pricing_method, COUNT(*) AS record_count
    FROM scm_inv_service.item
    WHERE pricing_method IS NULL
       OR pricing_method NOT IN (
           'NO_COST', 'STANDARD_COST', 'LOT', 'MOVING_AVERAGE',
           'AVERAGE_PERIOD', 'FIFO', 'LIFO', 'FEFO'
       )
    GROUP BY pricing_method

    UNION ALL

    SELECT 'inv_transaction', pricing_method, COUNT(*)
    FROM scm_inv_service.inv_transaction
    WHERE pricing_method IS NULL
       OR pricing_method NOT IN (
           'NO_COST', 'STANDARD_COST', 'LOT', 'MOVING_AVERAGE',
           'AVERAGE_PERIOD', 'FIFO', 'LIFO', 'FEFO'
       )
    GROUP BY pricing_method
) invalid_pricing_method
ORDER BY source_table, pricing_method;

-- Hàng STANDARD_COST bắt buộc phải có giá chuẩn dương; kết quả phải rỗng.
SELECT company_id, id, code, standard_cost
FROM scm_inv_service.item
WHERE pricing_method = 'STANDARD_COST'
  AND COALESCE(standard_cost, 0) <= 0
ORDER BY company_id, id;
