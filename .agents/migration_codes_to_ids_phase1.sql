-- Phase 1: expand + backfill. Khong xoa cot *_code trong phase nay.
-- FE/API tiep tuc dung code; service dual-write code va ID de co the rollback.

-- 1. Expand schema
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_id BIGINT,
    ADD COLUMN IF NOT EXISTS lot_id BIGINT;

ALTER TABLE scm_inv_service.lot_master
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_id BIGINT;

ALTER TABLE scm_inv_service.lot_transaction
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_id BIGINT,
    ADD COLUMN IF NOT EXISTS lot_id BIGINT;

ALTER TABLE scm_inv_service.lot_history
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_id BIGINT,
    ADD COLUMN IF NOT EXISTS lot_id BIGINT;

-- lot_history historically stored its lot relation in lot_master_id.
-- Copy that value first; resolving by lot_code below is only a fallback for
-- rows created by intermediate deployments.
DO $migration$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND table_name = 'lot_history'
          AND column_name = 'lot_master_id'
    ) THEN
        IF EXISTS (
            SELECT 1
            FROM scm_inv_service.lot_history
            WHERE lot_id IS NOT NULL
              AND lot_master_id IS NOT NULL
              AND lot_id <> lot_master_id
        ) THEN
            RAISE EXCEPTION 'lot_history contains conflicting lot_id and lot_master_id values';
        END IF;

        UPDATE scm_inv_service.lot_history
        SET lot_id = lot_master_id
        WHERE lot_id IS NULL
          AND lot_master_id IS NOT NULL;
    END IF;
END
$migration$;

ALTER TABLE scm_inv_service.item_warehouse
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_id BIGINT;

ALTER TABLE scm_inv_service.item_warehouse_history
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_id BIGINT;

ALTER TABLE scm_inv_service.item_warehouse_allocation
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_id BIGINT;

ALTER TABLE scm_inv_service.item_site
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT;

ALTER TABLE scm_inv_service.item_site_history
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT;

ALTER TABLE scm_inv_service.inv_audit
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT;

ALTER TABLE scm_inv_service.inv_audit_detail
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS lot_id BIGINT;

ALTER TABLE scm_inv_service.po_receiving_balance
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT;

ALTER TABLE scm_inv_service.warehouse_monthly_summary
    ADD COLUMN IF NOT EXISTS item_id BIGINT,
    ADD COLUMN IF NOT EXISTS site_id BIGINT,
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_id BIGINT;

ALTER TABLE scm_inv_service.item_packaging
    ADD COLUMN IF NOT EXISTS item_id BIGINT;

ALTER TABLE scm_inv_service.warehouse
    ADD COLUMN IF NOT EXISTS site_id BIGINT;

ALTER TABLE scm_inv_service.warehouse_location
    ADD COLUMN IF NOT EXISTS warehouse_id BIGINT;

-- 2. Backfill master relationships
UPDATE scm_inv_service.warehouse w
SET site_id = s.id
FROM scm_inv_service.site s
WHERE w.site_id IS NULL
  AND s.company_id = w.company_id
  AND UPPER(s.code) = UPPER(w.site_code);

UPDATE scm_inv_service.warehouse_location wl
SET warehouse_id = w.id
FROM scm_inv_service.warehouse w
WHERE wl.warehouse_id IS NULL
  AND w.company_id = wl.company_id
  AND UPPER(w.code) = UPPER(wl.warehouse_code);

UPDATE scm_inv_service.item_packaging p
SET item_id = i.id
FROM scm_inv_service.item i
WHERE p.item_id IS NULL
  AND i.company_id = p.company_id
  AND UPPER(i.code) = UPPER(p.item_code);

-- 3. Backfill transaction IDs. location_id null means warehouse root.
UPDATE scm_inv_service.inv_transaction t
SET item_id = i.id
FROM scm_inv_service.item i
WHERE t.item_id IS NULL AND i.company_id = t.company_id
  AND UPPER(i.code) = UPPER(t.item_code);

UPDATE scm_inv_service.inv_transaction t
SET site_id = s.id
FROM scm_inv_service.site s
WHERE t.site_id IS NULL AND s.company_id = t.company_id
  AND UPPER(s.code) = UPPER(t.site_code);

UPDATE scm_inv_service.inv_transaction t
SET warehouse_id = w.id
FROM scm_inv_service.warehouse w
WHERE t.warehouse_id IS NULL AND w.company_id = t.company_id
  AND UPPER(w.code) = UPPER(t.warehouse_code);

