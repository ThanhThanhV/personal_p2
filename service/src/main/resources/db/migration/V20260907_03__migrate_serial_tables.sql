-- Activate the serial model without the retired WMS table prefix.
-- Existing rows are copied before the legacy tables are removed.

CREATE TABLE IF NOT EXISTS scm_inv_service.serial (
    id                      BIGINT PRIMARY KEY,
    company_id              BIGINT,
    create_by               VARCHAR(255),
    create_date             TIMESTAMPTZ,
    modified_date           TIMESTAMPTZ,
    status                  INTEGER,
    update_by               VARCHAR(255),
    version                 BIGINT,
    item_code               VARCHAR(255),
    item_id                 BIGINT,
    serial_code             VARCHAR(255),
    source_transaction_code VARCHAR(255),
    source_transaction_id   BIGINT,
    source_type             VARCHAR(255),
    state                   VARCHAR(255),
    supplier_serial_code    VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS scm_inv_service.serial_inventory (
    id            BIGINT PRIMARY KEY,
    company_id    BIGINT,
    create_by     VARCHAR(255),
    create_date   TIMESTAMPTZ,
    modified_date TIMESTAMPTZ,
    status        INTEGER,
    update_by     VARCHAR(255),
    version       BIGINT,
    item_id       BIGINT NOT NULL,
    location_id   BIGINT,
    lot_id        BIGINT,
    quantity      NUMERIC(38,2) NOT NULL,
    serial_id     BIGINT NOT NULL,
    site_id       BIGINT,
    state         VARCHAR(255) NOT NULL,
    warehouse_id  BIGINT
);

CREATE TABLE IF NOT EXISTS scm_inv_service.inv_transaction_serial (
    id                BIGINT PRIMARY KEY,
    company_id        BIGINT,
    create_by         VARCHAR(255),
    create_date       TIMESTAMPTZ,
    modified_date     TIMESTAMPTZ,
    status            INTEGER,
    update_by         VARCHAR(255),
    version           BIGINT,
    header_id         BIGINT,
    item_id           BIGINT,
    location_id       BIGINT,
    lot_id            BIGINT,
    quantity          NUMERIC(38,2),
    serial_id         BIGINT,
    site_id           BIGINT,
    state             VARCHAR(255),
    to_location_id    BIGINT,
    to_lot_id         BIGINT,
    to_site_id        BIGINT,
    to_warehouse_id   BIGINT,
    transaction_id    BIGINT,
    warehouse_id      BIGINT
);

DO $$
BEGIN
    IF to_regclass('scm_inv_service.wms_serial') IS NOT NULL THEN
        INSERT INTO scm_inv_service.serial (
            id, company_id, create_by, create_date, modified_date, status, update_by, version,
            item_code, item_id, serial_code, source_transaction_code, source_transaction_id,
            source_type, state, supplier_serial_code
        )
        SELECT id, company_id, create_by, create_date, modified_date, status, update_by, version,
               item_code, item_id, serial_code, source_transaction_code, source_transaction_id,
               source_type, state, supplier_serial_code
        FROM scm_inv_service.wms_serial
        ON CONFLICT (id) DO NOTHING;
    END IF;
END $$;

DO $$
BEGIN
    IF to_regclass('scm_inv_service.wms_serial_inventory') IS NOT NULL THEN
        INSERT INTO scm_inv_service.serial_inventory (
            id, company_id, create_by, create_date, modified_date, status, update_by, version,
            item_id, location_id, lot_id, quantity, serial_id, site_id, state, warehouse_id
        )
        SELECT id, company_id, create_by, create_date, modified_date, status, update_by, version,
               item_id, location_id, lot_id, quantity, serial_id, site_id, state, warehouse_id
        FROM scm_inv_service.wms_serial_inventory
        ON CONFLICT (id) DO NOTHING;
    END IF;
END $$;

DO $$
BEGIN
    IF to_regclass('scm_inv_service.wms_inv_transaction_serial') IS NOT NULL THEN
        INSERT INTO scm_inv_service.inv_transaction_serial (
            id, company_id, create_by, create_date, modified_date, status, update_by, version,
            header_id, item_id, location_id, lot_id, quantity, serial_id, site_id, state,
            to_location_id, to_lot_id, to_site_id, to_warehouse_id, transaction_id, warehouse_id
        )
        SELECT id, company_id, create_by, create_date, modified_date, status, update_by, version,
               header_id, item_id, location_id, lot_id, quantity, serial_id, site_id, state,
               to_location_id, to_lot_id, to_site_id, to_warehouse_id, transaction_id, warehouse_id
        FROM scm_inv_service.wms_inv_transaction_serial
        ON CONFLICT (id) DO NOTHING;
    END IF;
END $$;

DROP TABLE IF EXISTS scm_inv_service.wms_inv_transaction_serial;
DROP TABLE IF EXISTS scm_inv_service.wms_serial_inventory;
DROP TABLE IF EXISTS scm_inv_service.wms_serial;

CREATE INDEX IF NOT EXISTS idx_serial_company_item_state
    ON scm_inv_service.serial (company_id, item_id, state);
CREATE INDEX IF NOT EXISTS idx_serial_company_source_transaction
    ON scm_inv_service.serial (company_id, source_transaction_id, state);
CREATE INDEX IF NOT EXISTS idx_serial_company_serial_code
    ON scm_inv_service.serial (company_id, serial_code)
    WHERE serial_code IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_serial_inventory_company_serial
    ON scm_inv_service.serial_inventory (company_id, serial_id);
CREATE INDEX IF NOT EXISTS idx_serial_inventory_availability
    ON scm_inv_service.serial_inventory
        (company_id, item_id, lot_id, site_id, warehouse_id, location_id, state, id);

CREATE INDEX IF NOT EXISTS idx_inv_transaction_serial_header_state
    ON scm_inv_service.inv_transaction_serial (company_id, header_id, state);
CREATE INDEX IF NOT EXISTS idx_inv_transaction_serial_transaction_state
    ON scm_inv_service.inv_transaction_serial (company_id, transaction_id, state);
CREATE INDEX IF NOT EXISTS idx_inv_transaction_serial_reservation
    ON scm_inv_service.inv_transaction_serial (company_id, state, serial_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_inv_transaction_serial_draft_reservation
    ON scm_inv_service.inv_transaction_serial (company_id, serial_id)
    WHERE state = 'DRAFT' AND serial_id IS NOT NULL;
