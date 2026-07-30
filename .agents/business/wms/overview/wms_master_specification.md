# Đặc tả tổng quan WMS

> Tài liệu định hướng cho BA, Dev, Tester và đội vận hành. Chi tiết payload nằm trong hướng dẫn Inbound, Outbound và API catalog.

## 1. Mục tiêu và phạm vi

WMS là lớp nghiệp vụ kho chi tiết nằm trên nghiệp vụ tồn kho lõi:

- Lớp tồn kho lõi quản lý chứng từ GR/GI và số lượng tồn.
- WMS quản lý yêu cầu, giữ hàng, tác vụ vật lý theo vị trí/lot và khả năng truy vết.
- Mobile/PDA thực thi tác vụ do Web hoặc hệ thống sinh ra.

Phạm vi đã triển khai:

| Nhóm | Nghiệp vụ |
|---|---|
| Inbound | REQ-GR, GR tham chiếu REQ-GR, PUT_AWAY |
| Outbound Phase 1 | REQ-GI và vòng đời yêu cầu |
| Outbound Phase 2 | Giữ hàng khi gửi duyệt, GI claim reservation, chống giữ trùng |
| Outbound Phase 3 | PICKING, quét vị trí/lot, xác nhận hoặc chuyển staging |
| Outbound Phase 4 | Amendment, variance, đóng thiếu, dashboard tổng hợp |

Không đưa kiểm kê hoặc điều chuyển vào các Phase 1–4. Hai nghiệp vụ này phải có đặc tả và kế hoạch riêng.

## 2. Kiến trúc nghiệp vụ

Ranh giới class/package triển khai được mô tả tại [Kiến trúc service WMS](wms_service_architecture.md). Hai class `WmsRequestService` và `WmsTaskService` là facade API; code mới phải đi vào command/workflow/query/execution hoặc service inbound/outbound/transfer tương ứng.

```mermaid
flowchart TB
    UI["Web / Mobile / hệ thống tích hợp"]
    REQ["WMS Request<br/>REQ-GR, REQ-GI"]
    TASK["WMS Task<br/>PUT_AWAY, PICKING"]
    INV["Inventory Core<br/>GR, GI, transaction"]
    STOCK["Sổ tồn kho<br/>item, warehouse, location, lot"]
    LOCK["Redis lock<br/>chống xử lý đồng thời"]

    UI --> REQ
    UI --> TASK
    REQ <--> INV
    INV <--> TASK
    INV --> STOCK
    TASK --> STOCK
    REQ -. "khóa khóa nghiệp vụ" .-> LOCK
    TASK -. "khóa khóa nghiệp vụ" .-> LOCK
```

### 2.1. Trách nhiệm dữ liệu

| Thành phần | Chịu trách nhiệm |
|---|---|
| `WmsRequestHeader/Line` | Nhu cầu dự kiến và trạng thái yêu cầu |
| `ItemWarehouseAllocation` | Số lượng đã giữ cho REQ-GI |
| `WmsRequestFulfillment` | Quan hệ từng dòng REQ-GI với từng dòng GI |
| `WmsTask/Line` | Công việc vật lý cần làm và kết quả đã thực hiện |
| `InvHeader/InvTransaction` | Chứng từ GR/GI thực tế |
| `ItemLocation`, lot transaction | Tồn thực tế theo vị trí và lot |
| Amendment/Variance | Dấu vết điều chỉnh đã được duyệt hoặc từ chối |

Không suy ra tồn khả dụng chỉ từ `WmsTask`. Tồn khả dụng phải lấy từ sổ tồn lõi trừ phần allocation hợp lệ.

## 3. Thuật ngữ

