ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS pricing_method VARCHAR(50);

UPDATE scm_inv_service.inv_transaction tx
SET pricing_method = item.pricing_method
FROM scm_inv_service.item item
WHERE item.company_id = tx.company_id
  AND item.id = tx.item_id
  AND tx.pricing_method IS NULL;

CREATE INDEX IF NOT EXISTS inv_transaction_pricing_method_idx
    ON scm_inv_service.inv_transaction (company_id, pricing_method);
