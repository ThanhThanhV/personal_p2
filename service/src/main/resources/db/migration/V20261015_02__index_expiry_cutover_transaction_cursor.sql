-- Keyset API migrate HSD quét theo company_id/id, không OFFSET hoặc quét toàn bảng.
-- DDL vẫn do Flyway quản lý; API không tự tạo index/bảng/function.
-- Chạy trong maintenance window cutover; timeout khóa để không chờ writer vô hạn.
SET LOCAL lock_timeout = '5s';

CREATE INDEX IF NOT EXISTS inv_transaction_idx_company_id_id
    ON scm_inv_service.inv_transaction (company_id, id);
