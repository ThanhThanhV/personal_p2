-- MIGRATION SCRIPT FOR PARTITIONED TABLES: lot_history, item_warehouse_history, item_site_history
-- Execute this script directly in your database client (e.g., DBeaver, pgAdmin)
-- Date: 2026-06-24

-- ============================================================================
-- 1. TABLE: lot_history
-- ============================================================================

-- Step 1: Drop old ID-based indexes on the parent table
DROP INDEX IF EXISTS scm_inv_service.lot_history_idx_main;
DROP INDEX IF EXISTS scm_inv_service.lot_history_idx_stock_key;
DROP INDEX IF EXISTS scm_inv_service.lot_history_idx_item;
DROP INDEX IF EXISTS scm_inv_service.lot_history_idx_warehouse;
DROP INDEX IF EXISTS scm_inv_service.lot_history_idx_location;
DROP INDEX IF EXISTS scm_inv_service.lot_history_idx_lot_master;

-- Step 2: Add new code-based columns to the partitioned parent table
ALTER TABLE scm_inv_service.lot_history ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_history ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_history ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_history ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_history ADD COLUMN IF NOT EXISTS lot_code VARCHAR(255);

-- Step 3: Populate new code-based columns from old ID columns
UPDATE scm_inv_service.lot_history lh SET site_code = s.code FROM scm_inv_service.site s WHERE lh.site_id = s.id AND lh.site_code IS NULL;
UPDATE scm_inv_service.lot_history lh SET warehouse_code = w.code FROM scm_inv_service.warehouse w WHERE lh.warehouse_id = w.id AND lh.warehouse_code IS NULL;
UPDATE scm_inv_service.lot_history lh SET item_code = i.code FROM scm_inv_service.item i WHERE lh.item_id = i.id AND lh.item_code IS NULL;
UPDATE scm_inv_service.lot_history lh SET location_code = wl.code FROM scm_inv_service.warehouse_location wl WHERE lh.location_id = wl.id AND lh.location_code IS NULL;
UPDATE scm_inv_service.lot_history SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;
UPDATE scm_inv_service.lot_history lh SET lot_code = lm.code FROM scm_inv_service.lot_master lm WHERE lm.id = lh.lot_master_id AND lh.lot_code IS NULL;

-- Step 4: Create new code-based indexes on the parent table
CREATE INDEX IF NOT EXISTS lot_history_idx_main ON scm_inv_service.lot_history (company_id, trans_date, site_code, warehouse_code, item_code);
CREATE INDEX IF NOT EXISTS lot_history_idx_stock_key ON scm_inv_service.lot_history (company_id, item_code, site_code, warehouse_code, location_code);
CREATE INDEX IF NOT EXISTS lot_history_idx_item ON scm_inv_service.lot_history (company_id, item_code, trans_date);
CREATE INDEX IF NOT EXISTS lot_history_idx_warehouse ON scm_inv_service.lot_history (company_id, warehouse_code, trans_date);
CREATE INDEX IF NOT EXISTS lot_history_idx_location ON scm_inv_service.lot_history (company_id, warehouse_code, location_code, trans_date);
CREATE INDEX IF NOT EXISTS lot_history_idx_lot_master ON scm_inv_service.lot_history (company_id, lot_master_id, trans_date);


-- ============================================================================
-- 2. TABLE: item_warehouse_history
-- ============================================================================

-- Step 1: Drop old ID-based indexes on the parent table
DROP INDEX IF EXISTS scm_inv_service.item_warehouse_history_idx_main;
DROP INDEX IF EXISTS scm_inv_service.item_warehouse_history_idx_stock_key;
DROP INDEX IF EXISTS scm_inv_service.item_warehouse_history_idx_item;
DROP INDEX IF EXISTS scm_inv_service.item_warehouse_history_idx_warehouse;
DROP INDEX IF EXISTS scm_inv_service.item_warehouse_history_idx_location;

