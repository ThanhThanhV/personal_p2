-- Baseline duy nhat cho phan serial.
-- File nay chi duoc dung khi cac bang serial cu khong con du lieu can giu lai.
-- Preflight se dung migration neu con bat ky dong nao de tranh xoa nham lich su kho.

-- Fail-fast truoc moi DDL/DML: baseline nay phu thuoc bon bang Inventory Core va
-- chi duoc phep tai tao schema serial khi tat ca bang serial cu/hien tai deu rong.
DO $$
DECLARE
    required_table TEXT;
    serial_table TEXT;
    has_data BOOLEAN;
BEGIN
    FOREACH required_table IN ARRAY ARRAY[
        'item',
        'inv_header',
        'inv_transaction',
        'system_sequence'
    ]
    LOOP
        IF to_regclass(format('scm_inv_service.%I', required_table)) IS NULL THEN
            RAISE EXCEPTION
                'Dung migration serial: thieu bang nen scm_inv_service.%',
                required_table;
        END IF;
    END LOOP;

    FOREACH serial_table IN ARRAY ARRAY[
        'serial_transaction',
        'inv_transaction_serial',
        'serial_inventory',
        'serial',
        'wms_inv_transaction_serial',
        'wms_serial_inventory',
        'wms_serial'
    ]
    LOOP
        IF to_regclass(format('scm_inv_service.%I', serial_table)) IS NOT NULL THEN
            EXECUTE format(
                'SELECT EXISTS (SELECT 1 FROM scm_inv_service.%I LIMIT 1)',
                serial_table
            ) INTO has_data;

            IF has_data THEN
                RAISE EXCEPTION
                    'Dung migration serial: bang scm_inv_service.% con du lieu; phai sao luu hoac don du lieu truoc khi tao lai schema',
                    serial_table;
            END IF;
        END IF;
    END LOOP;

    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.system_sequence
        GROUP BY cid, code
        HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION
            'Dung migration sequence: ton tai trung cap cid va code trong system_sequence';
    END IF;
END $$;

CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Item chi con hai co serial: serial_required bat/tat quan ly va
-- serial_supplier_required chon nguon serial vat ly. serial_code noi bo van
-- luon do MD GenCode cap trong ca hai che do.
ALTER TABLE scm_inv_service.item
    ADD COLUMN IF NOT EXISTS serial_required BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS serial_supplier_required BOOLEAN DEFAULT FALSE;

-- Chuyen du lieu legacy system_serial=false sang che do supplier truoc khi bo
-- cot cu. serial_supplier_required da co gia tri TRUE luon duoc giu nguyen.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND table_name = 'item'
          AND column_name = 'system_serial'
    ) THEN
        -- Dynamic SQL de migration van parse duoc tren database moi khong he co
        -- cot legacy system_serial.
        EXECUTE '
            UPDATE scm_inv_service.item
            SET serial_supplier_required =
                COALESCE(serial_supplier_required, FALSE)
                OR NOT COALESCE(system_serial, TRUE)';
    END IF;
END $$;

-- Neu mot moi truong dev da tung tao cot theo ten cu, bao toan gia tri truoc khi
-- chuyen sang ten chuan serial_supplier_required. Database moi se bo qua nhanh nay.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'scm_inv_service'
          AND table_name = 'item'
          AND column_name = 'supplier_serial_required'
    ) THEN
        EXECUTE '
            UPDATE scm_inv_service.item
            SET serial_supplier_required =
                COALESCE(serial_supplier_required, FALSE)
                OR COALESCE(supplier_serial_required, FALSE)';
        ALTER TABLE scm_inv_service.item
            DROP COLUMN supplier_serial_required;
    END IF;
END $$;

-- Item khong quan ly serial thi khong duoc yeu cau serial nha cung cap.
UPDATE scm_inv_service.item
SET serial_required = COALESCE(serial_required, FALSE),
    serial_supplier_required = CASE
        WHEN COALESCE(serial_required, FALSE)
            THEN COALESCE(serial_supplier_required, FALSE)
        ELSE FALSE
    END;

ALTER TABLE scm_inv_service.item
    ALTER COLUMN serial_required SET DEFAULT FALSE,
    ALTER COLUMN serial_required SET NOT NULL,
    ALTER COLUMN serial_supplier_required SET DEFAULT FALSE,
    ALTER COLUMN serial_supplier_required SET NOT NULL,
    DROP COLUMN IF EXISTS system_serial;

