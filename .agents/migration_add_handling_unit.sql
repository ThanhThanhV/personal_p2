-- 1. Create table handling_unit to manage packaging containers
CREATE TABLE scm_inv_service.handling_unit (
    id BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    code VARCHAR(50) NOT NULL,
    parent_code VARCHAR(50),
    packaging_code VARCHAR(50),
    warehouse_code VARCHAR(50) NOT NULL,
    location_code VARCHAR(50),
    status VARCHAR(30) NOT NULL,            -- EMPTY, PACKED, IN_TRANSIT, SHIPPED
    
    -- Audit fields
    create_by VARCHAR(50),
    create_date TIMESTAMP WITHOUT TIME ZONE,
    update_by VARCHAR(50),
    modified_date TIMESTAMP WITHOUT TIME ZONE,
    status_record INTEGER DEFAULT 1,
    version BIGINT DEFAULT 0,
    
    CONSTRAINT handling_unit_pk PRIMARY KEY (id)
);

-- Unique index to prevent duplicate HU code per company
CREATE UNIQUE INDEX hu_code_uniq_idx 
ON scm_inv_service.handling_unit (company_id, code);

-- Index for searching parent HUs (nesting hierarchy)
CREATE INDEX hu_parent_idx 
ON scm_inv_service.handling_unit (company_id, parent_code);

-- Index for searching HUs at specific locations
CREATE INDEX hu_location_idx 
ON scm_inv_service.handling_unit (company_id, warehouse_code, location_code);


-- 2. Create table handling_unit_item to store contents inside HUs
CREATE TABLE scm_inv_service.handling_unit_item (
    id BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    handling_unit_code VARCHAR(50) NOT NULL,
    item_code VARCHAR(50) NOT NULL,
    lot_code VARCHAR(50),
    quantity DECIMAL(19, 4) NOT NULL,
    uom VARCHAR(30),
    serial_number VARCHAR(100),
    
    -- Audit fields
    create_by VARCHAR(50),
    create_date TIMESTAMP WITHOUT TIME ZONE,
    update_by VARCHAR(50),
    modified_date TIMESTAMP WITHOUT TIME ZONE,
    status_record INTEGER DEFAULT 1,
    version BIGINT DEFAULT 0,
    
    CONSTRAINT handling_unit_item_pk PRIMARY KEY (id)
);

-- Index for querying items of a specific HU
CREATE INDEX hui_hu_idx 
ON scm_inv_service.handling_unit_item (company_id, handling_unit_code);

-- Index for querying HUs containing a specific item
CREATE INDEX hui_item_idx 
ON scm_inv_service.handling_unit_item (company_id, item_code);

-- Index for searching a specific serial number's HU assignment
CREATE INDEX hui_serial_idx 
ON scm_inv_service.handling_unit_item (company_id, serial_number);
