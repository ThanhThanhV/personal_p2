-- Giai doan 1: quy doi mot chieu, chinh sach so luong va lich su cau hinh.
ALTER TABLE scm_inv_service.item_exchange
    ALTER COLUMN rate TYPE NUMERIC(38,12),
    ADD COLUMN IF NOT EXISTS quantity_step NUMERIC(38,12);

-- Item serial bat buoc nhap nguyen. Item khong serial giu kha nang nhap le
-- tuong thich voi scale toi da cua schema moi.
UPDATE scm_inv_service.item_exchange ie
SET quantity_step = CASE
    WHEN COALESCE(i.serial_required, FALSE) THEN 1::NUMERIC(38,12)
    ELSE 0.000000000001::NUMERIC(38,12)
END
FROM scm_inv_service.item i
WHERE i.company_id = ie.company_id
  AND i.id = ie.item_id
  AND ie.quantity_step IS NULL;

-- Du lieu orphan phai duoc bao cao rieng, nhung khong duoc de migration tao NULL.
UPDATE scm_inv_service.item_exchange
SET quantity_step = 0.000000000001::NUMERIC(38,12)
WHERE quantity_step IS NULL;

-- Chuan hoa ma don vi truoc khi ap unique/check constraint. Du lieu co khoang
-- trang noi bo, ky tu co dau hoac ky tu dac biet se bi preflight phat hien va
-- migration tu choi thay vi am tham sua sai nghiep vu.
UPDATE scm_inv_service.item_exchange
SET from_unit = UPPER(BTRIM(from_unit)),
    to_unit = UPPER(BTRIM(to_unit));

ALTER TABLE scm_inv_service.item_exchange
    ALTER COLUMN rate SET NOT NULL,
    ALTER COLUMN from_unit SET NOT NULL,
    ALTER COLUMN to_unit SET NOT NULL,
    ALTER COLUMN quantity_step SET NOT NULL,
    ALTER COLUMN quantity_step SET DEFAULT 0.000000000001;

ALTER TABLE scm_inv_service.item_exchange
    ADD CONSTRAINT item_exchange_rate_positive_chk CHECK (rate > 0),
    ADD CONSTRAINT item_exchange_quantity_step_positive_chk CHECK (quantity_step > 0),
    ADD CONSTRAINT item_exchange_from_unit_format_chk CHECK (from_unit ~ '^[A-Z0-9]+$'),
    ADD CONSTRAINT item_exchange_to_unit_format_chk CHECK (to_unit ~ '^[A-Z0-9]+$'),
    ADD CONSTRAINT item_exchange_identity_rate_chk CHECK (
        UPPER(BTRIM(from_unit)) <> UPPER(BTRIM(to_unit)) OR rate = 1
    );

CREATE UNIQUE INDEX item_exchange_uq_company_item_units
    ON scm_inv_service.item_exchange (
        company_id,
        item_id,
        UPPER(BTRIM(from_unit)),
        UPPER(BTRIM(to_unit))
    );

CREATE TABLE scm_inv_service.item_exchange_history (
    id                  BIGINT PRIMARY KEY,
    company_id          BIGINT NOT NULL,
    item_exchange_id    BIGINT NOT NULL,
    item_id             BIGINT NOT NULL,
    rate                NUMERIC(38,12) NOT NULL,
    quantity_step       NUMERIC(38,12) NOT NULL,
    from_unit           VARCHAR(255) NOT NULL,
    to_unit             VARCHAR(255) NOT NULL,
    lock                BOOLEAN NOT NULL DEFAULT FALSE,
    change_source       VARCHAR(40) NOT NULL,
    version             BIGINT NOT NULL DEFAULT 0,
    status              INTEGER NOT NULL DEFAULT 1,
    create_by           VARCHAR(255),
    create_date         TIMESTAMPTZ,
    update_by           VARCHAR(255),
    modified_date       TIMESTAMPTZ,
    CONSTRAINT item_exchange_history_source_chk CHECK (
        change_source IN (
            'UI_API', 'ITEM_IMPORT', 'MD_SYNC', 'DATA_MIGRATION', 'SYSTEM_REPAIR'
        )
    ),
    CONSTRAINT item_exchange_history_rate_positive_chk CHECK (rate > 0),
    CONSTRAINT item_exchange_history_step_positive_chk CHECK (quantity_step > 0)
);

CREATE INDEX item_exchange_history_item_idx
    ON scm_inv_service.item_exchange_history (company_id, item_id, create_date);

CREATE INDEX item_exchange_history_exchange_idx
    ON scm_inv_service.item_exchange_history (company_id, item_exchange_id, create_date);
