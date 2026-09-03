ALTER TABLE scm_inv_service.item
    ADD COLUMN IF NOT EXISTS lot_managed boolean NOT NULL DEFAULT false;

ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS to_site_id bigint,
    ADD COLUMN IF NOT EXISTS to_warehouse_id bigint,
    ADD COLUMN IF NOT EXISTS to_location_id bigint;

CREATE INDEX IF NOT EXISTS inv_transaction_idx_to_site_id
    ON scm_inv_service.inv_transaction (company_id, to_site_id);

CREATE INDEX IF NOT EXISTS inv_transaction_idx_to_warehouse_id
    ON scm_inv_service.inv_transaction (company_id, to_warehouse_id);

CREATE INDEX IF NOT EXISTS inv_transaction_idx_to_location_id
    ON scm_inv_service.inv_transaction (company_id, to_location_id);
