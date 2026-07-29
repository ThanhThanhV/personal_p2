# Luồng và dữ liệu mẫu WMS Outbound

> **Lưu ý:** phần ví dụ lịch sử phía dưới chỉ dùng để đối chiếu dữ liệu cũ, không dùng làm hướng dẫn gọi API.
> Trình tự, API và mô hình dữ liệu có hiệu lực duy nhất xem
> [Luồng thực thi WMS Outbound chuẩn](wms_outbound_execution_model.md).

API tham chiếu chuẩn hiện tại:

```http
POST /wms/request/available-picking/search
GET  /wms/request/available-picking/{requestId}/lines
POST /wms/task/generate-picking/request/{requestCode}

POST /wms/request/available-outbound/search
GET  /wms/request/available-outbound/{requestId}/lines
```

Các endpoint cũ (`/wms/task/available-picking/**` và `/wms/task/generate-picking/{giCode}`) đã được rào code trong controller.

> Tài liệu này giải thích REQ-GI, reservation, GI, fulfillment, picking và issue biến đổi dữ liệu ra sao.  
> Danh sách API theo từng màn hình xem [WMS Outbound API Guide](../api/wms_outbound_api_guide.md).

## 1. Kịch bản xuyên suốt

Tồn đầu kỳ:

```text
ITEM-001 / WH-FG / A-01-02-03 / LOT-20260725-01
onHand   = 100
allocatedGi = 0
available   = 100
```

Nghiệp vụ:

- REQ-GI yêu cầu 50;
- picking lấy 30 về staging;
- GI đợt 1 xuất 30 từ lượng đã lấy;
- approve GI xuất thực tế 30;
- REQ-GI còn 20.

```mermaid
flowchart LR
    R["REQ-GI<br/>50"] --> S["Gửi duyệt<br/>reserve 50"]
    S --> A["Approve REQ-GI"]
    A --> P["AUTO_CREATE hoặc người dùng sinh<br/>PICKING từ REQ-GI 30"]
    P --> G["Tạo GI nháp<br/>30"]
    G --> C["Gửi duyệt GI<br/>claim picked 30"]
    C --> I["Approve GI<br/>issue 30"]
    I --> X["REQ-GI còn 20"]
```

## 2. Bước 1 — Tạo REQ-GI 50

```http
POST /wms/request
```

```json
{
  "header": {
    "code": "REQ-GI-20260725-001",
    "type": "REQ-GI",
    "mode": "DIRECT",
    "orgId": 10001
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-FG",
      "locationCode": "A-01-02-03",
      "lotCode": "LOT-20260725-01",
      "reqQuantity": 50,
      "unit": "EA"
    }
  ]
}
```

Dữ liệu tạo:

```text
wms_request_header
  id     = 17001
  code   = REQ-GI-20260725-001
  type   = REQ-GI
  status = 5
  state  = NEW

wms_request_line
  id                = 17101
  header_id         = 17001
  req_quantity      = 50
  executed_quantity = 0
```

Tồn chưa đổi:

```text
onHand = 100
allocatedGi = 0
available = 100
```

## 3. Bước 2 — Gửi duyệt REQ-GI và reserve

```http
PUT /wms/request/start-request/17001
```

Backend khóa chiều tồn, kiểm tra available và tạo reservation.

```text
item_warehouse_allocation
  id                 = 17501
  type               = REQ_GI
  header_id          = 17001
  transaction_id     = 17101
  reserved_quantity  = 50
  executed_quantity  = 0
  remaining_quantity = 50
  state              = HOLD

wms_request_header.status = 2 (PENDING)
```

Tổng hợp tồn:

```text
onHand      = 100
allocatedGi = 50
available   = 50
```

Không trừ on-hand tại bước reserve.

Approve request:

```http
POST /wms/request/finish-request?status=1
Body: {"requestedBy":"manager.01","rootId":17001,"state":"APPROVED"}
```

```text
wms_request_header.status = 1
wms_request_header.state  = IN_PROGRESS
allocation                = giữ nguyên 50
```

Approve không reserve lần hai.

## 4. Bước 3 — Màn hình GI chọn REQ-GI

```http
POST /wms/request/available-outbound/search?page=0&size=20
GET  /wms/request/available-outbound/17001/lines
```

Response:

