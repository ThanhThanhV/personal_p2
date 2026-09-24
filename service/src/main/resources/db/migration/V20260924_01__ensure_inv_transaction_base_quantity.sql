-- Inventory transaction quantities used by unit conversion and production-material validation.
-- Keep nullable for existing rows and let the current transaction writers populate them.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS base_quantity NUMERIC(38, 6),
    ADD COLUMN IF NOT EXISTS base_unit VARCHAR(255);

