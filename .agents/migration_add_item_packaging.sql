-- 1. Create table item_packaging for storing physical UOM packaging properties (WMS specs)
CREATE TABLE scm_inv_service.item_packaging (
    id BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    item_code VARCHAR(50) NOT NULL,
    uom VARCHAR(30) NOT NULL,            -- e.g. 'BOX', 'PL', ...
    barcode VARCHAR(100),                -- Barcode for this UOM package (ITF-14, SSCC, etc.)
    length DOUBLE PRECISION,             -- Dimensions in mm/cm
    width DOUBLE PRECISION,
    height DOUBLE PRECISION,
    gross_weight DOUBLE PRECISION,       -- Weight in kg
    
    -- Audit fields
    create_by VARCHAR(50),
    create_date TIMESTAMP WITHOUT TIME ZONE,
    update_by VARCHAR(50),
    modified_date TIMESTAMP WITHOUT TIME ZONE,
    status_record INTEGER DEFAULT 1,     -- status
    version BIGINT DEFAULT 0,
    
    CONSTRAINT item_packaging_pk PRIMARY KEY (id)
);

-- Unique index to prevent duplicate package specs per item/company/uom
CREATE UNIQUE INDEX item_packaging_uniq_idx 
ON scm_inv_service.item_packaging (company_id, item_code, uom);

-- Index for quick lookup during WMS barcode scan
CREATE INDEX item_packaging_barcode_idx 
ON scm_inv_service.item_packaging (company_id, barcode);
