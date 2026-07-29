# Kiến trúc service WMS

> Cập nhật: 2026-07-29. Tài liệu này mô tả ranh giới code hiện tại; controller chỉ gọi facade, còn nghiệp vụ được đặt trong service chuyên trách.

## 1. Nguyên tắc

- `WmsRequestService` và `WmsTaskService` là facade tương thích API, không phải nơi bổ sung thuật toán nghiệp vụ mới.
- Command ghi dữ liệu, workflow chuyển trạng thái, query đọc/mapping DTO và execution ghi ledger được tách riêng.
- Nghiệp vụ theo hướng hàng hóa nằm trong package `inbound`, `outbound`, `transfer`.
- Không gọi ngược từ service chuyên trách về facade để tránh vòng phụ thuộc.

## 2. Request planning

| Package/class | Trách nhiệm |
|---|---|
| `request.service.WmsRequestService` | Facade cho controller và tương thích API cũ |
| `request.service.command.WmsRequestCommandService` | Command độc lập của request, gồm xóa draft có lock/transaction |
| `request.service.workflow.WmsRequestWorkflowService` | `start`, `cancel`, callback `finish`, `approve`, `reject`, `close`; approve REQ-GI kích hoạt auto Picking sau commit |
| `request.service.query.WmsRequestQueryService` | Search, count và export request |
| `request.service.inbound.*` | Validation, tiến độ và execution REQ-GR |
| `request.service.outbound.*` | Allocation, auto Picking, lifecycle, amendment, variance và availability outbound |
| `request.service.outbound.query.WmsPickingSourceQueryService` | Nguồn `available-picking/**`, loại header/line đã dùng hết và dựng `locationOptions` đúng request |
| `request.service.transfer.*` | Thực thi request điều chuyển |

UI gửi duyệt bằng `start-request`; workflow callback phê duyệt bằng `finish-request`. Luồng chuẩn không yêu cầu endpoint `execute` ở request.

## 3. Warehouse task

| Package/class | Trách nhiệm |
|---|---|
| `operation.service.WmsTaskService` | Facade cho controller và các integration hiện hữu |
| `operation.service.command.WmsTaskCommandService` | Command độc lập của task, hiện gồm assign có lock/transaction |
| `operation.service.workflow.WmsTaskWorkflowService` | Chuyển trạng thái workflow task |
| `operation.service.query.WmsTaskQueryService` | Search/count/export/detail và mapping DTO |
| `operation.service.execution.WmsTaskExecutionService` | Validate và ghi nhận execution/idempotency; cập nhật tồn vị trí và fulfillment |
| `operation.service.inbound.WmsPutAwayTaskService` | Put-away và lot/location đích |
| `operation.service.outbound.WmsPickingTaskService` | Lập Picking từ đúng REQ-GI/allocation/location đã chọn |
| `operation.service.outbound.*Movement/Fulfillment*` | Di chuyển vật lý và đồng bộ tiến độ outbound |
| `operation.service.transfer.WmsTransferTaskService` | Vòng đời task điều chuyển |

## 4. Quy tắc mở rộng

1. API mới vẫn được expose qua facade/controller nếu cần tương thích.
2. Thuật toán mới phải đặt vào command/workflow/query hoặc package nghiệp vụ tương ứng.
3. Query không ghi dữ liệu; workflow không tự dựng DTO chi tiết; execution không tự chọn nguồn khác request/task line.
4. Mọi command ảnh hưởng cùng nguồn phải dùng Redis business lock và transaction hiện hành.
5. Sau thay đổi phải chạy `:service:compileTestJava`, `:service:test` và cập nhật tài liệu WMS trong cùng commit.
