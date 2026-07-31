ALTER TABLE scm_inv_service.item_location
    ADD COLUMN IF NOT EXISTS location_lot_code VARCHAR(120);

ALTER TABLE scm_inv_service.wms_task_line
    ADD COLUMN IF NOT EXISTS location_lot_code VARCHAR(120);

CREATE INDEX IF NOT EXISTS item_location_location_lot_code_idx
    ON scm_inv_service.item_location (company_id, location_lot_code);

COMMENT ON COLUMN scm_inv_service.item_location.location_lot_code IS
    'Physical location lot scan code; lot_id remains the official inventory lot';

COMMENT ON COLUMN scm_inv_service.wms_task_line.location_lot_code IS
    'Physical location lot scan code generated for Put-away and reused by Picking';
