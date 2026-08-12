-- Nhật ký dùng chung cho scheduler, API ngoài, giao diện và các lần retry.
-- Script idempotent: có thể chạy lại an toàn trên QAS/PROD (ddl-auto=none).
ALTER TABLE scm_inv_service.job_execution_log
    ADD COLUMN IF NOT EXISTS trigger_source VARCHAR(50),
    ADD COLUMN IF NOT EXISTS parent_execution_id VARCHAR(255),
    ADD COLUMN IF NOT EXISTS estimated_records BIGINT DEFAULT 0,
    ADD COLUMN IF NOT EXISTS processed_records BIGINT DEFAULT 0,
    ADD COLUMN IF NOT EXISTS progress_percent NUMERIC(7,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS current_step VARCHAR(255),
    ADD COLUMN IF NOT EXISTS heartbeat_time TIMESTAMPTZ;

UPDATE scm_inv_service.job_execution_log
SET trigger_source = CASE WHEN manual = TRUE THEN 'API' ELSE 'SCHEDULER' END
WHERE trigger_source IS NULL;

CREATE INDEX IF NOT EXISTS job_execution_log_idx_execution_attempt
    ON scm_inv_service.job_execution_log (execution_id, attempt);

CREATE INDEX IF NOT EXISTS job_execution_log_idx_master
    ON scm_inv_service.job_execution_log (company_id, attempt, start_time);

CREATE INDEX IF NOT EXISTS job_execution_log_idx_parent
    ON scm_inv_service.job_execution_log (parent_execution_id)
    WHERE parent_execution_id IS NOT NULL;
