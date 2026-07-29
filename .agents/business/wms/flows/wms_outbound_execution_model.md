# Luồng thực thi WMS Outbound chuẩn

> Luồng đầy đủ từ 2026-07-27: `REQ-GI → giữ tồn chính thức → PICKING → GI → ghi sổ`.
> Nếu tắt Warehouse Logistics: `REQ-GI → giữ tồn chính thức → GI → ghi sổ`.

## 1. Hai lớp tồn

| Dữ liệu | Bảng | Vai trò |
|---|---|---|
| Tồn chính thức | `item_warehouse` | Inventory Core kiểm tra, giữ và ghi sổ |
| Reservation | `item_warehouse_allocation` | Giữ bucket chính thức cho REQ-GI/GI |
| Tồn vật lý | `item_location` | Hàng đang nằm ở vị trí nào |
| Lần lấy thực tế | `wms_picking_execution` | Ledger vị trí, lot, số lượng, serial/HU |
| Serial/HU đã quét | `wms_picking_execution_code` | Chỉ sinh khi payload execute có serial/HU; hàng không quản lý code thì bảng này không có row là đúng |
| Picking dùng cho GI | `wms_picking_issue_link` | Lượng execution được một dòng GI claim |
| Tiến độ yêu cầu | `wms_request_fulfillment` | Planned, picked và issued của REQ-GI |

`inventoryStockId/inventoryLocationId` là bucket tồn chính thức. `fromLocationId/sourceLocationId` là vị trí lấy vật lý. Hai nhóm field có thể khác nhau.

Ba bảng execution không cùng thời điểm sinh:

- `wms_picking_execution` sinh khi task Picking được thực thi, không sinh chỉ vì gửi duyệt/phê duyệt task.
- `wms_picking_execution_code` là bảng con tùy chọn; chỉ có dữ liệu nếu lần execute thực sự gửi serial/HU/code.
- `wms_picking_issue_link` chỉ sinh khi GI claim lượng Picking ở bước gửi duyệt GI. Có bảng này trước khi có GI claim hợp lệ, hoặc link vượt quá `execution.quantity - issued_quantity`, là dữ liệu lỗi.
- Khi phê duyệt GI, calculation handler post tồn và cập nhật `issued_quantity`/fulfillment trên claim đã có; không tạo Picking execution mới.

```text
Nhập kho chính thức: WH-FG / A / 100
Put-away vật lý:     B=20, C=30, D=50
Picking lấy:         B/C/D
GI ghi sổ:           bucket chính thức A
```

Put-away không chuyển `item_warehouse` từ A sang B/C/D; nó chỉ thay đổi `item_location`.
REQ-GI vì vậy chỉ được mang vị trí tồn chính thức: tồn cấp kho để `locationId=null`,
tồn cấp vị trí truyền đúng location của bucket `item_warehouse`. Không truyền vị trí
cất B/C/D vào REQ-GI và backend không fallback giữa cấp vị trí với cấp kho. Picking
sau đó mới phân bổ hoặc quét B/C/D từ `item_location`.

```text
REQ-GI giữ ở đâu  -> item_warehouse
PICKING lấy ở đâu -> item_location
GI trừ ở đâu      -> item_warehouse đã được REQ-GI giữ
```

## 2. Trình tự chuẩn

Điều kiện bắt buộc: `enableAllocation=true`. Hệ thống từ chối gửi duyệt
`REQ-GI`/`REQ-TRN` nếu không bật lớp này, tránh tạo yêu cầu outbound không có
reservation tương ứng.

```mermaid
sequenceDiagram
    actor Planner as Kế hoạch
    actor Picker as Nhân viên lấy hàng
    actor Issuer as Nhân viên xuất kho
    participant WMS as WMS
    participant INV as Inventory Core

    Planner->>WMS: Tạo, gửi duyệt và approve REQ-GI
    WMS->>INV: Giữ item_warehouse bằng REQ_GI allocation
    Picker->>WMS: Tạo PICKING từ REQ-GI
    WMS->>WMS: Phân bổ item_location và snapshot bucket chính thức
    Picker->>WMS: Execute vị trí/lot thực tế
    Issuer->>INV: Tạo GI theo lượng đã lấy
    Issuer->>INV: Gửi duyệt GI
    INV->>WMS: Claim picked-not-issued
    Issuer->>INV: Approve GI
    INV->>INV: Trừ item_warehouse bucket gốc
    INV->>WMS: Trừ vị trí nguồn/staging và cập nhật issued
```

## 3. API theo màn hình

REQ-GI:

```http
POST /wms/request
PUT  /wms/request/start-request/{requestId}
POST /wms/request/finish-request?status=1
```

Picking:

```http
POST /wms/request/available-picking/search
GET  /wms/request/available-picking/{requestId}/lines
POST /wms/task/generate-picking/request/{requestCode}
GET  /wms/task/{taskId}
POST /wms/task/{taskId}/execute
```

Endpoint sinh Picking hỗ trợ hai chế độ trên cùng URL:

```text
AUTO   : không body -> backend tự chia lượng còn lại theo item_location
MANUAL : body.lines -> chọn requestLineId + vị trí + lô + số lượng
```

Một dòng REQ-GI có thể tạo nhiều `wms_task_line` theo A/B/C. Các dòng task cùng
trỏ về một request line nhưng giữ riêng vị trí/lô/số lượng để Mobile quét. Backend
tự tìm allocation và bucket tồn chính thức; client không được truyền các khóa đó.

Task line mẫu:

