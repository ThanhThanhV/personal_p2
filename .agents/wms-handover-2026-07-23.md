# WMS handover - 2026-07-23

## Mục đích

Tài liệu này là điểm tiếp tục công việc WMS cho phiên sau. Khi tiếp tục, đọc file này trước rồi kiểm tra lại git diff và trạng thái compile vì worktree còn nhiều thay đổi chưa commit.

## Kiến trúc nghiệp vụ đã thống nhất

Kho được chia thành ba layer, cấu hình độc lập theo từng công ty:

1. Layer 1 - nghiệp vụ kho lõi: nhập, xuất, điều chỉnh, kiểm kê và điều chuyển; cập nhật ItemWarehouse, lot, giá vốn và hạch toán.
2. Layer 2 - vận hành WMS: cất hàng, giữ hàng, lấy hàng, điều chuyển nội bộ và tồn chi tiết ItemLocation.
3. Layer 3 - yêu cầu/lập kế hoạch: yêu cầu nhập, xuất, điều chuyển và kiểm kê.

Một công ty có thể dùng chỉ Layer 1, Layer 1+2, Layer 1+3 hoặc cả ba layer. WMS không được thay đổi hành vi Layer 1 khi cấu hình tương ứng tắt.

## Quy tắc mô hình dữ liệu

- Header chỉ chứa thông tin chung.
- Item/site/warehouse/location/lot và tham chiếu nguồn nằm ở line.
- Tham chiếu N:N ở line bằng refType, refHeaderCode và refId.
- Dùng refId thống nhất, không dùng refLineId.
- Đã bỏ refCode khỏi model/DTO WMS. Không xóa nhầm refCode của Layer 1.
- Task line dùng tên WmsTaskLine.

## Luồng yêu cầu nhập kho

1. Yêu cầu nhập có thể tham chiếu nhiều giao dịch PO hoặc nhập tay.
2. WmsRequestLine giữ refType, refHeaderCode và refId.
3. Khi gửi workflow, InboundRequestWorkflowHandler ghi PO ref usage theo batch.
4. Approve/reject/close dispatch qua workflow handler.
5. Loại không có xử lý riêng dùng BaseWmsRequestWorkflowHandler.
6. GR pipeline cập nhật số lượng thực hiện lũy kế về request line.

## Luồng cất hàng

1. Sau khi GR duyệt, Layer 2 có thể sinh task PUT_AWAY.
2. Một task có thể chọn giao dịch từ nhiều phiếu nhập.
3. Task line tham chiếu InvTransaction nguồn bằng refId.
4. Vị trí GR có thể là nguồn; người dùng có thể chọn hoặc đổi vị trí đích khi execute.
5. Không truyền actualLocationCode thì giữ vị trí đích đã phân bổ.
6. Vị trí phải đúng company, warehouse, là leaf, không vượt maxLocationType và site phải bật quản lý vị trí.

## Quy tắc hiệu năng bắt buộc

- Không gọi DB/repository/service/cache/API trong for, forEach hoặc callback stream.map.
- Thu thập IDs/codes trước.
- Gọi batch API/repository một lần.
- Dùng stream collect toMap/groupingBy để dựng map.
- Vòng lặp chỉ lookup map và tính toán.
- Cuối luồng dùng saveAll hoặc custom batch repository.

## Những phần đã sửa

### Header, line và tham chiếu

- Loại item/site/warehouse/reference khỏi WmsTask header.
- Loại refType/refCode khỏi WmsRequestHeader.
- Loại refCode khỏi WMS line/DTO.
- Chuẩn hóa refId.
- Loại factory WMS cũ theo yêu cầu.

### Repository và locking

- Bỏ pessimistic DB lock ở các repository đã rà.
- Thêm Redis key builder cho task, request, source line và item location.
- executeTask dùng Redis multi-lock và TransactionTemplate để commit trước khi unlock.
- Khóa source line theo refType/refId lúc execute.

