ALTER TABLE scm_inv_service.item_warehouse
    ADD COLUMN IF NOT EXISTS allocated_transfer NUMERIC(38, 12) NOT NULL DEFAULT 0;

COMMENT ON COLUMN scm_inv_service.item_warehouse.allocated_transfer IS
    'Số lượng đang được giữ riêng cho REQ-TRN/TRN; không gộp vào allocated_gi.';

UPDATE scm_inv_service.item_warehouse stock
SET allocated_transfer = COALESCE(transfer_hold.quantity, 0),
    allocated_gi = GREATEST(
        COALESCE(stock.allocated_gi, 0) - COALESCE(transfer_hold.quantity, 0),
        0
    ),
    allocated = COALESCE(stock.allocated_so, 0)
        + GREATEST(
            COALESCE(stock.allocated_gi, 0) - COALESCE(transfer_hold.quantity, 0),
            0
        )
        + COALESCE(transfer_hold.quantity, 0),
    available = COALESCE(stock.on_hand, 0) - (
        COALESCE(stock.allocated_so, 0)
        + GREATEST(
            COALESCE(stock.allocated_gi, 0) - COALESCE(transfer_hold.quantity, 0),
            0
        )
        + COALESCE(transfer_hold.quantity, 0)
    )
FROM (
    SELECT item_warehouse_id, SUM(remaining_quantity) AS quantity
    FROM scm_inv_service.item_warehouse_allocation
    WHERE type IN ('REQ_TRN', 'TRN')
      AND status = 1
      AND state IN ('HOLD', 'CONFIRMED')
    GROUP BY item_warehouse_id
) transfer_hold
WHERE stock.id = transfer_hold.item_warehouse_id;

ALTER TABLE scm_inv_service.wms_task_line
    ADD COLUMN IF NOT EXISTS to_site_id BIGINT,
    ADD COLUMN IF NOT EXISTS to_warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS to_lot_id BIGINT;

COMMENT ON COLUMN scm_inv_service.wms_task_line.to_site_id IS
    'Site đích của TRANSFER task.';
COMMENT ON COLUMN scm_inv_service.wms_task_line.to_warehouse_id IS
    'Kho đích của TRANSFER task.';
COMMENT ON COLUMN scm_inv_service.wms_task_line.to_lot_id IS
    'Lô đích ghép cặp với lot nguồn của TRANSFER task.';

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_transfer_execution (
    id BIGINT PRIMARY KEY,
    company_id BIGINT NOT NULL,
    task_id BIGINT NOT NULL,
    task_line_id BIGINT NOT NULL,
    inv_header_id BIGINT NOT NULL,
    source_lot_transaction_id BIGINT NOT NULL,
    target_lot_transaction_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    source_site_id BIGINT,
    source_warehouse_id BIGINT,
    source_location_id BIGINT,
    source_lot_id BIGINT,
    target_site_id BIGINT,
    target_warehouse_id BIGINT,
    target_location_id BIGINT,
    target_lot_id BIGINT,
    quantity NUMERIC(38, 12) NOT NULL,
    idempotency_key VARCHAR(150) NOT NULL,
    state VARCHAR(20) NOT NULL,
    comments TEXT,
    create_by VARCHAR(255),
    update_by VARCHAR(255),
    create_date TIMESTAMP WITH TIME ZONE,
    modified_date TIMESTAMP WITH TIME ZONE,
    version BIGINT DEFAULT 0,
    status INTEGER NOT NULL DEFAULT 1
);

CREATE UNIQUE INDEX IF NOT EXISTS wms_trn_exec_uq_idempotency
    ON scm_inv_service.wms_transfer_execution (company_id, idempotency_key);

CREATE INDEX IF NOT EXISTS wms_trn_exec_idx_task
    ON scm_inv_service.wms_transfer_execution
        (company_id, task_id, task_line_id);

CREATE INDEX IF NOT EXISTS wms_trn_exec_idx_header
    ON scm_inv_service.wms_transfer_execution
        (company_id, inv_header_id, state);

DROP INDEX IF EXISTS scm_inv_service.wms_fulfillment_uq_active_transfer_claim;

CREATE UNIQUE INDEX IF NOT EXISTS wms_fulfillment_uq_active_transfer_claim
    ON scm_inv_service.wms_request_fulfillment
        (company_id, lot_transaction_id, request_allocation_id)
    WHERE document_type = 'TRN'
      AND status = 1
      AND state IN ('CLAIMED', 'PICKING', 'PICKED', 'TRANSFERRED');
