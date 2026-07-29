-- REQ-GI -> Picking -> GI: tại thời điểm lập Picking chưa tồn tại InvTransaction GI.
-- Fulfillment loại PICKING liên kết bằng task_id/task_line_id và chỉ được gắn
-- inv_transaction_id khi chứng từ GI thực tế claim lượng đã lấy.
ALTER TABLE scm_inv_service.wms_request_fulfillment
    ALTER COLUMN inv_transaction_id DROP NOT NULL;

COMMENT ON COLUMN scm_inv_service.wms_request_fulfillment.inv_transaction_id IS
    'Nullable for PICKING fulfillment created before GI; populated for GI claims';
