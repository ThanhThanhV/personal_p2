-- Chạy bởi deployment/DBA trước khi sử dụng API /migrate-data/gr-po/*.
-- Script idempotent; Flyway hiện đang disabled trên các profile của scm-inv-service.

ALTER TABLE scm_po_service.gr_header
    ADD COLUMN IF NOT EXISTS is_synced boolean DEFAULT false;

UPDATE scm_po_service.gr_header
SET is_synced = false
WHERE is_synced IS NULL;

ALTER TABLE scm_po_service.gr_header
    ALTER COLUMN is_synced SET DEFAULT false,
    ALTER COLUMN is_synced SET NOT NULL;

-- Hàng rào DB cuối cùng cho trường hợp request retry/multi-pod vượt qua lớp Redis.
-- Một GR của scm-po-service chỉ được tạo đúng một inv_header trong cùng tenant.
CREATE UNIQUE INDEX IF NOT EXISTS inv_header_uq_gr_po_source
    ON scm_inv_service.inv_header (company_id, application, code)
    WHERE application = 'scm-po-service';
