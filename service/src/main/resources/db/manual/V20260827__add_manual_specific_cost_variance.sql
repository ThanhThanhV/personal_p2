-- Snapshot chênh lệch giữa giá vốn thủ công và giá trị xuất kho theo giá gốc của lô.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS cost_variance_amount NUMERIC(38, 6);

COMMENT ON COLUMN scm_inv_service.inv_transaction.cost_variance_amount IS
    'MANUAL_SPECIFIC_COST: manual amount - inventory amount based on lot_transaction.unit_cost_at_time';
