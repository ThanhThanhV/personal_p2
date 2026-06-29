-- MIGRATION SCRIPT TO DECOUPLE WAREHOUSE AND WAREHOUSE_LOCATION
-- Execute this script directly in your database client (e.g., DBeaver, pgAdmin)
-- Date: 2026-06-24

-- ============================================================================
-- 1. CREATE WAREHOUSE_LOCATION TABLE & INDEXES (IF NOT EXISTS)
-- ============================================================================
CREATE TABLE IF NOT EXISTS scm_inv_service.warehouse_location (
    id BIGINT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    warehouse_code VARCHAR(100),
    parent_code VARCHAR(100),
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
    status INTEGER DEFAULT 1,
    version BIGINT DEFAULT 0
);

-- Ensure correct columns exist if the table was created previously without them
ALTER TABLE scm_inv_service.warehouse_location ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(100);
ALTER TABLE scm_inv_service.warehouse_location ADD COLUMN IF NOT EXISTS parent_code VARCHAR(100);
ALTER TABLE scm_inv_service.warehouse_location ADD COLUMN IF NOT EXISTS version BIGINT DEFAULT 0;
ALTER TABLE scm_inv_service.warehouse_location DROP COLUMN IF EXISTS parent_id;

-- Performance Indexes
CREATE INDEX IF NOT EXISTS warehouse_location_idx_code ON scm_inv_service.warehouse_location (company_id, code);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_name ON scm_inv_service.warehouse_location (company_id, name);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_type ON scm_inv_service.warehouse_location (company_id, type);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_warehouse ON scm_inv_service.warehouse_location (company_id, warehouse_id);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_parent_code ON scm_inv_service.warehouse_location (company_id, parent_code);
CREATE INDEX IF NOT EXISTS warehouse_location_idx_status ON scm_inv_service.warehouse_location (company_id, status);

-- ============================================================================
-- 2. MIGRATE DATA FROM WAREHOUSE TO WAREHOUSE_LOCATION
-- ============================================================================
-- Using a recursive CTE to find the absolute root warehouse (type = 'warehouse')
-- for all child locations (zone, rack, row) to map warehouse_id/warehouse_code correctly.
WITH RECURSIVE old_warehouse_tree AS (
    -- Anchor member: root warehouse nodes
    SELECT 
        id AS node_id,
        id AS root_warehouse_id,
        code AS root_warehouse_code,
        1 AS level
    FROM scm_inv_service.warehouse
    WHERE type = 'warehouse'

    UNION ALL

    -- Recursive member: child location nodes (traverse down the hierarchy)
    SELECT 
        child.id AS node_id,
        parent.root_warehouse_id,
        parent.root_warehouse_code,
        parent.level + 1 AS level
    FROM scm_inv_service.warehouse child
    INNER JOIN old_warehouse_tree parent ON child.parent_id = parent.node_id
)
INSERT INTO scm_inv_service.warehouse_location (
    id,
    company_id,
    status,
    create_by,
    update_by,
    create_date,
    modified_date,
    version,
    warehouse_id,
    warehouse_code,
    parent_code,
    code,
    name,
    type,
    path_code,
    path_name,
    policy,
    capacity_code,
    capacity,
    level,
    is_leaf,
    description
)
SELECT 
    w.id,
    w.company_id,
    w.status,
    w.create_by,
    w.update_by,
    w.create_date,
    w.modified_date,
    w.version,
    tree.root_warehouse_id AS warehouse_id,
    tree.root_warehouse_code AS warehouse_code,
    -- If the parent is a warehouse node (the root), parent_code is NULL. Otherwise, it is the parent node's code.
    CASE 
        WHEN p.type = 'warehouse' THEN NULL 
        ELSE p.code 
    END AS parent_code,
    w.code,
    w.name,
    w.type,
    w.path_code,
    w.path_name,
    w.policy,
    w.capacity_code,
    w.capacity,
    tree.level - 1 AS level, -- Map levels: zone = 1, rack = 2, row = 3
    CASE WHEN w.type = 'row' THEN TRUE ELSE FALSE END AS is_leaf,
    w.description
FROM scm_inv_service.warehouse w
INNER JOIN old_warehouse_tree tree ON w.id = tree.node_id
LEFT JOIN scm_inv_service.warehouse p ON w.parent_id = p.id
WHERE w.type != 'warehouse';

-- ============================================================================
-- 3. CLEAN UP & UPDATE WAREHOUSE TABLE
-- ============================================================================

-- Step 1: Add new max_location_type column to the warehouse table
ALTER TABLE scm_inv_service.warehouse ADD COLUMN IF NOT EXISTS max_location_type VARCHAR(50);

-- Step 2: Migrate max location type from site configurations (if applicable)
UPDATE scm_inv_service.warehouse w
SET max_location_type = s.config -> 'warehouseConfig' ->> 'maxType'
FROM scm_inv_service.site s
WHERE w.site_id = s.id AND s.config IS NOT NULL AND w.max_location_type IS NULL;

-- Step 3: Delete location rows from the warehouse table (leaving only type = 'warehouse' records)
DELETE FROM scm_inv_service.warehouse WHERE type != 'warehouse';

-- Step 4: Drop old hierarchy/location columns from the warehouse table
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS parent_id;
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS path_code;
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS path_name;
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS level;
ALTER TABLE scm_inv_service.warehouse DROP COLUMN IF EXISTS is_leaf;
