-- Bảo toàn hành vi đích danh của dữ liệu cũ sau khi bổ sung lot_managed.
-- Master Data vẫn là nguồn sự thật và các lần sync sau có thể cập nhật lại cờ này.
UPDATE scm_inv_service.item
SET lot_managed = true
WHERE lot_managed = false
  AND UPPER(TRIM(pricing_method)) IN ('LOT', 'MANUAL_SPECIFIC_COST');
