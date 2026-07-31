ALTER TABLE scm_inv_service.wms_request_header
    ADD COLUMN IF NOT EXISTS wms_config_version VARCHAR(100),
    ADD COLUMN IF NOT EXISTS wms_config_data TEXT;

CREATE INDEX IF NOT EXISTS idx_wms_req_hdr_config_version
    ON scm_inv_service.wms_request_header (company_id, wms_config_version);
