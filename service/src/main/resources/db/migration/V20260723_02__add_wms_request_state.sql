-- Separate business execution state from the fixed workflow status values 1..5.
ALTER TABLE scm_inv_service.wms_request_header
    ADD COLUMN IF NOT EXISTS state VARCHAR(20);

UPDATE scm_inv_service.wms_request_header
   SET state = CASE
       WHEN status = 1 THEN 'IN_PROGRESS'
       WHEN status IN (3, 4) THEN 'CANCELLED'
       ELSE 'NEW'
   END
 WHERE state IS NULL;

ALTER TABLE scm_inv_service.wms_request_header
    ALTER COLUMN state SET DEFAULT 'NEW',
    ALTER COLUMN state SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE conname = 'wms_request_header_state_chk'
           AND conrelid = 'scm_inv_service.wms_request_header'::regclass
    ) THEN
        ALTER TABLE scm_inv_service.wms_request_header
            ADD CONSTRAINT wms_request_header_state_chk
            CHECK (state IN ('NEW', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'));
    END IF;
END $$;
