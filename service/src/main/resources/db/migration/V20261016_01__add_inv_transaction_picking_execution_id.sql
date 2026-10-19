-- Lua chon execution cua dong GI; null voi giao dich khong qua Picking va du lieu cu.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS picking_execution_id BIGINT;

COMMENT ON COLUMN scm_inv_service.inv_transaction.picking_execution_id IS
    'Luot lay hang duoc chon cho dong GI; backend validate va gan khi luu, claim qua wms_picking_issue_link khi gui duyet';

-- Chi chuyen ID da luu trong JSON, khong suy doan tu task/lo/issue link.
-- Ham tam khong de lai doi tuong trong schema nghiep vu.
CREATE OR REPLACE FUNCTION pg_temp.read_gi_picking_execution_id(snapshot TEXT)
RETURNS BIGINT
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $$
DECLARE
    document JSONB;
    execution_id NUMERIC;
BEGIN
    BEGIN
        document := snapshot::JSONB;
    EXCEPTION WHEN invalid_text_representation THEN
        -- Metadata legacy khong phai JSON duoc giu nguyen, khong ep chuyen.
        RETURN NULL;
    END;

    IF JSONB_TYPEOF(document) <> 'object' OR NOT (document ? 'pickingExecutionId') THEN
        RETURN NULL;
    END IF;

    IF JSONB_TYPEOF(document -> 'pickingExecutionId') NOT IN ('number', 'string') THEN
        RAISE EXCEPTION 'Invalid GI pickingExecutionId snapshot; reconcile before migration';
    END IF;

    BEGIN
        execution_id := (document ->> 'pickingExecutionId')::NUMERIC;
    EXCEPTION WHEN invalid_text_representation OR numeric_value_out_of_range THEN
        RAISE EXCEPTION 'Invalid GI pickingExecutionId snapshot; reconcile before migration';
    END;

    IF execution_id::TEXT IN ('NaN', 'Infinity', '-Infinity')
            OR execution_id <= 0
            OR execution_id > 9223372036854775807
            OR TRUNC(execution_id) <> execution_id THEN
        RAISE EXCEPTION 'Invalid GI pickingExecutionId snapshot; reconcile before migration';
    END IF;

    RETURN execution_id::BIGINT;
END;
$$;

WITH selected AS MATERIALIZED (
    SELECT id, company_id, pg_temp.read_gi_picking_execution_id(data) AS execution_id
    FROM scm_inv_service.inv_transaction
    WHERE picking_execution_id IS NULL
        AND data LIKE '%pickingExecutionId%'
)
UPDATE scm_inv_service.inv_transaction AS target
SET picking_execution_id = selected.execution_id
FROM selected
WHERE target.company_id = selected.company_id
    AND target.id = selected.id
    AND selected.execution_id IS NOT NULL;

-- Giu nguyen metadata khac, ke ca snapshot cu de doi soat. Writer moi chi dung cot rieng.
DROP FUNCTION pg_temp.read_gi_picking_execution_id(TEXT);
