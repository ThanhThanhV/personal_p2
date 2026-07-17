-- Migrate Warehouse and WarehouseLocation relationships to ID columns.
-- The application continues to accept/return codes through DTOs, but entities persist IDs only.

BEGIN;

ALTER TABLE scm_inv_service.warehouse
    ADD COLUMN IF NOT EXISTS site_id BIGINT;

ALTER TABLE scm_inv_service.warehouse_location
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS parent_id BIGINT;

UPDATE scm_inv_service.warehouse w
SET site_id = s.id
FROM scm_inv_service.site s
WHERE w.site_id IS NULL
  AND w.site_code IS NOT NULL
  AND s.company_id = w.company_id
  AND UPPER(s.code) = UPPER(w.site_code);

UPDATE scm_inv_service.warehouse_location wl
SET warehouse_id = w.id
FROM scm_inv_service.warehouse w
WHERE wl.warehouse_id IS NULL
  AND wl.warehouse_code IS NOT NULL
  AND w.company_id = wl.company_id
  AND UPPER(w.code) = UPPER(wl.warehouse_code);

UPDATE scm_inv_service.warehouse_location child
SET parent_id = parent.id
FROM scm_inv_service.warehouse_location parent
WHERE child.parent_id IS NULL
  AND child.parent_code IS NOT NULL
  AND BTRIM(child.parent_code) <> ''
  AND parent.company_id = child.company_id
  AND parent.warehouse_id = child.warehouse_id
  AND UPPER(parent.code) = UPPER(child.parent_code);

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.warehouse
        WHERE site_code IS NOT NULL
          AND site_id IS NULL
    ) THEN
        RAISE EXCEPTION 'Cannot migrate warehouse.site_code: unresolved site references remain';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.warehouse_location
        WHERE warehouse_code IS NOT NULL
          AND warehouse_id IS NULL
    ) THEN
        RAISE EXCEPTION 'Cannot migrate warehouse_location.warehouse_code: unresolved warehouse references remain';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.warehouse_location
        WHERE parent_code IS NOT NULL
          AND BTRIM(parent_code) <> ''
          AND parent_id IS NULL
    ) THEN
        RAISE EXCEPTION 'Cannot migrate warehouse_location.parent_code: unresolved parent references remain';
    END IF;
END
$$;

DROP INDEX IF EXISTS scm_inv_service.warehouse_idx_site_code;
DROP INDEX IF EXISTS scm_inv_service.warehouse_location_idx_parent_code;

CREATE INDEX IF NOT EXISTS warehouse_idx_site_id
    ON scm_inv_service.warehouse (company_id, site_id);

CREATE INDEX IF NOT EXISTS warehouse_location_idx_warehouse_id
    ON scm_inv_service.warehouse_location (company_id, warehouse_id);

CREATE INDEX IF NOT EXISTS warehouse_location_idx_parent_id
    ON scm_inv_service.warehouse_location (company_id, parent_id);

ALTER TABLE scm_inv_service.warehouse
    ALTER COLUMN site_id SET NOT NULL,
    DROP COLUMN IF EXISTS site_code;

ALTER TABLE scm_inv_service.warehouse_location
    ALTER COLUMN warehouse_id SET NOT NULL,
    DROP COLUMN IF EXISTS warehouse_code,
    DROP COLUMN IF EXISTS parent_code;

COMMIT;