```json
{
  "refType": "REQ-GI",
  "requestHeaderId": 17001,
  "refId": 17101,
  "requestAllocationId": 17501,
  "inventoryStockId": 50101,
  "inventoryLocationId": 30101,
  "inventoryLocationCode": "A",
  "inventoryLocationName": "Vị trí tồn chính thức A",
  "fromLocationId": 30202,
  "fromLocationCode": "B",
  "fromLocationName": "Kệ B - ô 02",
  "lotId": 40101,
  "lotCode": "LOT-01",
  "quantity": 20,
  "issuedQuantity": 5,
  "availableToIssue": 15
}
```

API `available-picking/{requestId}/lines` còn trả `locationOptions` từ
`item_location`, gồm `fromLocationId/code/name`, lot, `physicalAvailable` và
`suggestedQuantity`. Dòng REQ-GI có thể mang location tồn chính thức A
nhưng các lựa chọn vật lý lại là B/C/D.

Row tham chiếu trả riêng `fromLocationId/code/name` và `toLocationId/code/name`.
Vị trí đích không bị thay đổi khi người dùng chọn một nguồn khác trong
`locationOptions`; task Picking giữ đồng thời nguồn vật lý đã chọn và đích staging
của row. `physicalAvailable` không bị giảm chỉ vì API vừa tạo một phương án gợi ý.

GI cuối luồng:

```http
POST /wms/request/available-outbound/search
GET  /wms/request/available-outbound/{requestId}/lines
POST /inv-header/create
PUT  /inv-header/start-request/{giId}
POST /inv-header/finish-request?status=1
```

GI line tham chiếu dòng REQ-GI, phải dùng `inventoryLocationCode` chính thức và tách dòng theo `lotCode` của Picking; không dùng `fromLocationCode` vật lý làm location của GI. API `available-outbound` trả thêm `inventoryLevel` và `inventoryLocationRequired`: cấp kho thì FE để trống location, cấp vị trí thì map `inventoryLocationId/code`. Backend luôn chuẩn hóa lại bucket này theo REQ-GI khi lưu và khi gửi duyệt.

API nguồn trả đồng thời ID/code bằng query join master-data. Quy tắc số lượng:

```text
remainingToPlan  = reservation remaining - Picking chưa được GI claim
remainingToClaim = min(reservation remaining, picked - GI đã claim)
```

Các phép tính được kiểm tra lại bên trong Redis lock khi sinh Picking hoặc gửi duyệt GI; FE không thể kéo vượt bằng cách dùng response cũ.

## 4. Case partial

REQ-GI giữ 100, Picking lấy 50, GI xuất 40:

```text
wms_picking_execution.quantity        = 50
wms_picking_execution.issued_quantity = 40
picked-not-issued                      = 10
REQ-GI còn phải xuất                   = 60
```

GI sau xuất 60 có thể dùng 10 đã lấy và 50 lấy tiếp. Không được claim cùng một phần execution cho hai GI.

## 5. Hủy và cạnh tranh

| Case | Kết quả |
|---|---|
| Hủy GI PENDING | Trả GI claim về REQ-GI và vô hiệu issue-link |
| Hủy GI sau Picking | Không xóa Picking; lượng chưa xuất dùng được cho GI sau |
| GI khác khi REQ-GI đã giữ đủ 100 | Bị chặn vì `item_warehouse.available=0` |
| Hai GI cùng claim | Redis source-line lock và issue-link chặn vượt |
| Hai yêu cầu cùng lập kế hoạch | Picking-pool Redis lock và open-plan deduction chặn trùng |
| Retry scan | `idempotencyKey` chặn execution trùng |
| `DOCUMENT-CANCEL` | Core reversal, không sinh Picking hậu kỳ |
| `syncAuto=true` | Nguồn đã thực thi, không sinh request/Picking hậu kỳ |

Không dùng `PESSIMISTIC_WRITE`.

## 6. GI không có REQ-GI

- GI trực tiếp `LOCAL_WMS` giữ nhánh tương thích `GI → PICKING → post`, vì không có yêu cầu đứng trước.
- GI từ REQ-GI dùng `REQ-GI → PICKING → GI` khi bật Warehouse Logistics.
- Khi tắt Warehouse Logistics, GI claim trực tiếp phần `remaining_quantity` của
  allocation REQ-GI; vẫn tạo allocation GI con và `wms_request_fulfillment`,
  nhưng không tạo `wms_picking_execution`/`wms_picking_issue_link`.
- `/wms/task/generate-picking/{giCode}` và `/wms/task/available-picking/**` đã được rào code (commented out / không còn trong controller).
- PO/SO/POS mặc định `DIRECT` để không phá luồng tích hợp cũ.
- Nguồn ngoài muốn kho nội bộ thực thi truyền `data.wmsExecutionMode=LOCAL_WMS`.

## 7. Quan hệ ID

```text
wms_request_header.id
  └─ wms_request_line.header_id
      ├─ item_warehouse_allocation.transaction_id (REQ_GI)
      ├─ wms_task_line.ref_id
      │   └─ wms_picking_execution.task_line_id
      │       └─ wms_picking_issue_link.picking_execution_id
      │           └─ inv_transaction.id
      └─ inv_transaction.ref_id
```

## 8. Đối soát

- `item_warehouse.onHand = đầu kỳ + nhập - GI đã post`.
- `item_warehouse.available = onHand - allocation đang giữ`.
- `picked-not-issued = Σ execution.quantity - Σ execution.issuedQuantity`.
- Tổng active issue-link không vượt lượng chưa xuất tại lúc claim.
- `item_location` phản ánh Put-away, Picking và dispatch thực tế.
