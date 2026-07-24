# ĐẶC TẢ NGHIỆP VỤ VÀ TRIỂN KHAI WMS OUTBOUND ĐẦY ĐỦ

> Phạm vi: Yêu cầu xuất kho (`REQ-GI`), giữ tồn, phiếu xuất kho (`GI`), phân bổ lô, lấy hàng (`PICKING`) và ghi nhận xuất kho thực tế.
>
> Ngày cập nhật triển khai: 24/07/2026.
>
> **Phiên bản:** 1.1 - Phase 1–4 implementation specification
> **Tài liệu cha:** `wms_master_specification.md`
> **Mục tiêu:** đặc tả đủ nghiệp vụ, dữ liệu, API, state machine, transaction, locking, lỗi và kiểm thử để phiên làm việc tiếp theo có thể bắt đầu code ngay; đồng thời bảo đảm luồng GI trực tiếp hiện tại không bị thay đổi.
>
> Hướng dẫn payload/API thực tế: `wms_outbound_api_guide.md`. Checklist đóng gói:
> `wms_phase1_4_handover.md`.

## 1. Kết luận kiến trúc

1. Dùng chung bảng `item_warehouse_allocation` làm nguồn sự thật duy nhất về lượng tồn đã giữ.
2. Bổ sung allocation loại `REQ_GI` cho yêu cầu xuất kho.
3. `REQ-GI` giữ tổng số lượng theo item/site/warehouse/location, không bắt buộc chọn lô ngay.
4. Khi lưu GI từ `REQ-GI`, vẫn dùng toàn bộ pipeline hiện tại trong `com.xdp.inv.handler.transaction.gi` để tạo `InvTransaction`, `LotTransaction`, giá vốn và dữ liệu kế toán nháp.
5. GI nguồn `WMS_REQUEST` không giữ kho lần hai khi `startRequest`.
6. Khi GI gửi duyệt, hệ thống phải claim/chuyển quyền giữ từ allocation của `REQ-GI` sang GI, nhưng tổng `allocatedGi` không thay đổi.
7. Khi approve/post GI, hệ thống trừ `LotMaster`, `ItemWarehouse.onHand`, giảm `allocatedGi`, consume allocation và cập nhật số lượng thực hiện của `REQ-GI` trong cùng transaction.
8. Picking là bước xác nhận vật lý lot/location/số lượng thực lấy trước khi GI được approve/post; picking không làm giảm tổng `onHand`.
9. Không cho sửa trực tiếp các chiều tồn và số lượng của `REQ-GI` đã approved. Mọi thay đổi phải qua hủy/phê duyệt lại hoặc amendment.
10. Mặc định không cho xuất vượt yêu cầu. Nếu bật policy xuất vượt thì phần vượt phải được phê duyệt và giữ bổ sung.

## 2. Hiện trạng code đã xác nhận

### 2.1. WMS request

- `WmsRequestHeader` hỗ trợ `REQ-GR`, `REQ-GI`, `REQ-TRN`, `REQ-ADJ`.
- `WmsRequestLine` đã có:
  - `reqQuantity`;
  - `executedQuantity`;
  - item/site/warehouse/location/lot;
  - `refType`, `refHeaderCode`, `refId`.
- Workflow request hiện dùng:
  - document `status`: NEW/PENDING/APPROVED/REJECTED/CANCELLED;
  - business `state`: NEW/IN_PROGRESS/COMPLETED/CANCELLED.
- Base workflow hiện approve request bằng cách đổi `status = APPROVED` và `state = IN_PROGRESS`.
- Chưa có handler chuyên biệt cho outbound request; request ngoài inbound đang rơi vào base handler.

### 2.2. Allocation hiện tại

`ItemWarehouseAllocation` hiện có các chiều và số lượng cần thiết:

- `itemWarehouseId`, `itemId`, `siteId`, `warehouseId`, `locationId`;
- `type`, `headerId`, `transactionId`, `refId`;
- `reservedQuantity`, `executedQuantity`, `remainingQuantity`;
- `state`.

Các loại hiện có: `SO`, `DO`, `GI`.

Semantics trạng thái hiện tại trong `ItemWarehouseAllocationService.updateAllocationState()`:

- `HOLD`: chưa sử dụng (`executed = 0`, `remaining > 0`);
- `CONFIRMED`: sử dụng một phần (`executed > 0`, `remaining > 0`);
- `RELEASED`: đã sử dụng hết (`remaining = 0`);
- `CANCELLED`: hủy và không còn hiệu lực.

`ItemWarehouse` hiện có:

```text
onHand
allocated
allocatedSo
allocatedGi
available = onHand - allocatedSo - allocatedGi
```

Allocation `REQ_GI` sẽ dùng chung bucket `allocatedGi`; chưa cần thêm cột `allocatedReqGi`.

### 2.3. Luồng GI trực tiếp hiện tại

Luồng đã xác nhận:

```text
Lưu GI
  -> BaseGITransactionHandler/BaseGITransactionBusiness
  -> lưu InvTransaction
  -> sinh và lưu LotTransaction

InvHeaderService.startRequest()
  -> ItemWarehouseAllocationService.processGI()
  -> kiểm tra ItemWarehouse.available
  -> tạo allocation type GI
  -> tăng allocatedGi

InvHeaderService.finishRequest(APPROVED)
  -> CalculationHandlerFactory
  -> GICalculationHandler
  -> đọc InvTransaction + LotTransaction + GI allocation
  -> trừ LotMaster
  -> trừ ItemWarehouse.onHand
  -> giảm allocatedGi/consume allocation
  -> ghi history và cost
```

Luồng này phải được giữ nguyên khi `requestSourceType = DIRECT`.

### 2.4. Picking hiện tại

- Đã có enum `WmsTaskType.PICKING`.
- `WmsTaskService.generatePickingTask()` tạo task và line từ cả GI `DIRECT` và `WMS_REQUEST`.
- `WmsTaskLine` đã có `fromLocationId`, `toLocationId`, `lotId`, `quantity`, `executedQuantity`, `refId`.
- `PickingTaskWorkflowHandler` và `PickingTaskProcessSaveHandler` đã triển khai workflow/thực thi picking.
- Hỗ trợ partial execution, idempotency, actual lot/location, `CONFIRM_ONLY` và `MOVE_TO_STAGING`.
- Picking đồng bộ `LotTransaction`, gate GI, dispatch/put-back và audit serial/HU.
- Redis multi-lock khóa theo task, GI transaction và tồn vị trí; DB unique index bảo vệ
  idempotency/serial/HU mà không sử dụng pessimistic JPA lock.

## 3. Thuật ngữ và nguồn sự thật

### 3.1. Request quantity

`WmsRequestLine.reqQuantity` là số lượng được yêu cầu/phê duyệt ở lớp kế hoạch.

### 3.2. Reserved quantity

`ItemWarehouseAllocation.reservedQuantity` của allocation `REQ_GI` là lượng tồn đã giữ khi request gửi duyệt.

### 3.3. Claimed quantity

Là số lượng từ allocation request đã được một GI nhận quyền sử dụng nhưng GI chưa post.

Claim không làm tăng tổng `allocatedGi`, vì tồn đã được request giữ trước đó.

