# Luồng và dữ liệu mẫu WMS Inbound

> Tài liệu này giải thích dữ liệu chạy qua hệ thống như thế nào.  
> Danh sách API theo từng màn hình xem [WMS Inbound API Guide](../api/wms_inbound_api_guide.md).

## 1. Kịch bản xuyên suốt

Nhập 100 EA `ITEM-001` theo yêu cầu:

- company: `10001`;
- site: `SITE-HCM`;
- warehouse: `WH-RAW`;
- vị trí nhận: `RECEIVING-01`;
- vị trí cất: `A-01-02-03`;
- lot: `LOT-20260725-01`;
- REQ-GR yêu cầu 100;
- GR đợt 1 nhận 60;
- PUT_AWAY cất 40 rồi cất tiếp 20.

```mermaid
flowchart LR
    R["REQ-GR<br/>yêu cầu 100"] --> G["GR<br/>nhận thực tế 60"]
    G --> S["Tồn tại RECEIVING<br/>60"]
    S --> P1["PUT_AWAY lần 1<br/>40"]
    P1 --> P2["PUT_AWAY lần 2<br/>20"]
    P2 --> F["Tồn tại STORAGE<br/>60"]
```

## 2. Bước 1 — Tạo REQ-GR

API:

```http
POST /wms/request
```

Payload rút gọn:

```json
{
  "header": {
    "code": "REQ-GR-20260725-001",
    "type": "REQ-GR",
    "mode": "DIRECT",
    "orgId": 10001,
    "expectedDate": "2026-07-26T02:00:00Z"
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-RAW",
      "locationCode": "RECEIVING-01",
      "lotCode": "LOT-20260725-01",
      "reqQuantity": 100,
      "unit": "EA"
    }
  ]
}
```

Dữ liệu sau khi tạo:

```text
wms_request_header
  id       = 7001
  code     = REQ-GR-20260725-001
  type     = REQ-GR
  status   = 5
  state    = NEW

wms_request_line
  id                = 7101
  header_id         = 7001
  item_id           = 10001
  req_quantity      = 100
  executed_quantity = 0
  warehouse_id      = 30001
  location_id       = 40001
  lot_id            = 50001
```

Tại thời điểm này:

```text
Tồn kho thay đổi       = 0
Tồn vị trí thay đổi    = 0
Số đã nhận của request = 0
```

## 3. Bước 2 — Gửi duyệt và approve REQ-GR

```http
PUT  /wms/request/start-request/7001
POST /wms/request/finish-request?status=1
Body: {"requestedBy":"manager.01","rootId":7001,"state":"APPROVED"}
```

Sau `start-request`:

```text
wms_request_header.status = 2 (PENDING)
```

Nếu REQ-GR tham chiếu PO, hệ thống ghi nhận `ref_usage` ở bước này.

Sau approve:

```text
wms_request_header.status = 1 (APPROVED)
wms_request_header.state  = IN_PROGRESS
```

Chưa tăng tồn. REQ-GR chỉ trở thành nguồn được phép chọn trên màn hình GR.

## 4. Bước 3 — Màn hình GR lấy nguồn còn lại

```http
POST /wms/request/available-inbound/search?page=0&size=20
GET  /wms/request/available-inbound/7001/lines
```

Response line trước lần nhận đầu:

```json
{
  "id": 7101,
  "reqQuantity": 100,
  "executedQuantity": 0,
  "availableQuantity": 100,
  "itemCode": "ITEM-001",
  "warehouseCode": "WH-RAW",
  "locationCode": "RECEIVING-01",
  "lotCode": "LOT-20260725-01",
  "unit": "EA"
}
```

`id=7101` được truyền thành `refId` của dòng GR. Đây là liên kết line-level bắt buộc.

## 5. Bước 4 — Tạo GR nhận 60

```http
POST /inv-header
```

```json
{
  "transaction": "GR",
  "type": "IN",
  "requestSourceType": "WMS_REQUEST",
  "refType": "REQ-GR",
  "refCode": "REQ-GR-20260725-001",
  "transCode": "GR",
  "transType": "IN",
  "transactions": [
    {
      "refId": 7101,
      "refHeaderCode": "REQ-GR-20260725-001",
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-RAW",
      "locationCode": "RECEIVING-01",
      "lotCode": "LOT-20260725-01",
      "quantity": 60,
      "unit": "EA"
    }
  ]
}
```

