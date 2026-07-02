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

-- =========================================================================
-- DỮ LIỆU CHUYỂN ĐỔI (DATA MIGRATION UPDATE)
-- =========================================================================

-- 1. Bảng inv_transaction (Giao dịch phiếu kho)
UPDATE scm_inv_service.inv_transaction t
SET warehouse_code = w.code
FROM scm_inv_service.warehouse w
WHERE t.warehouse_id = w.id AND t.warehouse_code IS NULL;

UPDATE scm_inv_service.inv_transaction t
SET location_code = loc.code
FROM scm_inv_service.warehouse_location loc
WHERE t.location_id = loc.id AND t.location_code IS NULL;

UPDATE scm_inv_service.inv_transaction SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

UPDATE scm_inv_service.inv_transaction t
SET site_code = s.code
FROM scm_inv_service.site s
WHERE t.site_id = s.id AND t.site_code IS NULL;

UPDATE scm_inv_service.inv_transaction t
SET to_site_code = s.code
FROM scm_inv_service.site s
WHERE t.to_site_id = s.id AND t.to_site_code IS NULL;

UPDATE scm_inv_service.inv_transaction t
SET lot_code = l.code
FROM scm_inv_service.lot_master l
WHERE t.lot_id = l.id AND t.lot_code IS NULL;

-- 2. Bảng item_warehouse (Tồn kho vật tư theo kho/vị trí)
UPDATE scm_inv_service.item_warehouse iw
SET item_code = i.code
FROM scm_inv_service.item i
WHERE iw.item_id = i.id AND iw.item_code IS NULL;

UPDATE scm_inv_service.item_warehouse iw
SET warehouse_code = w.code
FROM scm_inv_service.warehouse w
WHERE iw.warehouse_id = w.id AND iw.warehouse_code IS NULL;

UPDATE scm_inv_service.item_warehouse iw
SET location_code = loc.code
FROM scm_inv_service.warehouse_location loc
WHERE iw.location_id = loc.id AND iw.location_code IS NULL;

UPDATE scm_inv_service.item_warehouse SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

UPDATE scm_inv_service.item_warehouse iw
SET site_code = s.code
FROM scm_inv_service.site s
WHERE iw.site_id = s.id AND iw.site_code IS NULL;

-- 3. Bảng item_site (Giá vốn vật tư theo nhà máy)
UPDATE scm_inv_service.item_site isite
SET item_code = i.code
FROM scm_inv_service.item i
WHERE isite.item_id = i.id AND isite.item_code IS NULL;

UPDATE scm_inv_service.item_site isite
SET site_code = s.code
FROM scm_inv_service.site s
WHERE isite.site_id = s.id AND isite.site_code IS NULL;

-- 4. Bảng lot_master (Thông tin lô hàng)
UPDATE scm_inv_service.lot_master lm
SET warehouse_code = w.code
FROM scm_inv_service.warehouse w
WHERE lm.warehouse_id = w.id AND lm.warehouse_code IS NULL;

UPDATE scm_inv_service.lot_master lm
SET location_code = loc.code
FROM scm_inv_service.warehouse_location loc
WHERE lm.location_id = loc.id AND lm.location_code IS NULL;

UPDATE scm_inv_service.lot_master SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

UPDATE scm_inv_service.lot_master lm
SET site_code = s.code
FROM scm_inv_service.site s
WHERE lm.site_id = s.id AND lm.site_code IS NULL;

-- 5. Bảng lot_history (Lịch sử lô hàng)
UPDATE scm_inv_service.lot_history lh
SET lot_code = l.code
FROM scm_inv_service.lot_master l
WHERE lh.lot_id = l.id AND lh.lot_code IS NULL;

UPDATE scm_inv_service.lot_history lh
SET item_code = i.code
FROM scm_inv_service.item i
WHERE lh.item_id = i.id AND lh.item_code IS NULL;

UPDATE scm_inv_service.lot_history lh
SET site_code = s.code
FROM scm_inv_service.site s
WHERE lh.site_id = s.id AND lh.site_code IS NULL;

UPDATE scm_inv_service.lot_history lh
SET location_code = loc.code
FROM scm_inv_service.warehouse_location loc
WHERE lh.location_id = loc.id AND lh.location_code IS NULL;

UPDATE scm_inv_service.lot_history SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

-- 6. Bảng inv_audit (Kiểm kê kho)
UPDATE scm_inv_service.inv_audit ia
SET warehouse_code = w.code
FROM scm_inv_service.warehouse w
WHERE ia.warehouse_id = w.id AND ia.warehouse_code IS NULL;

