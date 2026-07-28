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
    INV->>INV: Ghi tăng tồn tại vị trí nhận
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
  "enableRequestPlanning": true,
  "enableAllocation": true,
  "enableWarehouseLogistics": true,
  "putAwayCreationMode": "MANUAL_CREATE",
  "pickingCreationMode": "MANUAL_CREATE",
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
| `pickingLocationMode` | Chỉ xác nhận nguồn hoặc chuyển hàng đến staging |
| `allowPartialIssue` | Cho phép đề nghị xuất thiếu |
| `allowPartialRequestClose` | Cho phép đóng phần yêu cầu còn lại |
| `overIssuePolicy` | Cấm xuất vượt hoặc bắt buộc variance được duyệt |

`REQ-GI` và `REQ-TRN` chỉ được gửi duyệt khi `enableAllocation=true`, vì cả hai
luồng đều phải giữ tồn nguồn trước khi thực thi. Khi bật Request Planning và
Allocation nhưng tắt Warehouse Logistics, GI tham chiếu REQ-GI vẫn hợp lệ:
backend claim trực tiếp allocation cha và không tạo/đòi hỏi PICKING. Khi bật cả
Warehouse Logistics, GI chỉ claim phần Picking đã hoàn tất nhưng chưa xuất.

Không chỉ bật một cờ rồi giả định toàn bộ WMS hoạt động. Cần cấu hình đúng cả ba lớp theo nghiệp vụ doanh nghiệp và chạy checklist triển khai.

### 8.1. GR không truyền vị trí nhận

Phiên bản hiện tại cho phép GR có hoặc không có location:

- Có location: cập nhật cả tồn chính thức và `item_location`.
- Không location: cập nhật tồn chính thức cấp kho, không tạo dữ liệu vị trí giả.
- Auto Put-away được bỏ qua nếu có dòng chưa xác định vị trí nguồn; GR vẫn duyệt bình thường.
- Khi hủy GR, chỉ các dòng ban đầu có location mới đảo tồn `item_location`.

Hướng mở rộng tự phân bổ vị trí cho GR cấp kho trong tương lai:

1. Bổ sung `receivingLocationId` hoặc `receivingLocationCode` mặc định theo kho.
2. Khi duyệt GR không có vị trí, backend có thể tự gán vị trí nhận mặc định nếu kho đã cấu hình.
3. Với `putAwayCreationMode=AUTO_CREATE`, backend tự tạo PUT_AWAY có
   `fromLocation` là vị trí nhận mặc định và để trống `toLocation`.
4. Màn hình cất hàng vẫn lấy danh sách GR còn số lượng chưa cất; người vận hành
   chọn vị trí đích rồi execute như luồng hiện tại.
5. Nếu khách hàng yêu cầu tự chọn vị trí đích, bổ sung Put-away Strategy theo
   zone, loại hàng, sức chứa, vị trí đang chứa cùng hàng/lô và FIFO/FEFO.

`AUTO_CREATE` chỉ có nghĩa là tự tạo task, không tự xác nhận hàng đã được di
chuyển. Không tự execute PUT_AWAY ngay khi duyệt GR.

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
