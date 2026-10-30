-- Không backfill giả lập trạng thái kế toán trước đây: NULL nghĩa là API cũ chưa chụp.
-- API mới chụp row Nợ/Có thực tế đúng một lần trước khi sửa tiền, kể cả retry giá đã áp dụng bởi bản cũ.
ALTER TABLE scm_inv_service.production_cost_snapshot
    ADD COLUMN accounting_snapshot JSONB,
    ADD COLUMN accounting_snapshot_by VARCHAR(255),
    ADD COLUMN accounting_snapshot_date TIMESTAMPTZ;

COMMENT ON COLUMN scm_inv_service.production_cost_snapshot.accounting_snapshot
    IS 'Mang JSON cac row inv_accounting actual No/Co truoc khi bo sung tien, chup dung mot lan';
COMMENT ON COLUMN scm_inv_service.production_cost_snapshot.accounting_snapshot_by
    IS 'Nguoi chup snapshot ke toan; tach rieng audit snapshot gia goc khi retry ban API cu';
COMMENT ON COLUMN scm_inv_service.production_cost_snapshot.accounting_snapshot_date
    IS 'Thoi diem chup ke toan truoc UPDATE amount; NULL nghia la chua chup, khong suy doan lich su';
