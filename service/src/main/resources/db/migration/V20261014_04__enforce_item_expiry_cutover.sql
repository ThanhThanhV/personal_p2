-- DDL CHO TRIỂN KHAI API MIGRATE HSD (không backfill/gate dữ liệu tại startup).
-- 1. Deploy schema và code; giữ writer Item/GR/import/sync tạm dừng khi cutover.
-- 2. POST /migrate-data/item-expiry/sync với check=true, quét theo checkpoint.
-- 3. Sửa blocker có căn cứ; check=false + writesPausedConfirmed=true để ghi từng batch.
-- 4. Check lại từ cursor 0, đối soát và làm mới cache trước khi mở writer.
-- Hướng dẫn/payload/demo: docs/migration/ITEM_EXPIRY_MIGRATION.md trong source.
-- Không SET NOT NULL flag ở startup: dữ liệu cũ có NULL phải vào được API migrate.
-- DB đã có NOT NULL từ baseline vẫn giữ; runtime luôn chặn flag/cấu hình sai.
-- policy version vẫn nullable, runtime đọc NULL là 1.
-- Không tính lại ngày lô/phiếu hoặc tạo object hỗ trợ.
-- File này thuộc gói cutover đang chuẩn bị triển khai. Không chạy repair checksum tự động
-- nếu môi trường đã áp một bản khác; đối chiếu flyway_schema_history trước rollout.
SET LOCAL lock_timeout = '5s';

ALTER TABLE scm_inv_service.item
    ALTER COLUMN expiry_managed SET DEFAULT FALSE,
    ALTER COLUMN expiry_policy_version SET DEFAULT 1,
    ALTER COLUMN expiry_policy_version DROP NOT NULL;

-- Giữ DDL bổ sung ngày cho bảng làm việc cũ; V20261015_01 đổi tên sang *_migrate.
ALTER TABLE IF EXISTS scm_inv_service.lot_master_v2
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ;