### 3.4. Picked quantity

Là số lượng vật lý nhân viên kho đã lấy từ lot/location. Picking chưa làm giảm tổng `onHand`.

### 3.5. Issued/executed quantity

Là số lượng GI đã approve/post và thực sự trừ tồn.

`WmsRequestLine.executedQuantity` chỉ tăng khi GI post thành công, không tăng khi mới claim hoặc pick.

## 4. Mô hình dữ liệu đề xuất

### 4.1. Mở rộng allocation type

Thêm:

```java
REQ_GI("REQ_GI")
```

Quy ước allocation cha của request:

```text
type          = REQ_GI
headerId      = wms_request_header.id
transactionId = wms_request_line.id
refId         = null
```

Allocation request giữ vào `ItemWarehouse.allocatedGi`.

### 4.2. Allocation con của GI

Khi GI claim request:

```text
type          = GI
headerId      = inv_header.id
transactionId = inv_transaction.id
refId         = request allocation id
reserved      = claimed quantity
remaining     = claimed quantity
executed      = 0
state         = HOLD
```

Khi tạo allocation con này không được cộng `allocatedGi` lần nữa.

Allocation con giúp `GICalculationHandler` hiện tại tiếp tục tìm allocation theo `InvTransaction.id` và consume khi post.

### 4.3. Bảng fulfillment/link mới

Nên thêm bảng `wms_request_fulfillment` để biểu diễn quan hệ nhiều-nhiều và theo dõi lifecycle:

```text
id
company_id
request_header_id
request_line_id
request_allocation_id
inv_header_id
inv_transaction_id
gi_allocation_id
claimed_quantity
picked_quantity
issued_quantity
variance_quantity
variance_reason
state
version
status
create/update audit fields
```

State đề xuất:

```text
CLAIMED
PICKING
PICKED
ISSUED
CANCELLED
RELEASED
```

Bảng này không phải bảng giữ tồn. Nó chỉ liên kết request, allocation, GI và picking.

Không nên chỉ dựa vào `InvTransaction.refId`, vì sau này có thể có:

- một request line được thực hiện bởi nhiều GI;
- một GI line lấy từ nhiều request allocation/location;
- partial issue;
- cancel và hoàn claim;
- split/merge line.

### 4.4. Constraint/index bắt buộc

Đề xuất:

```text
index fulfillment(request_line_id, state)
index fulfillment(inv_transaction_id, state)
index fulfillment(request_allocation_id, state)
index allocation(company_id, type, header_id, transaction_id, state)
unique active GI allocation per fulfillment/inv transaction/request allocation
check quantity >= 0
```

Mọi claim/consume/release phải lock allocation hoặc dùng optimistic version để chống hai GI cùng lấy một phần giữ.

## 5. Workflow chi tiết

## 5.1. Tạo và lưu REQ-GI

Request line có thể chỉ nhập tổng:

```text
Item A, Site S1, Warehouse W1, Quantity 100
```

Không bắt buộc biết 100 nằm trong lot nào.

Validate khi lưu:

- request type phải là `REQ-GI`;
- item phải quản lý tồn;
- site/warehouse phải hợp lệ;
- location nếu có phải thuộc warehouse và là location hợp lệ;
- quantity > 0;
- unit phải quy đổi được về base unit;
- không cho client ghi trực tiếp `executedQuantity`.

## 5.2. Gửi duyệt REQ-GI

Đây là thời điểm giữ tồn.

Trong cùng transaction:

1. Lock các dòng `ItemWarehouse` liên quan theo thứ tự khóa ổn định.
2. Quy đổi quantity về base unit.
3. Kiểm tra `available >= required`.
4. Tạo allocation `REQ_GI` cho từng stock dimension cần giữ.
5. Tăng `ItemWarehouse.allocatedGi`.
6. Tính lại `allocated` và `available`.
7. Start workflow và đổi request sang PENDING.

Yêu cầu idempotency:

- gửi lại cùng request không được tạo allocation trùng;
- unique/index phải hỗ trợ phát hiện allocation active đã tồn tại.

Nếu bất kỳ line nào không đủ tồn, rollback toàn bộ request.

## 5.3. Approve REQ-GI

Approve request chỉ:

```text
status = APPROVED
state  = IN_PROGRESS
```

Không giữ lại lần nữa, không trừ `onHand`, không tạo `LotTransaction`.

Allocation `REQ_GI` tiếp tục ở trạng thái active.

## 5.4. Reject/cancel REQ-GI trước approve

Release toàn bộ allocation request chưa claim:

- giảm `allocatedGi` theo `remainingQuantity`;
- tính lại `available`;
- state allocation = CANCELLED;
- request state = CANCELLED.

## 5.5. Sửa REQ-GI đã approved

Không cho sửa trực tiếp:

- item;
- site;
- warehouse;
- location;
- lot;
- unit;
- reqQuantity.

Hai hướng hợp lệ:

1. Hủy request khi chưa có claim/issue, release allocation rồi sửa/gửi lại.
2. Tạo amendment/version.

Delta amendment:

- tăng quantity: kiểm tra available và reserve bổ sung;
- giảm quantity: chỉ release phần chưa claim/pick/issue;
- không được giảm thấp hơn claimed hoặc issued quantity.

## 5.6. Tìm và chọn REQ-GI khi tạo GI

Chỉ hiển thị request:

- type = `REQ-GI`;
- status = APPROVED;
- state = IN_PROGRESS;
- còn allocation request có `remainingQuantity > 0`;
- cùng company và thỏa điều kiện site/warehouse cần thiết.

Available-to-claim của line:

```text
request allocation remaining
- active fulfillment claimed nhưng chưa chuyển/đã bị lỗi nếu có
```

API phải trả cả:

- requested quantity;
- claimed quantity;
- issued quantity;
- remaining-to-claim;
- item/site/warehouse/location/unit;
- request line ID và allocation ID.

## 5.7. Lưu GI nguồn WMS_REQUEST

Header:

```text
transaction       = GI
requestSourceType = WMS_REQUEST
```

GI line phải giữ tham chiếu request line/fulfillment; không chỉ lưu request code trên header.

Khi lưu vẫn chạy pipeline `com.xdp.inv.handler.transaction.gi` hiện tại để:

- validate item/warehouse/location/unit;
- tạo/cập nhật `InvTransaction`;
- sinh `LotTransaction`;
- tính giá vốn nháp;
- sinh dữ liệu accounting nháp.

Trước khi gọi pipeline chung cần validate:

- request đã approved;
- request line còn khả dụng;
- item/site/warehouse/unit của GI khớp request;
- quantity GI không vượt remaining-to-claim theo policy;
- request/fulfillment thuộc đúng company.

### Quy tắc sinh LotTransaction

Request có thể là tổng 100, GI phải biểu diễn lot thực tế, ví dụ:

```text
Lot A01 = 30
Lot A02 = 50
Lot A03 = 20
```

Đối với item có pricing method `LOT`:

- current code yêu cầu client/picking truyền `lotMasterDTOs`;
- tổng quantity các lot phải bằng GI line quantity;
- không tự động chọn lot nếu thiếu input.

Đối với item không có pricing method `LOT`:

