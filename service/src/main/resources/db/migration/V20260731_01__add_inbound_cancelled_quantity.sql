ALTER TABLE scm_inv_service.wms_request_line
    ADD COLUMN IF NOT EXISTS cancelled_quantity numeric NOT NULL DEFAULT 0;

ALTER TABLE scm_inv_service.wms_request_line
    DROP CONSTRAINT IF EXISTS wms_request_line_cancelled_quantity_chk;

ALTER TABLE scm_inv_service.wms_request_line
    ADD CONSTRAINT wms_request_line_cancelled_quantity_chk CHECK (
        cancelled_quantity >= 0
        AND cancelled_quantity <= COALESCE(req_quantity, 0)
    );

COMMENT ON COLUMN scm_inv_service.wms_request_line.cancelled_quantity IS
    'Quantity explicitly closed without execution, for example the unreceived remainder of a REQ-GR';

ALTER TABLE scm_inv_service.wms_request_header
    ADD COLUMN IF NOT EXISTS close_reason_code varchar(50);

COMMENT ON COLUMN scm_inv_service.wms_request_header.close_reason_code IS
    'Machine-readable reason for closing the unexecuted request remainder';
