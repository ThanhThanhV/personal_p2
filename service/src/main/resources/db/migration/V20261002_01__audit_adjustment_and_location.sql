-- 1. Bo sung tham chieu den tung dong kiem ke cho giao dich dieu chinh.
ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN IF NOT EXISTS ref_type VARCHAR(50);

CREATE INDEX IF NOT EXISTS inv_transaction_idx_ref
    ON scm_inv_service.inv_transaction (company_id, ref_type, ref_id);

-- Usage can theo ref_id khi tinh han muc; ref_type khong nam trong dieu kien JOIN.
CREATE INDEX IF NOT EXISTS inv_transaction_idx_audit_ref_id
    ON scm_inv_service.inv_transaction (company_id, ref_id);

-- Du lieu cu/tham chieu hong can tim lai theo ma phieu kiem ke.
CREATE INDEX IF NOT EXISTS inv_transaction_idx_audit_ref_header
    ON scm_inv_service.inv_transaction (company_id, ref_header_code);

COMMENT ON COLUMN scm_inv_service.inv_transaction.ref_type IS
    'Loai tham chieu cua dong giao dich; AUDIT dung ref_type/ref_header_code/ref_id de lien ket tung dong kiem ke';

-- Chi chuyen lien ket cu khi co dung mot dong kiem ke cung company, hang va lo.
-- Du lieu mo ho giu nguyen de validation chan, khong doan nguon roi dem thieu han muc.
WITH candidates AS (
    SELECT t.id, t.company_id, MIN(d.id) AS detail_id, MIN(a.code) AS audit_code
    FROM scm_inv_service.inv_transaction t
    JOIN scm_inv_service.inv_header h ON h.id = t.inv_header_id AND h.company_id = t.company_id
    JOIN scm_inv_service.inv_audit a ON a.company_id = t.company_id AND a.code = h.ref_code
    JOIN scm_inv_service.inv_audit_detail d ON d.company_id = t.company_id AND d.audit_id = a.id
        AND d.item_id = t.item_id AND d.lot_id = t.lot_id
        AND (t.ref_id IS NULL OR t.ref_id = d.id)
    WHERE h.type = 'AUDIT' AND h.transaction IN ('ADJ-IN', 'ADJ-OUT')
        AND t.ref_type IS NULL AND COALESCE(h.ref_type, '') <> 'DOCUMENT-CANCEL'
    GROUP BY t.id, t.company_id
    HAVING COUNT(*) = 1
)
UPDATE scm_inv_service.inv_transaction t
SET ref_type = 'AUDIT', ref_id = c.detail_id, ref_header_code = c.audit_code
FROM candidates c
WHERE t.id = c.id AND t.company_id = c.company_id;

-- 2. Index cho bo chon nguon dieu chinh theo tenant va trang thai.
CREATE INDEX IF NOT EXISTS inv_audit_idx_adjustment_picker
    ON scm_inv_service.inv_audit (company_id, status, id);

CREATE INDEX IF NOT EXISTS inv_audit_detail_idx_adjustment_picker
    ON scm_inv_service.inv_audit_detail (company_id, id);

-- NOT EXISTS khi chon lo va backfill theo audit/item/lot dung audit_id + lot_id.
CREATE INDEX IF NOT EXISTS inv_audit_detail_idx_audit_lot
    ON scm_inv_service.inv_audit_detail (company_id, audit_id, lot_id);

-- 3. Vi tri o header kiem ke; khong backfill vi phieu cu co the kiem ke nhieu vi tri trong cung kho.
ALTER TABLE scm_inv_service.inv_audit ADD COLUMN IF NOT EXISTS location_id BIGINT;

CREATE INDEX IF NOT EXISTS inv_audit_idx_storage
    ON scm_inv_service.inv_audit (company_id, site_id, warehouse_id, location_id);

-- allWarehouse lay lo active theo bucket kho/vi tri, sap xep theo id.
CREATE INDEX IF NOT EXISTS lot_master_idx_audit_scope
    ON scm_inv_service.lot_master (company_id, site_id, warehouse_id, status, location_id, id);