- current code có thể nạp các lot `available > 0`;
- sắp xếp theo comparator/pricing method/expired date;
- tự split qua nhiều lot và tạo nhiều `LotTransaction`.

Lưu GI chỉ lưu planning transaction/lot transaction; không được persist giảm `LotMaster.available` hoặc `ItemWarehouse.onHand` tại bước này.

## 5.8. Gửi duyệt GI (`startRequest`)

Rẽ nhánh bắt buộc:

```java
if (transaction == GI) {
    if (requestSourceType == DIRECT) {
        processGI(context, invHeader);              // giữ nguyên hiện tại
    } else if (requestSourceType == WMS_REQUEST) {
        claimRequestAllocations(context, invHeader); // không giữ lần hai
    }
}
```

`claimRequestAllocations` phải:

1. Load GI transaction + fulfillment/reference.
2. Lock allocation request.
3. Revalidate request APPROVED/IN_PROGRESS.
4. Revalidate item/site/warehouse/location/unit.
5. Kiểm tra claim <= request allocation remaining.
6. Giảm remaining/tăng executed của allocation cha theo semantics downstream delegation hiện tại.
7. Tạo allocation con GI có `refId = requestAllocationId`.
8. Ghi fulfillment state = CLAIMED.
9. Không tăng `ItemWarehouse.allocatedGi`.
10. Start workflow và đổi GI sang PENDING.

Nếu start workflow lỗi thì rollback claim và allocation con.

## 5.9. Picking

### Thời điểm tạo

Với GI nguồn `WMS_REQUEST`, tạo picking task sau khi GI đã claim thành công và trước approve/post.

Có thể cấu hình:

```text
AUTO_CREATE
MANUAL
```

### Handler thực thi

```text
PickingTaskWorkflowHandler
PickingTaskProcessSaveHandler
```

### Validate picking

- task type phải là PICKING;
- GI nguồn tồn tại và đang ở trạng thái cho phép picking;
- line thuộc đúng GI transaction/fulfillment;
- actual quantity > 0;
- cumulative picked <= claimed/planned quantity;
- actual location thuộc đúng warehouse, là leaf và có tồn;
- actual lot thuộc đúng item/site/warehouse/location;
- lot còn đủ số lượng vật lý;
- không cho cùng execution line bị ghi hai lần;
- dùng delta execution, không dùng cumulative để tạo movement.

### Tác động tồn kho

Picking không giảm tổng `onHand`.

Nếu có staging/outbound location:

```text
storage location onHand -= picked
staging location onHand += picked
warehouse total onHand không đổi
```

Allocation vẫn active nhưng được rebind/track theo lot/location đã pick nếu cần hard allocation.

Nếu chưa triển khai staging, picking chỉ xác nhận lot/location và cập nhật `LotTransaction` dự kiến thành thực tế.

### Đồng bộ LotTransaction sau picking

Sau mỗi execution:

- update `pickedQuantity` của fulfillment;
- update/split/replace `LotTransaction` theo actual lot/location;
- tổng LotTransaction của GI line phải bằng picked quantity trước khi post;
- mọi thay đổi phải là controlled service, không cho sửa tùy ý GI pending.

## 5.10. Approve/post GI

Preconditions cho `WMS_REQUEST`:

- GI đang PENDING;
- request/fulfillment/allocation còn hợp lệ;
- nếu bật WMS logistics và yêu cầu picking: picking phải completed;
- tổng GI quantity = tổng LotTransaction quantity;
- tổng posted <= claimed quantity, trừ khi policy variance được duyệt;
- lot/location hiện tại còn đủ tồn;
- kỳ kế toán đang mở.

Trong cùng DB transaction:

1. Lock allocation con GI, allocation request và các stock rows liên quan.
2. `GICalculationHandler` trừ từng `LotMaster` theo `LotTransaction`.
3. Trừ `ItemWarehouse.onHand`.
4. Giảm `ItemWarehouse.allocatedGi` theo số issued.
5. Consume allocation con GI.
6. Cập nhật fulfillment `issuedQuantity`, state = ISSUED.
7. Tăng `WmsRequestLine.executedQuantity` theo số issued.
8. Cập nhật request state:
   - còn quantity chưa issued: IN_PROGRESS;
   - tất cả line hoàn tất: COMPLETED.
9. Ghi history/cost/accounting/log sync.

Kết quả bất biến:

```text
available = onHand - allocatedSo - allocatedGi
```

Ví dụ:

```text
Trước issue: onHand=100, allocatedGi=100, available=0
GI issue 60: onHand=40, allocatedGi=40, available=0
```

Không được thực hiện theo kiểu release 60 trước rồi mới trừ 60, vì tạo race window.

## 5.11. Reject/cancel GI trước post

### GI DIRECT

Giữ logic hiện tại: cancel allocation GI và trả phần chưa dùng về available.

### GI WMS_REQUEST

Không release giữ tồn ra available. Phải trả claim về allocation request:

1. Cancel allocation con GI.
2. Giảm executed/tăng remaining của allocation request theo claimed quantity chưa issued.
3. Fulfillment state = CANCELLED.
4. Tổng `ItemWarehouse.allocatedGi` giữ nguyên.
5. Request line trở lại trạng thái có thể được GI khác claim.

Nếu đã pick về staging, phải có reverse picking/put-back trước khi cancel hoàn tất.

## 5.12. Đóng/hủy REQ-GI sau approve

Hiện base request workflow chặn cancel request APPROVED. Cần bổ sung outbound close/cancel nghiệp vụ riêng.

Cho phép close phần còn lại khi:

- không có GI allocation/fulfillment active;
- không có picking đang thực hiện;
- không có GI pending dùng request.

Khi close:

- release `remainingQuantity` chưa claim;
- giảm `allocatedGi` phần release;
- allocation request state = CANCELLED hoặc RELEASED theo quy ước audit;
- request state = COMPLETED nếu đủ, hoặc CANCELLED/CLOSED_PARTIAL nếu đóng thiếu theo policy.

Nếu cần phân biệt đóng thiếu, nên bổ sung state `CLOSED_PARTIAL` thay vì dùng `CANCELLED` chung.

## 6. Partial, variance và xuất vượt

## 6.1. Partial issue

Cho phép một request 100 được thực hiện:

```text
GI1 = 60
GI2 = 40
```

Sau GI1:

```text
request reqQuantity      = 100
request executedQuantity = 60
request remaining issue  = 40
allocatedGi còn lại      = 40
state                    = IN_PROGRESS
```

## 6.2. Pick thiếu

Ví dụ claim 60 nhưng pick được 55:

- GI chỉ nên post 55;
- 5 còn lại có thể giữ cho picking tiếp hoặc return claim về request;
- không tự động đánh request hoàn tất;
- fulfillment phải ghi planned/claimed/picked/issued riêng.

## 6.3. Pick thừa/xuất vượt

Policy mặc định: `STRICT`.

```text
issued <= picked <= claimed <= request allocation remaining tại thời điểm claim
```

Nếu bật `ALLOW_WITH_APPROVAL`:

- ghi `varianceQuantity` và `varianceReason` trên fulfillment;
- yêu cầu quyền/cấp duyệt riêng;
- phần vượt phải kiểm tra available và reserve bổ sung hoặc tạo amendment request;
- không dùng allocation request cũ để cover lượng chưa từng được giữ.

Không thêm một trường chênh lệch duy nhất trên request header. Chênh lệch phải theo từng fulfillment/GI line để audit được.

## 7. Concurrency, idempotency và transaction boundary

### 7.1. Các thao tác phải atomic

- submit REQ-GI + tạo allocation + tăng allocatedGi;
- claim request + tạo allocation con GI + start GI workflow;
- approve GI + trừ lot + trừ onHand + giảm allocatedGi + cập nhật request;
- cancel GI WMS_REQUEST + trả claim về request;
- close request + release remaining.

### 7.2. Lock ordering

Khi nhiều stock rows:

```text
sort theo itemWarehouseId/allocationId tăng dần rồi mới lock
```

Mục tiêu giảm deadlock.

### 7.3. Idempotency

- submit request lặp lại không tạo allocation mới;
- start GI lặp lại không claim hai lần;
- picking execution lặp lại phải có execution/idempotency key;
- approve callback lặp lại không trừ tồn hai lần;
- cancel callback lặp lại không trả claim hai lần.

## 8. Các điểm code cần thay đổi

### 8.1. Constants và data model

- Thêm `AllocationType.REQ_GI`.
- Xem xét thêm request close state `CLOSED_PARTIAL`.
- Tạo entity/repository/DTO `WmsRequestFulfillment`.
- Thêm migration table, index, check và unique constraint.

### 8.2. Request outbound handlers

Tạo:

```text
OutboundRequestProcessSaveHandler
OutboundRequestWorkflowHandler
WmsRequestAllocationService
```

Trách nhiệm:

- validate REQ-GI;
- reserve lúc submit;
- approve chỉ đổi status/state;
- reject/cancel release;
- complete/close request;
- khóa chỉnh sửa request approved.

### 8.3. API chọn request cho GI

Tương tự available inbound:

```text
POST /wms/request/available-outbound/search
GET  /wms/request/available-outbound/{id}/lines
```

Cần trả remaining-to-claim từ allocation/fulfillment, không chỉ `reqQuantity - executedQuantity`.

### 8.4. GI save pipeline

- Giữ nguyên `BaseGITransactionHandler` và `BaseGITransactionBusiness` cho sinh `LotTransaction`.
- Thêm validator/resolver cho `requestSourceType = WMS_REQUEST`.
- Ghi fulfillment mapping theo request line/allocation.
- Không trừ tồn khi save.

### 8.5. `InvHeaderService.startRequest`

- DIRECT: giữ `processGI()`.
- WMS_REQUEST: gọi claim service, không tăng allocatedGi.
- Thêm validate outbound request reference tương tự inbound pipeline hiện có.

### 8.6. `GICalculationHandler`

Hai lựa chọn:

1. Khuyến nghị: tạo GI child allocation khi claim để calculation hiện tại tiếp tục consume GI allocation.
2. Hoặc sửa calculation đọc trực tiếp REQ_GI allocation qua fulfillment.

Chọn phương án 1 để giảm ảnh hưởng luồng GI trực tiếp.

Vẫn cần post-hook để:

- cập nhật fulfillment issued;
- cập nhật request line executed;
- cập nhật request state;
- xác nhận allocation cha/con đúng trạng thái.

### 8.7. Cancel GI

Rẽ nhánh theo `requestSourceType`:

- DIRECT: `cancelAllocation()` hiện tại;
- WMS_REQUEST: `returnClaimToRequest()`.

### 8.8. Picking handlers

Tạo:

```text
PickingTaskWorkflowHandler
PickingTaskProcessSaveHandler
```

Tích hợp:

- fulfillment;
- lot/location validation;
- staging movement nếu bật location logistics;
- cập nhật LotTransaction theo actual pick;
- gate approve GI.

## 9. Thứ tự triển khai đề xuất

### Phase 1 - REQ-GI và giữ tồn

1. Migration/constants/entity fulfillment.
2. Outbound request validation.
3. Reserve khi submit REQ-GI.
4. Approve request chỉ đổi trạng thái.
5. Reject/cancel release allocation.
6. API available outbound request/lines.

### Phase 2 - GI từ request

1. Chọn request lines và tạo GI reference/fulfillment.
2. Giữ pipeline GI save + LotTransaction hiện tại.
3. Rẽ nhánh `startRequest` và claim allocation.
4. Rẽ nhánh cancel trả claim.
5. Consume allocation + cập nhật request khi approve.
6. Partial issue và complete request.

### Phase 3 - Picking

1. Picking workflow/process handler.
2. Auto/manual create task.
3. Validate actual lot/location/quantity.
4. Staging movement hoặc confirmation-only mode.
5. Đồng bộ LotTransaction theo actual pick.
6. Gate approve GI.

**Trạng thái:** hoàn tất. Phase 3 hỗ trợ GI `DIRECT` và `WMS_REQUEST`, partial,
idempotency, staging/confirm-only, dispatch/put-back và kiểm soát mã serial/HU.
Nếu doanh nghiệp có serial master riêng thì cần tích hợp thêm ownership/state của
serial vào master đó; repository hiện tại chưa có serial master.

#### Deploy và compatibility của migration Phase 3

- `V20260724_02__add_wms_picking_execution.sql` và
  `V20260724_04__add_wms_picking_execution_code.sql` là migration additive.
- Chạy migration trước hoặc cùng lúc deploy service; phiên bản service cũ không đọc
  hai bảng mới nên có thể rollback application mà không phải xóa bảng.
- Flyway không chạy down migration tự động. Khi buộc phải rollback dữ liệu, phải xác
  nhận không còn GI/picking pending, sao lưu audit, rồi mới drop index/table theo thứ
  tự `wms_picking_execution_code` → `wms_picking_execution`.
- Unique index theo company/idempotency và company/type/code là lớp bảo vệ cuối khi
  nhiều PDA gửi đồng thời.

### Phase 4 - Amendment và variance

1. Request amendment/version.
2. Short close/CLOSED_PARTIAL.
3. Over-issue policy và variance approval.
4. Báo cáo requested/claimed/picked/issued/remaining/variance.

## 10. Test matrix bắt buộc

### Request reservation

- submit REQ-GI đủ tồn;
- submit thiếu tồn rollback toàn bộ;
- submit idempotent;
- reject/cancel hoàn đúng allocation;
- hai request cạnh tranh cùng tồn;
- request nhiều line/multi-location;
- unit conversion.

### GI from request

- GI claim toàn bộ;
- nhiều GI claim partial;
- claim vượt remaining bị chặn;
- GI DIRECT không đổi hành vi;
- GI WMS_REQUEST không tăng allocatedGi lần hai;
- cancel GI trả claim nhưng không release tổng giữ;
- callback approve/cancel lặp lại không thay đổi số lần hai.

### Lot

- 100 split qua 3 lot;
- pricing method LOT bắt buộc chọn lot;
- non-LOT auto split FIFO/FEFO theo comparator hiện tại;
- lot hết tồn giữa save và approve;
- đổi actual lot khi picking;
- tổng LotTransaction khác GI quantity bị chặn.

