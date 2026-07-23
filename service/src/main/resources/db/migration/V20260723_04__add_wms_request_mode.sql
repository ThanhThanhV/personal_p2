-- Identify whether an inbound WMS request is direct or sourced from a purchase order.
ALTER TABLE scm_inv_service.wms_request_header
    ADD COLUMN IF NOT EXISTS mode VARCHAR(20);

UPDATE scm_inv_service.wms_request_header
   SET mode = 'DIRECT'
 WHERE type = 'REQ-GR'
   AND mode IS NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE conname = 'wms_request_header_mode_chk'
           AND conrelid = 'scm_inv_service.wms_request_header'::regclass
    ) THEN
        ALTER TABLE scm_inv_service.wms_request_header
            ADD CONSTRAINT wms_request_header_mode_chk
            CHECK (mode IS NULL OR mode IN ('DIRECT', 'PO'));
    END IF;
END $$;
