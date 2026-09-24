-- Older dev databases may predate the transaction conversion snapshot columns.
-- Preserve existing snapshots and leave unknown historical values NULL:
-- today's Item unit/rate cannot reconstruct the original transaction safely.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS base_quantity NUMERIC(38,12),
    ADD COLUMN IF NOT EXISTS base_unit VARCHAR(255);
