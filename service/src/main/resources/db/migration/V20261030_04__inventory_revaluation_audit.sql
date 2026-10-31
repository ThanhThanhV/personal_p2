-- Audit bất biến cho command định giá lại: cùng transaction với toàn bộ tiền/lịch sử.
-- Không backfill giá, không chạm chứng từ hoặc journal đã phát hành.
CREATE TABLE IF NOT EXISTS scm_inv_service.inventory_revaluation_run (
    id bigint PRIMARY KEY,
    company_id bigint NOT NULL,
    request_id varchar(100) NOT NULL,
    payload_digest varchar(64) NOT NULL,
    plan_digest varchar(64) NOT NULL,
    request_snapshot jsonb NOT NULL,
    result jsonb NOT NULL,
    create_by varchar(255) NOT NULL,
    create_date timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT inventory_revaluation_run_request_uk UNIQUE (company_id, request_id)
);

CREATE TABLE IF NOT EXISTS scm_inv_service.inventory_revaluation_change (
    run_id bigint NOT NULL REFERENCES scm_inv_service.inventory_revaluation_run(id),
    company_id bigint NOT NULL,
    table_name varchar(63) NOT NULL,
    row_id bigint NOT NULL,
    row_version bigint NOT NULL,
    before_data jsonb NOT NULL,
    changed_fields jsonb NOT NULL,
    PRIMARY KEY (run_id, table_name, row_id)
);

CREATE INDEX IF NOT EXISTS inventory_revaluation_change_row_idx
    ON scm_inv_service.inventory_revaluation_change(company_id, table_name, row_id, run_id);

COMMENT ON TABLE scm_inv_service.inventory_revaluation_run IS
    'Run đã commit của lệnh revalue; unique company/requestId chống apply lặp. GL để xử lý sau.';
COMMENT ON TABLE scm_inv_service.inventory_revaluation_change IS
    'Before-image và field tiền đổi của mỗi row; không thay bằng old_data phục vụ nghiệp vụ.';
