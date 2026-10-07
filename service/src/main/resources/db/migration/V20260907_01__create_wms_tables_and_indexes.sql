-- Bootstrap the active WMS schema at its current model version.
--
-- WMS is opt-in per tenant. This migration intentionally does not insert
-- config(type = 'wms_config') rows: no published profile means all WMS
-- enable flags resolve to false in WmsConfigService.
--
-- The retired serial inventory model is intentionally excluded. In particular,
-- this migration does not create wms_serial, wms_serial_inventory, or
-- wms_inv_transaction_serial.

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_request_header (
    id                 BIGINT PRIMARY KEY,
    company_id         BIGINT,
    code               VARCHAR(50) NOT NULL UNIQUE,
    type               VARCHAR(20) NOT NULL,
    mode               VARCHAR(20),
    cate_request_id    BIGINT,
    org_id             BIGINT,
    supplier           VARCHAR(50),
    expected_date      TIMESTAMPTZ,
    description        TEXT,
    state              VARCHAR(20) NOT NULL DEFAULT 'NEW',
    close_reason       TEXT,
    close_reason_code  VARCHAR(50),
    closed_by          VARCHAR(255),
    closed_at          TIMESTAMPTZ,
    wms_config_version VARCHAR(100),
    wms_config_data    TEXT,
    requester_id       BIGINT,
    requesting_date    TIMESTAMPTZ,
    version            BIGINT,
    status             INTEGER,
    create_by          VARCHAR(255),
    create_date        TIMESTAMPTZ,
    update_by          VARCHAR(255),
    modified_date      TIMESTAMPTZ
);

-- Reconcile installations where Hibernate or an earlier unpublished script
-- already created only part of the request header.
ALTER TABLE scm_inv_service.wms_request_header
    ADD COLUMN IF NOT EXISTS mode VARCHAR(20),
    ADD COLUMN IF NOT EXISTS cate_request_id BIGINT,
    ADD COLUMN IF NOT EXISTS org_id BIGINT,
    ADD COLUMN IF NOT EXISTS supplier VARCHAR(50),
    ADD COLUMN IF NOT EXISTS expected_date TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS description TEXT,
    ADD COLUMN IF NOT EXISTS state VARCHAR(20),
    ADD COLUMN IF NOT EXISTS close_reason TEXT,
    ADD COLUMN IF NOT EXISTS close_reason_code VARCHAR(50),
    ADD COLUMN IF NOT EXISTS closed_by VARCHAR(255),
    ADD COLUMN IF NOT EXISTS closed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS wms_config_version VARCHAR(100),
    ADD COLUMN IF NOT EXISTS wms_config_data TEXT,
    ADD COLUMN IF NOT EXISTS requester_id BIGINT,
    ADD COLUMN IF NOT EXISTS requesting_date TIMESTAMPTZ;

UPDATE scm_inv_service.wms_request_header
   SET state = CASE
       WHEN status = 1 THEN 'IN_PROGRESS'
       WHEN status IN (3, 4) THEN 'CANCELLED'
       ELSE 'NEW'
   END
 WHERE state IS NULL;

ALTER TABLE scm_inv_service.wms_request_header
    ALTER COLUMN state SET DEFAULT 'NEW',
    ALTER COLUMN state SET NOT NULL;

ALTER TABLE scm_inv_service.wms_request_header
    DROP CONSTRAINT IF EXISTS wms_request_header_state_chk,
    DROP CONSTRAINT IF EXISTS wms_request_header_mode_chk;

