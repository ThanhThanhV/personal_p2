-- Sửa trạng thái dòng của tất cả phiếu nhập kho GR đã phê duyệt theo công ty.
-- Chỉ cập nhật status và modified_date, không cập nhật update_by/version hay tồn kho.
-- Đổi company_id bên dưới; chạy toàn bộ script trong cùng một session.
BEGIN;
CREATE TEMP TABLE approved_gr_status_scope ON COMMIT DROP AS
SELECT 665005190681088::bigint AS company_id;

-- Xem các dòng bị lệch trước khi cập nhật (bao gồm status 0 hoặc NULL).
SELECT h.id AS header_id, h.code, t.id AS transaction_id,
       h.status AS header_status, t.status AS transaction_status
FROM scm_inv_service.inv_header h
JOIN scm_inv_service.inv_transaction t
  ON t.inv_header_id = h.id AND t.company_id = h.company_id
JOIN approved_gr_status_scope s ON s.company_id = h.company_id
WHERE h.transaction = 'GR' AND h.status = 1
  AND t.status IS DISTINCT FROM 1
ORDER BY h.id, t.id;

UPDATE scm_inv_service.inv_transaction t
SET status = 1, modified_date = CURRENT_TIMESTAMP
FROM scm_inv_service.inv_header h, approved_gr_status_scope s
WHERE h.company_id = s.company_id
  AND t.company_id = h.company_id AND t.inv_header_id = h.id
  AND h.transaction = 'GR' AND h.status = 1
  AND t.status IS DISTINCT FROM 1
RETURNING h.code, t.id AS transaction_id, t.status, t.modified_date;

-- Mặc định xem trước. Đổi ROLLBACK thành COMMIT để lưu thay đổi.
ROLLBACK;
