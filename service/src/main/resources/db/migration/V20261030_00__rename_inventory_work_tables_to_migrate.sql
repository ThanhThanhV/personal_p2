-- Bridge bảng làm việc legacy *_v2 -> *_migrate trước bước prefix V20261030_01.
-- Sáu bảng chuẩn vẫn là item_site, item_site_history, item_warehouse,
-- item_warehouse_history, lot_master, lot_history; không đổi tên/ghi dữ liệu các bảng chuẩn.
-- Flyway quản lý transaction toàn file. Dừng các job WAC/rebuild/merge cũ trước deploy.
-- Chỉ RENAME bảng đã có: giữ nguyên dữ liệu, OID, index và các ràng buộc hiện hữu.
-- Chưa có bảng cũ/mới: không tạo tại startup, runtime dựng migrate_* khi cần.
-- migrate_* đã có do vận hành SQL: giữ bộ *_v2 cũ, không tạo lại stage *_migrate.
-- Chưa có migrate_* và cả *_v2/*_migrate tồn tại: chặn trước mọi RENAME để đối soát.
-- Nếu gặp lỗi trùng tên, đối soát hai bảng rồi xử lý tên bằng kế hoạch riêng và retry.
-- Không tạo helper object, không DROP/COPY dữ liệu và không sửa checksum migration cũ.
SET LOCAL lock_timeout = '5s';

DO $rename_work_tables$
DECLARE
    conflicting_pairs TEXT;
BEGIN
    SELECT STRING_AGG(p.old_name || ' / ' || p.new_name, ', ' ORDER BY p.old_name)
    INTO conflicting_pairs
    FROM (VALUES
        ('item_site_v2', 'item_site_migrate', 'migrate_item_site'),
        ('item_site_history_v2', 'item_site_history_migrate', 'migrate_item_site_history'),
        ('item_warehouse_v2', 'item_warehouse_migrate', 'migrate_item_warehouse'),
        ('item_warehouse_history_v2', 'item_warehouse_history_migrate', 'migrate_item_warehouse_history'),
        ('lot_master_v2', 'lot_master_migrate', 'migrate_lot_master'),
        ('lot_history_v2', 'lot_history_migrate', 'migrate_lot_history')
    ) AS p(old_name, new_name, final_name)
    WHERE TO_REGCLASS('scm_inv_service.' || p.old_name) IS NOT NULL
      AND TO_REGCLASS('scm_inv_service.' || p.new_name) IS NOT NULL
      AND TO_REGCLASS('scm_inv_service.' || p.final_name) IS NULL;

    IF conflicting_pairs IS NOT NULL THEN
        RAISE EXCEPTION 'Inventory migrate: cả tên bảng cũ và mới cùng tồn tại; cần đối soát trước khi đổi tên'
            USING DETAIL = conflicting_pairs;
    END IF;

    IF TO_REGCLASS('scm_inv_service.item_site_v2') IS NOT NULL
        AND TO_REGCLASS('scm_inv_service.migrate_item_site') IS NULL THEN
        ALTER TABLE scm_inv_service.item_site_v2 RENAME TO item_site_migrate;
    END IF;
    IF TO_REGCLASS('scm_inv_service.item_site_history_v2') IS NOT NULL
        AND TO_REGCLASS('scm_inv_service.migrate_item_site_history') IS NULL THEN
        ALTER TABLE scm_inv_service.item_site_history_v2 RENAME TO item_site_history_migrate;
    END IF;
    IF TO_REGCLASS('scm_inv_service.item_warehouse_v2') IS NOT NULL
        AND TO_REGCLASS('scm_inv_service.migrate_item_warehouse') IS NULL THEN
        ALTER TABLE scm_inv_service.item_warehouse_v2 RENAME TO item_warehouse_migrate;
    END IF;
    IF TO_REGCLASS('scm_inv_service.item_warehouse_history_v2') IS NOT NULL
        AND TO_REGCLASS('scm_inv_service.migrate_item_warehouse_history') IS NULL THEN
        ALTER TABLE scm_inv_service.item_warehouse_history_v2 RENAME TO item_warehouse_history_migrate;
    END IF;
    IF TO_REGCLASS('scm_inv_service.lot_master_v2') IS NOT NULL
        AND TO_REGCLASS('scm_inv_service.migrate_lot_master') IS NULL THEN
        ALTER TABLE scm_inv_service.lot_master_v2 RENAME TO lot_master_migrate;
    END IF;
    IF TO_REGCLASS('scm_inv_service.lot_history_v2') IS NOT NULL
        AND TO_REGCLASS('scm_inv_service.migrate_lot_history') IS NULL THEN
        ALTER TABLE scm_inv_service.lot_history_v2 RENAME TO lot_history_migrate;
    END IF;
END
$rename_work_tables$;

-- Bảng migrate có sẵn cũng phải có cột NSX để merge bảo toàn ngày lô như bảng chuẩn.
-- Không backfill ngày; NULL vẫn hợp lệ cho hàng không quản lý HSD.
ALTER TABLE IF EXISTS scm_inv_service.lot_master_migrate
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ;
