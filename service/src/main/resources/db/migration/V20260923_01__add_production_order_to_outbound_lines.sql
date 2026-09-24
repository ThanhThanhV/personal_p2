ALTER TABLE scm_inv_service.wms_request_line
    ADD COLUMN IF NOT EXISTS prd_ord_id BIGINT,
    ADD COLUMN IF NOT EXISTS prd_ord_code VARCHAR(50);

ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS prd_ord_id BIGINT,
    ADD COLUMN IF NOT EXISTS prd_ord_code VARCHAR(50);

CREATE INDEX IF NOT EXISTS idx_wms_req_line_prd_ord
    ON scm_inv_service.wms_request_line (company_id, prd_ord_id)
    WHERE prd_ord_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_inv_transaction_prd_ord
    ON scm_inv_service.inv_transaction (company_id, prd_ord_id)
    WHERE prd_ord_id IS NOT NULL;

COMMENT ON COLUMN scm_inv_service.wms_request_line.prd_ord_id
    IS 'ID PrdOrdHeader cua MRP gan voi dong yeu cau kho';
COMMENT ON COLUMN scm_inv_service.wms_request_line.prd_ord_code
    IS 'Ma lenh san xuat snapshot phuc vu hien thi va tra cuu tai Kho';
COMMENT ON COLUMN scm_inv_service.inv_transaction.prd_ord_id
    IS 'ID PrdOrdHeader cua MRP gan voi dong giao dich kho';
COMMENT ON COLUMN scm_inv_service.inv_transaction.prd_ord_code
    IS 'Ma lenh san xuat snapshot phuc vu hien thi va tra cuu tai Kho';
