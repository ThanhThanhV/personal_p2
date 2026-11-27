-- V3 chỉ giữ cấu hình và kết quả kiểm. Giữ nguyên lịch sử đã có, không dùng lại số tồn cũ.
ALTER TABLE scm_inv_service.stock_limit_history
    ALTER COLUMN on_hand DROP NOT NULL,
    ALTER COLUMN quantity DROP NOT NULL,
    ALTER COLUMN after_quantity DROP NOT NULL;