UPDATE scm_inv_service.inv_audit ia
SET site_code = s.code
FROM scm_inv_service.site s
WHERE ia.site_id = s.id AND ia.site_code IS NULL;

-- 7. Bảng item_warehouse_allocation (Ghi nhận lượng hàng được giữ trước)
UPDATE scm_inv_service.item_warehouse_allocation iwa
SET item_code = i.code
FROM scm_inv_service.item i
WHERE iwa.item_id = i.id AND iwa.item_code IS NULL;

UPDATE scm_inv_service.item_warehouse_allocation iwa
SET warehouse_code = w.code
FROM scm_inv_service.warehouse w
WHERE iwa.warehouse_id = w.id AND iwa.warehouse_code IS NULL;

UPDATE scm_inv_service.item_warehouse_allocation iwa
SET location_code = loc.code
FROM scm_inv_service.warehouse_location loc
WHERE iwa.location_id = loc.id AND iwa.location_code IS NULL;

UPDATE scm_inv_service.item_warehouse_allocation SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

UPDATE scm_inv_service.item_warehouse_allocation iwa
SET site_code = s.code
FROM scm_inv_service.site s
WHERE iwa.site_id = s.id AND iwa.site_code IS NULL;

-- 8. Bảng item_warehouse_history (Lịch sử giao dịch tồn kho)
UPDATE scm_inv_service.item_warehouse_history iwh
SET item_code = i.code
FROM scm_inv_service.item i
WHERE iwh.item_id = i.id AND iwh.item_code IS NULL;

UPDATE scm_inv_service.item_warehouse_history iwh
SET warehouse_code = w.code
FROM scm_inv_service.warehouse w
WHERE iwh.warehouse_id = w.id AND iwh.warehouse_code IS NULL;

UPDATE scm_inv_service.item_warehouse_history iwh
SET location_code = loc.code
FROM scm_inv_service.warehouse_location loc
WHERE iwh.location_id = loc.id AND iwh.location_code IS NULL;

UPDATE scm_inv_service.item_warehouse_history SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

UPDATE scm_inv_service.item_warehouse_history iwh
SET site_code = s.code
FROM scm_inv_service.site s
WHERE iwh.site_id = s.id AND iwh.site_code IS NULL;

-- 9. Bảng lot_transaction (Giao dịch lô hàng)
UPDATE scm_inv_service.lot_transaction lt
SET lot_code = l.code
FROM scm_inv_service.lot_master l
WHERE lt.lot_id = l.id AND lt.lot_code IS NULL;

UPDATE scm_inv_service.lot_transaction lt
SET item_code = i.code
FROM scm_inv_service.item i
WHERE lt.item_id = i.id AND lt.item_code IS NULL;

UPDATE scm_inv_service.lot_transaction lt
SET site_code = s.code
FROM scm_inv_service.site s
WHERE lt.site_id = s.id AND lt.site_code IS NULL;

UPDATE scm_inv_service.lot_transaction lt
SET warehouse_code = w.code
FROM scm_inv_service.warehouse w
WHERE lt.warehouse_id = w.id AND lt.warehouse_code IS NULL;

UPDATE scm_inv_service.lot_transaction lt
SET location_code = loc.code
FROM scm_inv_service.warehouse_location loc
WHERE lt.location_id = loc.id AND lt.location_code IS NULL;

UPDATE scm_inv_service.lot_transaction SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

-- 10. Bảng warehouse_monthly_summary (Tổng hợp kho hàng tháng)
UPDATE scm_inv_service.warehouse_monthly_summary wms
SET site_code = s.code
FROM scm_inv_service.site s
WHERE wms.site_id = s.id AND wms.site_code IS NULL;

UPDATE scm_inv_service.warehouse_monthly_summary wms
SET warehouse_code = w.code
FROM scm_inv_service.warehouse w
WHERE wms.warehouse_id = w.id AND wms.warehouse_code IS NULL;

UPDATE scm_inv_service.warehouse_monthly_summary wms
SET location_code = loc.code
FROM scm_inv_service.warehouse_location loc
WHERE wms.location_id = loc.id AND wms.location_code IS NULL;

UPDATE scm_inv_service.warehouse_monthly_summary SET location_code = warehouse_code WHERE location_id = warehouse_id AND location_code IS NULL;

UPDATE scm_inv_service.warehouse_monthly_summary wms
SET item_code = i.code
FROM scm_inv_service.item i
WHERE wms.item_id = i.id AND wms.item_code IS NULL;
