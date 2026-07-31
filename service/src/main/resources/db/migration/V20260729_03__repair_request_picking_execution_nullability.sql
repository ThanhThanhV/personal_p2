/*
 * REQ-GI -> Picking happens before a GI header/transaction exists.
 * Keep this repair idempotent because some local environments did not run
 * V20260727_04__reverse_wms_outbound_picking_flow.sql while Flyway was disabled.
 */
ALTER TABLE scm_inv_service.wms_picking_execution
    ALTER COLUMN inv_header_id DROP NOT NULL,
    ALTER COLUMN inv_transaction_id DROP NOT NULL;

ALTER TABLE scm_inv_service.wms_picking_execution
    DROP CONSTRAINT IF EXISTS wms_picking_execution_state_chk;

ALTER TABLE scm_inv_service.wms_picking_execution
    ADD CONSTRAINT wms_picking_execution_state_chk CHECK (
        state IN ('PICKED', 'PARTIALLY_ISSUED', 'ISSUED', 'CANCELLED')
    );

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.inv_header_id IS
    'Nullable for REQ-GI Picking created before GI; direct-GI Picking stores the source GI header';

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.inv_transaction_id IS
    'Nullable for REQ-GI Picking created before GI; direct-GI Picking stores the source GI line';