ALTER TABLE scm_inv_service.wms_request_header
    ADD CONSTRAINT wms_request_header_state_chk CHECK (
        state IN ('NEW', 'IN_PROGRESS', 'COMPLETED', 'CLOSED_PARTIAL', 'CANCELLED')
    ),
    ADD CONSTRAINT wms_request_header_mode_chk CHECK (
        mode IS NULL OR mode IN ('DIRECT', 'PO')
    );

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_request_line (
    id                   BIGINT PRIMARY KEY,
    company_id           BIGINT,
    header_id            BIGINT NOT NULL,
    header_code          VARCHAR(50),
    item_id              BIGINT,
    item_type            VARCHAR(50),
    req_quantity         NUMERIC(38, 2) NOT NULL,
    executed_quantity    NUMERIC(38, 2) NOT NULL DEFAULT 0,
    cancelled_quantity   NUMERIC(38, 2) NOT NULL DEFAULT 0,
    unit                 VARCHAR(20) NOT NULL,
    secondary_unit       VARCHAR(20),
    secondary_quantity   NUMERIC(38, 2),
    unit_price           NUMERIC(38, 2),
    amount               NUMERIC(38, 2),
    site_id              BIGINT,
    warehouse_id         BIGINT,
    location_id          BIGINT,
    to_site_id           BIGINT,
    to_warehouse_id      BIGINT,
    to_location_id       BIGINT,
    lot_id               BIGINT,
    ref_type             VARCHAR(255),
    ref_header_code      VARCHAR(50),
    ref_id               BIGINT,
    description          TEXT,
    version              BIGINT,
    status               INTEGER,
    create_by            VARCHAR(255),
    create_date          TIMESTAMPTZ,
    update_by            VARCHAR(255),
    modified_date        TIMESTAMPTZ
);

