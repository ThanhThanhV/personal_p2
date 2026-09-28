CREATE TABLE IF NOT EXISTS scm_inv_service.prd_inv_ref
(
    id                 BIGINT PRIMARY KEY,
    company_id         BIGINT        NOT NULL,
    prd_ord_id         BIGINT        NOT NULL,
    prd_ord_code       VARCHAR(50)   NOT NULL,
    inv_header_id      BIGINT        NOT NULL,
    inv_header_code    VARCHAR(50)   NOT NULL,
    inv_transaction_id BIGINT        NOT NULL,
    trans_type         VARCHAR(30)   NOT NULL,
    flow_type          VARCHAR(30)   NOT NULL,
    ref_type           VARCHAR(30),
    item_id            BIGINT        NOT NULL,
    quantity           NUMERIC(38, 6) NOT NULL,
    unit               VARCHAR(50),
    base_quantity      NUMERIC(38, 12) NOT NULL,
    base_unit          VARCHAR(50),
    site_id            BIGINT        NOT NULL,
    warehouse_id       BIGINT        NOT NULL,
    location_id        BIGINT,
    lot_id             BIGINT,
    unit_cost          NUMERIC(38, 6),
    total_amount       NUMERIC(38, 6),
    entry_type         VARCHAR(20)   NOT NULL,
    entry_sign         SMALLINT      NOT NULL,
    original_ref_id    BIGINT,
    transaction_date   TIMESTAMPTZ,
    document_date      TIMESTAMPTZ,
    approved_date      TIMESTAMPTZ   NOT NULL,
    create_by          VARCHAR(255),
    update_by          VARCHAR(255),
    create_date        TIMESTAMPTZ   NOT NULL,
    modified_date      TIMESTAMPTZ   NOT NULL,

    CONSTRAINT uk_prd_inv_ref_transaction
        UNIQUE (company_id, inv_transaction_id),
    CONSTRAINT ck_prd_inv_ref_entry_type
        CHECK (entry_type IN ('NORMAL', 'REVERSAL')),
    CONSTRAINT ck_prd_inv_ref_entry_sign
        CHECK (entry_sign IN (-1, 1)),
    CONSTRAINT ck_prd_inv_ref_flow_type
        CHECK (flow_type IN ('MATERIAL_ISSUE', 'MATERIAL_RETURN', 'PRODUCT_RECEIPT'))
);

CREATE INDEX IF NOT EXISTS idx_prd_inv_ref_order_item
    ON scm_inv_service.prd_inv_ref (company_id, prd_ord_id, item_id, trans_type);

CREATE INDEX IF NOT EXISTS idx_prd_inv_ref_header
    ON scm_inv_service.prd_inv_ref (company_id, inv_header_id);

CREATE INDEX IF NOT EXISTS idx_prd_inv_ref_order_code
    ON scm_inv_service.prd_inv_ref (company_id, prd_ord_code);

CREATE INDEX IF NOT EXISTS idx_prd_inv_ref_date
    ON scm_inv_service.prd_inv_ref (company_id, transaction_date, trans_type);

COMMENT ON TABLE scm_inv_service.prd_inv_ref
    IS 'So tham chieu giao dich kho da ghi so voi lenh san xuat MRP';
COMMENT ON COLUMN scm_inv_service.prd_inv_ref.entry_sign
    IS '1 cho giao dich goc, -1 cho DOCUMENT-CANCEL da ghi so';
COMMENT ON COLUMN scm_inv_service.prd_inv_ref.original_ref_id
    IS 'ID prd_inv_ref goc bi dao; ID ledger bang ID inv_transaction de doi soat on dinh';

