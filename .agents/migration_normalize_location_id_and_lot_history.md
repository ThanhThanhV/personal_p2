# Migration: Normalize location ID and Lot History reference

Migration PostgreSQL này:

- Đặt location_id = NULL khi location_id = warehouse_id.
- Áp dụng cho tám bảng:
  - item_warehouse
  - item_warehouse_history
  - lot_master
  - lot_history
  - inv_transaction
  - lot_transaction
  - item_warehouse_allocation
  - warehouse_monthly_summary
- Thêm lot_history.lot_id nếu chưa tồn tại.
- Backfill lot_history.lot_id từ cột cũ lot_master_id.
- Giữ lại lot_master_id để kiểm tra và rollback.

## Lưu ý

- Schema mặc định: scm_inv_service.
- Nên backup và dừng các job ghi dữ liệu trong thời gian chạy.
- item_warehouse_history, lot_history và warehouse_monthly_summary có thể là bảng phân vùng lớn; inv_transaction và lot_transaction cũng có thể có nhiều dữ liệu. Chạy trong khung bảo trì.
- Script idempotent và không ghi đè lot_id đã có giá trị.

## 1. Kiểm tra trước migration

~~~sql
SELECT 'item_warehouse' AS table_name, COUNT(*) AS affected_rows
FROM scm_inv_service.item_warehouse
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'item_warehouse_history', COUNT(*)
FROM scm_inv_service.item_warehouse_history
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'lot_master', COUNT(*)
FROM scm_inv_service.lot_master
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'lot_history', COUNT(*)
FROM scm_inv_service.lot_history
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'inv_transaction', COUNT(*)
FROM scm_inv_service.inv_transaction
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'lot_transaction', COUNT(*)
FROM scm_inv_service.lot_transaction
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'item_warehouse_allocation', COUNT(*)
FROM scm_inv_service.item_warehouse_allocation
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'warehouse_monthly_summary', COUNT(*)
FROM scm_inv_service.warehouse_monthly_summary
WHERE location_id IS NOT NULL AND location_id = warehouse_id;
~~~

Kiểm tra cột Lot History:

~~~sql
SELECT column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'scm_inv_service'
  AND table_name = 'lot_history'
  AND column_name IN ('lot_id', 'lot_master_id')
ORDER BY column_name;
~~~

## 2. Chạy migration

~~~sql
BEGIN;

SET LOCAL lock_timeout = '30s';
SET LOCAL statement_timeout = '0';

-- ALTER bảng cha sẽ bổ sung cột cho các partition của lot_history.
ALTER TABLE scm_inv_service.lot_history
    ADD COLUMN IF NOT EXISTS lot_id BIGINT;

-- Dynamic SQL giúp script vẫn chạy khi môi trường không còn lot_master_id.
DO $migration$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND table_name = 'lot_history'
          AND column_name = 'lot_master_id'
    ) THEN
        EXECUTE '
            UPDATE scm_inv_service.lot_history
            SET lot_id = lot_master_id
            WHERE lot_id IS NULL
              AND lot_master_id IS NOT NULL
        ';
    END IF;
END
$migration$;

UPDATE scm_inv_service.item_warehouse
SET location_id = NULL
WHERE location_id IS NOT NULL
  AND location_id = warehouse_id;

UPDATE scm_inv_service.item_warehouse_history
SET location_id = NULL
WHERE location_id IS NOT NULL
  AND location_id = warehouse_id;

UPDATE scm_inv_service.lot_master
SET location_id = NULL
WHERE location_id IS NOT NULL
  AND location_id = warehouse_id;

UPDATE scm_inv_service.lot_history
SET location_id = NULL
WHERE location_id IS NOT NULL
  AND location_id = warehouse_id;

UPDATE scm_inv_service.inv_transaction
SET location_id = NULL
WHERE location_id IS NOT NULL
  AND location_id = warehouse_id;

UPDATE scm_inv_service.lot_transaction
SET location_id = NULL
WHERE location_id IS NOT NULL
  AND location_id = warehouse_id;

UPDATE scm_inv_service.item_warehouse_allocation
SET location_id = NULL
WHERE location_id IS NOT NULL
  AND location_id = warehouse_id;

UPDATE scm_inv_service.warehouse_monthly_summary
SET location_id = NULL
WHERE location_id IS NOT NULL
  AND location_id = warehouse_id;

-- Rollback toàn bộ nếu vẫn còn location_id trùng warehouse_id hoặc backfill thiếu.
DO $validation$
DECLARE
    invalid_location_count BIGINT;
    missing_lot_id_count BIGINT;
