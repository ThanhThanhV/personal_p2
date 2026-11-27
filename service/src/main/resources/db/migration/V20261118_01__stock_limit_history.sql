-- Snapshot bất biến phục vụ báo cáo theo thời điểm kiểm; không backfill ngưỡng hiện tại cho phiếu cũ.
CREATE TABLE scm_inv_service.stock_limit_history (
    id bigint PRIMARY KEY,
    company_id bigint NOT NULL,
    operation_id bigint NOT NULL,
    document_ids bigint[] NOT NULL,
    document_code text,
    action varchar(20) NOT NULL,
    checked_at timestamptz NOT NULL,
    checked_by text NOT NULL,
    mode varchar(10) NOT NULL CHECK (mode IN ('WARN','BLOCK')),
    item_code text NOT NULL,
    unit text NOT NULL,
    min_on_hand numeric,
    max_on_hand numeric,
    on_hand numeric NOT NULL,
    quantity numeric NOT NULL,
    after_quantity numeric NOT NULL,
    limit_type varchar(5) NOT NULL CHECK (limit_type IN ('MIN','MAX')),
    violated boolean NOT NULL,
    scope varchar(20) NOT NULL CHECK (scope = 'COMPANY'),
    rule_version integer NOT NULL,
    CHECK (NOT violated OR mode = 'WARN')
);
CREATE INDEX stock_limit_history_company_time_idx ON scm_inv_service.stock_limit_history(company_id, checked_at DESC);
CREATE INDEX stock_limit_history_item_time_idx ON scm_inv_service.stock_limit_history(company_id, item_code, checked_at DESC);