-- Step 2: Add new code-based columns to the partitioned parent table
ALTER TABLE scm_inv_service.item_warehouse_history ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);
ALTER TABLE scm_inv_service.item_warehouse_history ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255);
ALTER TABLE scm_inv_service.item_warehouse_history ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);
ALTER TABLE scm_inv_service.item_warehouse_history ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);

-- Step 3: Populate new code-based columns from old ID columns
UPDATE scm_inv_service.item_warehouse_history iwh SET site_code = s.code FROM scm_inv_service.site s WHERE iwh.site_id = s.id AND iwh.site_code IS NULL;
UPDATE scm_inv_service.item_warehouse_history iwh SET warehouse_code = w.code FROM scm_inv_service.warehouse w WHERE iwh.warehouse_id = w.id AND iwh.warehouse_code IS NULL;
UPDATE scm_inv_service.item_warehouse_history iwh SET item_code = i.code FROM scm_inv_service.item i WHERE iwh.item_id = i.id AND iwh.item_code IS NULL;
UPDATE scm_inv_service.item_warehouse_history iwh SET location_code = wl.code FROM scm_inv_service.warehouse_location wl WHERE iwh.location_id = wl.id AND iwh.location_code IS NULL;
UPDATE scm_inv_service.item_warehouse_history SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

-- Step 4: Create new code-based indexes on the parent table
CREATE INDEX IF NOT EXISTS item_warehouse_history_idx_main ON scm_inv_service.item_warehouse_history (company_id, trans_date, site_code, warehouse_code, item_code);
CREATE INDEX IF NOT EXISTS item_warehouse_history_idx_stock_key ON scm_inv_service.item_warehouse_history (company_id, item_code, site_code, warehouse_code, location_code);
CREATE INDEX IF NOT EXISTS item_warehouse_history_idx_item ON scm_inv_service.item_warehouse_history (company_id, item_code, trans_date);
CREATE INDEX IF NOT EXISTS item_warehouse_history_idx_warehouse ON scm_inv_service.item_warehouse_history (company_id, warehouse_code, trans_date);
CREATE INDEX IF NOT EXISTS item_warehouse_history_idx_location ON scm_inv_service.item_warehouse_history (company_id, warehouse_code, location_code, trans_date);


-- ============================================================================
-- 3. TABLE: item_site_history
-- ============================================================================

-- Step 1: Drop old ID-based indexes on the parent table
DROP INDEX IF EXISTS scm_inv_service.item_site_history_idx_main;
DROP INDEX IF EXISTS scm_inv_service.item_site_history_idx_stock_key;
DROP INDEX IF EXISTS scm_inv_service.item_site_history_idx_item;
DROP INDEX IF EXISTS scm_inv_service.item_site_history_idx_site;

-- Step 2: Add new code-based columns to the partitioned parent table
ALTER TABLE scm_inv_service.item_site_history ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);
ALTER TABLE scm_inv_service.item_site_history ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);

-- Step 3: Populate new code-based columns from old ID columns
UPDATE scm_inv_service.item_site_history ish SET site_code = s.code FROM scm_inv_service.site s WHERE ish.site_id = s.id AND ish.site_code IS NULL;
UPDATE scm_inv_service.item_site_history ish SET item_code = i.code FROM scm_inv_service.item i WHERE ish.item_id = i.id AND ish.item_code IS NULL;

-- Step 4: Create new code-based indexes on the parent table
CREATE INDEX IF NOT EXISTS item_site_history_idx_main ON scm_inv_service.item_site_history (company_id, create_date, site_code, item_code);
CREATE INDEX IF NOT EXISTS item_site_history_idx_stock_key ON scm_inv_service.item_site_history (company_id, item_code, site_code);
CREATE INDEX IF NOT EXISTS item_site_history_idx_item ON scm_inv_service.item_site_history (company_id, item_code, create_date);
CREATE INDEX IF NOT EXISTS item_site_history_idx_site ON scm_inv_service.item_site_history (company_id, site_code, create_date);


-- ============================================================================
-- 4. TABLE: warehouse_monthly_summary
-- ============================================================================

