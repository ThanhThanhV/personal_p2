# Luồng và dữ liệu mẫu WMS Transfer

> Tài liệu này giải thích REQ-TRN, hold, TRN claim, TRANSFER task, posting và
> put-back biến đổi dữ liệu ra sao.
> Danh sách API theo màn hình xem [WMS Transfer API Guide](../api/wms_transfer_api_guide.md).

## 1. Kịch bản xuyên suốt

Tồn đầu kỳ:

```text
Nguồn: ITEM-001 / WH-A / A-01-01 / LOT-A-001
  item_warehouse.on_hand = 100
  item_location.on_hand  = 100

Đích: ITEM-001 / WH-B / B-01-01 / LOT-B-001
  item_warehouse.on_hand = 10
  item_location.on_hand  = 10
```

Nghiệp vụ:

- REQ-TRN yêu cầu 50;
- TRN đợt 1 claim 30;
- Mobile execute lần 1 là 20, lần 2 là 10;
- execution cuối kích hoạt posting TRN;
- REQ-TRN còn 20 cho đợt điều chuyển tiếp theo.

```mermaid
flowchart LR
    R["REQ-TRN 50"] --> H["Hold nguồn 50"]
    H --> T["TRN claim 30"]
    T --> W["Task TRANSFER 30"]
    W --> E1["Execute 20"]
    E1 --> E2["Execute 10"]
    E2 --> P["Posting TRN 30"]
    P --> C["REQ-TRN còn 20"]
```

## 2. Bước 1 — Tạo REQ-TRN 50

```http
POST /wms/request
```

```json
{
  "header": {
    "code": "REQ-TRN-20260727-001",
    "type": "REQ-TRN",
    "mode": "DIRECT",
    "orgId": 10001
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-A",
      "locationCode": "A-01-01",
      "lotCode": "LOT-A-001",
      "toSiteCode": "SITE-HCM",
      "toWarehouseCode": "WH-B",
      "toLocationCode": "B-01-01",
      "reqQuantity": 50,
      "unit": "EA"
    }
  ]
}
```

Dữ liệu sau khi tạo:

```text
wms_request_header
  id      = 20001
  code    = REQ-TRN-20260727-001
  type    = REQ-TRN
  status  = 5
  state   = NEW

wms_request_line
  id                 = 21001
  header_id          = 20001
  item_id            = 10001
  site_id            = 11001
  warehouse_id       = 12001
  location_id        = 13001
  lot_id             = 14001
  to_site_id         = 11001
  to_warehouse_id    = 12002
  to_location_id     = 13002
  req_quantity       = 50
  executed_quantity  = 0
```

Chưa thay đổi tồn hoặc reservation.

## 3. Bước 2 — Gửi duyệt REQ-TRN và giữ 50

```http
PUT  /wms/request/start-request/20001
POST /wms/request/finish-request?status=1
Body: {"requestedBy":"manager.01","rootId":20001,"state":"APPROVED"}
```

Sau `start-request`:

```text
item_warehouse_allocation
  id                 = 22001
  type               = REQ_TRN
  header_id          = 20001
  transaction_id     = 21001
  item_warehouse_id  = 15001
  lot_id             = 14001
  reserved_quantity  = 50
  executed_quantity  = 0
  remaining_quantity = 50
  state              = HOLD

item_warehouse nguồn
  on_hand             = 100
  allocated_transfer  = 50
  available           = 50
```

Approve không giữ lần hai:

```text
wms_request_header.status = 1
wms_request_header.state  = IN_PROGRESS
allocated_transfer        = 50
```

`item_location` vẫn là 100 ở nguồn; reserve là nghiệp vụ tồn Core, chưa di chuyển
hàng vật lý.

## 4. Bước 3 — Màn hình TRN chọn phần còn khả dụng

```http
POST /wms/request/available-transfer/search?page=0&size=20
GET  /wms/request/available-transfer/20001/lines
```

Response line trước lần claim đầu:

```json
{
  "id": 21001,
  "reqQuantity": 50,
  "executedQuantity": 0,
  "availableQuantity": 50,
  "itemId": 10001,
  "itemCode": "ITEM-001",
  "siteId": 11001,
  "siteCode": "SITE-HCM",
  "warehouseId": 12001,
  "warehouseCode": "WH-A",
  "locationId": 13001,
  "locationCode": "A-01-01",
  "lotId": 14001,
  "lotCode": "LOT-A-001",
  "toWarehouseId": 12002,
  "toWarehouseCode": "WH-B",
  "toLocationId": 13002,
  "toLocationCode": "B-01-01"
}
```

`id=21001` phải được truyền thành `refId` của SOURCE LotTransaction.

## 5. Bước 4 — Tạo TRN đợt 1 là 30

```http
POST /inv-header/create
```

Payload rút gọn:

```json
{
  "header": {
    "transaction": "TRN",
    "type": "TRANSFER",
    "requestSourceType": "WMS_REQUEST",
    "refType": "REQ-TRN",
    "refCode": "REQ-TRN-20260727-001"
  },
  "lotItem": {
    "transactions": [
      {
        "refId": 21001,
        "refHeaderCode": "REQ-TRN-20260727-001",
        "itemCode": "ITEM-001",
        "siteCode": "SITE-HCM",
        "warehouseCode": "WH-A",
        "locationCode": "A-01-01",
        "lotCode": "LOT-A-001",
        "quantity": 30,
        "unit": "EA",
        "lotTransactionTransferDTO": {
          "itemCode": "ITEM-001",
          "siteCode": "SITE-HCM",
          "warehouseCode": "WH-B",
          "locationCode": "B-01-01",
          "lotCode": "LOT-B-001",
          "quantity": 30,
          "unit": "EA"
        }
      }
    ]
  }
}
```

Backend chuẩn hóa thành:

```text
inv_header
  id                  = 30001
  code                = TRN-20260727-001
  transaction         = TRN
  request_source_type = WMS_REQUEST
  ref_code            = REQ-TRN-20260727-001
  status              = 5

lot_transaction SOURCE
  id            = 31001
  inv_header_id = 30001
  ref_id        = 21001
  ref_code      = PAIR-001
  ref_type      = source
  lot_id        = 14001
  location_id   = 13001
  quantity      = 30

lot_transaction TARGET
  id            = 31002
  inv_header_id = 30001
  ref_code      = PAIR-001
  ref_type      = target
  lot_id        = 14002
  location_id   = 13002
  quantity      = 30
```

Tạo nháp chưa đổi hold và chưa đổi tồn.

## 6. Bước 5 — Gửi duyệt TRN và claim 30

```http
PUT /inv-header/start-request/30001
```

Dữ liệu claim:

```text
allocation cha REQ_TRN (id=22001)
  reserved_quantity  = 50
  executed_quantity  = 30
  remaining_quantity = 20
  state              = CONFIRMED

allocation con TRN
  id                 = 32001
  type               = TRN
  header_id          = 30001
  transaction_id     = 31001
  ref_id             = 22001
  reserved_quantity  = 30
  remaining_quantity = 30
  state              = HOLD

wms_request_fulfillment
  request_header_id       = 20001
  request_line_id         = 21001
  inv_header_id           = 30001
  lot_transaction_id      = 31001
  request_allocation_id   = 22001
  document_allocation_id  = 32001
  claimed_quantity        = 30
  picked_quantity         = 0
  transferred_quantity    = 0
  state                   = CLAIMED
```

Tổng giữ vẫn là 50; claim chỉ chuyển quyền sở hữu, không cộng allocation lần hai.

## 7. Bước 6 — Workflow approve và sinh TRANSFER task

```http
POST /inv-header/finish-request?status=1
```

Kết quả:

```text
inv_header.status = 1
inv_header.data.wmsTransferExecutionState = RELEASED_FOR_TRANSFER
```

TRN chưa posting, nên `item_warehouse` nguồn vẫn 100 và đích vẫn 10.

Nếu `transferCreationMode=AUTO_CREATE`, task được tạo sau khi transaction release
commit. Nếu `MANUAL_CREATE`:

```http
POST /wms/task/generate-transfer/TRN-20260727-001
```

```text
wms_task
  id          = 40001
  code        = TSK-TRN-TRN-20260727-001
  task_type   = TRANSFER
  org_id      = 10001
  state       = NEW

wms_task_line
  id                 = 41001
  task_id            = 40001
  ref_type           = TRN
  ref_header_code    = TRN-20260727-001
  ref_id             = 31001
  site_id            = 11001
  warehouse_id       = 12001
  from_location_id   = 13001
  lot_id             = 14001
  to_site_id         = 11001
  to_warehouse_id    = 12002
  to_location_id     = 13002
  to_lot_id          = 14002
  quantity           = 30
  executed_quantity  = 0
```

## 8. Bước 7 — Mobile execute lần 1 là 20

Sau khi task được approve và ở `IN_PROGRESS`:

```http
POST /wms/task/40001/execute
```

```json
[
  {
    "taskLineId": 41001,
    "actualLocationCode": "A-01-01",
    "actualLotCode": "LOT-A-001",
    "toLocationCode": "B-01-01",
    "actualQuantity": 20,
    "idempotencyKey": "PDA-01-TRN-001-001"
  }
]
```

Dữ liệu sau execution:

```text
wms_transfer_execution
  task_id                    = 40001
  task_line_id               = 41001
  inv_header_id              = 30001
  source_lot_transaction_id  = 31001
  target_lot_transaction_id  = 31002
  source_location_id         = 13001
  source_lot_id              = 14001
  target_location_id         = 13002
  target_lot_id              = 14002
  quantity                   = 20
  idempotency_key            = PDA-01-TRN-001-001
  state                      = COMPLETED

wms_task_line.executed_quantity = 20
wms_request_fulfillment.picked_quantity = 20
wms_request_fulfillment.state = PICKING

item_location nguồn.on_hand = 80
item_location đích.on_hand  = 30
```