/* Backfill giao dich goc da duyet. ID ledger dung chinh ID inv_transaction. */
INSERT INTO scm_inv_service.prd_inv_ref
(
    id, company_id, prd_ord_id, prd_ord_code,
    inv_header_id, inv_header_code, inv_transaction_id,
    trans_type, flow_type, ref_type, item_id,
    quantity, unit, base_quantity, base_unit,
    site_id, warehouse_id, location_id, lot_id,
    unit_cost, total_amount,
    entry_type, entry_sign, original_ref_id,
    transaction_date, document_date, approved_date,
    create_by, update_by, create_date, modified_date
)
SELECT
    tx.id,
    tx.company_id,
    tx.prd_ord_id,
    tx.prd_ord_code,
    header.id,
    header.code,
    tx.id,
    header.trans_type,
    CASE header.trans_type
        WHEN 'GI-MATERIAL' THEN 'MATERIAL_ISSUE'
        WHEN 'GR-MATERIAL' THEN 'MATERIAL_RETURN'
        WHEN 'GR-PROD' THEN 'PRODUCT_RECEIPT'
    END,
    header.ref_type,
    tx.item_id,
    COALESCE(tx.quantity, tx.base_quantity, 0),
    COALESCE(tx.unit, tx.unit_base),
    COALESCE(tx.base_quantity, tx.quantity, 0),
    COALESCE(tx.unit_base, tx.unit),
    tx.site_id,
    tx.warehouse_id,
    tx.location_id,
    tx.lot_id,
    tx.unit_cost,
    tx.total_amount,
    'NORMAL',
    1,
    NULL,
    header.trans_date,
    header.document_date,
    COALESCE(header.modified_date, header.create_date, CURRENT_TIMESTAMP),
    COALESCE(tx.create_by, 'migration'),
    COALESCE(tx.update_by, 'migration'),
    COALESCE(tx.create_date, CURRENT_TIMESTAMP),
    COALESCE(tx.modified_date, tx.create_date, CURRENT_TIMESTAMP)
FROM scm_inv_service.inv_transaction tx
JOIN scm_inv_service.inv_header header
  ON header.company_id = tx.company_id
 AND header.id = tx.inv_header_id
WHERE header.status = 1
  AND header.trans_type IN ('GI-MATERIAL', 'GR-MATERIAL', 'GR-PROD')
  AND COALESCE(header.ref_type, '') <> 'DOCUMENT-CANCEL'
  AND tx.prd_ord_id IS NOT NULL
  AND tx.prd_ord_code IS NOT NULL
ON CONFLICT (company_id, inv_transaction_id) DO NOTHING;

/* Backfill giao dich dao sau khi dong goc da ton tai. */
INSERT INTO scm_inv_service.prd_inv_ref
(
    id, company_id, prd_ord_id, prd_ord_code,
    inv_header_id, inv_header_code, inv_transaction_id,
    trans_type, flow_type, ref_type, item_id,
    quantity, unit, base_quantity, base_unit,
    site_id, warehouse_id, location_id, lot_id,
    unit_cost, total_amount,
    entry_type, entry_sign, original_ref_id,
    transaction_date, document_date, approved_date,
    create_by, update_by, create_date, modified_date
)
SELECT
    tx.id,
    tx.company_id,
    tx.prd_ord_id,
    tx.prd_ord_code,
    header.id,
    header.code,
    tx.id,
    header.trans_type,
    CASE header.trans_type
        WHEN 'GI-MATERIAL' THEN 'MATERIAL_ISSUE'
        WHEN 'GR-MATERIAL' THEN 'MATERIAL_RETURN'
        WHEN 'GR-PROD' THEN 'PRODUCT_RECEIPT'
    END,
    header.ref_type,
    tx.item_id,
    COALESCE(tx.quantity, tx.base_quantity, 0),
    COALESCE(tx.unit, tx.unit_base),
    COALESCE(tx.base_quantity, tx.quantity, 0),
    COALESCE(tx.unit_base, tx.unit),
    tx.site_id,
    tx.warehouse_id,
    tx.location_id,
    tx.lot_id,
    tx.unit_cost,
    tx.total_amount,
    'REVERSAL',
    -1,
    source_ref.id,
    header.trans_date,
    header.document_date,
    COALESCE(header.modified_date, header.create_date, CURRENT_TIMESTAMP),
    COALESCE(tx.create_by, 'migration'),
    COALESCE(tx.update_by, 'migration'),
    COALESCE(tx.create_date, CURRENT_TIMESTAMP),
    COALESCE(tx.modified_date, tx.create_date, CURRENT_TIMESTAMP)
FROM scm_inv_service.inv_transaction tx
JOIN scm_inv_service.inv_header header
  ON header.company_id = tx.company_id
 AND header.id = tx.inv_header_id
JOIN scm_inv_service.prd_inv_ref source_ref
  ON source_ref.company_id = tx.company_id
 AND source_ref.inv_transaction_id = tx.ref_id
WHERE header.status = 1
  AND header.trans_type IN ('GI-MATERIAL', 'GR-MATERIAL', 'GR-PROD')
  AND header.ref_type = 'DOCUMENT-CANCEL'
  AND tx.prd_ord_id IS NOT NULL
  AND tx.prd_ord_code IS NOT NULL
ON CONFLICT (company_id, inv_transaction_id) DO NOTHING;