UPDATE scm_inv_service.inv_transaction t
SET location_id = wl.id
FROM scm_inv_service.warehouse_location wl
WHERE t.location_id IS NULL AND wl.company_id = t.company_id
  AND UPPER(wl.code) = UPPER(t.location_code)
  AND UPPER(t.location_code) <> UPPER(t.warehouse_code);

UPDATE scm_inv_service.inv_transaction t
SET lot_id = l.id
FROM scm_inv_service.lot_master l
WHERE t.lot_id IS NULL AND l.company_id = t.company_id
  AND UPPER(l.code) = UPPER(t.lot_code);

-- 4. Backfill common stock/lot tables by the same company + code rule.
DO $migration$
DECLARE
    target_table TEXT;
BEGIN
    FOREACH target_table IN ARRAY ARRAY[
        'lot_master', 'lot_transaction', 'lot_history',
        'item_warehouse', 'item_warehouse_history',
        'item_warehouse_allocation', 'warehouse_monthly_summary'
    ]
    LOOP
        EXECUTE format(
            'UPDATE scm_inv_service.%I t SET item_id=i.id FROM scm_inv_service.item i '
            'WHERE t.item_id IS NULL AND i.company_id=t.company_id AND UPPER(i.code)=UPPER(t.item_code)',
            target_table
        );
        EXECUTE format(
            'UPDATE scm_inv_service.%I t SET site_id=s.id FROM scm_inv_service.site s '
            'WHERE t.site_id IS NULL AND s.company_id=t.company_id AND UPPER(s.code)=UPPER(t.site_code)',
            target_table
        );
        EXECUTE format(
            'UPDATE scm_inv_service.%I t SET warehouse_id=w.id FROM scm_inv_service.warehouse w '
            'WHERE t.warehouse_id IS NULL AND w.company_id=t.company_id AND UPPER(w.code)=UPPER(t.warehouse_code)',
            target_table
        );
        EXECUTE format(
            'UPDATE scm_inv_service.%I t SET location_id=wl.id FROM scm_inv_service.warehouse_location wl '
            'WHERE t.location_id IS NULL AND wl.company_id=t.company_id '
            'AND UPPER(wl.code)=UPPER(t.location_code) '
            'AND UPPER(t.location_code)<>UPPER(t.warehouse_code)',
            target_table
        );
    END LOOP;
END
$migration$;

UPDATE scm_inv_service.lot_transaction t
SET lot_id = l.id
FROM scm_inv_service.lot_master l
WHERE t.lot_id IS NULL AND l.company_id = t.company_id
  AND UPPER(l.code) = UPPER(t.lot_code);

UPDATE scm_inv_service.lot_history t
SET lot_id = l.id
FROM scm_inv_service.lot_master l
WHERE t.lot_id IS NULL AND l.company_id = t.company_id
  AND UPPER(l.code) = UPPER(t.lot_code);

UPDATE scm_inv_service.item_site t
SET item_id = i.id
FROM scm_inv_service.item i
WHERE t.item_id IS NULL AND i.company_id = t.company_id
  AND UPPER(i.code) = UPPER(t.item_code);

UPDATE scm_inv_service.item_site t
SET site_id = s.id
FROM scm_inv_service.site s
WHERE t.site_id IS NULL AND s.company_id = t.company_id
  AND UPPER(s.code) = UPPER(t.site_code);

UPDATE scm_inv_service.item_site_history t
SET item_id = i.id
FROM scm_inv_service.item i
WHERE t.item_id IS NULL AND i.company_id = t.company_id
  AND UPPER(i.code) = UPPER(t.item_code);

UPDATE scm_inv_service.item_site_history t
SET site_id = s.id
FROM scm_inv_service.site s
WHERE t.site_id IS NULL AND s.company_id = t.company_id
  AND UPPER(s.code) = UPPER(t.site_code);

UPDATE scm_inv_service.inv_audit t
SET site_id = s.id
FROM scm_inv_service.site s
WHERE t.site_id IS NULL AND s.company_id = t.company_id
  AND UPPER(s.code) = UPPER(t.site_code);

UPDATE scm_inv_service.inv_audit t
SET warehouse_id = w.id
FROM scm_inv_service.warehouse w
WHERE t.warehouse_id IS NULL AND w.company_id = t.company_id
  AND UPPER(w.code) = UPPER(t.warehouse_code);

UPDATE scm_inv_service.inv_audit_detail t
SET item_id = i.id
FROM scm_inv_service.item i
WHERE t.item_id IS NULL AND i.company_id = t.company_id
  AND UPPER(i.code) = UPPER(t.item_code);

UPDATE scm_inv_service.inv_audit_detail t
SET lot_id = l.id
FROM scm_inv_service.lot_master l
WHERE t.lot_id IS NULL AND l.company_id = t.company_id
  AND UPPER(l.code) = UPPER(t.lot_code);

