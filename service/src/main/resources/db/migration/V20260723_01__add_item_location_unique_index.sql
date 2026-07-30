-- Prevent duplicate location stock rows, including rows without a lot.
-- Stop on legacy duplicates so balances are not merged or discarded silently.
DO $$
DECLARE
    duplicate_groups BIGINT;
BEGIN
    SELECT COUNT(*)
      INTO duplicate_groups
      FROM (
          SELECT company_id, site_id, warehouse_id, location_id, item_id, COALESCE(lot_id, 0)
            FROM scm_inv_service.item_location
           GROUP BY company_id, site_id, warehouse_id, location_id, item_id, COALESCE(lot_id, 0)
          HAVING COUNT(*) > 1
      ) duplicates;

    IF duplicate_groups > 0 THEN
        RAISE EXCEPTION
            'item_location contains % duplicate stock key group(s); reconcile balances before creating the unique index',
            duplicate_groups;
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS item_location_unique_stock_idx
    ON scm_inv_service.item_location (
        company_id,
        site_id,
        warehouse_id,
        location_id,
        item_id,
        COALESCE(lot_id, 0)
    );