ALTER TABLE scm_inv_service.wms_request_line
    ADD COLUMN IF NOT EXISTS cancelled_quantity NUMERIC(38, 2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS to_site_id BIGINT,
    ADD COLUMN IF NOT EXISTS to_warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS to_location_id BIGINT,
    ADD COLUMN IF NOT EXISTS description TEXT;

UPDATE scm_inv_service.wms_request_line
   SET cancelled_quantity = 0
 WHERE cancelled_quantity IS NULL;

ALTER TABLE scm_inv_service.wms_request_line
    ALTER COLUMN cancelled_quantity SET DEFAULT 0,
    ALTER COLUMN cancelled_quantity SET NOT NULL,
    DROP CONSTRAINT IF EXISTS wms_request_line_cancelled_quantity_chk;

ALTER TABLE scm_inv_service.wms_request_line
    ADD CONSTRAINT wms_request_line_cancelled_quantity_chk CHECK (
        cancelled_quantity >= 0
        AND cancelled_quantity <= COALESCE(req_quantity, 0)
    );

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_request_fulfillment (
    id                       BIGINT PRIMARY KEY,
    company_id               BIGINT,
    request_header_id        BIGINT NOT NULL,
    request_line_id          BIGINT NOT NULL,
    request_allocation_id    BIGINT NOT NULL,
    inv_header_id            BIGINT,
    inv_transaction_id       BIGINT,
    lot_transaction_id       BIGINT,
    document_allocation_id   BIGINT,
    task_id                  BIGINT,
    task_line_id             BIGINT,
    document_type            VARCHAR(10) NOT NULL,
    claimed_quantity         NUMERIC(38, 2) NOT NULL,
    picked_quantity          NUMERIC(38, 2) NOT NULL DEFAULT 0,
    issued_quantity          NUMERIC(38, 2) NOT NULL DEFAULT 0,
    transferred_quantity     NUMERIC(38, 2) NOT NULL DEFAULT 0,
    variance_quantity        NUMERIC(38, 2) NOT NULL DEFAULT 0,
    variance_reason          TEXT,
    variance_state           VARCHAR(20),
    variance_approved_by     VARCHAR(255),
    variance_approved_at     TIMESTAMPTZ,
    state                    VARCHAR(20) NOT NULL,
    version                  BIGINT,
    status                   INTEGER,
    create_by                VARCHAR(255),
    create_date              TIMESTAMPTZ,
    update_by                VARCHAR(255),
    modified_date            TIMESTAMPTZ
);

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD COLUMN IF NOT EXISTS inv_header_id BIGINT,
    ADD COLUMN IF NOT EXISTS inv_transaction_id BIGINT,
    ADD COLUMN IF NOT EXISTS lot_transaction_id BIGINT,
    ADD COLUMN IF NOT EXISTS document_allocation_id BIGINT,
    ADD COLUMN IF NOT EXISTS task_id BIGINT,
    ADD COLUMN IF NOT EXISTS task_line_id BIGINT,
    ADD COLUMN IF NOT EXISTS document_type VARCHAR(10),
    ADD COLUMN IF NOT EXISTS transferred_quantity NUMERIC(38, 2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS variance_quantity NUMERIC(38, 2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS variance_reason TEXT,
    ADD COLUMN IF NOT EXISTS variance_state VARCHAR(20),
    ADD COLUMN IF NOT EXISTS variance_approved_by VARCHAR(255),
    ADD COLUMN IF NOT EXISTS variance_approved_at TIMESTAMPTZ;

-- Some legacy installations still use gi_allocation_id. Copy it only when the
-- legacy column is present; keep the old column untouched for a safe rollout.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM information_schema.columns
         WHERE table_schema = 'scm_inv_service'
           AND table_name = 'wms_request_fulfillment'
           AND column_name = 'gi_allocation_id'
    ) THEN
        EXECUTE 'UPDATE scm_inv_service.wms_request_fulfillment
                    SET document_allocation_id = gi_allocation_id
                  WHERE document_allocation_id IS NULL';
    END IF;
END $$;

UPDATE scm_inv_service.wms_request_fulfillment
   SET document_type = CASE
       WHEN lot_transaction_id IS NOT NULL THEN 'TRN'
       ELSE 'GI'
   END
 WHERE document_type IS NULL;

UPDATE scm_inv_service.wms_request_fulfillment
   SET transferred_quantity = COALESCE(transferred_quantity, 0),
       variance_quantity = COALESCE(variance_quantity, 0);

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ALTER COLUMN inv_transaction_id DROP NOT NULL,
    ALTER COLUMN document_type SET NOT NULL,
    ALTER COLUMN transferred_quantity SET DEFAULT 0,
    ALTER COLUMN transferred_quantity SET NOT NULL,
    ALTER COLUMN variance_quantity SET DEFAULT 0,
    ALTER COLUMN variance_quantity SET NOT NULL,
    DROP CONSTRAINT IF EXISTS wms_request_fulfillment_state_chk,
    DROP CONSTRAINT IF EXISTS wms_request_fulfillment_quantity_chk,
    DROP CONSTRAINT IF EXISTS wms_request_fulfillment_document_type_chk;

ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD CONSTRAINT wms_request_fulfillment_state_chk CHECK (
        state IN ('CLAIMED', 'PICKING', 'PICKED', 'ISSUED', 'TRANSFERRED', 'CANCELLED', 'RELEASED')
    ),
    ADD CONSTRAINT wms_request_fulfillment_quantity_chk CHECK (
        claimed_quantity >= 0
        AND picked_quantity >= 0
        AND issued_quantity >= 0
        AND transferred_quantity >= 0
        AND transferred_quantity <= claimed_quantity
    ),
    ADD CONSTRAINT wms_request_fulfillment_document_type_chk CHECK (
        document_type IN ('GI', 'TRN')
    );

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_outbound_amendment (
    id                BIGINT PRIMARY KEY,
    company_id        BIGINT,
    request_header_id BIGINT NOT NULL,
    version_no        INTEGER NOT NULL,
    reason            TEXT NOT NULL,
    state             VARCHAR(20) NOT NULL,
    decision_reason   TEXT,
    decided_by        VARCHAR(255),
    decided_at        TIMESTAMPTZ,
    version           BIGINT,
    status            INTEGER,
    create_by         VARCHAR(255),
    create_date       TIMESTAMPTZ,
    update_by         VARCHAR(255),
    modified_date     TIMESTAMPTZ,
    CONSTRAINT wms_out_amendment_version_chk CHECK (version_no > 0),
    CONSTRAINT wms_out_amendment_state_chk CHECK (state IN ('PENDING', 'APPROVED', 'REJECTED'))
);

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_outbound_amendment_line (
    id              BIGINT PRIMARY KEY,
    company_id      BIGINT,
    amendment_id    BIGINT NOT NULL,
    request_line_id BIGINT,
    item_id         BIGINT,
    site_id         BIGINT,
    warehouse_id    BIGINT,
    location_id     BIGINT,
    lot_id          BIGINT,
    unit            VARCHAR(20),
    old_quantity    NUMERIC(38, 2) NOT NULL,
    new_quantity    NUMERIC(38, 2) NOT NULL,
    delta_quantity  NUMERIC(38, 2) NOT NULL,
    description     TEXT,
    version         BIGINT,
    status          INTEGER,
    create_by       VARCHAR(255),
    create_date     TIMESTAMPTZ,
    update_by       VARCHAR(255),
    modified_date   TIMESTAMPTZ,
    CONSTRAINT wms_out_amendment_line_quantity_chk CHECK (
        old_quantity >= 0 AND new_quantity >= 0
    )
);

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_outbound_variance (
    id                        BIGINT PRIMARY KEY,
    company_id                BIGINT,
    request_header_id         BIGINT NOT NULL,
    request_line_id           BIGINT NOT NULL,
    fulfillment_id            BIGINT NOT NULL,
    inv_header_id             BIGINT NOT NULL,
    inv_transaction_id        BIGINT NOT NULL,
    previous_claimed_quantity NUMERIC(38, 2) NOT NULL,
    requested_issue_quantity  NUMERIC(38, 2) NOT NULL,
    variance_quantity         NUMERIC(38, 2) NOT NULL,
    reason                    TEXT NOT NULL,
    state                     VARCHAR(20) NOT NULL,
    decision_reason           TEXT,
    decided_by                VARCHAR(255),
    decided_at                TIMESTAMPTZ,
    version                   BIGINT,
    status                    INTEGER,
    create_by                 VARCHAR(255),
    create_date               TIMESTAMPTZ,
    update_by                 VARCHAR(255),
    modified_date             TIMESTAMPTZ,
    CONSTRAINT wms_out_variance_quantity_chk CHECK (
        previous_claimed_quantity >= 0 AND requested_issue_quantity > 0
    ),
    CONSTRAINT wms_out_variance_state_chk CHECK (state IN ('PENDING', 'APPROVED', 'REJECTED'))
);

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_task (
    id            BIGINT PRIMARY KEY,
    company_id    BIGINT,
    code          VARCHAR(50) NOT NULL UNIQUE,
    task_type     VARCHAR(20) NOT NULL,
    org_id        BIGINT,
    operator_id   VARCHAR(50),
    state         VARCHAR(20) NOT NULL,
    description   TEXT,
    version       BIGINT,
    status        INTEGER,
    create_by     VARCHAR(255),
    create_date   TIMESTAMPTZ,
    update_by     VARCHAR(255),
    modified_date TIMESTAMPTZ
);

ALTER TABLE scm_inv_service.wms_task
    ADD COLUMN IF NOT EXISTS org_id BIGINT,
    ADD COLUMN IF NOT EXISTS description TEXT;

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_task_line (
    id                    BIGINT PRIMARY KEY,
    company_id            BIGINT,
    task_id               BIGINT NOT NULL,
    item_id               BIGINT,
    site_id               BIGINT,
    warehouse_id          BIGINT,
    lot_id                BIGINT,
    from_location_id      BIGINT,
    to_location_id        BIGINT,
    to_site_id            BIGINT,
    to_warehouse_id       BIGINT,
    to_lot_id             BIGINT,
    inventory_stock_id    BIGINT,
    inventory_location_id BIGINT,
    request_header_id     BIGINT,
    request_allocation_id BIGINT,
    quantity              NUMERIC(38, 2) NOT NULL,
    executed_quantity     NUMERIC(38, 2) NOT NULL DEFAULT 0,
    unit                  VARCHAR(20) NOT NULL,
    state                 VARCHAR(20) NOT NULL,
    ref_type              VARCHAR(20),
    ref_header_code       VARCHAR(50),
    ref_id                BIGINT,
    ref_line_id           BIGINT,
    location_lot_code     VARCHAR(120),
    description           TEXT,
    version               BIGINT,
    status                INTEGER,
    create_by             VARCHAR(255),
    create_date           TIMESTAMPTZ,
    update_by             VARCHAR(255),
    modified_date         TIMESTAMPTZ
);

ALTER TABLE scm_inv_service.wms_task_line
    ADD COLUMN IF NOT EXISTS to_site_id BIGINT,
    ADD COLUMN IF NOT EXISTS to_warehouse_id BIGINT,
    ADD COLUMN IF NOT EXISTS to_lot_id BIGINT,
    ADD COLUMN IF NOT EXISTS inventory_stock_id BIGINT,
    ADD COLUMN IF NOT EXISTS inventory_location_id BIGINT,
    ADD COLUMN IF NOT EXISTS request_header_id BIGINT,
    ADD COLUMN IF NOT EXISTS request_allocation_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_lot_code VARCHAR(120),
    ADD COLUMN IF NOT EXISTS description TEXT;

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_picking_execution (
    id                    BIGINT PRIMARY KEY,
    company_id            BIGINT,
    task_id               BIGINT NOT NULL,
    task_line_id          BIGINT NOT NULL,
    inv_header_id         BIGINT,
    inv_transaction_id    BIGINT,
    request_header_id     BIGINT,
    request_line_id       BIGINT,
    request_allocation_id BIGINT,
    inventory_stock_id    BIGINT,
    inventory_location_id BIGINT,
    item_id               BIGINT NOT NULL,
    site_id               BIGINT NOT NULL,
    warehouse_id          BIGINT NOT NULL,
    lot_id                BIGINT NOT NULL,
    source_location_id    BIGINT NOT NULL,
    target_location_id    BIGINT,
    quantity              NUMERIC(38, 12) NOT NULL,
    issued_quantity       NUMERIC(38, 12) NOT NULL DEFAULT 0,
    unit                  VARCHAR(20) NOT NULL,
    location_mode         VARCHAR(30) NOT NULL,
    idempotency_key       VARCHAR(100) NOT NULL,
    serial_numbers        TEXT,
    handling_unit_codes   TEXT,
    state                 VARCHAR(20) NOT NULL,
    version               BIGINT,
    status                INTEGER,
    create_by             VARCHAR(255),
    create_date           TIMESTAMPTZ,
    update_by             VARCHAR(255),
    modified_date         TIMESTAMPTZ
);

ALTER TABLE scm_inv_service.wms_picking_execution
    ADD COLUMN IF NOT EXISTS request_header_id BIGINT,
    ADD COLUMN IF NOT EXISTS request_line_id BIGINT,
    ADD COLUMN IF NOT EXISTS request_allocation_id BIGINT,
    ADD COLUMN IF NOT EXISTS inventory_stock_id BIGINT,
    ADD COLUMN IF NOT EXISTS inventory_location_id BIGINT,
    ADD COLUMN IF NOT EXISTS issued_quantity NUMERIC(38, 12) DEFAULT 0;

UPDATE scm_inv_service.wms_picking_execution
   SET issued_quantity = 0
 WHERE issued_quantity IS NULL;

ALTER TABLE scm_inv_service.wms_picking_execution
    ALTER COLUMN inv_header_id DROP NOT NULL,
    ALTER COLUMN inv_transaction_id DROP NOT NULL,
    ALTER COLUMN issued_quantity SET DEFAULT 0,
    ALTER COLUMN issued_quantity SET NOT NULL,
    DROP CONSTRAINT IF EXISTS wms_picking_execution_quantity_chk,
    DROP CONSTRAINT IF EXISTS wms_picking_execution_mode_chk,
    DROP CONSTRAINT IF EXISTS wms_picking_execution_state_chk;

ALTER TABLE scm_inv_service.wms_picking_execution
    ADD CONSTRAINT wms_picking_execution_quantity_chk CHECK (
        quantity > 0 AND issued_quantity >= 0 AND issued_quantity <= quantity
    ),
    ADD CONSTRAINT wms_picking_execution_mode_chk CHECK (
        location_mode IN ('CONFIRM_ONLY', 'MOVE_TO_STAGING')
    ),
    ADD CONSTRAINT wms_picking_execution_state_chk CHECK (
        state IN ('PICKED', 'PARTIALLY_ISSUED', 'ISSUED', 'CANCELLED')
    );

-- Execution-code rows are still active for handling-unit scan metadata. They
-- are not the retired serial master/inventory subsystem listed above.
CREATE TABLE IF NOT EXISTS scm_inv_service.wms_picking_execution_code (
    id            BIGINT PRIMARY KEY,
    company_id    BIGINT,
    execution_id  BIGINT NOT NULL,
    task_id       BIGINT NOT NULL,
    task_line_id  BIGINT NOT NULL,
    item_id       BIGINT NOT NULL,
    lot_id        BIGINT NOT NULL,
    code_type     VARCHAR(20) NOT NULL,
    code          VARCHAR(100) NOT NULL,
    state         VARCHAR(20) NOT NULL,
    version       BIGINT,
    status        INTEGER,
    create_by     VARCHAR(255),
    create_date   TIMESTAMPTZ,
    update_by     VARCHAR(255),
    modified_date TIMESTAMPTZ,
    CONSTRAINT wms_picking_execution_code_type_chk CHECK (
        code_type IN ('SERIAL', 'HANDLING_UNIT')
    ),
    CONSTRAINT wms_picking_execution_code_state_chk CHECK (
        state IN ('PICKED', 'ISSUED', 'CANCELLED')
    )
);

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_picking_issue_link (
    id                   BIGINT PRIMARY KEY,
    company_id           BIGINT,
    picking_execution_id BIGINT NOT NULL,
    inv_header_id        BIGINT NOT NULL,
    inv_transaction_id   BIGINT NOT NULL,
    quantity             NUMERIC(38, 12) NOT NULL,
    version              BIGINT,
    status               INTEGER,
    create_by            VARCHAR(255),
    create_date          TIMESTAMPTZ,
    update_by            VARCHAR(255),
    modified_date        TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS scm_inv_service.wms_transfer_execution (
    id                        BIGINT PRIMARY KEY,
    company_id                BIGINT,
    task_id                   BIGINT NOT NULL,
    task_line_id              BIGINT NOT NULL,
    inv_header_id             BIGINT NOT NULL,
    source_lot_transaction_id BIGINT NOT NULL,
    target_lot_transaction_id BIGINT NOT NULL,
    item_id                   BIGINT NOT NULL,
    source_site_id            BIGINT,
    source_warehouse_id       BIGINT,
    source_location_id        BIGINT,
    source_lot_id             BIGINT,
    target_site_id            BIGINT,
    target_warehouse_id       BIGINT,
    target_location_id        BIGINT,
    target_lot_id             BIGINT,
    quantity                  NUMERIC(38, 12) NOT NULL,
    idempotency_key           VARCHAR(150) NOT NULL,
    state                     VARCHAR(20) NOT NULL,
    comments                  TEXT,
    version                   BIGINT,
    status                    INTEGER,
    create_by                 VARCHAR(255),
    create_date               TIMESTAMPTZ,
    update_by                 VARCHAR(255),
    modified_date             TIMESTAMPTZ
);

-- Existing inventory tables used by the WMS flows.
ALTER TABLE scm_inv_service.inv_header
    ADD COLUMN IF NOT EXISTS request_source_type VARCHAR(20);

UPDATE scm_inv_service.inv_header
   SET request_source_type = 'DIRECT'
 WHERE request_source_type IS NULL;

ALTER TABLE scm_inv_service.inv_header
    ALTER COLUMN request_source_type SET DEFAULT 'DIRECT',
    ALTER COLUMN request_source_type SET NOT NULL,
    DROP CONSTRAINT IF EXISTS inv_header_request_source_type_chk;

ALTER TABLE scm_inv_service.inv_header
    ADD CONSTRAINT inv_header_request_source_type_chk CHECK (
        request_source_type IN ('DIRECT', 'WMS_REQUEST')
    );

ALTER TABLE scm_inv_service.item_location
    ADD COLUMN IF NOT EXISTS location_lot_code VARCHAR(120);

ALTER TABLE scm_inv_service.item_warehouse_allocation
    ADD COLUMN IF NOT EXISTS lot_id BIGINT;

ALTER TABLE scm_inv_service.item_warehouse
    ADD COLUMN IF NOT EXISTS allocated_transfer NUMERIC(38, 12) DEFAULT 0;

UPDATE scm_inv_service.item_warehouse
   SET allocated_transfer = 0
 WHERE allocated_transfer IS NULL;

ALTER TABLE scm_inv_service.item_warehouse
    ALTER COLUMN allocated_transfer SET DEFAULT 0,
    ALTER COLUMN allocated_transfer SET NOT NULL;

-- Refuse to hide duplicate stock rows. They must be reconciled explicitly
-- before enforcing the business stock key.
DO $$
DECLARE
    duplicate_groups BIGINT;
BEGIN
    SELECT COUNT(*)
      INTO duplicate_groups
      FROM (
          SELECT company_id, site_id, warehouse_id, location_id, item_id, COALESCE(lot_id, 0)
            FROM scm_inv_service.item_location
           GROUP BY company_id, site_id, warehouse_id, location_id, item_id, COALESCE(lot_id, 0)
          HAVING COUNT(*) > 1
      ) duplicates;

    IF duplicate_groups > 0 THEN
        RAISE EXCEPTION
            'item_location contains % duplicate stock key group(s); reconcile balances before creating the WMS unique index',
            duplicate_groups;
    END IF;
END $$;

-- Request planning indexes.
CREATE INDEX IF NOT EXISTS idx_wms_req_hdr_company
    ON scm_inv_service.wms_request_header (company_id);
CREATE INDEX IF NOT EXISTS idx_wms_req_hdr_code
    ON scm_inv_service.wms_request_header (company_id, code);
CREATE INDEX IF NOT EXISTS idx_wms_req_hdr_config_version
    ON scm_inv_service.wms_request_header (company_id, wms_config_version);
CREATE INDEX IF NOT EXISTS idx_wms_req_line_code
    ON scm_inv_service.wms_request_line (company_id, header_code);
CREATE INDEX IF NOT EXISTS idx_wms_req_line_item
    ON scm_inv_service.wms_request_line (company_id, item_id);
CREATE INDEX IF NOT EXISTS wms_request_line_idx_outbound_dimension
    ON scm_inv_service.wms_request_line
        (company_id, header_id, item_id, site_id, warehouse_id, location_id);

-- Fulfillment indexes and active-claim guards.
CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_request_line
    ON scm_inv_service.wms_request_fulfillment (company_id, request_line_id, state);
CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_inv_transaction
    ON scm_inv_service.wms_request_fulfillment (company_id, inv_transaction_id, state);
CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_request_allocation
    ON scm_inv_service.wms_request_fulfillment (company_id, request_allocation_id, state);
CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_inv_header
    ON scm_inv_service.wms_request_fulfillment (company_id, inv_header_id, state);
CREATE INDEX IF NOT EXISTS wms_fulfillment_idx_lot_transaction
    ON scm_inv_service.wms_request_fulfillment (company_id, lot_transaction_id, state);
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
      AND state IN ('CLAIMED', 'PICKING', 'PICKED', 'TRANSFERRED');

-- Outbound audit indexes.
CREATE INDEX IF NOT EXISTS wms_out_amendment_idx_request
    ON scm_inv_service.wms_outbound_amendment (company_id, request_header_id, version_no);
CREATE UNIQUE INDEX IF NOT EXISTS wms_out_amendment_uq_version
    ON scm_inv_service.wms_outbound_amendment (company_id, request_header_id, version_no);
CREATE UNIQUE INDEX IF NOT EXISTS wms_out_amendment_uq_pending
    ON scm_inv_service.wms_outbound_amendment (company_id, request_header_id)
    WHERE state = 'PENDING' AND status = 1;
CREATE INDEX IF NOT EXISTS wms_out_amendment_line_idx_header
    ON scm_inv_service.wms_outbound_amendment_line (company_id, amendment_id);
CREATE INDEX IF NOT EXISTS wms_out_variance_idx_fulfillment
    ON scm_inv_service.wms_outbound_variance (company_id, fulfillment_id, state);
CREATE INDEX IF NOT EXISTS wms_out_variance_idx_request
    ON scm_inv_service.wms_outbound_variance (company_id, request_header_id, create_date);
CREATE UNIQUE INDEX IF NOT EXISTS wms_out_variance_uq_pending
    ON scm_inv_service.wms_outbound_variance (company_id, fulfillment_id)
    WHERE state = 'PENDING' AND status = 1;

-- Warehouse task and execution indexes.
CREATE INDEX IF NOT EXISTS idx_wms_tsk_company
    ON scm_inv_service.wms_task (company_id);
CREATE INDEX IF NOT EXISTS idx_wms_tsk_code
    ON scm_inv_service.wms_task (company_id, code);
CREATE INDEX IF NOT EXISTS wms_task_idx_org
    ON scm_inv_service.wms_task (company_id, org_id);
CREATE INDEX IF NOT EXISTS idx_wms_tsk_line_task
    ON scm_inv_service.wms_task_line (company_id, task_id);
CREATE INDEX IF NOT EXISTS idx_wms_tsk_line_item
    ON scm_inv_service.wms_task_line (company_id, item_id);
CREATE INDEX IF NOT EXISTS idx_wms_tsk_line_site
    ON scm_inv_service.wms_task_line (company_id, site_id);
CREATE INDEX IF NOT EXISTS idx_wms_tsk_line_warehouse
    ON scm_inv_service.wms_task_line (company_id, warehouse_id);

CREATE UNIQUE INDEX IF NOT EXISTS wms_pick_exec_uq_idempotency
    ON scm_inv_service.wms_picking_execution (company_id, idempotency_key);
CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_task
    ON scm_inv_service.wms_picking_execution (company_id, task_id, state);
CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_gi
    ON scm_inv_service.wms_picking_execution (company_id, inv_header_id, state);
CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_transaction
    ON scm_inv_service.wms_picking_execution (company_id, inv_transaction_id, state);
CREATE INDEX IF NOT EXISTS wms_pick_exec_idx_source
    ON scm_inv_service.wms_picking_execution
        (company_id, source_location_id, item_id, lot_id, state);

CREATE INDEX IF NOT EXISTS wms_pick_code_idx_execution
    ON scm_inv_service.wms_picking_execution_code (company_id, execution_id);
CREATE INDEX IF NOT EXISTS wms_pick_code_idx_task_line
    ON scm_inv_service.wms_picking_execution_code (company_id, task_line_id);
CREATE UNIQUE INDEX IF NOT EXISTS wms_pick_code_uq_company_type_code
    ON scm_inv_service.wms_picking_execution_code (company_id, code_type, code)
    WHERE state IN ('PICKED', 'ISSUED');

CREATE INDEX IF NOT EXISTS wms_pick_issue_idx_execution
    ON scm_inv_service.wms_picking_issue_link (company_id, picking_execution_id, status);
CREATE INDEX IF NOT EXISTS wms_pick_issue_idx_gi
    ON scm_inv_service.wms_picking_issue_link
        (company_id, inv_header_id, inv_transaction_id, status);

CREATE UNIQUE INDEX IF NOT EXISTS wms_trn_exec_uq_idempotency
    ON scm_inv_service.wms_transfer_execution (company_id, idempotency_key);
CREATE INDEX IF NOT EXISTS wms_trn_exec_idx_task
    ON scm_inv_service.wms_transfer_execution (company_id, task_id, task_line_id);
CREATE INDEX IF NOT EXISTS wms_trn_exec_idx_header
    ON scm_inv_service.wms_transfer_execution (company_id, inv_header_id, state);

-- Existing inventory indexes used by request allocation and physical location.
CREATE UNIQUE INDEX IF NOT EXISTS item_location_unique_stock_idx
    ON scm_inv_service.item_location (
        company_id, site_id, warehouse_id, location_id, item_id, COALESCE(lot_id, 0)
    );
CREATE INDEX IF NOT EXISTS item_location_location_lot_code_idx
    ON scm_inv_service.item_location (company_id, location_lot_code);
CREATE INDEX IF NOT EXISTS item_wh_allocation_idx_outbound_request
    ON scm_inv_service.item_warehouse_allocation
        (company_id, type, header_id, transaction_id, state, status);
CREATE UNIQUE INDEX IF NOT EXISTS item_wh_allocation_uq_active_req_gi
    ON scm_inv_service.item_warehouse_allocation
        (company_id, type, header_id, transaction_id, item_warehouse_id)
    WHERE type = 'REQ_GI' AND status = 1 AND state IN ('HOLD', 'CONFIRMED');
CREATE INDEX IF NOT EXISTS item_wh_allocation_idx_transfer_lot
    ON scm_inv_service.item_warehouse_allocation
        (company_id, lot_id, type, state, status);
CREATE UNIQUE INDEX IF NOT EXISTS item_wh_allocation_uq_active_req_trn
    ON scm_inv_service.item_warehouse_allocation
        (company_id, type, header_id, transaction_id, item_warehouse_id, lot_id)
    WHERE type = 'REQ_TRN' AND status = 1 AND state IN ('HOLD', 'CONFIRMED');
CREATE INDEX IF NOT EXISTS item_warehouse_idx_outbound_dimension
    ON scm_inv_service.item_warehouse
        (company_id, item_id, site_id, warehouse_id, location_id, status);
CREATE INDEX IF NOT EXISTS inv_header_request_source_type_idx
    ON scm_inv_service.inv_header (company_id, transaction, request_source_type);

-- Optimize active/effective WMS profile lookup without enabling any tenant.
CREATE INDEX IF NOT EXISTS config_idx_wms_active
    ON scm_inv_service.config (company_id, type, status, create_date DESC)
    WHERE type = 'wms_config';

COMMENT ON TABLE scm_inv_service.wms_request_header IS
    'WMS request planning header for inbound, outbound, transfer and adjustment requests.';
COMMENT ON TABLE scm_inv_service.wms_request_fulfillment IS
    'Execution progress linking a WMS request line to a GI or transfer document.';
COMMENT ON TABLE scm_inv_service.wms_task IS
    'Executable warehouse task for put-away, picking or transfer.';
COMMENT ON COLUMN scm_inv_service.item_warehouse.allocated_transfer IS
    'Quantity reserved for REQ-TRN/TRN independently from allocated_gi.';
