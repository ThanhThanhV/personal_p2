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

- Bỏ pessimistic DB lock không cần thiết ở các repository đã rà; riêng pipeline GR dùng
  pessimistic lock theo thứ tự ổn định trên request header/line để serialize cập nhật executedQuantity.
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
- processTaskLocationStock đã DECREASE nguồn và INCREASE đích trong cùng transaction.
- Nguồn bằng đích không tạo biến động hoặc history.
- Kiểm tra tồn nguồn đủ và ghi đủ hai history DECREASE/INCREASE.
- GR khi bật Layer 2 ghi tồn ban đầu vào vị trí nhận trước khi sinh task put-away.
- executeTask khóa Redis cho vị trí nguồn, đích kế hoạch và vị trí quét thực tế đến sau commit.
- Submit task và approve/reject callback đã được bọc task/source-line Redis multi-lock.
- Đã thêm `.agents/migration_add_item_location_unique.sql`; unique index dùng COALESCE(lot_id, 0) và dừng an toàn nếu dữ liệu cũ đang trùng.
- Đã xác minh phiếu TRN put-away không gọi ItemLocationCalculationProcessor lần hai.
- BusinessException hard-code text trong package WMS đã chuyển sang ApplicationConstants.ValidationCode và message bundle.
  Các key mới tuân theo `{entity}.validate.{rule}.{field}` (entity snake_case), ví dụ
  `wms_task.validate.not_blank.header`, `wms_request.validate.exists.code`,
  `item_location.validate.not_enough.on_hand`.
- RedisLockService giữ nguyên BusinessException phát sinh trong transaction; không còn đổi lỗi nghiệp vụ thành text MultiLock FAILED.
- updateTask dùng cùng task Redis lock với submit để tránh chạy đua khi validation source allocation.
- GRPipelineExecutor đã được nối vào cả GR thường và GR sync trước explicit JDBC commit của Layer 1;
  validation planning chạy trước khi ghi tồn, executedQuantity/state được flush trong transaction.
- ValidateRequestStep chỉ chấp nhận line thuộc REQ-GR có workflow status APPROVED và state IN_PROGRESS;
  khóa toàn bộ line của header để tránh lost update và bỏ sót auto-complete khi có GR đồng thời.
- Workflow status của request vẫn chỉ dùng 1..5. Đã thêm cột `state` riêng trên WmsRequestHeader/DTO với NEW, IN_PROGRESS, COMPLETED, CANCELLED.
- UpdatePlanningStep cập nhật theo batch và chuyển `state` của REQ-GR sang COMPLETED khi mọi line executedQuantity >= reqQuantity.
- Create/update WMS task validate warehouse, site và mọi from/to location được truyền trước khi lưu line.
- Update task yêu cầu header hợp lệ và từ chối line ID không thuộc task hiện tại, tránh NPE/ghi đè ID ngoài phạm vi.
- Migration unique item_location dùng đúng COALESCE(lot_id, 0), có cả script vận hành trong `.agents` và migration chuẩn Flyway `V20260723_01__add_item_location_unique_index.sql` (Flyway hiện vẫn disabled theo profile).
- Đã sửa cú pháp RAISE EXCEPTION trong cả migration Flyway và script vận hành.
- Migration `V20260723_02__add_wms_request_state.sql` thêm state riêng; không bổ sung status ngoài workflow 1..5.

Chưa hoàn tất:

- Cần chạy migration unique index trên từng môi trường sau khi kiểm tra/reconcile dữ liệu duplicate cũ.
- Cần bổ sung test concurrency/integration cho toàn transaction GR -> put-away.

## Việc ưu tiên phiên sau