### Approve/post

- approve full;
- approve partial;
- request chuyển COMPLETED khi issued đủ;
- onHand/allocatedGi/available đúng sau post;
- calculation lỗi rollback allocation/request/stock;
- nhiều GI approve đồng thời.

### Picking

- pick full/partial;
- pick sai location/lot;
- pick vượt claim;
- execution trùng;
- staging movement không đổi warehouse total onHand;
- cancel sau pick yêu cầu reverse movement;
- không approve GI khi picking chưa hoàn tất.

## 11. Bất biến nghiệp vụ phải luôn đúng

```text
ItemWarehouse.available
  = ItemWarehouse.onHand
  - ItemWarehouse.allocatedSo
  - ItemWarehouse.allocatedGi
```

```text
allocation.reservedQuantity
  = allocation.executedQuantity
  + allocation.remainingQuantity
```

Cho request line:

```text
issuedQuantity <= claimedQuantity <= reqQuantity
```

Trừ khi variance policy đã được duyệt.

Cho GI line trước post:

```text
sum(lotTransaction.quantity) = GI line base quantity
```

Khi picking bắt buộc:

```text
sum(picked quantity) = sum(lotTransaction quantity) = posted GI quantity
```

## 12. Điểm bắt đầu cho phiên làm việc tiếp theo

Ngày mai bắt đầu từ **Phase 1 - REQ-GI và giữ tồn**:

1. Rà migration/schema thực tế của `wms_request_*` và `item_warehouse_allocation`.
2. Thêm `AllocationType.REQ_GI` và factory method `ItemWarehouseAllocation.ofRequestGI(...)`.
3. Tạo `OutboundRequestProcessSaveHandler` và `OutboundRequestWorkflowHandler`.
4. Implement reserve/release request theo bucket `allocatedGi`.
5. Thêm test submit/approve/reject/cancel request trước khi nối sang GI.

Sau khi Phase 1 ổn định mới triển khai fulfillment và nhánh GI `WMS_REQUEST` để không trộn thay đổi request, GI calculation và picking trong một lần.

## 13. Ma trận cấu hình và hành vi bắt buộc

Thiết kế phải hoạt động đúng với mọi tổ hợp tenant, không chỉ Full WMS.

| Request planning | Warehouse logistics | Hành vi outbound |
|---|---|---|
| OFF | OFF | Chỉ GI `DIRECT`; giữ ở `GI.startRequest`, approve trừ tồn tổng; không request, không picking. |
| OFF | ON | GI `DIRECT`; giữ ở `GI.startRequest`; sinh picking từ GI; approve sau picking; không có REQ-GI. |
| ON | OFF | Có REQ-GI và GI `WMS_REQUEST`; request giữ tồn; GI claim; không sinh picking; approve GI trừ lot/tồn tổng. |
| ON | ON | Full flow: REQ-GI giữ → GI claim → picking/staging → approve/dispatch. |

Cấu hình đề xuất:

```text
enableWmsRequestPlanning: boolean
enableWarehouseLogistics: boolean
outboundRequestReservationMoment: SUBMIT
pickingCreationMode: AUTO_CREATE | MANUAL
pickingRequiredBeforeGiApproval: boolean
pickingLocationMode: CONFIRM_ONLY | MOVE_TO_STAGING
defaultOutboundLotPolicy: FIFO | FEFO | LIFO | MANUAL
overIssuePolicy: STRICT | ALLOW_WITH_APPROVAL
allowPartialIssue: boolean
allowPartialRequestClose: boolean
giReversalRequestPolicy: KEEP_CLOSED | REOPEN_REMAINING
```

Nếu cấu hình mâu thuẫn, fail-fast khi load config. Ví dụ `pickingRequiredBeforeGiApproval=true` nhưng `enableWarehouseLogistics=false` là không hợp lệ.

## 14. State machine chuẩn

### 14.1. REQ-GI

| Hành động | Status trước | State trước | Status sau | State sau | Tác động tồn |
|---|---:|---|---:|---|---|
| Create/save | - | - | NEW | NEW | Không |
| Submit | NEW | NEW | PENDING | NEW | Tạo REQ_GI allocation, tăng allocatedGi |
| Approve | PENDING | NEW | APPROVED | IN_PROGRESS | Không thay đổi allocation |
| Reject | PENDING | NEW | REJECTED | CANCELLED | Release toàn bộ allocation chưa claim |
| Cancel draft | NEW | NEW | CANCELLED | CANCELLED | Không hoặc release idempotent |
| Issue partial | APPROVED | IN_PROGRESS | APPROVED | IN_PROGRESS | executedQuantity tăng theo posted GI |
| Issue full | APPROVED | IN_PROGRESS | APPROVED | COMPLETED | Allocation đã consume hết |
| Close partial | APPROVED | IN_PROGRESS | APPROVED | CLOSED_PARTIAL | Release phần chưa claim |

Không dùng `COMPLETED` khi còn allocation hoặc fulfillment active.

### 14.2. GI nguồn WMS_REQUEST

| Hành động | Status trước | Status sau | Fulfillment | Allocation |
|---|---:|---:|---|---|
| Save | -/NEW | NEW | DRAFT | Không thay đổi stock allocation |
| Start request | NEW | PENDING | CLAIMED | Chuyển quyền giữ sang GI child allocation |
| Start picking | PENDING | PENDING | PICKING | Không đổi allocatedGi |
| Complete picking | PENDING | PENDING | PICKED | Không đổi warehouse onHand |
| Approve/post | PENDING | APPROVED | ISSUED | Consume child, giảm onHand và allocatedGi |
| Reject/cancel trước post | PENDING | REJECTED/CANCELLED | CANCELLED | Trả claim về parent request allocation |

GI pending không được sửa trực tiếp line/lot. Mọi thay đổi phải cancel claim về NEW hoặc qua API điều chỉnh picking có kiểm soát.

### 14.3. Fulfillment

```text
DRAFT -> CLAIMED -> PICKING -> PICKED -> ISSUED
   |        |          |         |
   +--------+----------+---------+-> CANCELLED
```

`RELEASED` dùng khi phần claim chưa issue được trả lại có chủ đích. `CANCELLED` dùng khi chứng từ nguồn bị reject/cancel.

### 14.4. Picking task

```text
NEW -> IN_PROGRESS -> COMPLETED
 |          |
 +----------+-> CANCELLED
```

Task `COMPLETED` không đồng nghĩa GI đã post. Nó chỉ xác nhận hàng đã được lấy/đưa tới staging.

## 15. Quy tắc tham chiếu và cardinality

### 15.1. Quy tắc phase đầu

- Một `InvTransaction` GI `WMS_REQUEST` tham chiếu đúng một `WmsRequestLine`.
- Một request line có thể được nhiều GI transaction thực hiện từng phần.
- Không merge nhiều request line vào cùng một GI transaction ở phase đầu.
- Một GI header được chứa nhiều line từ nhiều REQ-GI header nếu cùng điều kiện chứng từ cho phép.

```text
InvTransaction.refType       = REQ-GI
InvTransaction.refHeaderCode = WmsRequestHeader.code
InvTransaction.refId         = WmsRequestLine.id
```

