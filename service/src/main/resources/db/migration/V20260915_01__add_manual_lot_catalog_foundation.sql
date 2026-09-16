-- Danh muc lot thu cong. use_manual_lot doc lap voi item.lot_managed cua transfer.
ALTER TABLE scm_inv_service.item
    ADD COLUMN IF NOT EXISTS use_manual_lot BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS scm_inv_service.lot_catalog (
    id                  BIGINT PRIMARY KEY,
    company_id          BIGINT NOT NULL,
    code                VARCHAR(100) NOT NULL,
    normalized_code     VARCHAR(100) NOT NULL,
    name                VARCHAR(255),
    description         TEXT,
    valid_from          TIMESTAMPTZ NOT NULL,
    valid_to            TIMESTAMPTZ NOT NULL,
    manufactured_at     TIMESTAMPTZ,
    expired_at          TIMESTAMPTZ,
    state               VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    version             BIGINT NOT NULL DEFAULT 0,
    status              INTEGER NOT NULL DEFAULT 1,
    create_by           VARCHAR(255),
    create_date         TIMESTAMPTZ,
    update_by           VARCHAR(255),
    modified_date       TIMESTAMPTZ,
    CONSTRAINT lot_catalog_state_chk
        CHECK (state IN ('DRAFT', 'ACTIVE', 'CLOSED', 'INACTIVE')),
    CONSTRAINT lot_catalog_valid_range_chk
        CHECK (valid_from < valid_to),
    CONSTRAINT lot_catalog_expiry_chk
        CHECK (manufactured_at IS NULL OR expired_at IS NULL OR manufactured_at <= expired_at)
);

CREATE UNIQUE INDEX IF NOT EXISTS lot_catalog_uq_company_code
    ON scm_inv_service.lot_catalog (company_id, normalized_code);

CREATE INDEX IF NOT EXISTS lot_catalog_idx_eligible
    ON scm_inv_service.lot_catalog (company_id, state, status, valid_from, valid_to);

