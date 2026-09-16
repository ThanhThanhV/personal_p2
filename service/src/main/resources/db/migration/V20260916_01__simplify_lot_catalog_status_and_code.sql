-- Lot catalog chi dung mot status 0/1. valid_to quyet dinh het hieu luc theo thoi gian.
UPDATE scm_inv_service.lot_catalog
SET status = CASE
    WHEN status = 0 THEN 0
    WHEN state = 'ACTIVE' THEN 1
    ELSE 0
END;

DROP INDEX IF EXISTS scm_inv_service.lot_catalog_idx_eligible;

ALTER TABLE scm_inv_service.lot_catalog
    DROP CONSTRAINT IF EXISTS lot_catalog_state_chk,
    DROP COLUMN IF EXISTS state;

CREATE INDEX IF NOT EXISTS lot_catalog_idx_eligible
    ON scm_inv_service.lot_catalog (company_id, status, valid_from, valid_to);

ALTER TABLE scm_inv_service.lot_catalog
    ADD CONSTRAINT lot_catalog_status_chk CHECK (status IN (0, 1)),
    ADD CONSTRAINT lot_catalog_code_format_chk
        CHECK (code ~ '^[A-Z0-9._-]+$' AND code = normalized_code) NOT VALID;

COMMENT ON COLUMN scm_inv_service.lot_catalog.status IS
    'Trang thai su dung duy nhat: 1 hoat dong, 0 ngung hoat dong; valid_to quyet dinh het hieu luc theo thoi gian';
