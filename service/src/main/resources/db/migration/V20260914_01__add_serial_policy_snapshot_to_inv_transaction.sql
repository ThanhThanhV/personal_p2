-- Luu snapshot cau hinh serial theo tung dong giao dich.
-- Cot nullable de du lieu cu tiep tuc chay bang co che fallback tuong thich.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS data TEXT;

COMMENT ON COLUMN scm_inv_service.inv_transaction.data IS
    'Du lieu backend theo dong giao dich; serialPolicy dong bang cau hinh serial khi gui duyet';
