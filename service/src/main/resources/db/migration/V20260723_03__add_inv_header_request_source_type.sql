-- Keep document workflow status (1..5) independent from the business source mode.
-- DIRECT preserves all existing Layer-1 receipts. WMS_REQUEST enables REQ-GR validation per GR.
ALTER TABLE scm_inv_service.inv_header
    ADD COLUMN IF NOT EXISTS request_source_type VARCHAR(20);

UPDATE scm_inv_service.inv_header
   SET request_source_type = ''DIRECT''
 WHERE request_source_type IS NULL;

ALTER TABLE scm_inv_service.inv_header
    ALTER COLUMN request_source_type SET DEFAULT ''DIRECT'',
    ALTER COLUMN request_source_type SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE conname = ''inv_header_request_source_type_chk''
           AND conrelid = ''scm_inv_service.inv_header''::regclass
    ) THEN
        ALTER TABLE scm_inv_service.inv_header
            ADD CONSTRAINT inv_header_request_source_type_chk
            CHECK (request_source_type IN (''DIRECT'', ''WMS_REQUEST''));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS inv_header_request_source_type_idx
    ON scm_inv_service.inv_header (company_id, transaction, request_source_type);
