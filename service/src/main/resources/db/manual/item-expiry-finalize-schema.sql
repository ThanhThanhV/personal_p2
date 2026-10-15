-- DDL CUỐI SAU KHI API CUTOVER ĐÃ HOÀN TẤT MỌI COMPANY.
-- Không đặt trong Flyway startup vì dữ liệu cũ phải vào được API để chuẩn hóa trước.
-- Chỉ siết flag bắt buộc; expiry_policy_version vẫn nullable (runtime đọc NULL là 1).
-- Chạy kiểm tra dưới đây trước: kết quả phải rỗng. Còn dòng thì tiếp tục API migrate.
SELECT company_id, COUNT(*) AS missing_expiry_managed
FROM scm_inv_service.item
WHERE expiry_managed IS NULL
GROUP BY company_id;

-- Chọn toàn bộ BEGIN...COMMIT để chạy; lỗi thì ROLLBACK trên cùng kết nối.
-- Không backfill dữ liệu, không tạo function/table/index hoặc helper object.
BEGIN;
SET LOCAL lock_timeout = '5s';
ALTER TABLE scm_inv_service.item
    ALTER COLUMN expiry_managed SET NOT NULL;
COMMIT;
