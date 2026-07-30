CREATE INDEX IF NOT EXISTS item_wh_allocation_idx_outbound_request ON item_warehouse_allocation (company_id, type, header_id, transaction_id, state, status);
CREATE UNIQUE INDEX IF NOT EXISTS item_wh_allocation_uq_active_req_gi ON item_warehouse_allocation (company_id,type,header_id,transaction_id,item_warehouse_id) WHERE type='REQ_GI' AND status=1 AND state IN ('HOLD','CONFIRMED');
CREATE INDEX IF NOT EXISTS item_warehouse_idx_outbound_dimension ON item_warehouse(company_id,item_id,site_id,warehouse_id,location_id,status);
CREATE INDEX IF NOT EXISTS wms_request_line_idx_outbound_dimension ON wms_request_line(company_id,header_id,item_id,site_id,warehouse_id,location_id);
