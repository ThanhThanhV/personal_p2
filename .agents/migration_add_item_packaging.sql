-- Packaging master data. ItemExchange remains the source of UOM conversion rates.
CREATE TABLE IF NOT EXISTS scm_inv_service.item_packaging (
    id BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    code VARCHAR(50) NOT NULL,
    item_code VARCHAR(50) NOT NULL,
    uom VARCHAR(30) NOT NULL,
    packaging_type VARCHAR(30) NOT NULL,
    barcode VARCHAR(100),
    barcode_source VARCHAR(30),
    barcode_type VARCHAR(30),
    length NUMERIC(19, 6), width NUMERIC(19, 6), height NUMERIC(19, 6),
    dimension_uom VARCHAR(10),
    net_weight NUMERIC(19, 6), gross_weight NUMERIC(19, 6), weight_uom VARCHAR(10),
    default_receiving BOOLEAN NOT NULL DEFAULT FALSE,
    default_picking BOOLEAN NOT NULL DEFAULT FALSE,
    default_shipping BOOLEAN NOT NULL DEFAULT FALSE,
    create_by VARCHAR(50), create_date TIMESTAMP WITHOUT TIME ZONE,
    update_by VARCHAR(50), modified_date TIMESTAMP WITHOUT TIME ZONE,
    status INTEGER NOT NULL DEFAULT 1, version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT item_packaging_pk PRIMARY KEY (id),
    CONSTRAINT item_packaging_type_chk CHECK (packaging_type IN ('EACH','INNER','CASE','PALLET')),
    CONSTRAINT item_packaging_barcode_source_chk
        CHECK (barcode_source IN ('MANUFACTURER','SUPPLIER','INTERNAL')),
    CONSTRAINT item_packaging_barcode_type_chk
        CHECK (barcode_type IN ('EAN13','UPC','GTIN14','ITF14','CODE128','QR','OTHER')),
    CONSTRAINT item_packaging_barcode_required_chk
        CHECK (barcode_source = 'INTERNAL' OR barcode IS NOT NULL),
    CONSTRAINT item_packaging_dimension_chk
        CHECK ((length IS NULL AND width IS NULL AND height IS NULL)
            OR (length > 0 AND width > 0 AND height > 0 AND dimension_uom IS NOT NULL)),
    CONSTRAINT item_packaging_weight_chk
        CHECK ((net_weight IS NULL OR net_weight >= 0) AND (gross_weight IS NULL OR gross_weight > 0)
            AND (net_weight IS NULL OR gross_weight IS NULL OR gross_weight >= net_weight))
);

CREATE UNIQUE INDEX IF NOT EXISTS item_packaging_code_idx
    ON scm_inv_service.item_packaging (company_id, UPPER(code));
CREATE UNIQUE INDEX IF NOT EXISTS item_packaging_barcode_idx
    ON scm_inv_service.item_packaging (company_id, barcode) WHERE barcode IS NOT NULL;
CREATE INDEX IF NOT EXISTS item_packaging_item_idx
    ON scm_inv_service.item_packaging (company_id, item_code, status);
CREATE UNIQUE INDEX IF NOT EXISTS item_packaging_default_receiving_idx
    ON scm_inv_service.item_packaging (company_id, item_code) WHERE default_receiving = TRUE AND status = 1;
CREATE UNIQUE INDEX IF NOT EXISTS item_packaging_default_picking_idx
    ON scm_inv_service.item_packaging (company_id, item_code) WHERE default_picking = TRUE AND status = 1;
CREATE UNIQUE INDEX IF NOT EXISTS item_packaging_default_shipping_idx
    ON scm_inv_service.item_packaging (company_id, item_code) WHERE default_shipping = TRUE AND status = 1;

-- Snapshot quy cách trên dòng giao dịch để giữ nguyên lịch sử khi master thay đổi.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS item_packaging_id BIGINT,
    ADD COLUMN IF NOT EXISTS packaging_code VARCHAR(50),
    ADD COLUMN IF NOT EXISTS packaging_barcode VARCHAR(100),
    ADD COLUMN IF NOT EXISTS packaging_selection_source VARCHAR(30);

CREATE INDEX IF NOT EXISTS inv_transaction_item_packaging_idx
    ON scm_inv_service.inv_transaction (company_id, item_packaging_id);