Sau khi tạo nháp:

```text
inv_header
  id                  = 8001
  code                = GR-20260725-001
  transaction         = GR
  request_source_type = WMS_REQUEST
  ref_type            = REQ-GR
  ref_code            = REQ-GR-20260725-001
  status              = 5

inv_transaction
  id            = 8101
  inv_header_id = 8001
  ref_id        = 7101
  quantity      = 60
```

GR nháp chưa tăng tồn và chưa tăng `executedQuantity`.

## 6. Bước 5 — Ghi sổ GR

```http
PUT  /inv-header/start-request/8001
POST /inv-header/finish-request?status=1
```

Khi approve thành công:

| Bảng/vùng dữ liệu | Thay đổi |
|---|---|
| `inv_header` | `status=1` |
| `wms_request_line` | `executed_quantity: 0 → 60` |
| `item_warehouse` | `on_hand +60`, `available +60` |
| `lot_master` | Tạo/cập nhật lot và quantity |
| `lot_transaction` | Ghi giao dịch lot của GR |
| `lot_history` | Ghi lịch sử tăng |
| `item_location` | Chưa thay đổi; chỉ PUT_AWAY hoàn tất mới sinh tồn vật lý theo vị trí |

Ảnh chụp số lượng:

```text
REQ-GR requested = 100
REQ-GR executed  = 60
REQ-GR remaining = 40

WH-RAW onHand       = +60
WH-RAW available    = +60
item_location delta = 0
```

REQ-GR vẫn `IN_PROGRESS`. API available inbound trả remaining 40.

## 7. Bước 6 — Tạo PUT_AWAY cho 40

Màn hình cất hàng tìm GR:

```http
POST /wms/task/available-put-away/search?page=0&size=20
GET  /wms/task/available-put-away/8001/lines
```

Response nguồn:

```json
{
  "id": 8101,
  "headerId": 8001,
  "receivedQuantity": 60,
  "allocatedQuantity": 0,
  "availableQuantity": 60,
  "locationCode": "RECEIVING-01"
}
```

Tạo task 40:

```http
POST /wms/task
```

```json
{
  "header": {
    "taskType": "PUT_AWAY",
    "orgId": 10001,
    "operatorId": "putaway.01"
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "warehouseCode": "WH-RAW",
      "lotCode": "LOT-20260725-01",
      "toLocationCode": "A-01-02-03",
      "quantity": 40,
      "unit": "EA",
      "refType": "GR",
      "refHeaderCode": "GR-20260725-001",
      "refLineId": 8101,
      "refId": 8101
    }
  ]
}
```

FE không cần và không nên quyết định `fromLocationId/fromLocationCode`. Backend luôn
đọc transaction GR qua `refId=8101`, lấy `InvTransaction.locationId` để lưu
`from_location_id`; giá trị này có thể null nếu GR chỉ tham chiếu cấp kho.

Dữ liệu tạo:

```text
wms_task
  id        = 9001
  code      = TSK-PUT-...
  task_type = PUT_AWAY
  state     = NEW
  status    = 5

wms_task_line
  id                   = 9101
  task_id              = 9001
  ref_id               = 8101
  quantity             = 40
  executed_quantity    = 0
  from_location_id     = 40001
  to_location_id       = 40002
```

Sau khi tạo task:

```text
GR receivedQuantity  = 60
GR allocatedQuantity = 40
GR availableQuantity = 20
```

Đây là quantity được dành cho task cất hàng, không phải allocation outbound.

## 8. Bước 7 — Execute PUT_AWAY

```http
PUT  /wms/task/9001/assign?operatorId=putaway.01
PUT  /wms/task/start-request/9001
POST /wms/task/9001/execute
```

`assign` chỉ gán người thực hiện, không tự đổi trạng thái. `start-request` mới là
bước tạo workflow và chuyển task từ `NEW/NEW` sang `PENDING/IN_PROGRESS`.