```json
{
  "id": 17101,
  "reqQuantity": 50,
  "claimedQuantity": 0,
  "issuedQuantity": 0,
  "remainingToClaim": 50,
  "allocationIds": [17501]
}
```

`id=17101` được truyền vào `refId` của dòng GI.

## 5. Bước 4 — Tạo GI nháp 30

```http
POST /inv-header
```

```json
{
  "transaction": "GI",
  "type": "OUT",
  "requestSourceType": "WMS_REQUEST",
  "refType": "REQ-GI",
  "refCode": "REQ-GI-20260725-001",
  "transCode": "GI",
  "transType": "OUT",
  "transactions": [
    {
      "refId": 17101,
      "refHeaderCode": "REQ-GI-20260725-001",
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-FG",
      "locationCode": "A-01-02-03",
      "lotCode": "LOT-20260725-01",
      "quantity": 30,
      "unit": "EA"
    }
  ]
}
```

Dữ liệu nháp:

```text
inv_header
  id                  = 18001
  code                = GI-20260725-001
  transaction         = GI
  request_source_type = WMS_REQUEST
  status              = 5

inv_transaction
  id            = 18101
  inv_header_id = 18001
  ref_id        = 17101
  quantity      = 30
```

Quan trọng: tạo GI nháp chưa claim reservation và chưa tạo fulfillment.

```text
claimed    = 0
onHand     = 100
available  = 50
```

## 6. Bước 5 — Gửi duyệt GI và claim 30

```http
PUT /inv-header/start-request/18001
```

Backend:

1. Khóa REQ-GI line.
2. Kiểm tra GI reference hợp lệ.
3. Lấy 30 từ reservation cha.
4. Tạo GI allocation con.
5. Tạo fulfillment.
6. Chuyển GI PENDING.
7. Không sinh PICKING tại bước GI; GI chỉ claim lượng Picking đã hoàn tất từ REQ-GI.

Dữ liệu:

```text
item_warehouse_allocation cha REQ_GI
  id                 = 17501
  reserved_quantity  = 50
  executed_quantity  = 30
  remaining_quantity = 20
  state              = CONFIRMED

item_warehouse_allocation con GI
  id                 = 18501
  ref_id             = 17501
  type               = GI
  header_id          = 18001
  transaction_id     = 18101
  reserved_quantity  = 30
  executed_quantity  = 0
  remaining_quantity = 30
  state              = HOLD

wms_request_fulfillment
  id                    = 17601
  request_header_id     = 17001
  request_line_id       = 17101
  request_allocation_id = 17501
  inv_header_id         = 18001
  inv_transaction_id    = 18101
  gi_allocation_id      = 18501
  claimed_quantity      = 30
  picked_quantity       = 0
  issued_quantity       = 0
  state                 = CLAIMED
```

Tổng hợp:

```text
requested        = 50
reserved         = 50
claimed          = 30
remainingToClaim = 20
onHand           = 100
available        = 50
```

Claim không cộng `allocatedGi` lần hai.

## 7. Bước 6 — Sinh và execute PICKING

Nếu `pickingCreationMode=AUTO_CREATE`, backend sinh Picking ngay sau khi duyệt
`REQ-GI` và transaction duyệt commit thành công. Việc tạo tự động dùng chính request,
allocation và `item_location` làm nguồn; không chờ GI tồn tại.

Nếu thủ công:

```http
POST /wms/task/generate-picking/request/REQ-GI-20260725-001
```

`pickingCreationMode=MANUAL_CREATE` nghĩa là người dùng chủ động bấm sinh task,
không đồng nghĩa bắt buộc phải tự chọn vị trí. Khi gọi endpoint:

- không body: backend tự phân bổ lượng còn lại theo `item_location`;
- có `lines`: người dùng chọn vị trí/lô/số lượng từ `locationOptions`.

Ví dụ một dòng REQ-GI được cất tại ba vị trí:

```json
{
  "lines": [
    { "requestLineId": 18101, "fromLocationId": 40001, "lotId": 50001, "quantity": 10 },
    { "requestLineId": 18101, "fromLocationId": 40002, "lotId": 50001, "quantity": 12 },
    { "requestLineId": 18101, "fromLocationId": 40003, "lotId": 50001, "quantity": 8 }
  ]
}
```

Dữ liệu task:

