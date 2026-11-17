/*
DDL cũ chuẩn bị cả danh mục Kho; chỉ giữ tra cứu trước khi xóa.
-- DDL dùng chung bởi API /migrate-data/item-expiry/schema sau metadata preflight.
-- API quản lý transaction/khóa/timeout. Không chạy cùng backfill trong một transaction.
-- Chỉ bổ sung schema HSD: không rename *_v2, không sửa Flyway history/checksum.
-- Thêm cột NULL trước rồi mới đặt DEFAULT cho lần INSERT sau, tránh suy cấu hình
-- cho Item cũ. API sync sẽ đối chiếu history và backfill dữ liệu có căn cứ.
ALTER TABLE scm_inv_service.item
    ADD COLUMN IF NOT EXISTS expiry_managed BOOLEAN,
    ADD COLUMN IF NOT EXISTS expiry_calculation_method VARCHAR(30),
    ADD COLUMN IF NOT EXISTS expiry_days INTEGER,
    ADD COLUMN IF NOT EXISTS expiry_policy_version BIGINT;

ALTER TABLE scm_inv_service.item
    ALTER COLUMN expiry_managed SET DEFAULT FALSE,
    ALTER COLUMN expiry_policy_version SET DEFAULT 1,
    ALTER COLUMN expiry_policy_version DROP NOT NULL;

ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS expired_at TIMESTAMPTZ;

ALTER TABLE scm_inv_service.lot_master
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ;

ALTER TABLE scm_inv_service.lot_catalog
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS expired_at TIMESTAMPTZ;

ALTER TABLE IF EXISTS scm_inv_service.migrate_lot_master
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS scm_inv_service.item_expiry_policy_history (
    id BIGINT PRIMARY KEY,
    company_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    policy_version BIGINT NOT NULL,
    expiry_managed BOOLEAN NOT NULL,
    expiry_calculation_method VARCHAR(30),
    expiry_days INTEGER,
    source VARCHAR(30) NOT NULL,
    reason TEXT,
    create_by VARCHAR(255),
    create_date TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by VARCHAR(255),
    modified_date TIMESTAMPTZ,
    status INTEGER NOT NULL DEFAULT 1,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX IF NOT EXISTS item_expiry_policy_history_uq_version
    ON scm_inv_service.item_expiry_policy_history (company_id, item_id, policy_version);

CREATE INDEX IF NOT EXISTS inv_transaction_idx_company_id_id
    ON scm_inv_service.inv_transaction (company_id, id);

*/

-- Metadata Item/history do MD quản lý; API Kho chỉ chuẩn bị schema giao dịch/lô.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS expired_at TIMESTAMPTZ;

ALTER TABLE scm_inv_service.lot_master
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ;

ALTER TABLE scm_inv_service.lot_catalog
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS expired_at TIMESTAMPTZ;

ALTER TABLE IF EXISTS scm_inv_service.migrate_lot_master
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS inv_transaction_idx_company_id_id
    ON scm_inv_service.inv_transaction (company_id, id);
