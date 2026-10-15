-- NULL giu nguyen nghia ITEM_LOCATION cho ke hoach va execution cu.
ALTER TABLE scm_inv_service.wms_task_line ADD COLUMN stock_source VARCHAR(30);
ALTER TABLE scm_inv_service.wms_picking_execution ADD COLUMN stock_source VARCHAR(30);

-- Ton chinh thuc cap kho khong co vi tri vat ly. Lo van bat buoc.
ALTER TABLE scm_inv_service.wms_picking_execution ALTER COLUMN source_location_id DROP NOT NULL;
ALTER TABLE scm_inv_service.wms_picking_execution
    ADD CONSTRAINT wms_pick_exec_source_location_ck
    CHECK (source_location_id IS NOT NULL OR stock_source IS NOT DISTINCT FROM 'OFFICIAL_STOCK');
ALTER TABLE scm_inv_service.wms_task_line
    ADD CONSTRAINT wms_task_line_stock_source_ck
    CHECK (stock_source IS NULL OR stock_source IN ('ITEM_LOCATION', 'OFFICIAL_STOCK'));
ALTER TABLE scm_inv_service.wms_picking_execution
    ADD CONSTRAINT wms_pick_exec_stock_source_ck
    CHECK (stock_source IS NULL OR stock_source IN ('ITEM_LOCATION', 'OFFICIAL_STOCK'));
