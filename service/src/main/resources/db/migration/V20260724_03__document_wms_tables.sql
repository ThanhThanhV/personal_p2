COMMENT ON TABLE scm_inv_service.wms_request_header IS
    'Đầu phiếu yêu cầu kho WMS (REQ-GR, REQ-GI, REQ-TRN, REQ-ADJ); lưu nhu cầu và trạng thái phê duyệt, không trực tiếp thay đổi tồn kho.';

COMMENT ON TABLE scm_inv_service.wms_request_line IS
    'Chi tiết yêu cầu kho theo hàng, site, kho, vị trí/lô; theo dõi số lượng yêu cầu và số lượng đã thực hiện.';

COMMENT ON TABLE scm_inv_service.wms_request_fulfillment IS
    'Liên kết REQ-GI với phiếu GI và allocation; đối soát số lượng đã claim, đã pick, đã issue và chênh lệch.';

COMMENT ON TABLE scm_inv_service.wms_task IS
    'Đầu tác vụ vận hành kho như cất hàng, lấy hàng, điều chuyển; theo dõi người thực hiện và trạng thái công việc.';

COMMENT ON TABLE scm_inv_service.wms_task_line IS
    'Chi tiết tác vụ kho theo hàng/lô/vị trí nguồn-đích; lưu số lượng kế hoạch, đã thực hiện và giao dịch nguồn.';

COMMENT ON TABLE scm_inv_service.wms_picking_execution IS
    'Sổ delta từng lần quét lấy hàng; chống ghi trùng bằng idempotency key và làm nguồn đồng bộ lot/vị trí thực tế.';

COMMENT ON COLUMN scm_inv_service.wms_request_fulfillment.claimed_quantity IS
    'Số lượng allocation của yêu cầu đã được phiếu GI nhận quyền sử dụng.';

COMMENT ON COLUMN scm_inv_service.wms_request_fulfillment.picked_quantity IS
    'Số lượng nhân viên kho đã xác nhận lấy thực tế; chưa đồng nghĩa đã xuất kho.';

COMMENT ON COLUMN scm_inv_service.wms_request_fulfillment.issued_quantity IS
    'Số lượng đã được phiếu GI duyệt và trừ tồn thành công.';

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.location_mode IS
    'CONFIRM_ONLY chỉ xác nhận nguồn; MOVE_TO_STAGING chuyển tồn vị trí từ nguồn sang staging.';

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.idempotency_key IS
    'Khóa duy nhất của một lần quét PDA, dùng ngăn ghi nhận cùng execution hai lần.';

COMMENT ON COLUMN scm_inv_service.wms_picking_execution.state IS
    'PICKED đang chờ GI post; ISSUED đã xuất; CANCELLED đã hủy và put-back nếu cần.';