```text
wms_task
  id        = 19001
  task_type = PICKING
  state     = NEW

wms_task_line
  19101: ref_id=18101, from_location_id=40001, lot_id=50001, quantity=10
  19102: ref_id=18101, from_location_id=40002, lot_id=50001, quantity=12
  19103: ref_id=18101, from_location_id=40003, lot_id=50001, quantity=8

wms_request_fulfillment
  3 dòng PICKING_PLANNED cùng request_line_id=18101
  mỗi dòng liên kết đúng task_line và request_allocation do backend ánh xạ
```

Execute:

```http
PUT  /wms/task/19001/assign?operatorId=picker.01
PUT  /wms/task/start-request/19001
POST /wms/task/19001/execute
```

```json
[
  {
    "taskLineId": 19101,
    "actualLocationCode": "A-01-02-03",
    "actualLotCode": "LOT-20260725-01",
    "toLocationCode": "STAGING-OUT-01",
    "actualQuantity": 10,
    "idempotencyKey": "PDA-PICK-20260725-001-A"
  },
  {
    "taskLineId": 19102,
    "actualLocationCode": "A-01-02-04",
    "actualLotCode": "LOT-20260725-01",
    "toLocationCode": "STAGING-OUT-01",
    "actualQuantity": 12,
    "idempotencyKey": "PDA-PICK-20260725-001-B"
  },
  {
    "taskLineId": 19103,
    "actualLocationCode": "A-01-02-05",
    "actualLotCode": "LOT-20260725-01",
    "toLocationCode": "STAGING-OUT-01",
    "actualQuantity": 8,
    "idempotencyKey": "PDA-PICK-20260725-001-C"
  }
]
```

Sau execute:

| Bảng/vùng dữ liệu | Kết quả |
|---|---|
| `wms_task_line` | Ba dòng executed 10/12/8, tổng 30, COMPLETED |
| `wms_task` | COMPLETED |
| `wms_picking_execution` | Ba delta 10/12/8 với ba idempotency key |
| `wms_request_fulfillment` | Ba fulfillment picked, tổng 30, state PICKED |
| `item_location` nguồn | 100 → 70 nếu MOVE_TO_STAGING |
| `item_location` staging | 0 → 30 nếu MOVE_TO_STAGING |
| `item_location_history` | DECREASE nguồn, INCREASE staging |
| Tổng `item_warehouse` | onHand vẫn 100 |

Ở `CONFIRM_ONLY`, hệ thống xác nhận nguồn mà không chuyển staging.

## 8. Bước 7 — Approve GI và issue 30

```http
POST /inv-header/finish-request?status=1
```

Khi calculation thành công:

| Bảng/vùng dữ liệu | Thay đổi |
|---|---|
| `inv_header` | status APPROVED |
| `item_warehouse` | onHand `100 → 70` |
| Allocation GI/request | Tiêu thụ/giải phần đã issue |
| `lot_master` | quantity/available giảm 30 |
| `lot_transaction`, `lot_history` | Ghi giao dịch xuất |
| `wms_request_fulfillment` | issued 30, state ISSUED |
| `wms_request_line` | executed/issued tăng 30 |

Summary:

```text
requested        = 50
reserved         = 50
claimed          = 30
picked           = 30
issued           = 30
remainingToClaim = 20
remainingToIssue = 20
onHand           = 70
allocatedGi      = 20
available        = 50
```

`reserved=50` là tổng lượng reservation gốc mà summary đọc từ
`reserved_quantity`. Phần còn đang chiếm giữ tồn sau khi đã issue là
`allocatedGi=20`; không dùng hai giá trị này thay thế cho nhau.

REQ-GI vẫn `IN_PROGRESS` vì còn 20.

## 9. GI đợt 2 hoặc đóng thiếu

### Xuất tiếp 20

Lặp:

```text
available-picking → sinh và execute Picking 20
→ available-outbound → tạo GI 20 → gửi duyệt claim 20 → approve GI
```

Kết quả REQ-GI `COMPLETED`, issued 50.

### Không xuất tiếp

Chỉ đóng thiếu khi không còn fulfillment active:

```http
POST /wms/request/17001/close-partial
```

```json
{
  "reason": "Khách chấp nhận giao thiếu 20 EA"
}
```

Kết quả:

- giải reservation còn lại 20;
- không hoàn tác 30 đã issue;
- request state `CLOSED_PARTIAL`;
- lưu `closeReason`, `closedBy`, `closedAt`.

