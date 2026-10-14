-- Tham chieu chung tu nguon o service khac tao ra yeu cau kho (vd lenh bao tri cua maintenance-service).
-- Cot cho phep null: yeu cau tao truc tiep tren man kho khong co chung tu nguon.
ALTER TABLE scm_inv_service.wms_request_header
    ADD COLUMN IF NOT EXISTS ref_type VARCHAR(50),
    ADD COLUMN IF NOT EXISTS ref_id BIGINT;

COMMENT ON COLUMN scm_inv_service.wms_request_header.ref_type IS
    'Loai chung tu nguon o service khac, vd MAINTENANCE_ORDER';
COMMENT ON COLUMN scm_inv_service.wms_request_header.ref_id IS
    'ID chung tu nguon, vd id lenh bao tri';

CREATE INDEX IF NOT EXISTS idx_wms_req_hdr_ref
    ON scm_inv_service.wms_request_header (company_id, ref_type, ref_id);