ALTER TABLE scm_inv_service.item
    DROP CONSTRAINT IF EXISTS ck_item_supplier_serial_requires_serial,
    DROP CONSTRAINT IF EXISTS ck_item_serial_supplier_requires_serial,
    ADD CONSTRAINT ck_item_serial_supplier_requires_serial CHECK (
        serial_supplier_required = FALSE OR serial_required = TRUE
    );

COMMENT ON COLUMN scm_inv_service.item.serial_required IS
    'TRUE neu moi don vi hang hoa bat buoc duoc quan ly bang serial';
COMMENT ON COLUMN scm_inv_service.item.serial_supplier_required IS
    'TRUE nhan ma serial vat ly tu nha cung cap; FALSE he thong tu sinh. serial_code noi bo luon do MD GenCode cap';

-- Xoa ca ten bang legacy va ten bang hien tai sau khi da xac nhan khong co du lieu.
DROP TABLE IF EXISTS scm_inv_service.serial_transaction;
DROP TABLE IF EXISTS scm_inv_service.inv_transaction_serial;
DROP TABLE IF EXISTS scm_inv_service.serial_inventory;
DROP TABLE IF EXISTS scm_inv_service.serial;
DROP TABLE IF EXISTS scm_inv_service.wms_inv_transaction_serial;
DROP TABLE IF EXISTS scm_inv_service.wms_serial_inventory;
DROP TABLE IF EXISTS scm_inv_service.wms_serial;

CREATE TABLE scm_inv_service.serial (
    id                      BIGINT PRIMARY KEY,
    company_id              BIGINT NOT NULL,
    create_by               VARCHAR(255),
    create_date             TIMESTAMPTZ,
    modified_date           TIMESTAMPTZ,
    status                  INTEGER,
    update_by               VARCHAR(255),
    version                 BIGINT,
    item_code               VARCHAR(255) NOT NULL,
    item_id                 BIGINT NOT NULL,
    serial_code             VARCHAR(255) NOT NULL,
    supplier_serial_code    VARCHAR(255),
    source_transaction_code VARCHAR(255),
    source_transaction_id   BIGINT,
    source_type             VARCHAR(32) NOT NULL,
    state                   VARCHAR(32) NOT NULL,

    CONSTRAINT ck_serial_code_format CHECK (
        BTRIM(serial_code) <> ''
        AND BTRIM(serial_code) ~ '^[A-Za-z0-9._-]+$'
        AND UPPER(BTRIM(serial_code)) NOT IN (
            'SERIAL_XXXXXXXX',
            'PENDING IMPORT FROM SUPPLIER'
        )
    ),
    CONSTRAINT ck_supplier_serial_code_format CHECK (
        supplier_serial_code IS NULL
        OR (
            BTRIM(supplier_serial_code) <> ''
            AND BTRIM(supplier_serial_code) ~ '^[A-Za-z0-9._-]+$'
        )
    ),
    CONSTRAINT ck_serial_source_type CHECK (source_type IN ('system', 'supplier')),
    CONSTRAINT ck_serial_state CHECK (state IN ('DRAFT', 'ACTIVE', 'REPLACED', 'CANCELLED')),
    CONSTRAINT ck_supplier_serial_code_required CHECK (
        source_type <> 'supplier' OR supplier_serial_code IS NOT NULL
    )
);

CREATE TABLE scm_inv_service.serial_inventory (
    id            BIGINT PRIMARY KEY,
    company_id    BIGINT NOT NULL,
    create_by     VARCHAR(255),
    create_date   TIMESTAMPTZ,
    modified_date TIMESTAMPTZ,
    status        INTEGER,
    update_by     VARCHAR(255),
    version       BIGINT,
    item_id       BIGINT NOT NULL,
    location_id   BIGINT,
    lot_id        BIGINT,
    quantity      NUMERIC(38,6) NOT NULL DEFAULT 1,
    serial_id     BIGINT NOT NULL,
    site_id       BIGINT,
    state         VARCHAR(32) NOT NULL,
    warehouse_id  BIGINT,

    CONSTRAINT ck_serial_inventory_quantity CHECK (quantity = 1),
    CONSTRAINT ck_serial_inventory_state CHECK (state = 'AVAILABLE')
);

