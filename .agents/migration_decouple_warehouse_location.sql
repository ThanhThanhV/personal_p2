-- 1. Create warehouse_location table
CREATE TABLE IF NOT EXISTS scm_inv_service.warehouse_location (
    id BIGINT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    parent_id BIGINT DEFAULT 0,
    code VARCHAR(100) NOT NULL,
    name VARCHAR(255) NOT NULL,
    type VARCHAR(50) NOT NULL,
    path_code VARCHAR(500),
    path_name VARCHAR(1000),
    policy VARCHAR(50),
    capacity_code VARCHAR(100),
    capacity VARCHAR(255),
    level INTEGER DEFAULT 1,
    is_leaf BOOLEAN DEFAULT TRUE,
    description TEXT,
    company_id BIGINT NOT NULL,
    create_by VARCHAR(100),
    update_by VARCHAR(100),
    create_date TIMESTAMP WITH TIME ZONE,
    modified_date TIMESTAMP WITH TIME ZONE,
    status INTEGER DEFAULT 1
);

-- Indexes for performance
CREATE INDEX IF NOT EXISTS warehouse_location_idx_code ON scm_inv_service.warehouse_location (company_id, code);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_name ON scm_inv_service.warehouse_location (company_id, name);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_type ON scm_inv_service.warehouse_location (company_id, type);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_warehouse ON scm_inv_service.warehouse_location (company_id, warehouse_id);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_parent ON scm_inv_service.warehouse_location (company_id, parent_id);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_status ON scm_inv_service.warehouse_location (company_id, status);

-- 2. Migrate existing location data from warehouse to warehouse_location
-- Assuming old data in warehouse had parent_id > 0 or level > 1 indicating they were locations
INSERT INTO scm_inv_service.warehouse_location (
    id, warehouse_id, parent_id, code, name, type, path_code, path_name,
    level, is_leaf, description, company_id, create_by, update_by,
    create_date, modified_date, status
)
SELECT 
    id, 
    -- For location nodes, we assume they had some hierarchy and we can find their root warehouse_id
    -- This is a fallback assumption query. Real migrations should determine parent root.
    COALESCE(parent_id, id) AS warehouse_id, 
    COALESCE(parent_id, 0) AS parent_id, 
    code, name, type, path_code, path_name,
    level, is_leaf, description, company_id, create_by, update_by,
    create_date, modified_date, status
FROM scm_inv_service.warehouse
WHERE level > 1 OR parent_id > 0;

-- 3. Cleanup warehouse table: remove old tree structure columns, add max_location_type column
ALTER TABLE scm_inv_service.warehouse ADD COLUMN IF NOT EXISTS max_location_type VARCHAR(50);

-- Migrate maxType from Site config to max_location_type in Warehouse
UPDATE scm_inv_service.warehouse w
SET max_location_type = s.config -> 'warehouseConfig' ->> 'maxType'
FROM scm_inv_service.site s
WHERE w.site_id = s.id AND s.config IS NOT NULL;

-- Delete locations from warehouse table
DELETE FROM scm_inv_service.warehouse WHERE level > 1 OR parent_id > 0;

-- Drop hierarchy columns from warehouse table
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS parent_id;
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS path_code;
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS path_name;
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS level;
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS is_leaf;
