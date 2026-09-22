-- Giai doan 1: quy doi mot chieu, chinh sach so luong nguyen va lich su cau hinh.
ALTER TABLE scm_inv_service.item_exchange
    ALTER COLUMN rate TYPE NUMERIC(38,12),
    ADD COLUMN IF NOT EXISTS whole_quantity_only BOOLEAN;

-- Item serial bat buoc nhap nguyen. Neu cot quantity_step cua ban cu con ton tai,
-- buoc duong va la so nguyen duoc quy ve chinh sach chi nhap so nguyen.
-- Dung to_jsonb de migration van chay duoc khi schema cu khong co cot nay.
UPDATE scm_inv_service.item_exchange ie
SET whole_quantity_only = COALESCE(i.serial_required, FALSE)
    OR COALESCE(
        (to_jsonb(ie) ->> 'quantity_step')::NUMERIC > 0
        AND MOD((to_jsonb(ie) ->> 'quantity_step')::NUMERIC, 1) = 0,
        FALSE
    )
FROM scm_inv_service.item i
WHERE i.company_id = ie.company_id
  AND i.id = ie.item_id
  AND ie.whole_quantity_only IS NULL;

-- Du lieu orphan phai duoc bao cao rieng, nhung khong duoc de migration tao NULL.
UPDATE scm_inv_service.item_exchange
SET whole_quantity_only = FALSE
WHERE whole_quantity_only IS NULL;

-- Cot cu khong con duoc entity su dung; chi xoa sau khi da chuyen doi du lieu.
ALTER TABLE scm_inv_service.item_exchange
    DROP COLUMN IF EXISTS quantity_step;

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
    ALTER COLUMN whole_quantity_only SET NOT NULL,
    ALTER COLUMN whole_quantity_only SET DEFAULT FALSE;

CREATE UNIQUE INDEX item_exchange_uq_company_item_units
    ON scm_inv_service.item_exchange (
        company_id,
        item_id,
        UPPER(BTRIM(from_unit)),
        UPPER(BTRIM(to_unit))
    );

CREATE TABLE IF NOT EXISTS scm_inv_service.item_exchange_history (
    id                  BIGINT PRIMARY KEY,
    company_id          BIGINT NOT NULL,
    item_exchange_id    BIGINT NOT NULL,
    item_id             BIGINT NOT NULL,
    rate                NUMERIC(38,12) NOT NULL,
    whole_quantity_only  BOOLEAN,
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
    CONSTRAINT item_exchange_history_rate_positive_chk CHECK (rate > 0)
);

-- Bang history co the da ton tai theo schema cu. Bo sung cot moi va chuyen du lieu
-- quantity_step truoc khi xoa de khong lam mat chinh sach cua snapshot lich su.
ALTER TABLE scm_inv_service.item_exchange_history
    ADD COLUMN IF NOT EXISTS whole_quantity_only BOOLEAN;

UPDATE scm_inv_service.item_exchange_history history
SET whole_quantity_only = COALESCE(
    (to_jsonb(history) ->> 'quantity_step')::NUMERIC > 0
    AND MOD((to_jsonb(history) ->> 'quantity_step')::NUMERIC, 1) = 0,
    FALSE
)
WHERE whole_quantity_only IS NULL;

ALTER TABLE scm_inv_service.item_exchange_history
    ALTER COLUMN whole_quantity_only SET NOT NULL,
    DROP COLUMN IF EXISTS quantity_step;

CREATE INDEX IF NOT EXISTS item_exchange_history_item_idx
    ON scm_inv_service.item_exchange_history (company_id, item_id, create_date);

CREATE INDEX IF NOT EXISTS item_exchange_history_exchange_idx
    ON scm_inv_service.item_exchange_history (company_id, item_exchange_id, create_date);