`item_warehouse` vẫn nguồn 100, đích 10 vì TRN chưa đủ để posting.

Gửi lại cùng idempotency key và cùng payload không thay đổi các con số trên.

## 9. Bước 8 — Execute thêm 10 và tự posting

```json
[
  {
    "taskLineId": 41001,
    "actualLocationCode": "A-01-01",
    "actualLotCode": "LOT-A-001",
    "toLocationCode": "B-01-01",
    "actualQuantity": 10,
    "idempotencyKey": "PDA-01-TRN-001-002"
  }
]
```

Sau transaction execute:

```text
wms_task_line.executed_quantity = 30
wms_task_line.state             = COMPLETED
wms_request_fulfillment.state   = PICKED
item_location nguồn.on_hand     = 70
item_location đích.on_hand      = 40
```

Gate đã đủ 30 nên hệ thống posting TRN:

```text
item_warehouse nguồn.on_hand = 70
item_warehouse đích.on_hand  = 40

lot_master nguồn.quantity/available giảm 30
lot_master đích.quantity/available tăng 30
lot_history ghi DECREASE nguồn và INCREASE đích
item_warehouse_history ghi hai vế
item_site và history cập nhật theo bucket giá

wms_transfer_execution.state = POSTED
inv_header.data.wmsTransferExecutionState = POSTED
wms_request_fulfillment.transferred_quantity = 30
wms_request_fulfillment.state = TRANSFERRED
allocation con TRN.state = RELEASED
```

REQ-TRN sau đợt 1:

```text
wms_request_line.req_quantity      = 50
wms_request_line.executed_quantity = 30
available cho TRN tiếp theo         = 20
```

## 10. Trường hợp posting lỗi sau execute

Nếu Core calculation/GL lỗi sau execution cuối, transaction posting rollback nhưng
transaction execution trước đó đã commit:

```text
item_location: nguồn 70, đích 40
wms_transfer_execution.state = COMPLETED
inv_header.wmsTransferExecutionState = RELEASED_FOR_TRANSFER
item_warehouse: nguồn 100, đích 10
```

Không quét lại. Gọi:

```http
POST /wms/task/reconcile-transfer/TRN-20260727-001
```

API retry posting với cùng gate và Redis lock. Thành công sẽ đưa ledger/header về
`POSTED` mà không di chuyển `item_location` lần hai.

## 11. Trường hợp hủy sau execute 20, trước posting

Giả sử mới hoàn thành bước 8 với 20 và người dùng hủy TRN:

```http
PUT /inv-header/cancel-request?status=4
```

Backend trong cùng transaction:

```text
item_location nguồn: 80 -> 100
item_location đích:  30 -> 10
item_location_history: thêm cặp đảo, cancelled=true

wms_transfer_execution.state = CANCELLED
wms_task.state                = CANCELLED
wms_task_line.state           = CANCELLED
wms_request_fulfillment.state = CANCELLED
allocation con TRN.state      = CANCELLED

allocation cha REQ_TRN
  executed_quantity  = 0
  remaining_quantity = 50

inv_header.data.wmsTransferExecutionState = CANCELLED
```

`item_warehouse` không đổi vì TRN chưa posting.

Nếu vị trí đích không còn đủ `onHand - allocated` để trả 20, toàn bộ cancel rollback
và trả lỗi; hệ thống không cho âm tồn.

## 12. Trường hợp hủy trước execute

- Không có ledger/movement để put-back.
- Task/line được đóng.
- Fulfillment và allocation con bị cancel.
- Claim 30 trả lại allocation REQ-TRN cha.
- `item_location` và `item_warehouse` không đổi.

## 13. TRN đã POSTED

Không dùng cancel-request/put-back để đảo. Phải tạo điều chuyển ngược hoặc
`cancel_document` theo Core để đảo đồng thời:

- `item_warehouse`;
- `lot_master` và history;
- `item_site`, giá và hạch toán;
- các liên kết chứng từ liên quan.

## 14. Đối soát nhanh cho tester

| Điểm kiểm tra | Công thức/kỳ vọng |
|---|---|
| REQ còn khả dụng | `requested - executed - activeClaim` |
| Task line còn lại | `quantity - executedQuantity` |
| Đủ để posting | Tổng ledger `COMPLETED` theo SOURCE = SOURCE quantity |
| Item location | Nguồn giảm đúng bằng đích tăng |
| Trước posting | Tổng `item_warehouse` chưa đổi |
| Sau posting | Core nguồn giảm, đích tăng cùng quantity |
| Retry Mobile | Không sinh ledger/history/movement trùng |
| Hủy trước posting | Location và claim trở về trạng thái trước TRN |
| Hủy sau posting | Bị từ chối; phải dùng chứng từ đảo |