## 10. Amendment và variance

### Amendment

Điều chỉnh tổng nhu cầu request đã approved:

```text
wms_outbound_amendment
  └─ wms_outbound_amendment_line
       old_quantity / new_quantity / delta_quantity
```

Chỉ khi decision APPROVED mới cập nhật `wms_request_line` và allocation.

### Variance

Điều chỉnh số dự kiến xuất của một fulfillment:

```text
wms_outbound_variance
  fulfillment_id
  previous_claimed_quantity
  requested_issue_quantity
  variance_quantity
  state
```

Chỉ khi APPROVED mới đồng bộ fulfillment, GI line, allocation và picking plan.

## 11. Quan hệ ID xuyên suốt

```text
wms_request_header.id = 17001
  └─ wms_request_line.id = 17101
       ├─ request allocation.id = 17501
       └─ inv_transaction.ref_id = 17101
            └─ inv_transaction.id = 18101
                 ├─ fulfillment.id = 17601
                 ├─ GI allocation.id = 18501
                 └─ wms_task_line.ref_id = 18101
                      └─ picking execution.task_line_id = 19101
```

## 12. Hủy và hoàn dữ liệu

| Thời điểm | Hành động | Kết quả |
|---|---|---|
| REQ-GI NEW | DELETE | Xóa request/lines |
| REQ-GI PENDING | Reject/close | Giải reservation |
| GI NEW chưa claim | Disable/cancel workflow | Không có fulfillment để hoàn |
| GI PENDING từ REQ-GI đã claim | Cancel workflow | Trả claim/issue-link về request; giữ Picking và staging để GI khác dùng tiếp |
| GI PENDING trực tiếp `LOCAL_WMS` | Cancel workflow | Hủy Picking do GI sở hữu; put-back nếu đã chuyển staging |
| GI APPROVED | Cancel document theo Inventory Core | Đảo tồn bằng chứng từ, không DELETE |
| PICKING NEW | DELETE task | Xóa task/lines |
| PICKING đã execute | Không DELETE | Cần put-back/reversal nghiệp vụ |

Quy tắc chi tiết:

- Hủy GI đang `PENDING` tham chiếu REQ-GI chỉ hủy fulfillment claim/issue-link của GI và
  trả lượng đó về request. Picking sinh từ REQ-GI cùng tồn staging phải được giữ nguyên để
  GI khác có thể claim phần picked-not-issued.
- Hủy GI trực tiếp `LOCAL_WMS` mới hủy Picking do chính GI sở hữu. Với
  `MOVE_TO_STAGING` hệ thống chuyển hàng từ staging về đúng nguồn; với `CONFIRM_ONLY`
  không có chuyển động tồn vị trí để đảo.
- Không reject/close trực tiếp task PICKING đã có `executedQuantity > 0`; phải hủy từ GI
  để không để hàng treo ở staging.
- Task PICKING đã hủy nhưng GI được khôi phục để xử lý lại sẽ sinh mã retry
  `TSK-PICK-...-R...`; bước ghi sổ tìm task theo quan hệ `refHeaderCode`, không phụ thuộc
  duy nhất vào mã task lần đầu.
- GI đã `APPROVED` không xóa và không “trả task” thủ công. Dùng `DOCUMENT-CANCEL` của
  Inventory Core để đảo tồn chính thức. Nghiệp vụ nhận hàng vật lý trở lại vị trí nào là
  luồng inbound/put-away tiếp theo, không tự giả định trả về kệ cũ.

## 13. Phân biệt tồn chính thức và tồn vị trí

| Thao tác | `item_warehouse` | `item_location` |
|---|---|---|
| GR ghi sổ | Tăng tồn chính thức | Không đổi; location trên GR chỉ là tham chiếu |
| PUT_AWAY | Không đổi | Tạo/cộng tồn tại vị trí đích và ghi history `INCREASE`; không trừ nguồn GR |
| PICKING | Không đổi | Xác nhận hoặc chuyển từ kệ sang staging |
| GI ghi sổ | Giảm tồn chính thức | Dispatch lượng PICKED khỏi vị trí/staging |

PUT_AWAY tuyệt đối không sinh chứng từ `TRN` để trừ/cộng `item_warehouse`. Đây là ranh
giới bắt buộc để tránh tăng/giảm tồn chính thức hai lần.
