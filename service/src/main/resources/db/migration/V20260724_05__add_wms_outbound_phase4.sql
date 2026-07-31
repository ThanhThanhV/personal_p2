ALTER TABLE scm_inv_service.wms_request_header
    ADD COLUMN IF NOT EXISTS close_reason TEXT,
    ADD COLUMN IF NOT EXISTS closed_by VARCHAR(255),
    ADD COLUMN IF NOT EXISTS closed_at TIMESTAMPTZ;

ALTER TABLE scm_inv_service.wms_request_header
    DROP CONSTRAINT IF EXISTS wms_request_header_state_chk;

ALTER TABLE scm_inv_service.wms_request_header
    ADD CONSTRAINT wms_request_header_state_chk
    CHECK (
        state IN (
            'NEW',
            'IN_PROGRESS',
            'COMPLETED',
            'CLOSED_PARTIAL',
            'CANCELLED'
        )
    );

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD COLUMN IF NOT EXISTS variance_state VARCHAR(20),
    ADD COLUMN IF NOT EXISTS variance_approved_by VARCHAR(255),
    ADD COLUMN IF NOT EXISTS variance_approved_at TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_outbound_amendment (
    id                BIGINT PRIMARY KEY,
    company_id        BIGINT NOT NULL,
    request_header_id BIGINT NOT NULL,
    version_no        INTEGER NOT NULL,
    reason            TEXT NOT NULL,
    state             VARCHAR(20) NOT NULL,
    decision_reason   TEXT,
    decided_by        VARCHAR(255),
    decided_at        TIMESTAMPTZ,
    version           BIGINT,
    status            INTEGER NOT NULL DEFAULT 1,
    create_by         VARCHAR(255),
    create_date       TIMESTAMPTZ,
    update_by         VARCHAR(255),
    modified_date     TIMESTAMPTZ,

    CONSTRAINT wms_out_amendment_version_chk CHECK (version_no > 0),
    CONSTRAINT wms_out_amendment_state_chk CHECK (
        state IN ('PENDING', 'APPROVED', 'REJECTED')
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS wms_out_amendment_uq_version
    ON scm_inv_service.wms_outbound_amendment (
        company_id,
        request_header_id,
        version_no
    );

CREATE UNIQUE INDEX IF NOT EXISTS wms_out_amendment_uq_pending
    ON scm_inv_service.wms_outbound_amendment (
        company_id,
        request_header_id
    )
    WHERE state = 'PENDING' AND status = 1;

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_outbound_amendment_line (
    id                BIGINT PRIMARY KEY,
    company_id        BIGINT NOT NULL,
    amendment_id      BIGINT NOT NULL,
    request_line_id   BIGINT,
    item_id           BIGINT NOT NULL,
    site_id           BIGINT NOT NULL,
    warehouse_id      BIGINT NOT NULL,
    location_id       BIGINT,
    lot_id            BIGINT,
    unit              VARCHAR(20) NOT NULL,
    old_quantity      NUMERIC(38, 12) NOT NULL,
    new_quantity      NUMERIC(38, 12) NOT NULL,
    delta_quantity    NUMERIC(38, 12) NOT NULL,
    description       TEXT,
    version           BIGINT,
    status            INTEGER NOT NULL DEFAULT 1,
    create_by         VARCHAR(255),
    create_date       TIMESTAMPTZ,
    update_by         VARCHAR(255),
    modified_date     TIMESTAMPTZ,

    CONSTRAINT wms_out_amendment_line_quantity_chk CHECK (
        old_quantity >= 0 AND new_quantity >= 0
    )
);

CREATE INDEX IF NOT EXISTS wms_out_amendment_line_idx_header
    ON scm_inv_service.wms_outbound_amendment_line (
        company_id,
        amendment_id
    );

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_outbound_variance (
    id                        BIGINT PRIMARY KEY,
    company_id                BIGINT NOT NULL,
    request_header_id         BIGINT NOT NULL,
    request_line_id           BIGINT NOT NULL,
    fulfillment_id            BIGINT NOT NULL,
    inv_header_id             BIGINT NOT NULL,
    inv_transaction_id        BIGINT NOT NULL,
    previous_claimed_quantity NUMERIC(38, 12) NOT NULL,
    requested_issue_quantity  NUMERIC(38, 12) NOT NULL,
    variance_quantity         NUMERIC(38, 12) NOT NULL,
    reason                    TEXT NOT NULL,
    state                     VARCHAR(20) NOT NULL,
    decision_reason           TEXT,
    decided_by                VARCHAR(255),
    decided_at                TIMESTAMPTZ,
    version                   BIGINT,
    status                    INTEGER NOT NULL DEFAULT 1,
    create_by                 VARCHAR(255),
    create_date               TIMESTAMPTZ,
    update_by                 VARCHAR(255),
    modified_date             TIMESTAMPTZ,

    CONSTRAINT wms_out_variance_quantity_chk CHECK (
        previous_claimed_quantity >= 0
        AND requested_issue_quantity > 0
    ),
    CONSTRAINT wms_out_variance_state_chk CHECK (
        state IN ('PENDING', 'APPROVED', 'REJECTED')
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS wms_out_variance_uq_pending
    ON scm_inv_service.wms_outbound_variance (
        company_id,
        fulfillment_id
    )
    WHERE state = 'PENDING' AND status = 1;

CREATE INDEX IF NOT EXISTS wms_out_variance_idx_request
    ON scm_inv_service.wms_outbound_variance (
        company_id,
        request_header_id,
        create_date
    );

COMMENT ON TABLE scm_inv_service.wms_outbound_amendment IS
    'Phiên bản điều chỉnh có kiểm soát cho REQ-GI đã duyệt.';

COMMENT ON TABLE scm_inv_service.wms_outbound_amendment_line IS
    'Snapshot số lượng cũ, mới và chiều tồn của từng dòng amendment REQ-GI.';

COMMENT ON TABLE scm_inv_service.wms_outbound_variance IS
    'Audit đề nghị và quyết định xuất thiếu hoặc xuất vượt theo từng fulfillment GI.';
