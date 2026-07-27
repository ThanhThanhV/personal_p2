ALTER TABLE scm_inv_service.item_warehouse_allocation
    ADD COLUMN IF NOT EXISTS lot_id BIGINT;

COMMENT ON COLUMN scm_inv_service.item_warehouse_allocation.lot_id IS
    'Lô nguồn được giữ cho REQ-TRN/TRN; để trống với allocation không quản lý theo lô.';

CREATE INDEX IF NOT EXISTS item_wh_allocation_idx_transfer_lot
    ON scm_inv_service.item_warehouse_allocation
        (company_id, lot_id, type, state, status);

CREATE UNIQUE INDEX IF NOT EXISTS item_wh_allocation_uq_active_req_trn
    ON scm_inv_service.item_warehouse_allocation
        (company_id, type, header_id, transaction_id, item_warehouse_id, lot_id)
    WHERE type = 'REQ_TRN'
      AND status = 1
      AND state IN ('HOLD', 'CONFIRMED');

ALTER TABLE scm_inv_service.wms_request_fulfillment
    RENAME COLUMN gi_allocation_id TO document_allocation_id;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ALTER COLUMN inv_transaction_id DROP NOT NULL;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD COLUMN IF NOT EXISTS lot_transaction_id BIGINT,
    ADD COLUMN IF NOT EXISTS document_type VARCHAR(10) NOT NULL DEFAULT 'GI',
    ADD COLUMN IF NOT EXISTS transferred_quantity NUMERIC(38, 12) NOT NULL DEFAULT 0;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ALTER COLUMN document_type DROP DEFAULT;

COMMENT ON TABLE scm_inv_service.wms_request_fulfillment IS
    'Liên kết tiến độ claim/thực hiện giữa dòng yêu cầu kho và chứng từ GI hoặc TRN; không trực tiếp giữ tồn.';

COMMENT ON COLUMN scm_inv_service.wms_request_fulfillment.document_allocation_id IS
    'Allocation con đã chuyển quyền giữ sang chứng từ GI hoặc TRN.';

COMMENT ON COLUMN scm_inv_service.wms_request_fulfillment.lot_transaction_id IS
    'ID vế nguồn LotTransaction của TRN; để trống đối với GI.';

COMMENT ON COLUMN scm_inv_service.wms_request_fulfillment.document_type IS
    'Loại chứng từ thực hiện yêu cầu: GI hoặc TRN.';

COMMENT ON COLUMN scm_inv_service.wms_request_fulfillment.transferred_quantity IS
    'Số lượng REQ-TRN đã được TRN ghi sổ thành công.';

ALTER TABLE scm_inv_service.wms_request_fulfillment
    DROP CONSTRAINT IF EXISTS wms_request_fulfillment_state_chk;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD CONSTRAINT wms_request_fulfillment_state_chk CHECK (
        state IN (
            'CLAIMED',
            'PICKING',
            'PICKED',
            'ISSUED',
            'TRANSFERRED',
            'CANCELLED',
            'RELEASED'
        )
    );

ALTER TABLE scm_inv_service.wms_request_fulfillment
    DROP CONSTRAINT IF EXISTS wms_request_fulfillment_quantity_chk;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD CONSTRAINT wms_request_fulfillment_quantity_chk CHECK (
        claimed_quantity >= 0
        AND picked_quantity >= 0
        AND issued_quantity >= 0
        AND transferred_quantity >= 0
        AND transferred_quantity <= claimed_quantity
    );

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD CONSTRAINT wms_request_fulfillment_document_type_chk CHECK (
        document_type IN ('GI', 'TRN')
    );

DROP INDEX IF EXISTS scm_inv_service.wms_fulfillment_uq_active_claim;

CREATE UNIQUE INDEX IF NOT EXISTS wms_fulfillment_uq_active_gi_claim
    ON scm_inv_service.wms_request_fulfillment
        (company_id, inv_transaction_id, request_allocation_id)
    WHERE document_type = 'GI'
      AND status = 1
      AND state IN ('CLAIMED', 'PICKING', 'PICKED', 'ISSUED');

CREATE UNIQUE INDEX IF NOT EXISTS wms_fulfillment_uq_active_transfer_claim
    ON scm_inv_service.wms_request_fulfillment
        (company_id, lot_transaction_id, request_allocation_id)
    WHERE document_type = 'TRN'
      AND status = 1
      AND state IN ('CLAIMED', 'TRANSFERRED');

CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_lot_transaction
    ON scm_inv_service.wms_request_fulfillment
        (company_id, lot_transaction_id, state);