-- Step 1: Drop old ID-based constraint and indexes on the parent table
ALTER TABLE scm_inv_service.warehouse_monthly_summary DROP CONSTRAINT IF EXISTS warehouse_monthly_summary_unq;
DROP INDEX IF EXISTS scm_inv_service.warehouse_monthly_summary_idx_main;
DROP INDEX IF EXISTS scm_inv_service.warehouse_monthly_summary_idx_item;
DROP INDEX IF EXISTS scm_inv_service.warehouse_monthly_summary_idx_warehouse;
DROP INDEX IF EXISTS scm_inv_service.warehouse_monthly_summary_idx_location;
DROP INDEX IF EXISTS scm_inv_service.warehouse_monthly_summary_idx_site;

-- Step 2: Add new code-based columns to the partitioned parent table
ALTER TABLE scm_inv_service.warehouse_monthly_summary ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);
ALTER TABLE scm_inv_service.warehouse_monthly_summary ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255);
ALTER TABLE scm_inv_service.warehouse_monthly_summary ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);
ALTER TABLE scm_inv_service.warehouse_monthly_summary ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);

-- Step 3: Populate new code-based columns from old ID columns
UPDATE scm_inv_service.warehouse_monthly_summary wms SET site_code = s.code FROM scm_inv_service.site s WHERE wms.site_id = s.id AND wms.site_code IS NULL;
UPDATE scm_inv_service.warehouse_monthly_summary wms SET warehouse_code = w.code FROM scm_inv_service.warehouse w WHERE wms.warehouse_id = w.id AND wms.warehouse_code IS NULL;
UPDATE scm_inv_service.warehouse_monthly_summary wms SET location_code = wl.code FROM scm_inv_service.warehouse_location wl WHERE wms.location_id = wl.id AND wms.location_code IS NULL;
UPDATE scm_inv_service.warehouse_monthly_summary SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;
UPDATE scm_inv_service.warehouse_monthly_summary wms SET item_code = i.code FROM scm_inv_service.item i WHERE wms.item_id = i.id AND wms.item_code IS NULL;

-- Step 4: Create new code-based unique constraint and indexes on the parent table
ALTER TABLE scm_inv_service.warehouse_monthly_summary ADD CONSTRAINT warehouse_monthly_summary_unq UNIQUE (company_id, month_date, site_code, warehouse_code, location_code, item_code);
CREATE INDEX IF NOT EXISTS warehouse_monthly_summary_idx_main ON scm_inv_service.warehouse_monthly_summary (company_id, month_date, site_code, warehouse_code, location_code, item_code);
CREATE INDEX IF NOT EXISTS warehouse_monthly_summary_idx_item ON scm_inv_service.warehouse_monthly_summary (company_id, item_code, month_date);
CREATE INDEX IF NOT EXISTS warehouse_monthly_summary_idx_warehouse ON scm_inv_service.warehouse_monthly_summary (company_id, warehouse_code, month_date);
CREATE INDEX IF NOT EXISTS warehouse_monthly_summary_idx_location ON scm_inv_service.warehouse_monthly_summary (company_id, warehouse_code, location_code, month_date);
CREATE INDEX IF NOT EXISTS warehouse_monthly_summary_idx_site ON scm_inv_service.warehouse_monthly_summary (company_id, site_code, month_date);


-- ============================================================================
-- 5. TABLE: involve
-- ============================================================================

-- Step 1: Drop old entity_code indexes if necessary
DROP INDEX IF EXISTS scm_inv_service.involve_entity_type_idx;
DROP INDEX IF EXISTS scm_inv_service.involve_entity_role_idx;

-- Step 2: Add entity_code column to involve table
ALTER TABLE scm_inv_service.involve ADD COLUMN IF NOT EXISTS entity_code VARCHAR(255);

-- Step 3: Populate entity_code from site code where entity is 'Site'
UPDATE scm_inv_service.involve i
SET entity_code = s.code
FROM scm_inv_service.site s
WHERE i.entity_id = s.id
  AND i.entity = 'Site'
  AND i.entity_code IS NULL;

