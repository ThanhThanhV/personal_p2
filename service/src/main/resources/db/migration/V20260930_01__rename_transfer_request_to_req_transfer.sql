-- Chuẩn hóa yêu cầu điều chuyển sang REQ-TRANSFER. Chứng từ TRN lịch sử
-- không bị đổi thành TRANSFER V2; chỉ các mã tham chiếu request được đổi.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM scm_inv_service.wms_request_header
        WHERE type = 'REQ-TRN' AND code NOT LIKE 'REQ-TRN%'
    ) THEN
        RAISE EXCEPTION 'Legacy transfer request code has unexpected format; reconcile before migration';
    END IF;
    IF EXISTS (
        SELECT 1 FROM scm_inv_service.wms_request_header old
        JOIN scm_inv_service.wms_request_header newer
          ON newer.code = replace(old.code, 'REQ-TRN', 'REQ-TRANSFER')
        WHERE old.type = 'REQ-TRN'
          AND newer.id <> old.id
    ) THEN
        RAISE EXCEPTION 'REQ-TRANSFER code already exists; reconcile duplicate requests before migration';
    END IF;
    IF EXISTS (
        SELECT 1 FROM scm_inv_service.wms_request_header
        WHERE type = 'REQ-TRN'
          AND length(replace(code, 'REQ-TRN', 'REQ-TRANSFER')) > 50
    ) THEN
        RAISE EXCEPTION 'REQ-TRANSFER code exceeds 50 characters; reconcile before migration';
    END IF;
    -- Một claim TRN đang dở không thể được hoàn tất bởi command TRANSFER V2.
    -- Dừng migration để vận hành đóng/hủy chứng từ cũ trước khi đổi request.
    IF EXISTS (
        SELECT 1 FROM scm_inv_service.wms_request_fulfillment link
        JOIN scm_inv_service.wms_request_header request
          ON request.company_id = link.company_id
         AND request.id = link.request_header_id
        WHERE request.type = 'REQ-TRN' AND link.document_type = 'TRN'
          AND link.status = 1
          AND link.state IN ('CLAIMED', 'PICKING', 'PICKED')
    ) THEN
        RAISE EXCEPTION 'Active TRN claims exist; close or cancel legacy transfer before migration';
    END IF;
END $$;

-- Đổi các tham chiếu theo ID request để không sửa nhầm mã giống nhau của tenant khác.
UPDATE scm_inv_service.wms_request_line line
   SET header_code = replace(line.header_code, 'REQ-TRN', 'REQ-TRANSFER')
  FROM scm_inv_service.wms_request_header request
 WHERE line.company_id = request.company_id AND line.header_id = request.id
   AND request.type = 'REQ-TRN' AND line.header_code = request.code;

UPDATE scm_inv_service.inv_header header
   SET ref_code = replace(header.ref_code, 'REQ-TRN', 'REQ-TRANSFER'),
       ref_type = CASE WHEN header.ref_type = 'REQ-TRN'
                       THEN 'REQ-TRANSFER' ELSE header.ref_type END
  FROM scm_inv_service.wms_request_header request
 WHERE header.company_id = request.company_id AND header.ref_code = request.code
   AND request.type = 'REQ-TRN';

UPDATE scm_inv_service.lot_transaction line
   SET ref_header_code = replace(line.ref_header_code, 'REQ-TRN', 'REQ-TRANSFER')
  FROM scm_inv_service.wms_request_header request
 WHERE line.company_id = request.company_id AND line.ref_header_code = request.code
   AND request.type = 'REQ-TRN';

UPDATE scm_inv_service.inv_transaction line
   SET ref_header_code = replace(line.ref_header_code, 'REQ-TRN', 'REQ-TRANSFER')
  FROM scm_inv_service.wms_request_header request
 WHERE line.company_id = request.company_id AND line.ref_header_code = request.code
   AND request.type = 'REQ-TRN';

UPDATE scm_inv_service.wms_task_line line
   SET ref_header_code = replace(line.ref_header_code, 'REQ-TRN', 'REQ-TRANSFER')
  FROM scm_inv_service.wms_request_header request
 WHERE line.company_id = request.company_id AND line.ref_header_code = request.code
   AND request.type = 'REQ-TRN';

UPDATE scm_inv_service.wms_request_header
   SET code = replace(code, 'REQ-TRN', 'REQ-TRANSFER'), type = 'REQ-TRANSFER'
 WHERE type = 'REQ-TRN';

UPDATE scm_inv_service.item_warehouse_allocation
   SET type = 'REQ_TRANSFER'
 WHERE type = 'REQ_TRN';

-- Dữ liệu fulfillment TRN cũ vẫn có thể được đọc; V2 mới ghi TRANSFER.
ALTER TABLE scm_inv_service.wms_request_fulfillment
    DROP CONSTRAINT IF EXISTS wms_request_fulfillment_document_type_chk;
ALTER TABLE scm_inv_service.wms_request_fulfillment
    ADD CONSTRAINT wms_request_fulfillment_document_type_chk
    CHECK (document_type IN ('GI', 'TRN', 'TRANSFER'));

DROP INDEX IF EXISTS scm_inv_service.item_wh_allocation_uq_active_req_trn;
CREATE UNIQUE INDEX IF NOT EXISTS item_wh_allocation_uq_active_req_transfer
    ON scm_inv_service.item_warehouse_allocation
       (company_id, type, header_id, transaction_id, item_warehouse_id,
        COALESCE(lot_id, 0))
    WHERE type = 'REQ_TRANSFER' AND status = 1
      AND state IN ('HOLD', 'CONFIRMED');

DROP INDEX IF EXISTS scm_inv_service.wms_fulfillment_uq_active_transfer_claim;
CREATE UNIQUE INDEX IF NOT EXISTS wms_fulfillment_uq_active_transfer_claim
    ON scm_inv_service.wms_request_fulfillment
       (company_id, lot_transaction_id, request_allocation_id)
    WHERE document_type IN ('TRN', 'TRANSFER') AND status = 1
      AND state IN ('CLAIMED', 'PICKING', 'PICKED', 'TRANSFERRED');

COMMENT ON COLUMN scm_inv_service.item_warehouse.allocated_transfer IS
    'Quantity reserved for REQ-TRANSFER/TRANSFER independently from allocated_gi.';