| Thuật ngữ | Ý nghĩa |
|---|---|
| REQ-GR | Phiếu yêu cầu nhập kho |
| GR | Phiếu nhập kho thực tế |
| PUT_AWAY | Tác vụ cất hàng sau GR |
| REQ-GI | Phiếu yêu cầu xuất kho |
| Reservation/Allocation | Phần tồn được giữ cho REQ-GI |
| GI | Phiếu xuất kho thực tế |
| Fulfillment | Liên kết một dòng GI với một dòng REQ-GI và số lượng claim |
| PICKING | Tác vụ lấy hàng từ vị trí/lot để chuẩn bị xuất |
| Staging | Vị trí tập kết hàng chờ xuất |
| Amendment | Phiên bản đề nghị sửa nhu cầu REQ-GI đã duyệt |
| Variance | Đề nghị xuất khác số đã claim trên một fulfillment |
| Idempotency key | Khóa chống ghi nhận trùng một lần quét Mobile |

## 4. Luồng đầu cuối

### 4.1. Inbound

```mermaid
sequenceDiagram
    actor Planner as Nhân viên kế hoạch
    actor Receiver as Nhân viên nhận hàng
    actor Mobile as Nhân viên cất hàng
    participant WMS as WMS API
    participant INV as Inventory Core

    Planner->>WMS: Tạo và duyệt REQ-GR
    Receiver->>WMS: Tìm REQ-GR còn khả dụng
    WMS-->>Receiver: Header + dòng còn số lượng
    Receiver->>INV: Tạo GR tham chiếu REQ-GR
    INV->>INV: Ghi tăng tồn chính thức cấp kho, chưa sinh item_location
    Mobile->>WMS: Tìm GR còn cần cất
    WMS-->>Mobile: Header + giao dịch còn số lượng
    Mobile->>WMS: Tạo/nhận và thực thi PUT_AWAY
    WMS->>INV: Xác nhận hoặc chuyển vị trí
```

### 4.2. Outbound

```mermaid
sequenceDiagram
    actor Planner as Nhân viên kế hoạch
    actor Issuer as Nhân viên xuất kho
    actor Picker as Nhân viên lấy hàng
    participant WMS as WMS API
    participant INV as Inventory Core

    Planner->>WMS: Tạo REQ-GI
    Planner->>WMS: Gửi duyệt REQ-GI
    WMS->>INV: Giữ tồn theo dòng yêu cầu
    Planner->>WMS: Duyệt REQ-GI
    Picker->>WMS: Sinh PICKING từ REQ-GI
    Picker->>WMS: Quét vị trí, lot, số lượng
    WMS->>WMS: Hoàn tất PICKING
    Issuer->>INV: Tạo và gửi duyệt GI theo lượng đã lấy
    INV->>WMS: Claim reservation và lượng picked-not-issued
    Issuer->>INV: Duyệt, ghi sổ GI
    INV->>INV: Trừ tồn và giải allocation
    INV->>WMS: Cập nhật fulfillment và REQ-GI
```

Với REQ-GI, Picking tồn tại trước GI. GI là chứng từ cuối: dùng đúng bucket tồn chính thức đã giữ và liên kết lượng đã lấy nhưng chưa xuất. Vị trí lấy vật lý có thể khác vị trí của bucket tồn chính thức.

API tham chiếu chuẩn:

- Picking chọn nguồn bằng `POST /wms/request/available-picking/search` và `GET /wms/request/available-picking/{id}/lines`.
- Dòng nguồn Picking trả `locationOptions` gồm ID/code/name vị trí, lô và lượng vật lý khả dụng. `POST /wms/task/generate-picking/request/{requestCode}` không body để tự phân bổ, hoặc nhận `lines[]` để chọn thủ công; một request line có thể tách thành nhiều task line A/B/C.
- GI chọn phần đã lấy bằng `POST /wms/request/available-outbound/search` và `GET /wms/request/available-outbound/{id}/lines`.
- `plannedQuantity`, `pickedQuantity`, `claimedQuantity`, `issuedQuantity`, `remainingToPlan` và `remainingToClaim` do backend tính từ allocation/fulfillment; client không tự trừ.
- Master-data code được join trực tiếp trong query tham chiếu. Việc tạo task và gửi duyệt GI vẫn khóa, đọc lại và kiểm tra remaining để chống kéo vượt.