UPDATE scm_inv_service.po_receiving_balance t
SET item_id = i.id
FROM scm_inv_service.item i
WHERE t.item_id IS NULL AND i.company_id = t.company_id
  AND UPPER(i.code) = UPPER(t.item_code);

UPDATE scm_inv_service.po_receiving_balance t
SET site_id = s.id
FROM scm_inv_service.site s
WHERE t.site_id IS NULL AND s.company_id = t.company_id
  AND UPPER(s.code) = UPPER(t.site_code);

UPDATE scm_inv_service.po_receiving_balance t
SET warehouse_id = w.id
FROM scm_inv_service.warehouse w
WHERE t.warehouse_id IS NULL AND w.company_id = t.company_id
  AND UPPER(w.code) = UPPER(t.warehouse_code);

-- 5. ID indexes used by joins and stock lookups.
CREATE INDEX IF NOT EXISTS inv_transaction_ref_ids_idx
    ON scm_inv_service.inv_transaction (company_id, item_id, site_id, warehouse_id, location_id);
CREATE INDEX IF NOT EXISTS inv_transaction_lot_id_idx
    ON scm_inv_service.inv_transaction (company_id, lot_id);
CREATE INDEX IF NOT EXISTS lot_master_ref_ids_idx
    ON scm_inv_service.lot_master (company_id, item_id, site_id, warehouse_id, location_id);
CREATE INDEX IF NOT EXISTS lot_transaction_ref_ids_idx
    ON scm_inv_service.lot_transaction (company_id, item_id, warehouse_id, location_id, lot_id);
CREATE INDEX IF NOT EXISTS item_warehouse_ref_ids_idx
    ON scm_inv_service.item_warehouse (company_id, item_id, site_id, warehouse_id, location_id);
CREATE INDEX IF NOT EXISTS item_site_ref_ids_idx
    ON scm_inv_service.item_site (company_id, item_id, site_id);
CREATE INDEX IF NOT EXISTS item_packaging_item_id_idx
    ON scm_inv_service.item_packaging (company_id, item_id);
CREATE INDEX IF NOT EXISTS item_warehouse_history_ref_ids_idx
    ON scm_inv_service.item_warehouse_history (company_id, item_id, warehouse_id, location_id);
CREATE INDEX IF NOT EXISTS item_warehouse_allocation_ref_ids_idx
    ON scm_inv_service.item_warehouse_allocation (company_id, item_id, warehouse_id, location_id);
CREATE INDEX IF NOT EXISTS lot_history_ref_ids_idx
    ON scm_inv_service.lot_history (company_id, lot_id, item_id, warehouse_id, location_id);
CREATE INDEX IF NOT EXISTS po_receiving_balance_ref_ids_idx
    ON scm_inv_service.po_receiving_balance (company_id, item_id, site_id, warehouse_id);

-- 6. Review orphan data before phase 2 adds NOT NULL/FK and drops *_code.
SELECT 'inv_transaction.item_id' AS check_name, COUNT(*) AS orphan_count
FROM scm_inv_service.inv_transaction WHERE item_code IS NOT NULL AND item_id IS NULL
UNION ALL
SELECT 'inv_transaction.site_id', COUNT(*)
FROM scm_inv_service.inv_transaction WHERE site_code IS NOT NULL AND site_id IS NULL
UNION ALL
SELECT 'inv_transaction.warehouse_id', COUNT(*)
FROM scm_inv_service.inv_transaction WHERE warehouse_code IS NOT NULL AND warehouse_id IS NULL
UNION ALL
SELECT 'inv_transaction.lot_id', COUNT(*)
FROM scm_inv_service.inv_transaction WHERE lot_code IS NOT NULL AND lot_id IS NULL
UNION ALL
SELECT 'item_packaging.item_id', COUNT(*)
FROM scm_inv_service.item_packaging WHERE item_code IS NOT NULL AND item_id IS NULL
UNION ALL
SELECT 'item_warehouse.item_id', COUNT(*)
FROM scm_inv_service.item_warehouse WHERE item_code IS NOT NULL AND item_id IS NULL
UNION ALL
SELECT 'lot_master.item_id', COUNT(*)
FROM scm_inv_service.lot_master WHERE item_code IS NOT NULL AND item_id IS NULL
UNION ALL
SELECT 'lot_transaction.lot_id', COUNT(*)
FROM scm_inv_service.lot_transaction WHERE lot_code IS NOT NULL AND lot_id IS NULL
UNION ALL
SELECT 'lot_history.lot_id', COUNT(*)
FROM scm_inv_service.lot_history WHERE lot_code IS NOT NULL AND lot_id IS NULL;
