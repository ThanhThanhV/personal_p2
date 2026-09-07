-- The interim InvOperationHeader/InvOperationLine model has no runtime API or
-- service consumer. WmsTask/WmsTaskLine are the active warehouse-operation model.
-- Do not use CASCADE: an unexpected external dependency must stop the migration.

DROP TABLE IF EXISTS scm_inv_service.inv_operation_line;
DROP TABLE IF EXISTS scm_inv_service.inv_operation_header;
