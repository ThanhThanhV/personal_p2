-- Outbound chuẩn: REQ-GI giữ tồn chính thức -> Picking lấy hàng vật lý -> GI ghi sổ cuối.
-- Các cột inventory_* luôn chỉ bucket tồn chính thức; from/source_location_id là vị trí vật lý.

ALTER TABLE scm_inv_service.wms_task_line
    ADD COLUMN IF NOT EXISTS request_header_id BIGINT,
    ADD COLUMN IF NOT EXISTS request_allocation_id BIGINT,
    ADD COLUMN IF NOT EXISTS inventory_stock_id BIGINT,
    ADD COLUMN IF NOT EXISTS inventory_location_id BIGINT;

CREATE INDEX IF NOT EXISTS wms_task_line_idx_request
    ON scm_inv_service.wms_task_line
        (company_id, request_header_id, request_allocation_id, status);

COMMENT ON COLUMN scm_inv_service.wms_task_line.request_header_id IS
    'Header REQ-GI nguồn của Picking; tồn tại trước chứng từ GI.';

COMMENT ON COLUMN scm_inv_service.wms_task_line.request_allocation_id IS
    'Allocation REQ-GI giữ bucket tồn chính thức cho dòng Picking.';

COMMENT ON COLUMN scm_inv_service.wms_task_line.inventory_stock_id IS
    'ID ItemWarehouse chính thức sẽ bị GI trừ khi ghi sổ.';

COMMENT ON COLUMN scm_inv_service.wms_task_line.inventory_location_id IS
    'Vị trí của bucket tồn chính thức; có thể khác from_location_id vật lý.';

ALTER TABLE scm_inv_service.wms_picking_execution
    ALTER COLUMN inv_header_id DROP NOT NULL,
    ALTER COLUMN inv_transaction_id DROP NOT NULL,
    ADD COLUMN IF NOT EXISTS request_header_id BIGINT,
    ADD COLUMN IF NOT EXISTS request_line_id BIGINT,
    ADD COLUMN IF NOT EXISTS request_allocation_id BIGINT,
    ADD COLUMN IF NOT EXISTS inventory_stock_id BIGINT,
    ADD COLUMN IF NOT EXISTS inventory_location_id BIGINT,
    ADD COLUMN IF NOT EXISTS issued_quantity NUMERIC(38, 12) NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_request
    ON scm_inv_service.wms_picking_execution
        (company_id, request_header_id, request_allocation_id, state);

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.source_location_id IS
    'Vị trí vật lý thực tế nơi nhân viên lấy hàng.';

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.inventory_stock_id IS
    'ID ItemWarehouse chính thức liên kết với lượng đã lấy; không phải vị trí vật lý.';

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.inventory_location_id IS
    'Vị trí tồn chính thức mà GI phải trừ; có thể null hoặc khác source_location_id.';

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.issued_quantity IS
    'Phần lượng đã lấy đã được các GI ghi sổ; quantity - issued_quantity là lượng chờ xuất.';

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ALTER COLUMN inv_header_id DROP NOT NULL,
    ALTER COLUMN document_allocation_id DROP NOT NULL,
    ADD COLUMN IF NOT EXISTS task_id BIGINT,
    ADD COLUMN IF NOT EXISTS task_line_id BIGINT;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    DROP CONSTRAINT IF EXISTS wms_request_fulfillment_state_chk;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD CONSTRAINT wms_request_fulfillment_state_chk CHECK (
        state IN (
            'CLAIMED',
            'PICKING_PLANNED',
            'PICKING',
            'PICKED',
            'PARTIALLY_ISSUED',
            'ISSUED',
            'TRANSFERRED',
            'CANCELLED',
            'RELEASED'
        )
    );

ALTER TABLE scm_inv_service.wms_request_fulfillment
    DROP CONSTRAINT IF EXISTS wms_request_fulfillment_document_type_chk;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD CONSTRAINT wms_request_fulfillment_document_type_chk CHECK (
        document_type IN ('PICKING', 'GI', 'TRN')
    );

CREATE UNIQUE INDEX IF NOT EXISTS wms_fulfillment_uq_active_picking_line
    ON scm_inv_service.wms_request_fulfillment
        (company_id, task_line_id, request_allocation_id)
    WHERE document_type = 'PICKING'
      AND status = 1
      AND state IN ('PICKING_PLANNED', 'PICKING', 'PICKED', 'PARTIALLY_ISSUED');

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_picking_issue_link (
    id                   BIGINT PRIMARY KEY,
    company_id           BIGINT NOT NULL,
    picking_execution_id BIGINT NOT NULL,
    inv_header_id        BIGINT NOT NULL,
    inv_transaction_id   BIGINT NOT NULL,
    quantity             NUMERIC(38, 12) NOT NULL,
    version              BIGINT,
    status               INTEGER NOT NULL DEFAULT 1,
    create_by            VARCHAR(255),
    create_date          TIMESTAMPTZ,
    update_by            VARCHAR(255),
    modified_date        TIMESTAMPTZ,

    CONSTRAINT wms_picking_issue_link_quantity_chk CHECK (quantity > 0)
);

CREATE INDEX IF NOT EXISTS wms_pick_issue_idx_execution
    ON scm_inv_service.wms_picking_issue_link
        (company_id, picking_execution_id, status);

CREATE INDEX IF NOT EXISTS wms_pick_issue_idx_gi
    ON scm_inv_service.wms_picking_issue_link
        (company_id, inv_header_id, inv_transaction_id, status);

CREATE UNIQUE INDEX IF NOT EXISTS wms_pick_issue_uq_active_execution_gi_line
    ON scm_inv_service.wms_picking_issue_link
        (company_id, picking_execution_id, inv_transaction_id)
    WHERE status = 1;

COMMENT ON TABLE scm_inv_service.wms_picking_issue_link IS
    'Audit nhiều-nhiều giữa lượng Picking vật lý và dòng GI ghi sổ thực tế.';

COMMENT ON COLUMN scm_inv_service.wms_picking_issue_link.picking_execution_id IS
    'Nguồn lượng đã lấy vật lý.';

COMMENT ON COLUMN scm_inv_service.wms_picking_issue_link.inv_transaction_id IS
    'Đích là dòng GI nhận một phần lượng đã lấy.';