### 4.3. Chính sách áp dụng PICKING cho GI

Không được suy luận rằng cứ bật Layer 2 thì mọi chứng từ `GI` đều phải đi qua màn hình
PICKING. `GI` còn được dùng bởi PO, SO, POS, luồng đồng bộ và chứng từ đảo nên hệ thống
phân loại theo nguồn:

| Nguồn GI | Mode mặc định | Cách xử lý |
|---|---|---|
| GI tham chiếu `REQ-GI` (`requestSourceType=WMS_REQUEST`) | Theo cấu hình | Nếu bật Logistics thì claim lượng PICKING đã hoàn tất; nếu tắt Logistics thì claim trực tiếp reservation của REQ-GI |
| GI trực tiếp do `scm-inv-service` tạo | `LOCAL_WMS` | Phải PICKING nếu Layer 2 được bật |
| GI từ PO/SO/POS hoặc ứng dụng ngoài | `DIRECT` | Giữ luồng tích hợp cũ, không tự chặn bởi PICKING |
| `refType=DOCUMENT-CANCEL` | `REVERSAL` | Đảo chứng từ theo Inventory Core, không sinh PICKING |

Hệ thống tích hợp có thể yêu cầu kho nội bộ thực hiện bằng trường mở rộng:

```json
{
  "data": {
    "wmsExecutionMode": "LOCAL_WMS"
  }
}
```

Các giá trị hợp lệ do bên gửi chỉ định là `LOCAL_WMS`, `EXTERNAL_WMS`, `DIRECT`.
`REVERSAL` chỉ được xác định từ `DOCUMENT-CANCEL`, không được giả mạo qua payload.
Giá trị sai bị từ chối để tránh vô tình bỏ qua bước lấy hàng.

Riêng sync GI có `syncAuto=true` là kết quả đã được hệ thống nguồn thực thi và yêu cầu
Inventory ghi sổ ngay. Luồng này không được tạo thêm `REQ-GI`/allocation/PICKING sau khi
tồn đã giảm. Với `GI-RET` từ PO:

- `syncAuto=true`: trả hàng đã thực thi, ghi sổ trực tiếp;
- `syncAuto=false` và `data.wmsExecutionMode=LOCAL_WMS`: tạo kế hoạch outbound để kho
  nội bộ giữ hàng, lấy hàng rồi mới ghi sổ;
- không chỉ định mode: giữ hành vi tích hợp `DIRECT` tương thích ngược.

## 5. Trạng thái

### 5.1. Yêu cầu WMS

```mermaid
stateDiagram-v2
    [*] --> NEW
    NEW --> IN_PROGRESS: bắt đầu / duyệt và phát sinh thực hiện
    IN_PROGRESS --> COMPLETED: đủ toàn bộ số lượng
    IN_PROGRESS --> CLOSED_PARTIAL: đóng phần còn thiếu
    NEW --> CANCELLED: hủy
    IN_PROGRESS --> CANCELLED: hủy khi quy tắc cho phép
```

Các giá trị `state` nghiệp vụ:

- `NEW`
- `IN_PROGRESS`
- `COMPLETED`
- `CLOSED_PARTIAL`
- `CANCELLED`

`status` là trạng thái workflow dạng số của nền tảng, không thay thế `state`. Các giá trị thường gặp: duyệt `1`, chờ duyệt `2`, từ chối `3`, hủy `4`, mới `5`, mở lại `6`.

### 5.2. Fulfillment outbound

```mermaid
stateDiagram-v2
    [*] --> CLAIMED
    CLAIMED --> PICKING
    PICKING --> PICKED
    PICKED --> ISSUED
    CLAIMED --> RELEASED
    CLAIMED --> CANCELLED
    PICKING --> CANCELLED
```

### 5.3. Task

`NEW → IN_PROGRESS → COMPLETED`; task chưa hoàn tất có thể chuyển `CANCELLED` theo quyền và quy tắc nghiệp vụ.

## 6. Bất biến số lượng

Mọi số lượng phải dùng cùng đơn vị sau quy đổi:

```text
available stock = on-hand stock - active allocation
remaining to claim = requested - claimed - issued/released adjustment
remaining to issue = requested - issued
task remaining = planned quantity - executed quantity
```

Các bất biến bắt buộc:

- Không giữ lớn hơn tồn khả dụng.
- Tổng claim đang hiệu lực không lớn hơn reservation đang hiệu lực, trừ luồng variance được duyệt.
- `pickedQuantity` không lớn hơn số GI dự kiến xuất đã được phép.
- `issuedQuantity` chỉ tăng khi GI ghi sổ thành công.
- PUT_AWAY không làm tăng tổng tồn doanh nghiệp lần thứ hai.
- Hủy/rollback phải giải phần allocation hoặc fulfillment tương ứng đúng một lần.
- Số âm và số bằng không bị từ chối tại các thao tác tạo/execute/điều chỉnh yêu cầu số lượng dương.

## 7. Chống đồng thời và chống gọi trùng

- Backend sử dụng transaction và Redis lock theo khóa nghiệp vụ.
- Repository không dùng `PESSIMISTIC_WRITE`.
- Danh sách tham chiếu là snapshot hỗ trợ người dùng chọn; API tạo GR/GI/task vẫn kiểm tra lại số lượng.
- Mobile gửi `idempotencyKey` duy nhất cho mỗi lần xác nhận picking. Gửi lại cùng khóa không được ghi tăng lần hai.
- FE không được tự lấy danh sách rồi cộng/trừ và coi kết quả đó là quyết định cuối cùng.

## 8. Cấu hình Layer 2

API cấu hình: `GET/POST /wms/config`.

Payload chuẩn:

```json
{
  "companyId": 10001,
  "version": "WMS-2026-07",
  "effectiveFrom": "2026-07-29T00:00:00Z",
  "effectiveTo": null,
  "enableRequestPlanning": true,
  "enableAllocation": true,
  "enableWarehouseLogistics": true,
  "putAwayCreationMode": "MANUAL_CREATE",
  "pickingCreationMode": "MANUAL_CREATE",
  "transferCreationMode": "MANUAL_CREATE",
  "pickingLocationMode": "MOVE_TO_STAGING",
  "allowPartialIssue": true,
  "allowPartialRequestClose": true,
  "overIssuePolicy": "ALLOW_WITH_APPROVAL"
}
```

Ý nghĩa:

| Trường | Tác động |
|---|---|
| `enableRequestPlanning` | Bật lớp REQ-GR/REQ-GI |
| `enableAllocation` | Bật giữ hàng outbound |
| `enableWarehouseLogistics` | Bật PUT_AWAY/PICKING theo vị trí |
| `putAwayCreationMode` | Tự sinh hoặc người dùng chủ động sinh task cất hàng |
| `pickingCreationMode` | Tự sinh hoặc người dùng chủ động sinh task lấy hàng |
| `transferCreationMode` | Tự sinh hoặc người dùng chủ động sinh task điều chuyển |
| `pickingLocationMode` | Chỉ xác nhận nguồn hoặc chuyển hàng đến staging |
| `allowPartialIssue` | Cho phép đề nghị xuất thiếu |
| `allowPartialRequestClose` | Cho phép đóng phần yêu cầu còn lại |
| `overIssuePolicy` | Cấm xuất vượt hoặc bắt buộc variance được duyệt |

Ma trận cấu hình outbound:

| Request Planning | Allocation | Warehouse Logistics | Kết quả |
|---:|---:|---:|---|
| Tắt | Tắt | Tắt | Chỉ dùng GI `DIRECT` của Inventory Core |
| Bật | Tắt | Bất kỳ | REQ-GR vẫn có thể dùng; REQ-GI/REQ-TRN bị chặn khi gửi duyệt |
| Bật | Bật | Tắt | REQ-GI giữ tồn; GI claim trực tiếp reservation, không sinh/đòi Picking |
| Bật | Bật | Bật | REQ-GI giữ tồn; Picking theo vị trí chạy trước GI |

