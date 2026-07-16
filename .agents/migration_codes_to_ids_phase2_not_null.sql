-- Phase 2: khóa chặt dữ liệu sau khi phase 1 đã backfill code -> id.
-- Không chạy file này nếu báo cáo orphan cuối phase 1 còn bất kỳ bản ghi nào.
--
-- Quy tắc nghiệp vụ:
--   item_id, site_id, warehouse_id: bắt buộc tại mọi bảng có các cột này.
--   location_id, lot_id: được phép null.

DO $$
DECLARE
    column_record RECORD;
    null_count BIGINT;
BEGIN
    FOR column_record IN
        SELECT table_name, column_name
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND column_name IN ('item_id', 'site_id', 'warehouse_id')
          AND is_nullable = 'YES'
    LOOP
        EXECUTE format(
            'SELECT COUNT(*) FROM scm_inv_service.%I WHERE %I IS NULL',
            column_record.table_name,
            column_record.column_name
        ) INTO null_count;

        IF null_count > 0 THEN
            RAISE EXCEPTION
                'Không thể đặt NOT NULL: bảng %.% còn % bản ghi null',
                column_record.table_name,
                column_record.column_name,
                null_count;
        END IF;
    END LOOP;
END
$$;

-- Finalize lot_history only after phase 1 copied every legacy relation.
DO $migration$
DECLARE
    orphan_count BIGINT;
BEGIN
    SELECT COUNT(*)
    INTO orphan_count
    FROM scm_inv_service.lot_history lh
    LEFT JOIN scm_inv_service.lot_master lm
      ON lm.id = lh.lot_id
     AND lm.company_id = lh.company_id
    WHERE lh.lot_id IS NOT NULL
      AND lm.id IS NULL;

    IF orphan_count > 0 THEN
        RAISE EXCEPTION 'Cannot finalize lot_history.lot_id: % orphan rows found', orphan_count;
    END IF;

    CREATE INDEX IF NOT EXISTS lot_history_idx_lot
        ON scm_inv_service.lot_history (company_id, lot_id, trans_date);

    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND table_name = 'lot_history'
          AND column_name = 'lot_master_id'
    ) THEN
        ALTER TABLE scm_inv_service.lot_history DROP COLUMN lot_master_id;
    END IF;
END
$migration$;

DO $$
DECLARE
    column_record RECORD;
BEGIN
    FOR column_record IN
        SELECT table_name, column_name
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND column_name IN ('item_id', 'site_id', 'warehouse_id')
          AND is_nullable = 'YES'
    LOOP
        EXECUTE format(
            'ALTER TABLE scm_inv_service.%I ALTER COLUMN %I SET NOT NULL',
            column_record.table_name,
            column_record.column_name
        );
    END LOOP;
END
$$;
