-- MIGRATION SCRIPT FOR WMS 3-LAYERS SCHEMA
-- Execute this script directly in your database client (e.g., DBeaver, pgAdmin)
-- Date: 2026-06-25

-- ============================================================================
-- 1. CREATE TABLE inv_request_header
-- ============================================================================
CREATE TABLE IF NOT EXISTS scm_inv_service.inv_request_header (
    id BIGINT PRIMARY KEY,
    company_id BIGINT NOT NULL,
    code VARCHAR(50) NOT NULL UNIQUE,
    type VARCHAR(20) NOT NULL,
    ref_type VARCHAR(20) NOT NULL,
    ref_code VARCHAR(50) NOT NULL,
    status INTEGER NOT NULL,
    create_by VARCHAR(50) NOT NULL,
    update_by VARCHAR(50) NOT NULL,
    create_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    modified_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    version BIGINT DEFAULT 0
);

-- ============================================================================
-- 2. CREATE TABLE inv_request_line
-- ============================================================================
CREATE TABLE IF NOT EXISTS scm_inv_service.inv_request_line (
    id BIGINT PRIMARY KEY,
    request_code VARCHAR(50) NOT NULL,
    item_code VARCHAR(50) NOT NULL,
    req_quantity DECIMAL(18,4) NOT NULL,
    executed_quantity DECIMAL(18,4) NOT NULL DEFAULT 0.0000,
    unit VARCHAR(20) NOT NULL,
    warehouse_code VARCHAR(100),
    location_code VARCHAR(100),
    lot_code VARCHAR(100),
    company_id BIGINT NOT NULL,
    status INTEGER DEFAULT 1,
    version BIGINT DEFAULT 0,
    create_by VARCHAR(50),
    update_by VARCHAR(50),
    create_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    modified_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- ============================================================================
-- 3. CREATE TABLE inv_operation_header
-- ============================================================================
CREATE TABLE IF NOT EXISTS scm_inv_service.inv_operation_header (
    id BIGINT PRIMARY KEY,
    company_id BIGINT NOT NULL,
    code VARCHAR(50) NOT NULL UNIQUE,
    type VARCHAR(20) NOT NULL,
    status INTEGER NOT NULL,
    ref_request_code VARCHAR(50),
    ref_voucher_code VARCHAR(50),
    operator_by VARCHAR(50),
    create_by VARCHAR(50) NOT NULL,
    update_by VARCHAR(50) NOT NULL,
    create_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    modified_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    version BIGINT DEFAULT 0
);

-- ============================================================================
-- 4. CREATE TABLE inv_operation_line
-- ============================================================================
CREATE TABLE IF NOT EXISTS scm_inv_service.inv_operation_line (
    id BIGINT PRIMARY KEY,
    operation_code VARCHAR(50) NOT NULL,
    item_code VARCHAR(50) NOT NULL,
    from_location_code VARCHAR(100),
    to_location_code VARCHAR(100),
    target_quantity DECIMAL(18,4) NOT NULL,
    actual_quantity DECIMAL(18,4) NOT NULL DEFAULT 0.0000,
    lot_code VARCHAR(100),
    company_id BIGINT NOT NULL,
    status INTEGER DEFAULT 1,
    version BIGINT DEFAULT 0,
    create_by VARCHAR(50),
    update_by VARCHAR(50),
    create_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    modified_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- ============================================================================
-- 5. CREATE INDEXES
-- ============================================================================
CREATE INDEX IF NOT EXISTS idx_inv_req_hdr_company ON scm_inv_service.inv_request_header(company_id);
CREATE INDEX IF NOT EXISTS idx_inv_req_hdr_ref ON scm_inv_service.inv_request_header(company_id, ref_type, ref_code);
CREATE INDEX IF NOT EXISTS idx_inv_req_line_code ON scm_inv_service.inv_request_line(company_id, request_code);
CREATE INDEX IF NOT EXISTS idx_inv_req_line_item ON scm_inv_service.inv_request_line(company_id, item_code);

CREATE INDEX IF NOT EXISTS idx_inv_op_hdr_company ON scm_inv_service.inv_operation_header(company_id);
CREATE INDEX IF NOT EXISTS idx_inv_op_hdr_ref_req ON scm_inv_service.inv_operation_header(company_id, ref_request_code);
CREATE INDEX IF NOT EXISTS idx_inv_op_line_code ON scm_inv_service.inv_operation_line(company_id, operation_code);
CREATE INDEX IF NOT EXISTS idx_inv_op_line_item ON scm_inv_service.inv_operation_line(company_id, item_code);
