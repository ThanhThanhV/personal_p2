ALTER TABLE scm_inv_service.wms_task
    ADD COLUMN IF NOT EXISTS org_id BIGINT,
    ADD COLUMN IF NOT EXISTS description TEXT;

CREATE INDEX IF NOT EXISTS wms_task_idx_org
    ON scm_inv_service.wms_task (company_id, org_id);

COMMENT ON COLUMN scm_inv_service.wms_task.org_id IS
    'Bộ phận chịu trách nhiệm thực hiện tác vụ kho.';

COMMENT ON COLUMN scm_inv_service.wms_task.description IS
    'Mô tả hoặc hướng dẫn thực hiện tác vụ kho.';
