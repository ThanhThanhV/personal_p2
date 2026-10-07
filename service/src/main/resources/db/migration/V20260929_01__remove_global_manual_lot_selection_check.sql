-- use_manual_lot/selected_lot_catalog_id la snapshot cua GR, khong phai invariant
-- cho moi inv_transaction. GR validate catalog tai LotAssignmentPolicyService.
-- Giu FK selected_lot_catalog_id de bao ve tham chieu khi GR chon catalog.
ALTER TABLE scm_inv_service.inv_transaction
    DROP CONSTRAINT IF EXISTS inv_transaction_manual_lot_selection_chk;