Các cờ là capability dùng chung nhiều luồng nên không áp một luật phụ thuộc toàn cục.
Điều kiện được kiểm tra tại điểm vào của từng nghiệp vụ.

`REQ-GI` và `REQ-TRN` chỉ được gửi duyệt khi `enableAllocation=true`, vì cả hai
luồng đều phải giữ tồn nguồn trước khi thực thi. Khi bật Request Planning và
Allocation nhưng tắt Warehouse Logistics, GI tham chiếu REQ-GI vẫn hợp lệ:
backend claim trực tiếp allocation cha và không tạo/đòi hỏi PICKING. Khi bật cả
Warehouse Logistics, GI chỉ claim phần Picking đã hoàn tất nhưng chưa xuất.

Không chỉ bật một cờ rồi giả định toàn bộ WMS hoạt động. Cần cấu hình đúng cả ba lớp theo nghiệp vụ doanh nghiệp và chạy checklist triển khai.

### 8.1. GR và tồn vật lý theo vị trí

Phiên bản hiện tại cho phép GR có hoặc không có location, nhưng duyệt GR trong cả hai
trường hợp chỉ cập nhật tồn chính thức cấp kho (`item_warehouse`, lot, `item_site`). GR
không tạo, cộng hoặc đảo `item_location`; tồn vật lý chỉ phát sinh khi PUT_AWAY hoàn tất.

- Backend luôn lấy `fromLocationId` từ `InvTransaction.locationId` của GR tham chiếu,
  không tin giá trị nguồn do FE gửi. Giá trị này có thể null và chỉ dùng để truy vết.
- `toLocationId` là vị trí cất thực tế, có thể trùng hoặc khác location trên GR và phải
  thuộc đúng kho.
- PUT_AWAY luôn tạo/cộng dồn `item_location` tại đích và ghi history `INCREASE`; không
  kiểm tra đủ tồn nguồn, không ghi `DECREASE` nguồn.
- Khi lưu và execute, backend kiểm tra lại nguồn là GR đã duyệt, đúng header/dòng, item,
  site, warehouse, lot, location tham chiếu và không vượt lượng GR còn được cất.
- Không cho hủy GR nếu PUT_AWAY liên quan đã có số lượng thực hiện; task chưa thực hiện
  được đóng cùng luồng hủy để không còn task mồ côi.
- Xóa task `NEW` chưa thực hiện phải xóa task lines; hủy/từ chối task phải chuyển task
  sang trạng thái terminal. Cả hai trường hợp phải giải phần quantity đang giữ để GR và
  dòng GR xuất hiện lại trong `available-put-away` với đúng số lượng chưa cất.
- Task `COMPLETED` tiếp tục tính là lượng đã dùng và không trả nguồn về danh sách.
- Khi sinh lại từ một GR đã có task `CANCELLED/REJECTED`, backend phải tạo task retry
  mới và không trả task terminal cũ. Đây là yêu cầu bắt buộc để luồng auto/manual có thể
  tiếp tục sau khi người dùng hủy nháp.

Ma trận nghiệp vụ đã chốt:

| Bước | Tồn cấp kho | `item_location/history` | Ý nghĩa |
|---|---|---|---|
| Tạo/duyệt REQ-GR | Không đổi | Không đổi | Chỉ lập và duyệt nhu cầu nhận |
| Tạo GR nháp | Không đổi | Không đổi | Ghi nhận chứng từ thực tế tham chiếu REQ-GR |
| Duyệt GR | Tăng | Không đổi | Hàng đã thuộc kho nhưng chưa được phân bổ vị trí vật lý |
| Hoàn tất PUT_AWAY | Không tăng lần hai | Tăng tại đích, history `INCREASE` | Phân bổ tồn cấp kho xuống vị trí vật lý |

Hai chế độ hiện tại:

- `MANUAL_CREATE`: GR duyệt xong không sinh task; người dùng tạo PUT_AWAY, chọn đích,
  gửi duyệt và hoàn tất. Lúc đó mới sinh/cộng `item_location/history`.
