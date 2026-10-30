-- Chỉ tạo nơi lưu snapshot; không backfill hoặc tự sửa giá phiếu đã duyệt.
CREATE TABLE scm_inv_service.production_cost_snapshot
(
    id                      BIGINT PRIMARY KEY,
    batch_id                BIGINT NOT NULL,
    company_id              BIGINT NOT NULL,
    inv_header_id           BIGINT NOT NULL,
    inv_header_code         VARCHAR(50) NOT NULL,
    inv_transaction_id      BIGINT NOT NULL,
    old_unit_cost           NUMERIC(38, 6),
    old_total_amount        NUMERIC(38, 6),
    old_header_total_amount NUMERIC(38, 6),
    unit_cost               NUMERIC(38, 6) NOT NULL,
    total_amount            NUMERIC(38, 6) NOT NULL,
    header_snapshot         JSONB NOT NULL,
    transaction_snapshot    JSONB NOT NULL,
    request_snapshot        JSONB NOT NULL,
    create_by               VARCHAR(255) NOT NULL,
    create_date             TIMESTAMPTZ NOT NULL,

    -- Mỗi dòng chỉ được bổ sung từ NULL một lần; retry cùng giá đọc snapshot để no-op.
    CONSTRAINT uk_production_cost_snapshot_transaction UNIQUE (company_id, inv_transaction_id),
    CONSTRAINT ck_production_cost_snapshot_old_cost CHECK (old_unit_cost IS NULL),
    CONSTRAINT ck_production_cost_snapshot_new_cost CHECK (unit_cost > 0)
);

CREATE INDEX idx_production_cost_snapshot_header
    ON scm_inv_service.production_cost_snapshot (company_id, inv_header_id, create_date);

CREATE INDEX idx_production_cost_snapshot_batch
    ON scm_inv_service.production_cost_snapshot (company_id, batch_id);

COMMENT ON TABLE scm_inv_service.production_cost_snapshot
    IS 'Snapshot bat bien truoc khi bo sung gia GR-PROD tu MRP; khong tinh lai WAC';
COMMENT ON COLUMN scm_inv_service.production_cost_snapshot.header_snapshot
    IS 'Toan bo row inv_header truoc thay doi, gom tong tien va version goc';
COMMENT ON COLUMN scm_inv_service.production_cost_snapshot.transaction_snapshot
    IS 'Toan bo row inv_transaction truoc thay doi, giu nguyen NULL va stored total_amount';
COMMENT ON COLUMN scm_inv_service.production_cost_snapshot.request_snapshot
    IS 'Dong gia MRP gui vao, gom unitCost/refId/refType/prdOrdId/prdOrdCode';