1. Hoàn thiện sourceQuantity, allocatedQuantity, executedQuantity, remainingQuantity và fullyUsed.
2. Không trả task completed cũ khi nguồn vẫn còn remaining.
3. Hoàn thiện validation reference/item/lot của create/update task (warehouse/site/location đã hoàn tất).
4. Rà unused injection toàn WMS.
5. Rà lại toàn bộ loop và stream callback.
6. Thêm test concurrency, partial put-away, auto-complete REQ-GR, đổi vị trí, source=target, lot null, retry và duplicate callback.
7. Chạy/review migration unique item_location trên dữ liệu thật trước deploy.

## Trạng thái kiểm chứng

Lệnh compile: .\gradlew.bat :service:compileJava

Kết quả gần nhất: BUILD SUCCESSFUL với `:sdk:compileJava :service:compileJava`.

Compile thành công sau khi hoàn thiện chuyển tồn hai vế, item-location/source locks và chuẩn hóa message WMS. Chưa có test concurrency/integration đầy đủ.

## Bổ sung hoàn thiện inbound theo từng phiếu GR

- Bổ sung `InvHeader.requestSourceType` dạng enum mở rộng, hiện hỗ trợ:
  - `DIRECT`: GR độc lập, không phụ thuộc REQ-GR.
  - `WMS_REQUEST`: mọi dòng GR bắt buộc tham chiếu REQ-GR.
- Không bổ sung workflow status; migration chỉ thêm trường nguồn trên `inv_header`.
- Migration chuẩn: `V20260723_03__add_inv_header_request_source_type.sql`, dữ liệu cũ mặc định `DIRECT`.
- `InvHeaderDTO`, entity, JPQL constructor projection và native search projection đã trả/lưu trường mới.
- Khi gửi duyệt GR, `InvHeaderService.startRequest` chạy `ValidateRequestStep` để báo lỗi sớm.
- Khi phê duyệt, GR pipeline kiểm tra lại dưới lock trước khi cộng `executedQuantity`.
- Validation GR theo REQ-GR đã kiểm tra:
  - refId/refHeaderCode bắt buộc và thuộc cùng request header;
  - request type REQ-GR, workflow APPROVED, state IN_PROGRESS;
  - item bắt buộc khớp;
  - site/warehouse/location/lot khớp khi request có hoạch định;
  - unit khớp;
  - tổng incoming không vượt `reqQuantity - executedQuantity`.
- PUT_AWAY chỉ tham chiếu trực tiếp `InvTransaction` của GR, không tham chiếu trực tiếp REQ-GR.
- API sinh PUT_AWAY thủ công chặn nguồn không phải GR hoặc GR chưa APPROVED; luồng tự sinh trong approval dùng entry point riêng.
- Task PUT_AWAY tạo qua API chung cũng được kiểm tra batch khi submit/execute: refType phải là GR, refHeaderCode và item/site/warehouse/lot/fromLocation phải khớp InvTransaction cùng InvHeader GR đã duyệt.
- executeTask đã hỗ trợ partial:
  - actualQuantity phải lớn hơn 0 và không vượt remaining;
  - chặn taskLine trùng trong một request;
  - cộng dồn executedQuantity;
  - line/task chỉ COMPLETED khi đủ;
  - post-process chỉ nhận delta;
  - bắt buộc nguồn/đích PUT_AWAY và chặn nguồn bằng đích;
  - mỗi lần partial sinh một mã TRN duy nhất.
- Loại các `ValidationCode.data_not_found` còn lại trong package WMS; message mới tuân theo `{entity}.validate.{rule}.{field}`.
- Kiểm chứng cuối: `:sdk:compileJava :service:compileJava` BUILD SUCCESSFUL.
- `:service:test` hiện báo `NO-SOURCE`; vẫn cần bổ sung test integration/concurrency trước deploy.

## Cách bắt đầu phiên sau

1. Đọc file này.
2. Chạy git status --short.
3. Xem git diff cho WMS và ItemLocationCalculationProcessor.
4. Compile xác nhận worktree.
5. Tiếp tục từ mục ItemLocationCalculationProcessor chưa hoàn tất.