`wms_request_fulfillment` là nguồn audit/quantity authoritative. Bộ ba ref phục vụ validate, search và hiển thị.

### 15.2. Quy tắc item và chiều kho

GI line phải khớp request line sau khi resolve base unit:

```text
item: bắt buộc bằng
site: bắt buộc bằng
warehouse: bắt buộc bằng
unit: quy đổi được và base quantity không vượt remaining
location: bằng nếu request hoạch định cứng; được chọn cụ thể nếu request chỉ giữ cấp warehouse
lot: bằng nếu request hoạch định cứng; được GI/picking chọn nếu request không chỉ định
```

Backend resolve code/ID theo convention dự án; không dùng dữ liệu định danh chưa kiểm chứng từ client làm khóa cập nhật.

## 16. Soft reservation, hard allocation và lot

### 16.1. Soft reservation tại REQ-GI

Mặc định REQ-GI giữ ở cấp item/site/warehouse và chưa chỉ định lot. Đây là soft reservation: bảo đảm tổng lượng hàng, chưa quyết định vật lý lấy lô nào.

Nếu request truyền location/lot hợp lệ và nghiệp vụ yêu cầu hoạch định cứng thì allocation ghi đúng chiều đó. Nếu request cấp warehouse phải trải qua nhiều `ItemWarehouse` rows, service phải batch-load candidates và tạo nhiều allocation records có tổng bằng request base quantity.

### 16.2. Hard allocation tại GI/picking

GI save hoặc picking chuyển soft reservation thành lựa chọn lot/location cụ thể. Tổng hard allocation không được vượt claim.

Lot selection phải loại trừ:

- lot inactive/hết hạn theo policy;
- lot `available <= 0`;
- lot thuộc item/site/warehouse khác;
- quantity đã hard-allocated cho picking/GI khác;
- stock bị quarantine/quality hold nếu có;
- serial/HU không hợp lệ.

### 16.3. Chống hai GI chọn cùng lot

Request giữ tổng warehouse không tự động bảo vệ một lot cụ thể. Khi tạo/finalize `LotTransaction`, phải:

1. Batch load lot candidates.
2. Tính `lotEffectiveAvailable = lot.available - activeHardAllocatedLotQuantity`.
3. Chọn/split lot theo policy.
4. Lock lot/hard-allocation rows theo thứ tự ID.
5. Revalidate trước commit.

Nếu chưa tạo bảng hard allocation riêng, fulfillment/allocation phải lưu đủ `lotId/locationId` theo từng split. Không chỉ dựa vào `LotMaster.available`, vì draft/pending GI chưa làm giảm trường này.

### 16.4. Chính sách lot

- `LOT` pricing: người dùng/picking bắt buộc chọn lot; tổng lot bằng base quantity.
- `FEFO`: `expiredDate` gần nhất, null cuối; tie-breaker receiver/create date rồi ID.
- `FIFO`: receiver/create date cũ nhất rồi ID.
- `LIFO`: receiver/create date mới nhất rồi ID.
- Comparator phải deterministic để retry cho cùng kết quả khi dữ liệu không đổi.

## 17. API contract triển khai

Tên endpoint có thể điều chỉnh theo convention controller hiện tại, nhưng semantics dưới đây là bắt buộc.

### 17.1. Search available outbound requests

```http
POST /wms/request/available-outbound/search
```

Request gồm `keyword`, `requestIds`, `siteIds`, `warehouseIds`, khoảng `expectedDate`, paging và sort. Header response phải có `requestedQuantity`, `claimedQuantity`, `issuedQuantity`, `remainingToClaim` ngoài các trường chuẩn.

### 17.2. Available request lines

```http
GET /wms/request/available-outbound/{requestId}/lines
```

```json
{
  requestHeaderId: 1,
  requestLineId: 11,
  requestCode: REQ-GI-0001,
  itemId: 101,
  itemCode: ITEM-A,
  siteId: 10,
  warehouseId: 20,
  locationId: null,
  lotId: null,
  unit: EA,
  reqQuantity: 100,
  claimedQuantity: 60,
  issuedQuantity: 40,
  remainingToClaim: 40,
  allocations: [
    {allocationId: 1001, remainingQuantity: 40}
  ]
}
```

Không trả line có `remainingToClaim <= EPSILON`.

### 17.3. Tạo/lưu GI từ request

Giữ endpoint save GI hiện tại; bổ sung:

```json
{
  header: {
    transaction: GI,
    requestSourceType: WMS_REQUEST
  },
  transactions: [
    {
      refType: REQ-GI,
      refHeaderCode: REQ-GI-0001,
      refId: 11,
      quantity: 40,
      unit: EA,
      itemCode: ITEM-A,
      siteCode: S1,
      warehouseCode: W1,
      lotMasterDTOs: []
    }
  ]
}
```

Backend không tin `remainingToClaim` do client gửi; luôn query và tính lại.

### 17.4. Submit GI

Giữ endpoint workflow hiện tại. Response nên trả `claimState`, `pickingRequired`, `pickingTaskIds` để FE điều hướng.

### 17.5. Picking execution

```http
POST /wms/task/{taskId}/execute
```

```json
[
  {
    "taskLineId": 3011,
    "actualQuantity": 30,
    "actualLocationCode": "RACK-A-01",
    "actualLotCode": "LOT-A01",
    "toLocationCode": "STAGING-OUT-01",
    "serialNumbers": [],
    "handlingUnitCodes": [],
    "idempotencyKey": "PDA-01-20260723-000001"
  }
]
```

`actualLotCode`, `toLocationCode`, serial, HU và idempotency key đã có Swagger
trong `WmsTaskExecutionDTO`.

### 17.6. Close partial request

```http
POST /wms/request/{requestId}/close-partial
```

Payload bắt buộc có `reason`. Từ chối nếu còn fulfillment CLAIMED/PICKING/PICKED hoặc GI pending.

## 18. Command và transaction algorithm

Mỗi command dưới đây là một transaction boundary độc lập, có idempotency và lock rõ ràng. Không gọi external workflow/event khi DB transaction chưa có cơ chế rollback/compensation tương ứng.

### 18.1. `submitOutboundRequest(requestId)`

```text
lock request header
validate status NEW và type REQ-GI
batch load lines, item/unit, stock dimensions
sort ItemWarehouse IDs; acquire Redis multi-lock + DB row lock
recalculate base quantities and current available
if any line insufficient -> fail toàn bộ
create REQ_GI allocations idempotently
increase allocatedGi; recompute allocated/available
start workflow theo pattern hiện có
set request status PENDING
commit
```

Không phát event thành công trước commit.

### 18.2. `approveOutboundRequest(requestId)`

```text
lock request header
validate PENDING
assert active allocations tồn tại và tổng reserved đúng request
set status APPROVED, state IN_PROGRESS
commit
```

Không thay đổi stock counters.

### 18.3. `claimRequestForGi(giId)`

```text
lock GI header; validate NEW + WMS_REQUEST
batch load GI transactions + request lines + active request allocations
sort và lock request allocations
validate request APPROVED/IN_PROGRESS và dimensions/base quantities
calculate claim split per request allocation
create fulfillment rows idempotently
parent.remaining -= claim; parent.executed += claim
create GI child allocations with refId=parent allocation ID
DO NOT update ItemWarehouse.allocatedGi
create picking task if AUTO_CREATE and logistics enabled
start GI workflow; set GI PENDING
commit
```