```json
[
  {
    "taskLineId": 9101,
    "actualLotCode": "LOT-20260725-01",
    "toLocationCode": "A-01-02-03",
    "actualQuantity": 40,
    "idempotencyKey": "PDA-PUT-20260725-001"
  }
]
```

Dữ liệu sau execute:

- không kiểm tra hoặc trừ tồn vật lý tại `from_location_id`;
- tạo/cộng dồn `item_location` tại `to_location_id`;
- ghi một `item_location_history` có command `INCREASE` cho mỗi dòng thực hiện.

| Bảng/vùng dữ liệu | Thay đổi |
|---|---|
| `wms_task_line` | `executed_quantity: 0 → 40`, state COMPLETED |
| `wms_task` | state COMPLETED |
| `item_location` tại location GR | Không đổi; location GR chỉ là tham chiếu |
| `item_location` storage | `0 → 40` |
| `item_location_history` | Một dòng `INCREASE` tại đích |
| Tổng `item_warehouse` | Không đổi, vẫn 60 |

Tạo task thứ hai và cất nốt 20 cho kết quả:

```text
GR reference location = RECEIVING-01 (không phải tồn nguồn)
A-01-02-03          = 60
WH-RAW total        = 60
```

## 9. Quan hệ ID xuyên suốt

```text
wms_request_header.id = 7001
  └─ wms_request_line.id = 7101
       └─ inv_transaction.ref_id = 7101
            └─ inv_transaction.id = 8101
                 └─ wms_task_line.ref_id = 8101
                      └─ wms_task_line.id = 9101
```

Không nối dữ liệu bằng mô tả hoặc mã item khi đã có ID tham chiếu.

## 10. Điểm rollback/hủy

| Thời điểm | Hành động đúng |
|---|---|
| REQ-GR NEW | Có thể DELETE vật lý |
| REQ-GR PENDING | Reject/close để giải PO ref usage |
| REQ-GR APPROVED, đã nhận một phần | Đóng phần còn lại bằng `close-inbound-partial`; giữ lượng đã nhận và chuyển `CLOSED_PARTIAL` |
| GR NEW | Có thể disable hoặc hủy workflow theo màn hình |
| GR APPROVED | Tạo cancel document; không DELETE vật lý |
| PUT_AWAY NEW | Có thể DELETE task |
| PUT_AWAY đã execute | Không DELETE; cần luồng đảo dịch chuyển được kiểm soát |

Khi duyệt phiếu hủy GR và Layer 2 đang bật:

- nếu PUT_AWAY chưa execute, backend đóng toàn bộ task tham chiếu GR; không đảo `item_location` vì GR chưa tạo tồn vị trí;
- nếu bất kỳ PUT_AWAY nào đã execute một phần hoặc toàn bộ, backend chặn hủy GR để tránh đảo tồn sai vị trí;
- phiếu hủy bị REJECTED/CANCELLED không làm GR biến mất khỏi danh sách tham chiếu cất hàng.

## 11. GR không chọn vị trí và hướng mở rộng Put-away Strategy

Luồng hiện tại không yêu cầu vị trí nhận mặc định: GR không location vẫn được duyệt và
`AUTO_CREATE` vẫn sinh task `NEW`; người dùng chọn `toLocation` rồi hoàn tất cất hàng.

Backlog còn lại chỉ là chiến lược đề xuất vị trí đích tự động theo zone, loại hàng, sức
chứa, vị trí đang chứa cùng item/lô và FIFO/FEFO. Chiến lược này không được làm GR tạo
`item_location` sớm và không biến location tham chiếu thành nguồn vật lý để trừ.

Nguyên tắc bắt buộc:

- không để `item_location` nguồn là `null`;
- vị trí nhận mặc định phải thuộc đúng kho và là vị trí hợp lệ;
- phân bổ tự động chỉ đề xuất/chọn vị trí đích, không chứng minh hàng đã được di chuyển;
- chỉ execute PUT_AWAY sau xác nhận của người vận hành hoặc thiết bị tự động có tích hợp xác nhận vật lý.