### Batch và N+1

- Hai Abstract process-save handler preload batch.
- PutAway handler tải source transaction, task liên quan, item/location/lot theo batch.
- searchTasks bỏ N+1 task line và item/location/lot.
- searchRequests bỏ N+1 category.
- Inbound workflow chỉ tải request lines một lần mỗi transition.
- WmsEnrichmentService sử dụng API map/batch ngoài vòng lặp.

### Workflow fallback

- Có BaseWmsRequestWorkflowHandler và BaseWmsTaskWorkflowHandler.
- Base là concrete Spring component, ưu tiên thấp nhất.
- Handler đặc thù dùng Order(100), được chọn trước Base.
- Loại nghiệp vụ mới không cần class riêng nếu chỉ dùng logic Base.

### Kiểm soát phân bổ put-away

- PutAwayTaskProcessSaveHandler.preProcess cộng tổng theo refId.
- Tính mọi task chưa rejected/cancelled và loại chính task hiện tại.
- Chặn tổng phân bổ cộng lần hiện tại vượt quantity của InvTransaction nguồn.
- WmsTaskService.startRequest đã kiểm tra planned quantity trước khi gửi workflow.
- Execute kiểm tra lại và serialize bằng Redis source-line lock.

### Dọn dependency

- Đã xóa một số repo/service inject không dùng trong WmsTaskService, WmsRequestService và PutAwayTaskProcessSaveHandler.
- Cần tiếp tục rà toàn package WMS.

## ItemLocationCalculationProcessor

Đã làm:

- Sửa comment UTF-8.
- processLocationStock preload ItemLocation theo batch.
- Vòng lặp chỉ thao tác map.
- Ghi tồn và history bằng saveAll.
- processTaskLocationStock preload master data và tồn theo batch.
- Preload location đã gồm cả fromLocationId và toLocationId.

Chưa hoàn tất:

- processTaskLocationStock vẫn chủ yếu cộng tồn đích.
- Phải DECREASE nguồn và INCREASE đích trong cùng transaction.
- Nguồn bằng đích thì không tăng tồn.
- Kiểm tra tồn nguồn đủ và ghi hai history.
- Khóa Redis theo company/site/warehouse/location/item/lot đến sau commit.
- Thêm unique constraint DB chống duplicate ItemLocation, xử lý lotId null.
- Xác minh không cập nhật ItemLocation hai lần giữa processor và phiếu TRN put-away.

## Việc ưu tiên phiên sau

1. Hoàn thiện chuyển tồn hai vế trong ItemLocationCalculationProcessor.
2. Thêm item-location Redis locks vào executeTask.
3. Thêm unique constraint/migration chống duplicate ItemLocation.
4. Bọc validation lúc submit bằng source-line Redis multi-lock.
5. Kiểm tra lại approve callback dưới lock.
6. Hoàn thiện sourceQuantity, allocatedQuantity, executedQuantity, remainingQuantity và fullyUsed.
7. Không trả task completed cũ khi nguồn vẫn còn remaining.
8. Validation create/update task cho site/location/warehouse/reference.
9. Rà unused injection toàn WMS.
10. Rà lại toàn bộ loop và stream callback.
11. Thêm test concurrency, partial put-away, đổi vị trí, source=target, lot null, retry và duplicate callback.

## Trạng thái kiểm chứng

Lệnh compile: .\gradlew.bat :service:compileJava

Kết quả gần nhất: BUILD SUCCESSFUL.

Compile thành công sau khi sửa comment UTF-8 và thêm validation planned allocation ở WmsTaskService.startRequest. Chưa có test concurrency/integration đầy đủ.

## Cách bắt đầu phiên sau

1. Đọc file này.
2. Chạy git status --short.
3. Xem git diff cho WMS và ItemLocationCalculationProcessor.
4. Compile xác nhận worktree.
5. Tiếp tục từ mục ItemLocationCalculationProcessor chưa hoàn tất.

