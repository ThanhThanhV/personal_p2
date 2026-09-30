-- Chu ky nay loai bo PK/FK do code ung dung quan ly identity va quan he.
-- IF EXISTS de an toan voi database da chay cac migration truoc do va voi
-- database moi chay cac file da duoc sua bo constraint ngay tu dau.

ALTER TABLE scm_inv_service.lot_binding
    DROP CONSTRAINT IF EXISTS lot_binding_catalog_fk,
    DROP CONSTRAINT IF EXISTS lot_binding_item_fk;

ALTER TABLE scm_inv_service.inv_transaction
    DROP CONSTRAINT IF EXISTS inv_transaction_selected_lot_catalog_fk;

ALTER TABLE scm_inv_service.lot_master
    DROP CONSTRAINT IF EXISTS lot_master_catalog_fk,
    DROP CONSTRAINT IF EXISTS lot_master_binding_fk;

ALTER TABLE scm_inv_service.lot_catalog
    DROP CONSTRAINT IF EXISTS lot_catalog_pkey;

ALTER TABLE scm_inv_service.lot_binding
    DROP CONSTRAINT IF EXISTS lot_binding_pkey;

ALTER TABLE scm_inv_service.serial
    DROP CONSTRAINT IF EXISTS serial_pkey;

ALTER TABLE scm_inv_service.serial_inventory
    DROP CONSTRAINT IF EXISTS serial_inventory_pkey;

ALTER TABLE scm_inv_service.serial_transaction
    DROP CONSTRAINT IF EXISTS serial_transaction_pkey;

ALTER TABLE scm_inv_service.item_exchange_history
    DROP CONSTRAINT IF EXISTS item_exchange_history_pkey;
