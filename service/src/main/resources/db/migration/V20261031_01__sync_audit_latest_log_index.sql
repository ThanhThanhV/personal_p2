-- Tra soát theo tenant/loại/mã và chọn lượt tạo mới nhất; không đổi dữ liệu log hoặc chứng từ.
-- Không lọc status: các lượt lỗi thường có status=0 và vẫn phải xuất hiện trong lịch sử.
CREATE INDEX IF NOT EXISTS log_sync_data_idx_latest_audit
    ON scm_inv_service.log_sync_data
        (company_id, type, code, create_date DESC NULLS LAST, id DESC)
    INCLUDE (state);
