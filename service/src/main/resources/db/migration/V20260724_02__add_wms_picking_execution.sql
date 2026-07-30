CREATE TABLE IF NOT EXISTS scm_inv_service.wms_picking_execution (
    id                 BIGINT          PRIMARY KEY,
    company_id         BIGINT          NOT NULL,
    task_id            BIGINT          NOT NULL,
    task_line_id       BIGINT          NOT NULL,
    inv_header_id      BIGINT          NOT NULL,
    inv_transaction_id BIGINT          NOT NULL,
    item_id            BIGINT          NOT NULL,
    site_id            BIGINT          NOT NULL,
    warehouse_id       BIGINT          NOT NULL,
    lot_id              BIGINT          NOT NULL,
    source_location_id BIGINT          NOT NULL,
    target_location_id BIGINT,
    quantity           NUMERIC(38, 12) NOT NULL,
    unit               VARCHAR(20)     NOT NULL,
    location_mode      VARCHAR(30)     NOT NULL,
    idempotency_key    VARCHAR(100)    NOT NULL,
    serial_numbers     TEXT,
    handling_unit_codes TEXT,
    state              VARCHAR(20)     NOT NULL,
    version            BIGINT,
    status             INTEGER         NOT NULL DEFAULT 1,
    create_by          VARCHAR(255),
    create_date        TIMESTAMPTZ,
    update_by          VARCHAR(255),
    modified_date      TIMESTAMPTZ,

    CONSTRAINT wms_picking_execution_quantity_chk CHECK (quantity > 0),
    CONSTRAINT wms_picking_execution_mode_chk CHECK (
        location_mode IN ('CONFIRM_ONLY', 'MOVE_TO_STAGING')
    ),
    CONSTRAINT wms_picking_execution_state_chk CHECK (
        state IN ('PICKED', 'ISSUED', 'CANCELLED')
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS wms_pick_exec_uq_idempotency
    ON scm_inv_service.wms_picking_execution (company_id, idempotency_key);

CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_task
    ON scm_inv_service.wms_picking_execution (company_id, task_id, state);

CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_gi
    ON scm_inv_service.wms_picking_execution (company_id, inv_header_id, state);

CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_transaction
    ON scm_inv_service.wms_picking_execution (company_id, inv_transaction_id, state);

CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_source
    ON scm_inv_service.wms_picking_execution (
        company_id, source_location_id, item_id, lot_id, state
    );