BEGIN
    SELECT SUM(affected_rows)
    INTO invalid_location_count
    FROM (
        SELECT COUNT(*) AS affected_rows
        FROM scm_inv_service.item_warehouse
        WHERE location_id IS NOT NULL AND location_id = warehouse_id
        UNION ALL
        SELECT COUNT(*)
        FROM scm_inv_service.item_warehouse_history
        WHERE location_id IS NOT NULL AND location_id = warehouse_id
        UNION ALL
        SELECT COUNT(*)
        FROM scm_inv_service.lot_master
        WHERE location_id IS NOT NULL AND location_id = warehouse_id
        UNION ALL
        SELECT COUNT(*)
        FROM scm_inv_service.lot_history
        WHERE location_id IS NOT NULL AND location_id = warehouse_id
        UNION ALL
        SELECT COUNT(*)
        FROM scm_inv_service.inv_transaction
        WHERE location_id IS NOT NULL AND location_id = warehouse_id
        UNION ALL
        SELECT COUNT(*)
        FROM scm_inv_service.lot_transaction
        WHERE location_id IS NOT NULL AND location_id = warehouse_id
        UNION ALL
        SELECT COUNT(*)
        FROM scm_inv_service.item_warehouse_allocation
        WHERE location_id IS NOT NULL AND location_id = warehouse_id
        UNION ALL
        SELECT COUNT(*)
        FROM scm_inv_service.warehouse_monthly_summary
        WHERE location_id IS NOT NULL AND location_id = warehouse_id
    ) invalid_locations;

    IF invalid_location_count > 0 THEN
        RAISE EXCEPTION
            'Location normalization failed: % invalid rows remain',
            invalid_location_count;
    END IF;

    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND table_name = 'lot_history'
          AND column_name = 'lot_master_id'
    ) THEN
        EXECUTE '
            SELECT COUNT(*)
            FROM scm_inv_service.lot_history
            WHERE lot_master_id IS NOT NULL
              AND lot_id IS NULL
        '
        INTO missing_lot_id_count;

        IF missing_lot_id_count > 0 THEN
            RAISE EXCEPTION
                'Lot History backfill failed: % rows still have empty lot_id',
                missing_lot_id_count;
        END IF;
    END IF;
END
$validation$;

COMMIT;
~~~

## 3. Tạo index cho lot_id

lot_history có thể là bảng phân vùng nên tạo index thường trong khung bảo trì:

~~~sql
CREATE INDEX IF NOT EXISTS lot_history_idx_lot_id
    ON scm_inv_service.lot_history (company_id, lot_id, trans_date);
~~~

## 4. Kiểm tra sau migration

Kết quả phải bằng 0 cho cả tám bảng:

~~~sql
SELECT 'item_warehouse' AS table_name, COUNT(*) AS invalid_rows
FROM scm_inv_service.item_warehouse
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'item_warehouse_history', COUNT(*)
FROM scm_inv_service.item_warehouse_history
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'lot_master', COUNT(*)
FROM scm_inv_service.lot_master
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'lot_history', COUNT(*)
FROM scm_inv_service.lot_history
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'inv_transaction', COUNT(*)
FROM scm_inv_service.inv_transaction
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'lot_transaction', COUNT(*)
FROM scm_inv_service.lot_transaction
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'item_warehouse_allocation', COUNT(*)
FROM scm_inv_service.item_warehouse_allocation
WHERE location_id IS NOT NULL AND location_id = warehouse_id
UNION ALL
SELECT 'warehouse_monthly_summary', COUNT(*)
FROM scm_inv_service.warehouse_monthly_summary
WHERE location_id IS NOT NULL AND location_id = warehouse_id;
~~~

Kiểm tra backfill khi lot_master_id vẫn còn:

~~~sql
DO $verification$
DECLARE
    missing_lot_id_count BIGINT;
    mismatched_lot_id_count BIGINT;
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND table_name = 'lot_history'
          AND column_name = 'lot_master_id'
    ) THEN
        EXECUTE '
            SELECT
                COUNT(*) FILTER (
                    WHERE lot_master_id IS NOT NULL AND lot_id IS NULL
                ),
                COUNT(*) FILTER (
                    WHERE lot_master_id IS NOT NULL
                      AND lot_id IS NOT NULL
                      AND lot_id <> lot_master_id
                )
            FROM scm_inv_service.lot_history
        '
        INTO missing_lot_id_count, mismatched_lot_id_count;

        RAISE NOTICE
            'missing lot_id: %, mismatched lot_id: %',
            missing_lot_id_count,
            mismatched_lot_id_count;
    ELSE
        RAISE NOTICE 'lot_master_id does not exist; no legacy comparison required';
    END IF;
END
$verification$;
~~~

missing lot_id phải bằng 0. mismatched lot_id có thể khác 0 nếu ứng dụng đã ghi lot_id hợp lệ trước migration; script không ghi đè giá trị mới.

## 5. Xóa cột cũ sau khi ổn định

Chỉ chạy sau khi xác nhận toàn bộ code và query không còn dùng lot_master_id:

~~~sql
ALTER TABLE scm_inv_service.lot_history
    DROP COLUMN IF EXISTS lot_master_id;
~~~