CREATE TABLE scm_inv_service.serial_transaction (
    id                  BIGINT PRIMARY KEY,
    company_id          BIGINT NOT NULL,
    create_by           VARCHAR(255),
    create_date         TIMESTAMPTZ,
    modified_date       TIMESTAMPTZ,
    status              INTEGER,
    update_by           VARCHAR(255),
    version             BIGINT,
    header_id           BIGINT,
    item_id             BIGINT NOT NULL,
    location_id         BIGINT,
    lot_id              BIGINT,
    quantity            NUMERIC(38,6) NOT NULL DEFAULT 1,
    serial_id           BIGINT NOT NULL,
    site_id             BIGINT,
    state               VARCHAR(32) NOT NULL,
    to_location_id      BIGINT,
    to_lot_id           BIGINT,
    to_site_id          BIGINT,
    to_warehouse_id     BIGINT,
    transaction_id      BIGINT,
    warehouse_id        BIGINT,
    transformation_id   BIGINT,
    transformation_type VARCHAR(32),
    relation_type       VARCHAR(16),
    related_serial_id   BIGINT,
    reference_code      VARCHAR(255),
    reason              VARCHAR(1000),

    CONSTRAINT ck_serial_transaction_quantity CHECK (quantity = 1),
    CONSTRAINT ck_serial_transaction_state CHECK (state IN ('DRAFT', 'ACTIVE', 'CANCELLED')),
    CONSTRAINT ck_serial_transaction_transformation_type CHECK (
        transformation_type IS NULL OR transformation_type IN ('REPLACE', 'SPLIT', 'MERGE')
    ),
    CONSTRAINT ck_serial_transaction_relation_type CHECK (
        relation_type IS NULL OR relation_type IN ('SOURCE', 'TARGET')
    ),
    CONSTRAINT ck_serial_transaction_transformation_complete CHECK (
        (
            transformation_id IS NULL
            AND transformation_type IS NULL
            AND relation_type IS NULL
            AND related_serial_id IS NULL
        )
        OR
        (
            transformation_id IS NOT NULL
            AND transformation_type IS NOT NULL
            AND relation_type IS NOT NULL
            AND related_serial_id IS NOT NULL
        )
    )
);

-- Dinh danh serial bat bien trong tung company, khong phan biet hoa thuong.
CREATE UNIQUE INDEX uk_serial_company_normalized_code
    ON scm_inv_service.serial (company_id, UPPER(BTRIM(serial_code)));

CREATE UNIQUE INDEX uk_serial_company_normalized_supplier_code
    ON scm_inv_service.serial (company_id, UPPER(BTRIM(supplier_serial_code)))
    WHERE supplier_serial_code IS NOT NULL;

CREATE INDEX idx_serial_company_item_state
    ON scm_inv_service.serial (company_id, item_id, state);

CREATE INDEX idx_serial_company_source_transaction
    ON scm_inv_service.serial (company_id, source_transaction_id, state);

CREATE INDEX idx_serial_supplier_unclaimed_pool
    ON scm_inv_service.serial (company_id, item_id, create_date, id)
    WHERE source_type = 'supplier'
      AND state = 'DRAFT'
      AND source_transaction_id IS NULL;

CREATE INDEX idx_serial_company_created
    ON scm_inv_service.serial (company_id, create_date DESC, id DESC);

CREATE INDEX idx_serial_company_state_created
    ON scm_inv_service.serial (company_id, state, create_date DESC, id DESC);

CREATE INDEX idx_serial_company_source_state_created
    ON scm_inv_service.serial
        (company_id, source_type, state, create_date DESC, id DESC);

-- Moi serial chi co mot vi tri ton hien tai.
CREATE UNIQUE INDEX uk_serial_inventory_company_serial
    ON scm_inv_service.serial_inventory (company_id, serial_id);

CREATE INDEX idx_serial_inventory_availability
    ON scm_inv_service.serial_inventory
        (company_id, item_id, lot_id, site_id, warehouse_id, location_id, state, id);

-- DRAFT la reservation; ACTIVE/CANCELLED la timeline nghiep vu.
CREATE INDEX idx_serial_transaction_header_state
    ON scm_inv_service.serial_transaction (company_id, header_id, state);

CREATE INDEX idx_serial_transaction_transaction_state
    ON scm_inv_service.serial_transaction (company_id, transaction_id, state);

CREATE INDEX idx_serial_transaction_reservation
    ON scm_inv_service.serial_transaction (company_id, state, serial_id);

CREATE UNIQUE INDEX uk_serial_transaction_draft_reservation
    ON scm_inv_service.serial_transaction (company_id, serial_id)
    WHERE state = 'DRAFT';

