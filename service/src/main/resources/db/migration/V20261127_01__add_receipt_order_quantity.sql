ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS receipt_order_quantity numeric(38, 8);

COMMENT ON COLUMN scm_inv_service.inv_transaction.receipt_order_quantity IS
    'SL GR goc tru SL Kho da nhap truoc lan nhan nay; chot khi ghi so, NULL voi du lieu cu';
