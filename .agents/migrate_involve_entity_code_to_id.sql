-- Migrate legacy Involve references from entity_code to entity_id.
-- Run this migration before deploying the Involve entity without entityCode.

BEGIN;

UPDATE scm_inv_service.involve i
SET entity_id = s.id
FROM scm_inv_service.site s
WHERE i.entity = 'Site'
  AND i.entity_code IS NOT NULL
  AND s.company_id = i.company_id
  AND s.code = i.entity_code
  AND i.entity_id IS NULL;

UPDATE scm_inv_service.involve i
SET entity_id = a.id
FROM scm_inv_service.inv_audit a
WHERE i.entity = 'InvAudit'
  AND i.entity_code IS NOT NULL
  AND a.company_id = i.company_id
  AND a.code = i.entity_code
  AND i.entity_id IS NULL;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.involve
        WHERE entity_code IS NOT NULL
          AND entity_id IS NULL
    ) THEN
        RAISE EXCEPTION
            'Cannot drop involve.entity_code: unresolved legacy references remain';
    END IF;
END
$$;

DROP INDEX IF EXISTS scm_inv_service.involve_entity_type_idx;
DROP INDEX IF EXISTS scm_inv_service.involve_entity_role_idx;

CREATE INDEX IF NOT EXISTS involve_entity_type_idx
    ON scm_inv_service.involve (company_id, entity_id, involve_type);

CREATE INDEX IF NOT EXISTS involve_entity_role_idx
    ON scm_inv_service.involve (company_id, entity_id, role);

ALTER TABLE scm_inv_service.involve
    DROP COLUMN IF EXISTS entity_code;

COMMIT;
