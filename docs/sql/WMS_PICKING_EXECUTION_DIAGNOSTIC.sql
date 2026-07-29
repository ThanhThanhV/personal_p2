/*
 * Diagnose one Picking task and build a safe execute payload from its plan.
 * Replace the value in params only. This script is read-only.
 */
WITH params AS (
    SELECT 666902963019776::bigint AS task_id
)
SELECT
    task.id,
    task.company_id,
    task.code,
    task.task_type,
    task.state,
    task.status,
    task.operator_id,
    task.create_date,
    task.modified_date,
    CASE
        WHEN task.task_type <> 'PICKING' THEN 'NOT_A_PICKING_TASK'
        WHEN task.status = 5 AND task.state = 'NEW' THEN 'DRAFT_NOT_SUBMITTED'
        WHEN task.status = 2 AND task.state = 'NEW' THEN 'PENDING_APPROVAL'
        WHEN task.status = 1 AND task.state = 'IN_PROGRESS' THEN 'READY_TO_EXECUTE'
        WHEN task.state = 'COMPLETED' THEN 'COMPLETED'
        ELSE 'CHECK_STATUS_AND_STATE'
    END AS diagnosis
FROM scm_inv_service.wms_task task
JOIN params ON params.task_id = task.id;

WITH params AS (
    SELECT 666902963019776::bigint AS task_id
)
SELECT
    line.id AS task_line_id,
    line.ref_type,
    line.ref_header_code,
    line.ref_id,
    line.request_header_id,
    line.request_allocation_id,
    line.item_id,
    item.code AS item_code,
    line.lot_id,
    lot.code AS lot_code,
    line.from_location_id,
    source_location.code AS from_location_code,
    line.to_location_id,
    target_location.code AS to_location_code,
    line.quantity,
    line.executed_quantity,
    line.state,
    line.status
FROM scm_inv_service.wms_task_line line
JOIN params ON params.task_id = line.task_id
LEFT JOIN scm_inv_service.item item ON item.id = line.item_id
LEFT JOIN scm_inv_service.lot_master lot ON lot.id = line.lot_id
LEFT JOIN scm_inv_service.warehouse_location source_location
       ON source_location.id = line.from_location_id
LEFT JOIN scm_inv_service.warehouse_location target_location
       ON target_location.id = line.to_location_id
ORDER BY line.id;

WITH params AS (
    SELECT 666902963019776::bigint AS task_id
), execution_summary AS (
    SELECT
        execution.task_id,
        count(*) AS execution_count,
        coalesce(sum(execution.quantity), 0) AS picked_quantity,
        coalesce(sum(execution.issued_quantity), 0) AS issued_quantity
    FROM scm_inv_service.wms_picking_execution execution
    JOIN params ON params.task_id = execution.task_id
    WHERE execution.status = 1
    GROUP BY execution.task_id
), code_summary AS (
    SELECT
        execution.task_id,
        count(code.id) AS execution_code_count
    FROM scm_inv_service.wms_picking_execution execution
    JOIN params ON params.task_id = execution.task_id
    LEFT JOIN scm_inv_service.wms_picking_execution_code code
           ON code.execution_id = execution.id
          AND code.status = 1
    GROUP BY execution.task_id
), issue_summary AS (
    SELECT
        execution.task_id,
        count(link.id) AS issue_link_count,
        coalesce(sum(link.quantity), 0) AS linked_issue_quantity
    FROM scm_inv_service.wms_picking_execution execution
    JOIN params ON params.task_id = execution.task_id
    LEFT JOIN scm_inv_service.wms_picking_issue_link link
           ON link.picking_execution_id = execution.id
          AND link.status = 1
    GROUP BY execution.task_id
)
SELECT
    task.id AS task_id,
    coalesce(execution_summary.execution_count, 0) AS execution_count,
    coalesce(execution_summary.picked_quantity, 0) AS picked_quantity,
    coalesce(code_summary.execution_code_count, 0) AS execution_code_count,
    coalesce(issue_summary.issue_link_count, 0) AS issue_link_count,
    coalesce(issue_summary.linked_issue_quantity, 0) AS linked_issue_quantity
FROM scm_inv_service.wms_task task
JOIN params ON params.task_id = task.id
LEFT JOIN execution_summary ON execution_summary.task_id = task.id
LEFT JOIN code_summary ON code_summary.task_id = task.id
LEFT JOIN issue_summary ON issue_summary.task_id = task.id;

/*
 * Preview the request body for POST|PUT /wms/task/{taskId}/execute.
 * Execute is allowed only after task status=1 and state='IN_PROGRESS'.
 * Change actual location/lot/quantity if the physical scan differs from the plan.
 */
WITH params AS (
    SELECT 666902963019776::bigint AS task_id
)
SELECT jsonb_pretty(jsonb_agg(jsonb_build_object(
        'taskLineId', line.id,
        'actualLocationCode', source_location.code,
        'actualLotCode', lot.code,
        'toLocationCode', target_location.code,
        'actualQuantity', line.quantity - coalesce(line.executed_quantity, 0),
        'idempotencyKey', concat('PICK-', line.task_id, '-', line.id, '-001')
))) AS execute_payload
FROM scm_inv_service.wms_task_line line
JOIN params ON params.task_id = line.task_id
LEFT JOIN scm_inv_service.lot_master lot ON lot.id = line.lot_id
LEFT JOIN scm_inv_service.warehouse_location source_location
       ON source_location.id = line.from_location_id
LEFT JOIN scm_inv_service.warehouse_location target_location
       ON target_location.id = line.to_location_id
WHERE line.status NOT IN (0, 3)
  AND line.state <> 'CANCELLED'
  AND line.quantity > coalesce(line.executed_quantity, 0);
