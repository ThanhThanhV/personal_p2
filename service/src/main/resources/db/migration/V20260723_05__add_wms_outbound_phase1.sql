CREATE INDEX IF NOT EXISTS item_wh_allocation_idx_outbound_request ON item_warehouse_allocation (company_id, type, header_id, transaction_id, state, status);
CREATE UNIQUE INDEX IF NOT EXISTS item_wh_allocation_uq_active_req_gi ON item_warehouse_allocation (company_id,type,header_id,transaction_id,item_warehouse_id) WHERE type='REQ_GI' AND status=1 AND state IN ('HOLD','CONFIRMED');