Phải bảo đảm `parent.reserved = parent.executed + parent.remaining`.

### 18.4. `executePicking(taskId, executions)`

```text
acquire task/source/location/lot locks in sorted order
lock task + task lines
validate IN_PROGRESS, idempotency keys, cumulative quantities
batch load locations/lots/serials/HUs/item-location balances
validate hard availability and request claim ceiling
move storage -> staging OR confirm source allocation
update task line executed quantity by delta
update fulfillment picked quantity
rebuild/update LotTransaction by actual split
complete lines/task when planned quantity reached
commit
```

Không giảm `ItemWarehouse.onHand` hoặc `allocatedGi`.

### 18.5. `approveAndPostGi(giId)`

```text
lock GI header
batch load GI transactions, lot transactions, child/parent allocations, fulfillment, request lines
validate GI PENDING and picking gate
lock stock/lot/allocation/request rows in deterministic order
revalidate lot physical availability and all quantity invariants
run GICalculationHandler for lot, cost, warehouse, site and history
consume GI child allocations
decrease allocatedGi exactly issued base quantity
update fulfillment issued quantity/state
increase WmsRequestLine.executedQuantity
dispatch/remove picked ItemLocation from staging/source via Layer-2 processor
update request header state
persist all batch changes
commit
publish integration/event after commit
```

Nếu bất kỳ bước nào lỗi, không được để lại GI approved, request executed hoặc allocation đã consume một phần.

### 18.6. `cancelPendingGi(giId)`

```text
lock GI + fulfillment + allocations
if DIRECT -> existing cancelAllocation
if WMS_REQUEST:
  reverse/put-back picking movement nếu đã pick
  cancel child allocations
  parent.executed -= unissued claim
  parent.remaining += unissued claim
  mark fulfillment CANCELLED
  DO NOT change allocatedGi
cancel workflow/status
commit
```

### 18.7. `closeOutboundRequest(requestId)`

```text
lock request + allocations + fulfillment
reject if active claimed/picking/picked fulfillment exists
release only parent remaining quantity
decrease allocatedGi by released quantity
mark allocations inactive/cancelled with audit reason
set COMPLETED if fully issued, otherwise CLOSED_PARTIAL according policy
commit
```

## 19. ItemLocation, staging và dispatch

Nguyên tắc luôn phải giữ:

```text
sum(ItemLocation.onHand trong warehouse) = ItemWarehouse.onHand
```

### 19.1. MOVE_TO_STAGING

Picking hoàn tất một delta phải tạo movement hai vế:

```text
storage ItemLocation.onHand -= picked
staging ItemLocation.onHand += picked
ItemWarehouse.onHand không đổi
```

Khi GI post:

```text
staging ItemLocation.onHand -= issued
ItemWarehouse.onHand -= issued
```

Phần giảm staging do Layer-2 location processor thực hiện trong cùng orchestration/transaction với GI post; `GICalculationHandler` vẫn chỉ chịu trách nhiệm Layer 1.

### 19.2. CONFIRM_ONLY

Picking chỉ khóa/xác nhận source location. Khi GI post, Layer-2 processor giảm đúng các source `ItemLocation`, đồng thời Layer 1 giảm `ItemWarehouse`.

Không được trừ ItemLocation ngay khi pick nếu không có staging đích, vì sẽ phá bất biến trước khi GI post.

### 19.3. Short pick và put-back

- Short pick giữ task/fulfillment partial hoặc return phần claim theo lựa chọn nghiệp vụ.
- Cancel sau MOVE_TO_STAGING bắt buộc move staging về source/put-back location trước khi trả claim.
- Put-back phải ghi `ItemLocationHistory` hai vế và idempotency reference tới picking execution gốc.

## 20. Serial, Handling Unit và packaging

### 20.1. Serial-managed item

- Số serial pick phải bằng quantity theo base unit phù hợp quy tắc serial.
- Serial phải `IN_STOCK`, đúng item/lot/location và chưa thuộc picking active khác.
- Khi pick-to-staging: cập nhật vị trí serial sang staging, trạng thái vẫn `IN_STOCK` hoặc `PICKED` nếu enum được bổ sung.
- Khi GI post: serial chuyển `OUT_OF_STOCK`, ghi history DECREASE gắn GI/LotTransaction/Picking.
- Cancel pending GI: serial từ staging quay về source/put-back.
- Reversal GI approved: serial quay lại `IN_STOCK` theo location nhận hoàn được cấu hình.

### 20.2. Handling Unit

- Nếu pick nguyên HU, tổng item/lot/serial trong HU phải khớp task execution.
- Nếu split HU, tạo/cập nhật HU đích và audit quan hệ cha-con.
- Không cho cùng HU được claim bởi hai task active.
- Di chuyển HU phải di chuyển đồng bộ toàn bộ nội dung và serial liên quan.

### 20.3. Packaging/UOM

- Request/GI có thể nhập UOM giao dịch nhưng allocation và invariant dùng base quantity.
- Lưu cả transaction quantity/unit và base quantity/unit.
- Không so sánh trực tiếp quantity khác unit.
- Rounding phải theo cấu hình item/UOM; sai số chỉ chấp nhận trong `ApplicationConstants.EPSILON`.

## 21. Amendment, reversal và chứng từ sau approve

### 21.1. Amendment REQ-GI

Không update in-place request approved. Tạo amendment/version liên kết request gốc:

- delta tăng: reserve bổ sung sau khi kiểm tra available;
- delta giảm: release tối đa phần chưa claim;
- đổi item/warehouse/lot: release chiều cũ và reserve chiều mới trong cùng transaction;
- amendment phải qua workflow nếu làm tăng/đổi nhu cầu.

### 21.2. Hủy/reversal GI đã approved

Không chạy `cancelPendingGi`. Dùng document reversal theo cơ chế cancel-document hiện tại:

1. Tăng lại LotMaster và ItemWarehouse.onHand.
2. Tăng lại ItemLocation tại return/staging/source location theo policy.
3. Khôi phục serial/HU.
4. Ghi history/accounting đảo.
5. Cập nhật fulfillment `issuedQuantity` giảm hoặc state REVERSED.
6. Giảm `WmsRequestLine.executedQuantity` tương ứng.

Policy request sau reversal:

- `KEEP_CLOSED`: không tự giữ lại; nhu cầu muốn xuất lại phải amendment/request mới.
- `REOPEN_REMAINING`: reserve lại quantity nếu current available đủ; nếu không đủ, reversal vẫn phục hồi stock nhưng request chuyển trạng thái chờ xử lý ngoại lệ, không âm available.

Mặc định an toàn: `KEEP_CLOSED`.

### 21.3. Xóa/migration GI

Các API migration GI hiện có phải nhận biết `requestSourceType`:

- xóa GI pending WMS_REQUEST phải trả claim về request, không release global reservation;
- adjust quantity pending phải điều chỉnh claim parent/child và fulfillment;
- không cho migration bypass invariant hoặc để fulfillment orphan;
- xóa dữ liệu phải theo thứ tự fulfillment/task child trước rồi allocation/GI, có audit.

