-- Lich su cu khong du thong tin de phan biet xoa vat ly va tat cau hinh.
-- Default hang so giu nguyen snapshot cu va tuong thich writer chua gui action.
ALTER TABLE scm_inv_service.item_exchange_history
    ADD COLUMN action VARCHAR(20) NOT NULL DEFAULT 'SNAPSHOT';

COMMENT ON COLUMN scm_inv_service.item_exchange_history.action IS
    'SNAPSHOT: configuration snapshot or legacy history; DELETE: physical removal';
