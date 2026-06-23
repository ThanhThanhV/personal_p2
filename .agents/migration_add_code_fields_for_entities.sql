-- SQL Migration: Bổ sung các trường Code cho các bảng thực thể cốt lõi
-- Schema: scm_inv_service

-- 1. Bảng inv_transaction (Giao dịch phiếu kho)
ALTER TABLE scm_inv_service.inv_transaction 
    ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS lot_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS to_site_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_inv_trans_warehouse_code ON scm_inv_service.inv_transaction(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_inv_trans_location_code ON scm_inv_service.inv_transaction(company_id, location_code);
CREATE INDEX IF NOT EXISTS idx_inv_trans_site_code ON scm_inv_service.inv_transaction(company_id, site_code);
CREATE INDEX IF NOT EXISTS idx_inv_trans_lot_code ON scm_inv_service.inv_transaction(company_id, lot_code);

-- 2. Bảng item_warehouse (Tồn kho vật tư theo kho/vị trí)
ALTER TABLE scm_inv_service.item_warehouse 
    ADD COLUMN IF NOT EXISTS item_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_item_wh_item_code ON scm_inv_service.item_warehouse(company_id, item_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_warehouse_code ON scm_inv_service.item_warehouse(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_location_code ON scm_inv_service.item_warehouse(company_id, location_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_site_code ON scm_inv_service.item_warehouse(company_id, site_code);

-- 3. Bảng item_site (Giá vốn vật tư theo nhà máy)
ALTER TABLE scm_inv_service.item_site 
    ADD COLUMN IF NOT EXISTS item_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_item_site_item_code ON scm_inv_service.item_site(company_id, item_code);
CREATE INDEX IF NOT EXISTS idx_item_site_site_code ON scm_inv_service.item_site(company_id, site_code);

-- 4. Bảng lot_master (Thông tin lô hàng)
ALTER TABLE scm_inv_service.lot_master 
    ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_lot_master_warehouse_code ON scm_inv_service.lot_master(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_lot_master_location_code ON scm_inv_service.lot_master(company_id, location_code);
CREATE INDEX IF NOT EXISTS idx_lot_master_site_code ON scm_inv_service.lot_master(company_id, site_code);

-- 5. Bảng lot_history (Lịch sử lô hàng)
ALTER TABLE scm_inv_service.lot_history
    ADD COLUMN IF NOT EXISTS lot_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS item_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_lot_hist_lot_code ON scm_inv_service.lot_history(company_id, lot_code);
CREATE INDEX IF NOT EXISTS idx_lot_hist_item_code ON scm_inv_service.lot_history(company_id, item_code);
CREATE INDEX IF NOT EXISTS idx_lot_hist_site_code ON scm_inv_service.lot_history(company_id, site_code);
CREATE INDEX IF NOT EXISTS idx_lot_hist_location_code ON scm_inv_service.lot_history(company_id, location_code);

-- 6. Bảng inv_audit (Kiểm kê kho)
ALTER TABLE scm_inv_service.inv_audit
    ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_inv_audit_warehouse_code ON scm_inv_service.inv_audit(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_inv_audit_site_code ON scm_inv_service.inv_audit(company_id, site_code);

-- 7. Bảng item_warehouse_allocation (Ghi nhận lượng hàng được giữ trước)
ALTER TABLE scm_inv_service.item_warehouse_allocation
    ADD COLUMN IF NOT EXISTS item_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_item_wh_alloc_item_code ON scm_inv_service.item_warehouse_allocation(company_id, item_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_alloc_warehouse_code ON scm_inv_service.item_warehouse_allocation(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_alloc_location_code ON scm_inv_service.item_warehouse_allocation(company_id, location_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_alloc_site_code ON scm_inv_service.item_warehouse_allocation(company_id, site_code);

-- 8. Bảng item_warehouse_history (Lịch sử giao dịch tồn kho)
ALTER TABLE scm_inv_service.item_warehouse_history
    ADD COLUMN IF NOT EXISTS item_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_item_wh_hist_item_code ON scm_inv_service.item_warehouse_history(company_id, item_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_hist_warehouse_code ON scm_inv_service.item_warehouse_history(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_hist_location_code ON scm_inv_service.item_warehouse_history(company_id, location_code);
CREATE INDEX IF NOT EXISTS idx_item_wh_hist_site_code ON scm_inv_service.item_warehouse_history(company_id, site_code);

-- 9. Bảng lot_transaction (Giao dịch lô hàng)
ALTER TABLE scm_inv_service.lot_transaction
    ADD COLUMN IF NOT EXISTS lot_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS item_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_lot_trans_lot_code ON scm_inv_service.lot_transaction(company_id, lot_code);
CREATE INDEX IF NOT EXISTS idx_lot_trans_item_code ON scm_inv_service.lot_transaction(company_id, item_code);
CREATE INDEX IF NOT EXISTS idx_lot_trans_site_code ON scm_inv_service.lot_transaction(company_id, site_code);
CREATE INDEX IF NOT EXISTS idx_lot_trans_warehouse_code ON scm_inv_service.lot_transaction(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_lot_trans_location_code ON scm_inv_service.lot_transaction(company_id, location_code);

-- 10. Bảng warehouse_monthly_summary (Tổng hợp kho hàng tháng)
ALTER TABLE scm_inv_service.warehouse_monthly_summary
    ADD COLUMN IF NOT EXISTS site_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS location_code VARCHAR(255),
    ADD COLUMN IF NOT EXISTS item_code VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_wh_monthly_sum_site_code ON scm_inv_service.warehouse_monthly_summary(company_id, site_code);
CREATE INDEX IF NOT EXISTS idx_wh_monthly_sum_warehouse_code ON scm_inv_service.warehouse_monthly_summary(company_id, warehouse_code);
CREATE INDEX IF NOT EXISTS idx_wh_monthly_sum_location_code ON scm_inv_service.warehouse_monthly_summary(company_id, location_code);
CREATE INDEX IF NOT EXISTS idx_wh_monthly_sum_item_code ON scm_inv_service.warehouse_monthly_summary(company_id, item_code);
