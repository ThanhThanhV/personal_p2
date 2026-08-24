-- Lịch sử phương pháp tính giá theo ngày; effective_to là ngày kết thúc loại trừ.
-- Script idempotent để có thể chạy lại an toàn trên QAS/PROD (ddl-auto=none).
CREATE TABLE IF NOT EXISTS scm_inv_service.item_pricing_method_history (
    id BIGINT PRIMARY KEY,
    company_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    pricing_method VARCHAR(50) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    reason VARCHAR(100),
    create_by VARCHAR(255),
    create_date TIMESTAMPTZ,
    update_by VARCHAR(255),
    modified_date TIMESTAMPTZ,
    status INTEGER DEFAULT 1,
    version BIGINT DEFAULT 0,
    CONSTRAINT item_pricing_method_history_date_ck
        CHECK (effective_to IS NULL OR effective_to > effective_from),
    CONSTRAINT item_pricing_method_history_day_uk
        UNIQUE (company_id, item_id, effective_from)
);

CREATE UNIQUE INDEX IF NOT EXISTS item_pricing_method_history_current_uk
    ON scm_inv_service.item_pricing_method_history (company_id, item_id)
    WHERE effective_to IS NULL;

CREATE INDEX IF NOT EXISTS item_pricing_method_history_effective_idx
    ON scm_inv_service.item_pricing_method_history
        (company_id, item_id, effective_from, effective_to);

CREATE INDEX IF NOT EXISTS item_pricing_method_history_method_idx
    ON scm_inv_service.item_pricing_method_history (company_id, pricing_method);

-- Chỉ khởi tạo trạng thái hiện hành; không suy diễn lịch sử trước ngày triển khai.
-- ID âm dành riêng cho dữ liệu backfill, không xung đột Snowflake ID dương của ứng dụng.
INSERT INTO scm_inv_service.item_pricing_method_history (
    id, company_id, item_id, pricing_method, effective_from, reason,
    create_by, create_date, update_by, modified_date, status, version
)
SELECT
    -ROW_NUMBER() OVER (ORDER BY item.company_id, item.id),
    item.company_id,
    item.id,
    item.pricing_method,
    (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::DATE,
    'MIGRATION_CURRENT_STATE',
    'MIGRATION',
    CURRENT_TIMESTAMP,
    'MIGRATION',
    CURRENT_TIMESTAMP,
    1,
    0
FROM scm_inv_service.item item
WHERE item.pricing_method IS NOT NULL
ON CONFLICT (company_id, item_id, effective_from) DO NOTHING;
