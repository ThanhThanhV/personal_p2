CREATE TABLE IF NOT EXISTS scm_inv_service.wms_picking_execution_code (
    id           BIGINT       PRIMARY KEY,
    company_id   BIGINT       NOT NULL,
    execution_id BIGINT       NOT NULL,
    task_id      BIGINT       NOT NULL,
    task_line_id BIGINT       NOT NULL,
    item_id      BIGINT       NOT NULL,
    lot_id       BIGINT       NOT NULL,
    code_type    VARCHAR(20)  NOT NULL,
    code         VARCHAR(100) NOT NULL,
    state        VARCHAR(20)  NOT NULL,
    version      BIGINT,
    status       INTEGER      NOT NULL DEFAULT 1,
    create_by    VARCHAR(255),
    create_date  TIMESTAMPTZ,
    update_by    VARCHAR(255),
    modified_date TIMESTAMPTZ,

    CONSTRAINT wms_picking_execution_code_type_chk CHECK (
        code_type IN ('SERIAL', 'HANDLING_UNIT')
    ),
    CONSTRAINT wms_picking_execution_code_state_chk CHECK (
        state IN ('PICKED', 'ISSUED', 'CANCELLED')
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS wms_pick_code_uq_company_type_code
    ON scm_inv_service.wms_picking_execution_code (company_id, code_type, code)
    WHERE state IN ('PICKED', 'ISSUED');

CREATE INDEX IF NOT EXISTS wms_pick_code_idx_execution
    ON scm_inv_service.wms_picking_execution_code (company_id, execution_id);

CREATE INDEX IF NOT EXISTS wms_pick_code_idx_task_line
    ON scm_inv_service.wms_picking_execution_code (company_id, task_line_id);

COMMENT ON TABLE scm_inv_service.wms_picking_execution_code IS
    'Mỗi dòng lưu một serial hoặc handling unit đã dùng khi picking; unique key ngăn hai execution dùng trùng mã.';
