-- WAREHOUSE va LOCATION la hai khoa binding doc lap, khong phai quan he cha-con.
-- Du lieu child cu do Put-away tao duoc ngung hoat dong; binding WAREHOUSE goc
-- tiep tuc la pham vi cua LotMaster hien huu.
UPDATE scm_inv_service.lot_binding
SET status = 0, state = 'INACTIVE', modified_date = NOW(), update_by = 'flyway'
WHERE binding_level = 'LOCATION' AND parent_binding_id IS NOT NULL AND status = 1;

DROP INDEX IF EXISTS scm_inv_service.lot_binding_uq_warehouse;
DROP INDEX IF EXISTS scm_inv_service.lot_binding_uq_location;

ALTER TABLE scm_inv_service.lot_binding
    DROP CONSTRAINT IF EXISTS lot_binding_dimension_chk,
    DROP CONSTRAINT IF EXISTS lot_binding_parent_fk,
    DROP COLUMN IF EXISTS parent_binding_id;

ALTER TABLE scm_inv_service.lot_binding
    ADD CONSTRAINT lot_binding_dimension_chk CHECK (
        (binding_level = 'WAREHOUSE' AND location_id IS NULL)
        OR (binding_level = 'LOCATION' AND location_id IS NOT NULL)
    );

-- Mot catalog chi co mot pham vi su dung active: hoac Warehouse, hoac Location.
CREATE UNIQUE INDEX IF NOT EXISTS lot_binding_uq_active_catalog_scope
    ON scm_inv_service.lot_binding (company_id, lot_catalog_id)
    WHERE status = 1;

COMMENT ON COLUMN scm_inv_service.lot_binding.binding_level IS
    'Pham vi doc lap: WAREHOUSE=(item,site,warehouse), LOCATION=(item,site,warehouse,location); khong co quan he cha-con';
