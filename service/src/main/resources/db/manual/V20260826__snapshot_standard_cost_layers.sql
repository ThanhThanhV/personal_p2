-- STANDARD_COST dùng hai đường giá độc lập:
--   unit_cost     = giá thực tế của chứng từ/lô
--   standard_cost = giá tiêu chuẩn được chụp tại thời điểm phát sinh cost layer

ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS standard_cost NUMERIC(38, 6);

ALTER TABLE scm_inv_service.lot_transaction
    ADD COLUMN IF NOT EXISTS standard_cost NUMERIC(38, 6);

-- Tăng tốc tra snapshot đầu tiên của cost layer khi xuất kho/tổng hợp/báo cáo.
CREATE INDEX IF NOT EXISTS lot_transaction_idx_standard_layer
    ON scm_inv_service.lot_transaction (company_id, lot_id, create_date, id)
    WHERE standard_cost IS NOT NULL;

-- Lịch sử thay đổi cấu hình giá chuẩn do service ghi trong cùng transaction lưu Item.
-- Không dùng trigger để nghiệp vụ và nguồn thay đổi được kiểm soát hoàn toàn tại BE.
CREATE TABLE IF NOT EXISTS scm_inv_service.item_standard_cost_history (
    id BIGINT PRIMARY KEY,
    company_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    old_standard_cost NUMERIC(38, 6),
    new_standard_cost NUMERIC(38, 6),
    pricing_method VARCHAR(50),
    source VARCHAR(50) NOT NULL,
    create_by VARCHAR(255),
    update_by VARCHAR(255),
    create_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    modified_date TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    status INTEGER NOT NULL DEFAULT 1,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS item_standard_cost_history_item_idx
    ON scm_inv_service.item_standard_cost_history (company_id, item_id, create_date DESC);

-- Baseline một lần cho Item đã tồn tại trước khi BE bắt đầu ghi lịch sử.
INSERT INTO scm_inv_service.item_standard_cost_history (
    id,
    company_id, item_id, old_standard_cost, new_standard_cost,
    pricing_method, source, create_by, update_by, create_date, modified_date, status, version
)
SELECT item.id, item.company_id, item.id, NULL, item.standard_cost,
       item.pricing_method, 'MIGRATION_BASELINE',
       COALESCE(item.update_by, item.create_by), COALESCE(item.update_by, item.create_by),
       COALESCE(item.modified_date, item.create_date, NOW()),
       COALESCE(item.modified_date, item.create_date, NOW()), 1, 0
FROM scm_inv_service.item item
WHERE item.standard_cost IS NOT NULL
  AND NOT EXISTS (
      SELECT 1
      FROM scm_inv_service.item_standard_cost_history history
      WHERE history.company_id = item.company_id
        AND history.item_id = item.id
  );

-- Dữ liệu cũ không còn đủ thông tin để dựng lại giá chuẩn lịch sử chính xác.
-- Đây là backfill tương thích tốt nhất từ cấu hình Item hiện có; từ sau migration,
-- mọi giao dịch mới sẽ tự lưu snapshot và không phụ thuộc Item khi đọc lại.
UPDATE scm_inv_service.inv_transaction tx
SET standard_cost = item.standard_cost
FROM scm_inv_service.item item
WHERE tx.company_id = item.company_id
  AND tx.item_id = item.id
  AND COALESCE(tx.pricing_method, item.pricing_method) = 'STANDARD_COST'
  AND tx.standard_cost IS NULL;

UPDATE scm_inv_service.lot_transaction lt
SET standard_cost = tx.standard_cost
FROM scm_inv_service.inv_transaction tx
WHERE lt.company_id = tx.company_id
  AND lt.inv_transaction_id = tx.id
  AND lt.standard_cost IS NULL
  AND tx.standard_cost IS NOT NULL;

-- Danh sách cần xử lý thủ công trước khi cho chạy xuất kho Standard Cost.
SELECT tx.company_id, tx.id AS inv_transaction_id, tx.item_id, tx.lot_id
FROM scm_inv_service.inv_transaction tx
JOIN scm_inv_service.item item
  ON item.company_id = tx.company_id
 AND item.id = tx.item_id
WHERE COALESCE(tx.pricing_method, item.pricing_method) = 'STANDARD_COST'
  AND COALESCE(tx.standard_cost, 0) <= 0;

SELECT lt.company_id, lt.id AS lot_transaction_id, lt.inv_transaction_id,
       lt.item_id, lt.lot_id
FROM scm_inv_service.lot_transaction lt
JOIN scm_inv_service.inv_transaction tx
  ON tx.company_id = lt.company_id
 AND tx.id = lt.inv_transaction_id
JOIN scm_inv_service.item item
  ON item.company_id = tx.company_id
 AND item.id = tx.item_id
WHERE COALESCE(tx.pricing_method, item.pricing_method) = 'STANDARD_COST'
  AND COALESCE(lt.standard_cost, 0) <= 0;