## 22. Blueprint code theo package

Tên class cuối cùng có thể chỉnh theo convention, nhưng trách nhiệm không được trộn.

### 22.1. SDK/constants/DTO

```text
ApplicationConstants.AllocationType.REQ_GI
ApplicationConstants.WmsRequestState.CLOSED_PARTIAL (nếu chốt dùng)
ApplicationConstants.WmsFulfillmentState
ApplicationConstants.OutboundOverIssuePolicy
ApplicationConstants.PickingLocationMode
WmsOutboundAvailableSearch
WmsOutboundRequestLineResponse
WmsRequestFulfillmentDTO
Picking execution DTO: actualLotCode/toLocationCode/serial/HU/idempotencyKey
```

### 22.2. Model/repository/migration

```text
WmsRequestFulfillment
WmsRequestFulfillmentRepo
V...__add_wms_outbound_fulfillment.sql
V...__extend_allocation_type_for_req_gi.sql (nếu DB có check constraint)
V...__add_wms_outbound_indexes.sql
```

Repository cần batch query và lock query:

- available REQ-GI header/lines;
- active allocations by request line IDs;
- fulfillment by GI transaction IDs/request line IDs;
- `SELECT ... FOR UPDATE` theo IDs đã sort;
- aggregate claimed/picked/issued;
- detect active task/fulfillment trước close/cancel.

### 22.3. WMS request package

```text
OutboundRequestProcessSaveHandler
OutboundRequestWorkflowHandler (@Order trước Base)
WmsRequestAllocationService
WmsOutboundAvailabilityService
WmsRequestCompletionService
```

### 22.4. GI integration

```text
OutboundRequestReferenceValidator
WmsRequestClaimService
WmsRequestFulfillmentService
WmsGiPostProcessor
WmsGiCancelProcessor
```

Không fork/copy `BaseGITransactionBusiness`; tái sử dụng pipeline GI hiện tại và đặt hook/strategy ở boundary save/start/approve/cancel.

### 22.5. Picking

```text
PickingTaskWorkflowHandler
PickingTaskProcessSaveHandler
PickingAllocationService
PickingLotSelectionService
PickingLocationMovementService
PickingDispatchService
```

### 22.6. Điểm sửa hiện hữu

- `InvHeaderService.startRequest`: rẽ DIRECT/WMS_REQUEST.
- `InvHeaderService.cancelRequest`: rẽ cancel reservation/return claim.
- `InvHeaderService.finishRequest` hoặc post calculation hook: gate picking và cập nhật fulfillment/request.
- `GICalculationHandler.initAllocation/processAllocation`: bảo đảm child GI allocation được consume và parent/fulfillment được đồng bộ.
- `WmsTaskService.generatePickingTask`: validate GI type/status/source và idempotency.
- `WmsTaskService.executeTask`: route tới picking handler.
- `ItemWarehouseAllocationService`: factory/process request allocation, claim child không tăng counter, return claim.
- Migration/adjust/delete GI services: xử lý WMS_REQUEST.

## 23. Validation/error keys

Tuân theo convention `{entity}.validate.{rule}.{field}`. Danh sách tối thiểu:

```text
wms_request.validate.invalid_type.type
wms_request.validate.invalid_state.state
wms_request.validate.not_enough_stock.quantity
wms_request.validate.active_claim_exists.id
wms_request_line.validate.invalid_item.item
wms_request_line.validate.invalid_site.site
wms_request_line.validate.invalid_warehouse.warehouse
wms_request_line.validate.invalid_location.location
wms_request_line.validate.invalid_lot.lot
wms_request_line.validate.invalid_unit.unit
wms_request_line.validate.exceed_remaining.quantity
wms_fulfillment.validate.duplicate_claim.id
wms_fulfillment.validate.exceed_remaining.quantity
wms_fulfillment.validate.invalid_state.state
wms_picking.validate.not_completed.task
wms_picking.validate.exceed_claim.quantity
wms_picking.validate.invalid_actual_lot.lot
wms_picking.validate.invalid_actual_location.location
wms_picking.validate.duplicate_execution.idempotency_key
inv_header.validate.request_reference_required.request_source_type
inv_header.validate.request_claim_not_found.ref_id
item_warehouse_allocation.validate.invalid_parent.ref_id
```

Thêm message tiếng Việt và tiếng Anh. Error response phải chỉ rõ request/GI/task line gây lỗi và available/required khi phù hợp.

## 24. Audit, observability và đối soát

### 24.1. Audit bắt buộc

Ghi được ai/khi nào thực hiện:

- reserve request;
- claim/return claim;
- pick/short-pick/put-back;
- approve/post/reversal;
- close partial và variance approval.

Không hard-delete fulfillment/allocation nghiệp vụ thông thường.

### 24.2. Metrics đề xuất

```text
wms_outbound_request_reserved_total
wms_outbound_claim_total
wms_outbound_pick_total
wms_outbound_issue_total
wms_outbound_claim_conflict_total
wms_outbound_lot_shortage_total
wms_outbound_post_rollback_total
wms_outbound_request_lead_time
wms_outbound_picking_lead_time
```

### 24.3. Job đối soát an toàn

Job read-only/report trước, không tự sửa ở phase đầu:

- allocation invariant violation;
- orphan fulfillment/child allocation;
- request executed khác tổng fulfillment issued;
- GI pending không có claim;
- picking completed nhưng GI quá hạn chưa post;
- ItemWarehouse.available khác công thức;
- tổng ItemLocation khác ItemWarehouse.onHand.

## 25. Definition of Done toàn bộ outbound

Chỉ coi hoàn tất khi:

- cả bốn tổ hợp tenant ở Mục 13 chạy đúng;
- GI DIRECT regression tests pass;
- REQ-GI giữ ở submit, approve không giữ/trừ lại;
- GI WMS_REQUEST không tăng allocatedGi lần hai;
- GI save tạo đúng LotTransaction split;
- picking thực thi được, hỗ trợ partial và idempotency;
- approve GI atomic giữa lot/onHand/allocation/fulfillment/request/location;
- cancel/reject/reversal không làm sai available;
- partial/multi-GI/close partial đúng;
- serial/HU/UOM được validate nếu item áp dụng;
- không có DB/API call trong vòng lặp;
- lock concurrency tests chứng minh không over-claim/over-pick/over-issue;
- migration có rollback/compatibility plan;
- compile SDK/service, unit/integration/concurrency tests và `git diff --check` đều pass;
- Swagger/API examples và message i18n được cập nhật;
- master spec/chat handover được đồng bộ.

## 26. Lệnh bắt đầu phiên code tiếp theo

Đọc tài liệu này rồi triển khai tuần tự, không bỏ qua phase:

```text
Tiếp tục WMS outbound theo
.agents/business/wms/wms_outbound_full_specification.md,
bắt đầu Phase 1 và giữ nguyên regression của GI DIRECT.
```

Trước khi code phải chạy `git status --short`, rà thay đổi mới nhất và đối chiếu schema thật. Sau mỗi phase phải compile/test độc lập rồi mới sang phase kế tiếp.