CREATE INDEX idx_serial_transaction_lifecycle
    ON scm_inv_service.serial_transaction
        (company_id, serial_id, create_date DESC, id DESC);

CREATE INDEX idx_serial_transaction_transformation
    ON scm_inv_service.serial_transaction
        (company_id, transformation_id, transformation_type);

CREATE INDEX idx_serial_transaction_related_serial
    ON scm_inv_service.serial_transaction
        (company_id, related_serial_id, create_date DESC, id DESC)
    WHERE related_serial_id IS NOT NULL;

CREATE UNIQUE INDEX uk_serial_transaction_transformation_edge
    ON scm_inv_service.serial_transaction (
        company_id,
        transformation_type,
        UPPER(BTRIM(reference_code)),
        serial_id,
        related_serial_id,
        relation_type
    )
    WHERE transformation_id IS NOT NULL AND reference_code IS NOT NULL;

-- pg_trgm co the da duoc cai trong schema cua service khac. Operator class phai
-- duoc qualify theo schema that de migration khong phu thuoc search_path.
DO $$
DECLARE
    trgm_schema TEXT;
BEGIN
    SELECT quote_ident(namespace.nspname)
    INTO trgm_schema
    FROM pg_extension extension
    JOIN pg_namespace namespace ON namespace.oid = extension.extnamespace
    WHERE extension.extname = 'pg_trgm';

    IF trgm_schema IS NULL THEN
        RAISE EXCEPTION 'Dung migration serial: khong tim thay extension pg_trgm';
    END IF;

    EXECUTE format(
        'CREATE INDEX idx_serial_code_trgm ON scm_inv_service.serial '
        'USING gin (LOWER(serial_code) %s.gin_trgm_ops)',
        trgm_schema
    );
    EXECUTE format(
        'CREATE INDEX idx_serial_supplier_code_trgm ON scm_inv_service.serial '
        'USING gin (LOWER(supplier_serial_code) %s.gin_trgm_ops) '
        'WHERE supplier_serial_code IS NOT NULL',
        trgm_schema
    );
    EXECUTE format(
        'CREATE INDEX idx_serial_item_code_trgm ON scm_inv_service.serial '
        'USING gin (LOWER(item_code) %s.gin_trgm_ops)',
        trgm_schema
    );
    EXECUTE format(
        'CREATE INDEX IF NOT EXISTS idx_inv_header_code_trgm '
        'ON scm_inv_service.inv_header USING gin (LOWER(code) %s.gin_trgm_ops) '
        'WHERE code IS NOT NULL',
        trgm_schema
    );
END $$;

-- Snapshot serialPolicy nam tren tung dong giao dich va duoc dong bang khi gui duyet.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS data TEXT;

COMMENT ON COLUMN scm_inv_service.inv_transaction.data IS
    'Du lieu backend theo dong giao dich; serialPolicy dong bang cau hinh serial khi gui duyet';

-- Sequence fallback phai duy nhat theo company va loai ma; duplicate da duoc
-- preflight o dau migration de khong tai tao schema serial roi moi bao loi.
CREATE UNIQUE INDEX IF NOT EXISTS uk_system_sequence_cid_code
    ON scm_inv_service.system_sequence (cid, code);

COMMENT ON TABLE scm_inv_service.serial IS
    'Master dinh danh serial; khong dai dien ton kho hoac lich su giao dich.';
COMMENT ON TABLE scm_inv_service.serial_inventory IS
    'Snapshot vi tri ton hien tai; moi serial co toi da mot dong quantity bang 1.';
COMMENT ON TABLE scm_inv_service.serial_transaction IS
    'Reservation DRAFT va timeline ACTIVE/CANCELLED cua serial theo chung tu kho.';

COMMENT ON COLUMN scm_inv_service.serial.serial_code IS
    'Ma noi bo bat bien do MD GenCode refId serial cap cho moi master.';
COMMENT ON COLUMN scm_inv_service.serial.supplier_serial_code IS
    'Ma vat ly nha cung cap/nguoi dung nhap; null voi serial system.';
COMMENT ON COLUMN scm_inv_service.serial_transaction.transformation_id IS
    'ID gom cac canh cua cung mot lan doi, tach hoac gop serial.';
COMMENT ON COLUMN scm_inv_service.serial_transaction.related_serial_id IS
    'Serial o dau con lai cua quan he nguon-dich.';
