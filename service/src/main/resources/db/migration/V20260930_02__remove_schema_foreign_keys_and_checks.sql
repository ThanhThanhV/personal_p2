-- Xoa co dieu kien cac khoa ngoai va CHECK do cac migration cu co the da tao.
-- Khong dong vao PK, index, cot hay du lieu; code ung dung la noi kiem tra invariant.
DO $$
DECLARE
    c RECORD;
BEGIN
    FOR c IN
        SELECT * FROM (VALUES
            ('scm_inv_service.lot_binding', 'lot_binding_catalog_fk'),
            ('scm_inv_service.lot_binding', 'lot_binding_item_fk'),
            ('scm_inv_service.inv_transaction', 'inv_transaction_selected_lot_catalog_fk'),
            ('scm_inv_service.lot_master', 'lot_master_catalog_fk'),
            ('scm_inv_service.lot_master', 'lot_master_binding_fk'),
            ('scm_inv_service.lot_catalog', 'lot_catalog_valid_range_chk'),
            ('scm_inv_service.lot_catalog', 'lot_catalog_expiry_chk'),
            ('scm_inv_service.lot_catalog', 'lot_catalog_status_chk'),
            ('scm_inv_service.lot_catalog', 'lot_catalog_code_format_chk'),
            ('scm_inv_service.lot_binding', 'lot_binding_level_chk'),
            ('scm_inv_service.lot_binding', 'lot_binding_state_chk'),
            ('scm_inv_service.lot_binding', 'lot_binding_status_chk'),
            ('scm_inv_service.lot_binding', 'lot_binding_dimension_chk'),
            ('scm_inv_service.inv_transaction', 'inv_transaction_manual_lot_selection_chk'),
            ('scm_inv_service.item', 'ck_item_supplier_serial_requires_serial'),
            ('scm_inv_service.item', 'ck_item_serial_supplier_requires_serial'),
            ('scm_inv_service.serial', 'ck_serial_code_format'),
            ('scm_inv_service.serial', 'ck_supplier_serial_code_format'),
            ('scm_inv_service.serial', 'ck_serial_source_type'),
            ('scm_inv_service.serial', 'ck_serial_state'),
            ('scm_inv_service.serial', 'ck_supplier_serial_code_required'),
            ('scm_inv_service.serial_inventory', 'ck_serial_inventory_quantity'),
            ('scm_inv_service.serial_inventory', 'ck_serial_inventory_state'),
            ('scm_inv_service.serial_transaction', 'ck_serial_transaction_quantity'),
            ('scm_inv_service.serial_transaction', 'ck_serial_transaction_state'),
            ('scm_inv_service.serial_transaction', 'ck_serial_transaction_transformation_type'),
            ('scm_inv_service.serial_transaction', 'ck_serial_transaction_relation_type'),
            ('scm_inv_service.serial_transaction', 'ck_serial_transaction_transformation_complete'),
            ('scm_inv_service.item_exchange_history', 'item_exchange_history_source_chk'),
            ('scm_inv_service.item_exchange_history', 'item_exchange_history_rate_positive_chk')
        ) AS x(table_name, constraint_name)
    LOOP
        IF to_regclass(c.table_name) IS NOT NULL
           AND EXISTS (
               SELECT 1
               FROM pg_constraint pc
               WHERE pc.conrelid = c.table_name::regclass
                 AND pc.conname = c.constraint_name
           ) THEN
            EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', c.table_name, c.constraint_name);
        END IF;
    END LOOP;
END $$;
