# WMS – Tổng hợp công việc ngày 23/07/2026

> Tài liệu này là snapshot lịch sử. Trạng thái luồng tồn kho, picking và outbound sau đợt rà soát mới nhất được mô tả tại [WMS_INVENTORY_FLOW_2026-07-28.md](WMS_INVENTORY_FLOW_2026-07-28.md).

## 1. Phần đã triển khai

### WMS Request

- Đã bổ sung API tìm kiếm phiếu nhập kho còn khả dụng:
  - `POST /wms/request/available-inbound/search`
  - Có payload tìm kiếm và phân trang.
  - Chỉ lấy phiếu `REQ-GR`, đã `APPROVED`, đang `IN_PROGRESS` và còn số lượng chưa thực hiện.
- Đã bổ sung API lấy dòng hàng còn khả dụng của phiếu:
  - `GET /wms/request/available-inbound/{id}/lines`
  - Số lượng khả dụng = `reqQuantity - executedQuantity`.
- Đã bổ sung API search WMS request cơ bản và các API header/line tham chiếu trước đó.

### Mode nhập kho

- `WmsRequestHeader` có trường `mode` dạng text.
- Giá trị chuẩn lưu/trả về:
  - `DIRECT`: nhập trực tiếp.
  - `PO`: nhập theo PO.
- FE có thể gửi alias:
  - `1` hoặc `"1"` → `DIRECT`.
  - `2` hoặc `"2"` → `PO`.
- API available inbound không giới hạn theo mode nếu không truyền bộ lọc; mode chỉ là điều kiện tìm kiếm.
- Migration đã bổ sung cột `mode`, dữ liệu cũ của `REQ-GR` mặc định `DIRECT` và constraint chỉ nhận `DIRECT/PO`.

### Validate nhập kho/cất hàng

- Đã bổ sung validate đầy đủ warehouse/site/location.
- Cho phép yêu cầu nhập trực tiếp không qua PO vẫn chỉ định tới cấp location.
- Đã xử lý cấu hình tự động tạo put-away theo `AUTO_CREATE`/`MANUAL`.

## 2. Workflow config cần duy trì

Các DTO detail/header phải có:

```java
@Builder.Default
private Map<String, Object> workflowConfig = new HashMap<>();

public void buildConfigWorkflow() {
    if (workflowConfig == null) {
        workflowConfig = new HashMap<>();
    }
    workflowConfig.put("refApp", ApplicationConstants.Application.scm_inv_service.getValue());
    workflowConfig.put("refEntity", "...");
    workflowConfig.put("refType", "...");
    workflowConfig.put("refId", getId());
}
```

Quy ước:

- `WmsRequestHeaderDTO`:
  - `refEntity = "wms_request_header"`.
  - `refType = header.type` (`REQ-GR`, `REQ-GI`, `REQ-TRN`, `REQ-ADJ`).
- `WmsTaskDTO`:
  - `refEntity = "wms_task"`.
  - `refType = task.taskType` (`PUT_AWAY`, `PICKING`, `TRANSFER`).
- Khi map dữ liệu detail/header trả về API phải gọi `buildConfigWorkflow()` trước khi response.

## 3. Việc còn phải hoàn thiện ngày mai

### WMS Request Header

- Đối chiếu và bổ sung đủ bộ API theo `InvHeaderService`:
  - Search.
  - Search with task.
  - Count task.
  - Export Excel.
- Đổi bộ lọc mode sang hỗ trợ nhiều lựa chọn (`DIRECT/PO` hoặc `1/2`) trong DTO, service và repository query.

### WMS Task Header

- Bổ sung đủ:
  - Search.
  - Search with task/detail liên quan.
  - Count task.
  - Export Excel.
- Bảo đảm Swagger có đầy đủ query/path/body parameters.

### Kiểm tra cuối

- Compile SDK và service.
- Chạy test nếu module có test source.
- Chạy `git diff --check`.
- Kiểm tra mapping detail đã có `workflowConfig`.
- Kiểm tra export dùng đúng cơ chế export hiện có của `InvHeaderService`.

## 4. Lưu ý nghiệp vụ

- `searchAvailableInboundRequests` không được loại bỏ phiếu chỉ vì mode; khi không truyền mode phải trả cả DIRECT và PO.
- Mode chỉ phục vụ lọc hiển thị.
- Dòng hàng đã dùng hết không được trả về trong danh sách khả dụng.
- Không thay đổi mode canonical trong database thành số; database và response dùng text `DIRECT/PO`.