- `AUTO_CREATE`: sau commit duyệt GR, backend tự sinh task. Hành vi hiện tại chỉ tự
  hoàn tất khi transaction GR có location để dùng làm đích mặc định; nếu thiếu location,
  task giữ `NEW` và chuyển sang người dùng chọn đích. Đây là fallback hiện tại, chưa phải
  thuật toán tự phân bổ vị trí.

Hướng mở rộng tự phân bổ vị trí cho GR cấp kho trong tương lai:

1. Tách creation mode khỏi allocation strategy: creation mode quyết định ai sinh task;
   strategy quyết định `toLocationId` nào được chọn.
2. Bổ sung cấu hình bật/tắt tự phân bổ và mã strategy theo company/kho, có version và
   khoảng hiệu lực; chứng từ phải chụp snapshot cấu hình.
3. Strategy chọn vị trí đích theo kho, zone, loại location, sức chứa, item/lot tương thích,
   điều kiện bảo quản và FIFO/FEFO; không sửa location của GR và không tạo receiving giả.
4. Nếu strategy chọn đủ đích: tự lưu task, duyệt/thực hiện và ghi `item_location/history`.
   Nếu không tìm được đích: giữ task `NEW`, ghi rõ lỗi/đề xuất thiếu và cho phép làm tay.
5. Việc phân bổ phải chạy trong lock/transaction, kiểm tra capacity và chống phân bổ trùng;
   retry không được cộng tồn hoặc history lần hai.

`pickingCreationMode=AUTO_CREATE` được kích hoạt sau khi duyệt `REQ-GI` và transaction
commit thành công. Không sinh Picking khi gửi duyệt/duyệt/post GI; GI về sau chỉ tham
chiếu và claim lượng Picking đã có từ `REQ-GI`.

Khi hủy GI tham chiếu REQ-GI, chỉ hoàn claim/issue-link của GI; không hủy Picking của
request và không put-back staging vì lượng đã lấy còn dùng được cho GI tiếp theo. Chỉ
GI trực tiếp `LOCAL_WMS` mới sở hữu Picking riêng để hủy/put-back theo
`pickingLocationMode`.

Ba creation mode nhận `AUTO_CREATE` hoặc `MANUAL_CREATE`. API lưu nguyên profile chứ
không phải PATCH; khi thay đổi phải gửi đủ boolean, policy, `version`, `effectiveFrom`,
`effectiveTo` và các creation mode. `version` và `effectiveFrom` phải đi cùng nhau;
backend chọn profile theo thời điểm nghiệp vụ và dùng snapshot đã lưu trên chứng từ.

## 9. Quy ước tích hợp

- Header bắt buộc theo chuẩn nền tảng: `cid`, `uid`, `Content-Type: application/json`.
- API phân trang nhận `page`, `size`, `sort`.
- Search body dùng đúng trường DTO; không dùng trường số nhiều do FE tự đặt.
- Quan hệ tham chiếu phải lưu bằng ID nguồn, mã chỉ dùng nhập liệu/hiển thị.
- Khi tạo GR/GI từ yêu cầu: `requestSourceType = WMS_REQUEST`, `refType` đúng loại yêu cầu và dòng giao dịch giữ `refId` là ID dòng yêu cầu.
- Khi tạo task từ GR: dòng task giữ `refId` là ID giao dịch GR.

Chi tiết xem:

- [Hướng dẫn Inbound](../api/wms_inbound_api_guide.md)
- [Luồng và dữ liệu mẫu Inbound](../flows/wms_inbound_flow_and_data.md)
- [Hướng dẫn Outbound](../api/wms_outbound_api_guide.md)
- [Luồng và dữ liệu mẫu Outbound](../flows/wms_outbound_flow_and_data.md)
- [Danh mục API](../api/wms_api_catalog.md)
- [Kịch bản kiểm thử](../testing/wms_test_scenarios.md)
- [Bàn giao triển khai](../deployment/wms_deployment_handover.md)