-- Step 4: Create new code-based indexes on the involve table
CREATE INDEX IF NOT EXISTS involve_entity_type_idx ON scm_inv_service.involve (company_id, entity_code, involve_type);
CREATE INDEX IF NOT EXISTS involve_entity_role_idx ON scm_inv_service.involve (company_id, entity_code, role);


-- ============================================================================
-- 6. TABLE: item_exchange
-- ============================================================================

-- Step 1: Add new column item_code to item_exchange table
ALTER TABLE scm_inv_service.item_exchange ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);

-- Step 2: Populate item_code from item table based on item_id
UPDATE scm_inv_service.item_exchange ie
SET item_code = i.code
FROM scm_inv_service.item i
WHERE ie.item_id = i.id
  AND ie.item_code IS NULL;


-- ============================================================================
-- 7. TABLE: lot_master
-- ============================================================================

-- Step 1: Add new columns to lot_master table
ALTER TABLE scm_inv_service.lot_master ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_master ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_master ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_master ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

-- Step 2: Populate code-based columns from old ID columns
UPDATE scm_inv_service.lot_master lm SET item_code = i.code FROM scm_inv_service.item i WHERE lm.item_id = i.id AND lm.item_code IS NULL;
UPDATE scm_inv_service.lot_master lm SET warehouse_code = w.code FROM scm_inv_service.warehouse w WHERE lm.warehouse_id = w.id AND lm.warehouse_code IS NULL;
UPDATE scm_inv_service.lot_master lm SET location_code = wl.code FROM scm_inv_service.warehouse_location wl WHERE lm.location_id = wl.id AND lm.location_code IS NULL;
UPDATE scm_inv_service.lot_master SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;
UPDATE scm_inv_service.lot_master lm SET site_code = s.code FROM scm_inv_service.site s WHERE lm.site_id = s.id AND lm.site_code IS NULL;


-- ============================================================================
-- 8. TABLE: inv_transaction
-- ============================================================================

-- Step 1: Add new columns to inv_transaction table
ALTER TABLE scm_inv_service.inv_transaction ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);
ALTER TABLE scm_inv_service.inv_transaction ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255);
ALTER TABLE scm_inv_service.inv_transaction ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);
ALTER TABLE scm_inv_service.inv_transaction ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);
ALTER TABLE scm_inv_service.inv_transaction ADD COLUMN IF NOT EXISTS lot_code VARCHAR(255);

-- Step 2: Populate code-based columns from old ID columns
UPDATE scm_inv_service.inv_transaction t SET item_code = i.code FROM scm_inv_service.item i WHERE t.item_id = i.id AND t.item_code IS NULL;
UPDATE scm_inv_service.inv_transaction t SET warehouse_code = w.code FROM scm_inv_service.warehouse w WHERE t.warehouse_id = w.id AND t.warehouse_code IS NULL;
UPDATE scm_inv_service.inv_transaction t SET location_code = wl.code FROM scm_inv_service.warehouse_location wl WHERE t.location_id = wl.id AND t.location_code IS NULL;
UPDATE scm_inv_service.inv_transaction SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;
UPDATE scm_inv_service.inv_transaction t SET site_code = s.code FROM scm_inv_service.site s WHERE t.site_id = s.id AND t.site_code IS NULL;
UPDATE scm_inv_service.inv_transaction t SET lot_code = lm.code FROM scm_inv_service.lot_master lm WHERE t.lot_id = lm.id AND t.lot_code IS NULL;


-- ============================================================================
-- 9. TABLE: lot_transaction
-- ============================================================================

-- Step 1: Add new columns to lot_transaction table
ALTER TABLE scm_inv_service.lot_transaction ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_transaction ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_transaction ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_transaction ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);
ALTER TABLE scm_inv_service.lot_transaction ADD COLUMN IF NOT EXISTS lot_code VARCHAR(255);

