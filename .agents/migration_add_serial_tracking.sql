-- 1. Alter table item to add is_serial column
ALTER TABLE scm_inv_service.item 
ADD COLUMN is_serial BOOLEAN DEFAULT FALSE;

-- 2. Create table item_serial to store current serial states
CREATE TABLE scm_inv_service.item_serial (
    id BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    item_code VARCHAR(50) NOT NULL,
    serial_number VARCHAR(100) NOT NULL,
    site_code VARCHAR(50) NOT NULL,
    warehouse_code VARCHAR(50) NOT NULL,
    location_code VARCHAR(50),
    lot_code VARCHAR(50),
    serial_status VARCHAR(30) NOT NULL, -- 'IN_STOCK', 'OUT_OF_STOCK', 'ALLOCATED'
    inv_header_id BIGINT,
    inv_transaction_id BIGINT,
    
    -- Audit fields
    create_by VARCHAR(50),
    create_date TIMESTAMP WITHOUT TIME ZONE,
    update_by VARCHAR(50),
    modified_date TIMESTAMP WITHOUT TIME ZONE,
    status_record INTEGER DEFAULT 1,
    
    CONSTRAINT item_serial_pk PRIMARY KEY (id)
);

-- Unique index to prevent duplicate serial numbers per item/company
CREATE UNIQUE INDEX item_serial_uniq_idx 
ON scm_inv_service.item_serial (company_id, item_code, serial_number);

-- Index for searching serial numbers of specific items and locations
CREATE INDEX item_serial_stock_idx 
ON scm_inv_service.item_serial (company_id, item_code, warehouse_code, location_code, serial_status);


-- 3. Create table item_serial_history to store movements
CREATE TABLE scm_inv_service.item_serial_history (
    id BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    item_code VARCHAR(50) NOT NULL,
    serial_number VARCHAR(100) NOT NULL,
    trans_type VARCHAR(30) NOT NULL, -- 'GR', 'GI', 'TRN', 'ADJ'
    command VARCHAR(20) NOT NULL,    -- 'INCREASE', 'DECREASE'
    trans_date TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    site_code VARCHAR(50) NOT NULL,
    warehouse_code VARCHAR(50) NOT NULL,
    location_code VARCHAR(50),
    lot_code VARCHAR(50),
    inv_header_id BIGINT NOT NULL,
    inv_transaction_id BIGINT NOT NULL,
    
    -- Audit
    create_by VARCHAR(50),
    create_date TIMESTAMP WITHOUT TIME ZONE,
    
    CONSTRAINT item_serial_history_pk PRIMARY KEY (id)
);

-- Index for tracking history of a single serial number
CREATE INDEX item_serial_history_serial_idx 
ON scm_inv_service.item_serial_history (company_id, serial_number);

-- Index for tracking history of a single transaction line
CREATE INDEX item_serial_history_trans_idx 
ON scm_inv_service.item_serial_history (company_id, inv_transaction_id);
