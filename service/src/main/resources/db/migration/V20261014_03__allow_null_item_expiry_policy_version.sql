-- Cho phép phiên bản HSD thiếu ở dữ liệu cũ; service phục hồi khi cập nhật Item.
-- Giữ DEFAULT 1, phiên bản đã có và toàn bộ lịch sử/snapshot; không backfill dữ liệu.
ALTER TABLE scm_inv_service.item
    ALTER COLUMN expiry_policy_version DROP NOT NULL;