-- Step 2: Populate code-based columns from old ID columns
UPDATE scm_inv_service.lot_transaction lt SET item_code = i.code FROM scm_inv_service.item i WHERE lt.item_id = i.id AND lt.item_code IS NULL;
UPDATE scm_inv_service.lot_transaction lt SET warehouse_code = w.code FROM scm_inv_service.warehouse w WHERE lt.warehouse_id = w.id AND lt.warehouse_code IS NULL;
UPDATE scm_inv_service.lot_transaction lt SET location_code = wl.code FROM scm_inv_service.warehouse_location wl WHERE lt.location_id = wl.id AND lt.location_code IS NULL;
UPDATE scm_inv_service.lot_transaction SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;
UPDATE scm_inv_service.lot_transaction SET location_code = warehouse_code WHERE location_code IS NULL;
UPDATE scm_inv_service.lot_transaction lt SET site_code = s.code FROM scm_inv_service.site s WHERE lt.site_id = s.id AND lt.site_code IS NULL;
UPDATE scm_inv_service.lot_transaction lt SET lot_code = lm.code FROM scm_inv_service.lot_master lm WHERE lt.lot_id = lm.id AND lt.lot_code IS NULL;


-- ============================================================================
-- 10. TABLE: warehouse
-- ============================================================================

-- Step 1: Add new column site_code to warehouse table
ALTER TABLE scm_inv_service.warehouse ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

-- Step 2: Populate site_code from site table based on site_id
UPDATE scm_inv_service.warehouse w
SET site_code = s.code
FROM scm_inv_service.site s
WHERE w.site_id = s.id
  AND w.site_code IS NULL;

-- Step 3: Create index if needed
CREATE INDEX IF NOT EXISTS warehouse_idx_site_code ON scm_inv_service.warehouse (company_id, site_code);


-- ============================================================================
-- 11. TABLE: warehouse_location (parent_code update)
-- ============================================================================

-- Step 1: Add new column parent_code if not exists
ALTER TABLE scm_inv_service.warehouse_location ADD COLUMN IF NOT EXISTS parent_code VARCHAR(100);

-- Step 2: Populate parent_code from parent_id within warehouse_location
UPDATE scm_inv_service.warehouse_location wl
SET parent_code = parent.code
FROM scm_inv_service.warehouse_location parent
WHERE wl.parent_id = parent.id
  AND wl.parent_code IS NULL;

-- Step 3: Create index for parent_code if not exists
CREATE INDEX IF NOT EXISTS warehouse_location_idx_parent_code ON scm_inv_service.warehouse_location (company_id, parent_code);

-- (Optional) Step 4: Drop old parent_id column after verifying data
-- ALTER TABLE scm_inv_service.warehouse_location DROP COLUMN IF EXISTS parent_id;


-- ============================================================================
-- 12. TABLE: item_warehouse
-- ============================================================================

-- Step 1: Add new columns to item_warehouse table
ALTER TABLE scm_inv_service.item_warehouse ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);
ALTER TABLE scm_inv_service.item_warehouse ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255);
ALTER TABLE scm_inv_service.item_warehouse ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);
ALTER TABLE scm_inv_service.item_warehouse ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

-- Step 2: Populate code-based columns from old ID columns
UPDATE scm_inv_service.item_warehouse iw SET item_code = i.code FROM scm_inv_service.item i WHERE iw.item_id = i.id AND iw.item_code IS NULL;
UPDATE scm_inv_service.item_warehouse iw SET warehouse_code = w.code FROM scm_inv_service.warehouse w WHERE iw.warehouse_id = w.id AND iw.warehouse_code IS NULL;
UPDATE scm_inv_service.item_warehouse iw SET location_code = wl.code FROM scm_inv_service.warehouse_location wl WHERE iw.location_id = wl.id AND iw.location_code IS NULL;
UPDATE scm_inv_service.item_warehouse SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;
UPDATE scm_inv_service.item_warehouse iw SET site_code = s.code FROM scm_inv_service.site s WHERE iw.site_id = s.id AND iw.site_code IS NULL;

-- Step 3: Create indexes if needed
CREATE INDEX IF NOT EXISTS idx_item_wh_item_code ON scm_inv_service.item_warehouse(company_id, item_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_warehouse_code ON scm_inv_service.item_warehouse(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_location_code ON scm_inv_service.item_warehouse(company_id, location_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_site_code ON scm_inv_service.item_warehouse(company_id, site_code);

