-- Manual-lot references are validated and written by the application transaction.
-- Do not recreate database FK/CHECK constraints here: old environments may still
-- have constraints created by an earlier migration with a different name.
DO $$
DECLARE
    constraint_row RECORD;
BEGIN
    FOR constraint_row IN
        SELECT n.nspname AS schema_name,
               c.relname AS table_name,
               con.conname AS constraint_name
        FROM pg_constraint con
        JOIN pg_class c ON c.oid = con.conrelid
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'scm_inv_service'
          AND c.relname IN ('lot_catalog', 'lot_binding', 'lot_master', 'inv_transaction')
          AND con.contype IN ('f', 'c')
    LOOP
        EXECUTE format('ALTER TABLE %I.%I DROP CONSTRAINT IF EXISTS %I',
                       constraint_row.schema_name,
                       constraint_row.table_name,
                       constraint_row.constraint_name);
    END LOOP;
END $$;

-- Keep the indexes declared by the corresponding entities and repository queries.
CREATE UNIQUE INDEX IF NOT EXISTS item_uq_company_id_id
    ON scm_inv_service.item (company_id, id);

CREATE UNIQUE INDEX IF NOT EXISTS lot_catalog_uq_company_code
    ON scm_inv_service.lot_catalog (company_id, normalized_code);

CREATE INDEX IF NOT EXISTS lot_catalog_idx_eligible
    ON scm_inv_service.lot_catalog (company_id, status, valid_from, valid_to);

CREATE UNIQUE INDEX IF NOT EXISTS lot_binding_uq_catalog_scope
    ON scm_inv_service.lot_binding (company_id, lot_catalog_id);

CREATE INDEX IF NOT EXISTS lot_binding_idx_storage
    ON scm_inv_service.lot_binding
       (company_id, item_id, site_id, warehouse_id, location_id, status);

CREATE INDEX IF NOT EXISTS lot_binding_idx_exact_active
    ON scm_inv_service.lot_binding
       (company_id, lot_catalog_id, item_id, site_id, warehouse_id,
        location_id, binding_level, state, status);

CREATE INDEX IF NOT EXISTS inv_transaction_idx_selected_lot_catalog
    ON scm_inv_service.inv_transaction (company_id, selected_lot_catalog_id);

CREATE INDEX IF NOT EXISTS lot_master_idx_lot_catalog
    ON scm_inv_service.lot_master (company_id, lot_catalog_id);

CREATE UNIQUE INDEX IF NOT EXISTS lot_master_uq_manual_binding
    ON scm_inv_service.lot_master (company_id, lot_binding_id);