CREATE TABLE IF NOT EXISTS scm_inv_service.lot_binding (
    id                      BIGINT PRIMARY KEY,
    company_id              BIGINT NOT NULL,
    lot_catalog_id          BIGINT NOT NULL,
    item_id                 BIGINT NOT NULL,
    site_id                 BIGINT NOT NULL,
    warehouse_id            BIGINT NOT NULL,
    binding_level           VARCHAR(20) NOT NULL,
    location_id             BIGINT,
    parent_binding_id       BIGINT,
    first_source_type       VARCHAR(20),
    first_header_id         BIGINT,
    first_transaction_id    BIGINT,
    first_used_at           TIMESTAMPTZ,
    last_used_at            TIMESTAMPTZ,
    state                   VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    version                 BIGINT NOT NULL DEFAULT 0,
    status                  INTEGER NOT NULL DEFAULT 1,
    create_by               VARCHAR(255),
    create_date             TIMESTAMPTZ,
    update_by               VARCHAR(255),
    modified_date           TIMESTAMPTZ,
    CONSTRAINT lot_binding_catalog_fk
        FOREIGN KEY (lot_catalog_id) REFERENCES scm_inv_service.lot_catalog(id),
    CONSTRAINT lot_binding_parent_fk
        FOREIGN KEY (parent_binding_id) REFERENCES scm_inv_service.lot_binding(id),
    CONSTRAINT lot_binding_item_fk
        FOREIGN KEY (item_id) REFERENCES scm_inv_service.item(id),
    CONSTRAINT lot_binding_level_chk
        CHECK (binding_level IN ('WAREHOUSE', 'LOCATION')),
    CONSTRAINT lot_binding_state_chk
        CHECK (state IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT lot_binding_dimension_chk
        CHECK ((binding_level = 'WAREHOUSE' AND location_id IS NULL AND parent_binding_id IS NULL)
            OR (binding_level = 'LOCATION' AND location_id IS NOT NULL AND parent_binding_id IS NOT NULL))
);

-- Mot catalog chi thuoc mot bo Item-Site-Warehouse; location la cac binding con.
CREATE UNIQUE INDEX IF NOT EXISTS lot_binding_uq_warehouse
    ON scm_inv_service.lot_binding (company_id, lot_catalog_id)
    WHERE binding_level = 'WAREHOUSE' AND status = 1;

CREATE UNIQUE INDEX IF NOT EXISTS lot_binding_uq_location
    ON scm_inv_service.lot_binding (company_id, parent_binding_id, location_id)
    WHERE binding_level = 'LOCATION' AND status = 1;

CREATE INDEX IF NOT EXISTS lot_binding_idx_storage
    ON scm_inv_service.lot_binding
        (company_id, item_id, site_id, warehouse_id, location_id, status);

ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS use_manual_lot BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS selected_lot_catalog_id BIGINT;

ALTER TABLE scm_inv_service.inv_transaction
    ADD CONSTRAINT inv_transaction_selected_lot_catalog_fk
        FOREIGN KEY (selected_lot_catalog_id) REFERENCES scm_inv_service.lot_catalog(id),
    ADD CONSTRAINT inv_transaction_manual_lot_selection_chk
        CHECK ((use_manual_lot = FALSE AND selected_lot_catalog_id IS NULL)
            OR (use_manual_lot = TRUE AND selected_lot_catalog_id IS NOT NULL));

CREATE INDEX IF NOT EXISTS inv_transaction_idx_selected_lot_catalog
    ON scm_inv_service.inv_transaction (company_id, selected_lot_catalog_id)
    WHERE selected_lot_catalog_id IS NOT NULL;

ALTER TABLE scm_inv_service.lot_master
    ADD COLUMN IF NOT EXISTS lot_catalog_id BIGINT,
    ADD COLUMN IF NOT EXISTS lot_binding_id BIGINT;

ALTER TABLE scm_inv_service.lot_master
    ADD CONSTRAINT lot_master_catalog_fk
        FOREIGN KEY (lot_catalog_id) REFERENCES scm_inv_service.lot_catalog(id),
    ADD CONSTRAINT lot_master_binding_fk
        FOREIGN KEY (lot_binding_id) REFERENCES scm_inv_service.lot_binding(id);

CREATE INDEX IF NOT EXISTS lot_master_idx_lot_catalog
    ON scm_inv_service.lot_master (company_id, lot_catalog_id)
    WHERE lot_catalog_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS lot_master_uq_manual_binding
    ON scm_inv_service.lot_master (company_id, lot_binding_id)
    WHERE lot_binding_id IS NOT NULL;

COMMENT ON TABLE scm_inv_service.lot_catalog IS
    'Danh muc ma lot thu cong do nguoi dung khai bao truc tiep; cac ma khac nhau duoc phep trung thoi gian';
COMMENT ON COLUMN scm_inv_service.item.use_manual_lot IS
    'TRUE bat buoc chon catalog khi nhap kho; FALSE tu sinh lot. Doc lap voi lot_managed cua transfer';
COMMENT ON COLUMN scm_inv_service.lot_catalog.valid_from IS
    'Can duoi bao gom cua khoang hieu luc [valid_from, valid_to)';
COMMENT ON COLUMN scm_inv_service.lot_catalog.valid_to IS
    'Can tren loai tru cua khoang hieu luc [valid_from, valid_to)';
COMMENT ON TABLE scm_inv_service.lot_binding IS
    'Map catalog vao Item-Site-Warehouse; binding LOCATION con duoc tao khi GR co vi tri hoac sau Put-away';
COMMENT ON COLUMN scm_inv_service.lot_binding.binding_level IS
    'WAREHOUSE la cap so huu chinh; LOCATION la binding con khi GR/Put-away xac dinh vi tri dich';
COMMENT ON COLUMN scm_inv_service.inv_transaction.use_manual_lot IS
    'Snapshot cach cap lot tai lan luu dong; khong doc lai Item sau khi chung tu da duyet';
COMMENT ON COLUMN scm_inv_service.inv_transaction.selected_lot_catalog_id IS
    'Catalog nguoi dung chon khi use_manual_lot=TRUE; AUTO bat buoc NULL';
COMMENT ON COLUMN scm_inv_service.lot_master.lot_catalog_id IS
    'Catalog nguon cua LotMaster thu cong; NULL voi AUTO/legacy';
COMMENT ON COLUMN scm_inv_service.lot_master.lot_binding_id IS
    'Binding WAREHOUSE dinh danh LotMaster thu cong; NULL voi AUTO/legacy';
