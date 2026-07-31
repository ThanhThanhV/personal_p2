CREATE TABLE IF NOT EXISTS scm_inv_service.wms_request_fulfillment (
    id                    BIGINT         PRIMARY KEY,
    company_id            BIGINT         NOT NULL,
    request_header_id     BIGINT         NOT NULL,
    request_line_id       BIGINT         NOT NULL,
    request_allocation_id BIGINT         NOT NULL,
    inv_header_id         BIGINT         NOT NULL,
    inv_transaction_id    BIGINT         NOT NULL,
    gi_allocation_id      BIGINT         NOT NULL,
    claimed_quantity      NUMERIC(38, 12) NOT NULL DEFAULT 0,
    picked_quantity       NUMERIC(38, 12) NOT NULL DEFAULT 0,
    issued_quantity       NUMERIC(38, 12) NOT NULL DEFAULT 0,
    variance_quantity     NUMERIC(38, 12) NOT NULL DEFAULT 0,
    variance_reason       TEXT,
    state                 VARCHAR(20)     NOT NULL,
    version               BIGINT,
    status                INTEGER         NOT NULL DEFAULT 1,
    create_by             VARCHAR(255),
    create_date           TIMESTAMPTZ,
    update_by             VARCHAR(255),
    modified_date         TIMESTAMPTZ,

    CONSTRAINT wms_request_fulfillment_quantity_chk CHECK (
        claimed_quantity >= 0
        AND picked_quantity >= 0
        AND issued_quantity >= 0
    ),
    CONSTRAINT wms_request_fulfillment_state_chk CHECK (
        state IN ('CLAIMED', 'PICKING', 'PICKED', 'ISSUED', 'CANCELLED', 'RELEASED')
    )
);

CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_request_line
    ON scm_inv_service.wms_request_fulfillment (company_id, request_line_id, state);

CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_inv_transaction
    ON scm_inv_service.wms_request_fulfillment (company_id, inv_transaction_id, state);

CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_request_allocation
    ON scm_inv_service.wms_request_fulfillment (company_id, request_allocation_id, state);

CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_inv_header
    ON scm_inv_service.wms_request_fulfillment (company_id, inv_header_id, state);

CREATE UNIQUE INDEX IF NOT EXISTS wms_fulfillment_uq_active_claim
    ON scm_inv_service.wms_request_fulfillment (
        company_id,
        inv_transaction_id,
        request_allocation_id
    )
    WHERE status = 1 AND state IN ('CLAIMED', 'PICKING', 'PICKED', 'ISSUED');
