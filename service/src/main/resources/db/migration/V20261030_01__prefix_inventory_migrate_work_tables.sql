-- Đổi sáu bảng làm việc *_migrate sang migrate_*; không sửa sáu bảng tồn kho chuẩn.
-- Dừng writer WAC/rebuild/merge phiên bản cũ trước deploy. Flyway giữ transaction toàn file.
-- RENAME giữ dữ liệu, OID, index và ràng buộc; không copy/drop hoặc tạo bảng khi chưa có nguồn.
-- Nếu cả tên cũ/mới tồn tại, chặn mọi đổi tên để đối soát, không đoán bảng nào cần giữ.
SET LOCAL lock_timeout = '5s';

DO $prefix_work_tables$
DECLARE
    conflicting_pairs TEXT;
BEGIN
    SELECT STRING_AGG(p.old_name || ' / ' || p.new_name, ', ' ORDER BY p.old_name)
    INTO conflicting_pairs
    FROM (VALUES
        ('item_site_migrate', 'migrate_item_site'),
        ('item_site_history_migrate', 'migrate_item_site_history'),
        ('item_warehouse_migrate', 'migrate_item_warehouse'),
        ('item_warehouse_history_migrate', 'migrate_item_warehouse_history'),
        ('lot_master_migrate', 'migrate_lot_master'),
        ('lot_history_migrate', 'migrate_lot_history')
    ) AS p(old_name, new_name)
    WHERE TO_REGCLASS('scm_inv_service.' || p.old_name) IS NOT NULL
      AND TO_REGCLASS('scm_inv_service.' || p.new_name) IS NOT NULL;

    IF conflicting_pairs IS NOT NULL THEN
        RAISE EXCEPTION 'Inventory migrate: cả tên bảng cũ và mới cùng tồn tại; cần đối soát trước khi đổi tên'
            USING DETAIL = conflicting_pairs;
    END IF;

    IF TO_REGCLASS('scm_inv_service.item_site_migrate') IS NOT NULL THEN
        ALTER TABLE scm_inv_service.item_site_migrate RENAME TO migrate_item_site;
    END IF;
    IF TO_REGCLASS('scm_inv_service.item_site_history_migrate') IS NOT NULL THEN
        ALTER TABLE scm_inv_service.item_site_history_migrate RENAME TO migrate_item_site_history;
    END IF;
    IF TO_REGCLASS('scm_inv_service.item_warehouse_migrate') IS NOT NULL THEN
        ALTER TABLE scm_inv_service.item_warehouse_migrate RENAME TO migrate_item_warehouse;
    END IF;
    IF TO_REGCLASS('scm_inv_service.item_warehouse_history_migrate') IS NOT NULL THEN
        ALTER TABLE scm_inv_service.item_warehouse_history_migrate RENAME TO migrate_item_warehouse_history;
    END IF;
    IF TO_REGCLASS('scm_inv_service.lot_master_migrate') IS NOT NULL THEN
        ALTER TABLE scm_inv_service.lot_master_migrate RENAME TO migrate_lot_master;
    END IF;
    IF TO_REGCLASS('scm_inv_service.lot_history_migrate') IS NOT NULL THEN
        ALTER TABLE scm_inv_service.lot_history_migrate RENAME TO migrate_lot_history;
    END IF;
END
$prefix_work_tables$;
