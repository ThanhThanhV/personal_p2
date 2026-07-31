# Hướng dẫn API WMS Inbound

> Phạm vi riêng: `REQ-GR → GR → PUT_AWAY`. Không mô tả yêu cầu xuất, giữ hàng hay picking.
>
> Tài liệu này là hợp đồng API theo từng màn hình: danh sách, tạo, sửa, xóa,
> detail, workflow và tham chiếu. Ví dụ xuyên suốt và dữ liệu thay đổi tại từng
> bảng xem [Luồng và dữ liệu mẫu WMS Inbound](../flows/wms_inbound_flow_and_data.md).

## 1. Tổng quan

```mermaid
flowchart LR
    A["Yêu cầu nhập<br/>REQ-GR"] --> B["Duyệt yêu cầu"]
    B --> C["Nhập kho<br/>chọn REQ-GR"]
    C --> D["Tạo và ghi sổ GR"]
    D --> E["Cất hàng<br/>chọn GR"]
    E --> F["Tạo PUT_AWAY"]
    F --> G["Mobile thực thi"]
    G --> H["Hàng ở vị trí lưu trữ"]
```

| Chứng từ | Trả lời câu hỏi | Thay đổi tổng tồn? |
|---|---|---:|
| REQ-GR | Dự kiến nhận mặt hàng nào, bao nhiêu? | Không |
| GR | Đã nhận thực tế mặt hàng nào, bao nhiêu? | Có, tăng tồn |
| PUT_AWAY | Đã cất từ vị trí nhận đến vị trí nào? | Không tăng lần hai |

## 2. Điều kiện trước khi dùng

- Header: `cid`, `uid`, `Content-Type: application/json`.
- `enableRequestPlanning=true` để dùng REQ-GR.
- `enableWarehouseLogistics=true` để dùng PUT_AWAY.
- `putAwayCreationMode=AUTO_CREATE` hoặc `MANUAL_CREATE`.
- Mã item, site, warehouse, location, lot hợp lệ trong company hiện tại.

Kiểm tra cấu hình bằng `GET /wms/config`.

### 2.1. Quy ước input/output để làm màn hình

Tất cả kết quả được bọc bởi response chuẩn của nền tảng qua `ResponseUtils`.
Bảng dưới mô tả phần dữ liệu nghiệp vụ nằm trong response thành công:

| Nhóm API | Input | Dữ liệu nghiệp vụ trả về |
|---|---|---|
| Search REQ-GR | `WmsRequestSearch` + `page`, `size`, `sort` | `Page<WmsRequestHeaderDTO>` |
| Create/update REQ-GR | `WmsRequest {header, lines, deleteIds, showError}` | `WmsRequestResponse` gồm header đã lưu và thông tin lỗi theo dòng |
| Detail REQ-GR | Path `id` hoặc `code`; tùy chọn `pendingOnly` | `WmsRequest {header, lines}` |
| Search GR | `InvHeaderSearch` + pageable | `Page<InvHeaderDTO>` |
| Create/update GR V1 | `InvHeaderDTO` | Entity `InvHeader` đã lưu |
| Create/update/detail GR V2 | `InvRequest {header, item}` | `InvResponse` hoặc `InvResponseV2` gồm header và items |
| Search PUT_AWAY | `WmsTaskSearch` + pageable | `Page<WmsTaskDTO>` |
| Create/update PUT_AWAY | `WmsTaskRequest {header, lines, deleteIds, showError}` | `WmsTaskResponse` |
| Header/lines PUT_AWAY | Path `id` | `WmsTaskDTO` hoặc `List<WmsTaskLineDTO>` |
| Delete REQ-GR/PUT_AWAY | Path `id` | Success rỗng; chỉ xóa vật lý bản nháp đủ điều kiện |
| Delete GR | Path `id` | Disable mềm `InvHeader`, không xóa vật lý |

`Page<T>` cung cấp nội dung trang và metadata phân trang. FE không dùng response
của API search như detail; khi mở form sửa phải gọi API detail/header/lines
tương ứng để lấy đủ dữ liệu.

### 2.2. Bản đồ API theo từng màn hình

Phần này là checklist triển khai màn hình. Các phần phía sau giải thích payload và dữ liệu sinh ra.

#### Màn hình A — Yêu cầu nhập hàng REQ-GR

| Nhóm chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Danh sách | `POST /wms/request/search` | Danh sách phân trang; body đặt `type=REQ-GR` |
| Đếm tab workflow | `GET /wms/request/count-task?type=REQ-GR` | Số tất cả/chờ duyệt/đã duyệt/việc cần làm |
| Tạo mới | `POST /wms/request` | Tạo header và lines REQ-GR |
| Detail đầy đủ | `GET /wms/request/{id}` | Trả `{header, lines}` |
| Detail theo mã | `GET /wms/request/code/{code}` | Mở từ mã/deep link |
| Header riêng | `GET /wms/request/{id}/header` | Tải header và workflow config |
| Lines riêng | `GET /wms/request/{id}/lines` | Tải lưới chi tiết; hỗ trợ `pendingOnly` |
| Sửa cả phiếu | `PUT /wms/request/{id}` | Sửa header, thêm/sửa line, xóa line bằng `deleteIds` |
| Sửa riêng lines | `PUT /wms/request/{id}/lines` | Chỉ thêm/sửa; không xóa |
| Xóa phiếu nháp | `DELETE /wms/request/{id}` | Xóa vật lý khi `status=5` |
| Gửi duyệt | `PUT /wms/request/start-request/{id}` | NEW → PENDING; ghi PO ref usage nếu có |
| Duyệt workflow | `POST /wms/request/finish-request?status=1` | Body `WorkflowRequest`; PENDING → APPROVED/IN_PROGRESS |
| Từ chối workflow | `POST /wms/request/finish-request?status=3` | Body `WorkflowRequest`; PENDING → REJECTED/CANCELLED |
| Hủy yêu cầu duyệt | `PUT /wms/request/cancel-request?status=4` | Body `WorkflowRequest`; NEW/PENDING → CANCELLED |
| Đóng phần chưa nhận | `POST /wms/request/{id}/close-inbound-partial` | APPROVED/IN_PROGRESS đã nhập một phần → CLOSED_PARTIAL |
| Export dataset | `POST /wms/request/export` | Body dùng cùng search DTO |

Tham chiếu nguồn khi tạo REQ-GR:

- REQ-GR mode `DIRECT` không cần chứng từ nguồn.
- REQ-GR mode `PO` lưu `refType=PO`, `refHeaderCode` và `refId` trên từng line.
- Trong package WMS hiện không còn API `/reference-headers` hoặc `/reference-lines`.
- API tìm PO header/line thuộc PO service/client, không nằm trong `scm-inv-service`; FE không được gọi một endpoint WMS không tồn tại.
- Sau khi FE chọn PO, payload REQ-GR mang ID/code nguồn; backend ghi `ref_usage` khi gọi `start-request`.

#### Màn hình B — Nhập kho GR

Màn hình này dùng Inventory Core để CRUD chứng từ và dùng WMS để chọn REQ-GR.

| Nhóm chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Danh sách GR | `POST /inv-header/list/search` | Phân trang, body filter `transactions=["GR"]` |
| Đếm tab workflow | `GET /inv-header/count-task?transaction=GR` | Badge trạng thái GR |
| Tạo V1 | `POST /inv-header` | Body `InvHeaderDTO`, có thể chứa `transactions` |
| Tạo V2 | `POST /inv-header/create` | Body `InvRequest {header, item}` |
| Header detail V1 | `GET /inv-header/{id}` | Chỉ `InvHeaderDTO` |
| Detail V2 | `GET /inv-header/v2/{id}` | Header và danh sách items |
| Sửa V1 | `PUT /inv-header/{id}` | Body `InvHeaderDTO` |
| Sửa V2 | `PUT /inv-header/update/{id}` | Body `InvRequest` |
| Disable | `DELETE /inv-header/{id}` | Đổi trạng thái inactive, không xóa vật lý |
| Enable lại | `PUT /inv-header/{id}/enable` | Đưa chứng từ về active |
| Detail một giao dịch | `GET /inv-transaction/{transactionId}` | Xem một dòng GR |
| Toàn bộ dòng GR | `GET /inv-transaction/inv-header/{headerId}` | Trả tất cả transaction |
| Dòng GR phân trang | `POST /inv-transaction/inv-header/{headerId}/search` | Body `BasicSearch` và pageable |
| Dòng GR không phân trang | `POST /inv-transaction/inv-header/{headerId}/list` | Body `BasicSearch` |
| Lưu lưới giao dịch | `PUT /inv-transaction/process-save/{headerId}` | Thêm/sửa/xóa line qua `TransactionRequest` |
| Gửi duyệt GR | `PUT /inv-header/start-request/{id}` | NEW → PENDING, kiểm tra REQ-GR remaining |
| Hủy workflow | `PUT /inv-header/cancel-request?status=4` | Body `WorkflowRequest` |
| Hoàn tất workflow | `POST /inv-header/finish-request?status=1` | Approved mới ghi tăng tồn |
| Tạo chứng từ hủy | `POST /inv-header/create/cancel-document` | Body là tập ID chứng từ cần hủy |
| Import | `POST /inv-header/import-data` | Import chứng từ GR |
| Export dataset | `POST /inv-header/export` | Body `InvHeaderSearch` |
| Export file theo handler | `POST /inv-header/export-data` | Body `ExportRequest` |
| Tham chiếu REQ-GR header | `POST /wms/request/available-inbound/search` | Chỉ REQ-GR approved còn giao dịch |
| Tham chiếu REQ-GR lines | `GET /wms/request/available-inbound/{requestId}/lines` | Chỉ line còn nhận |

Không dùng đồng thời cặp V1 và V2 trong cùng một form. Chọn một contract nhất quán:

- V1: `POST/PUT /inv-header` và API transaction riêng.
- V2: `POST /inv-header/create`, `PUT /inv-header/update/{id}`, `GET /inv-header/v2/{id}`.

Payload search GR:

```http
POST /inv-header/list/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "#",
  "transactions": ["GR"],
  "tranTypes": ["IN"],
  "statuses": [-1],
  "statusWork": -1,
  "checkFromDate": false,
  "checkToDate": false
}
```

Khác với `WmsRequestSearch`, `InvHeaderSearch` thực sự dùng các field số nhiều `transactions`, `tranTypes`, `statuses`.

Payload lưu riêng lưới giao dịch:

```http
PUT /inv-transaction/process-save/8001
```

```json
{
  "showError": true,
  "restore": false,
  "type": "IN",
  "configWarehouse": "WAREHOUSE",
  "deleteIds": [8102],
  "transactions": [
    {
      "id": 8101,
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

#### Màn hình C — Cất hàng PUT_AWAY

| Nhóm chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Danh sách task | `POST /wms/task/search` | Filter `taskType=PUT_AWAY`, có phân trang |
| Đếm tab workflow | `GET /wms/task/count-task?taskType=PUT_AWAY` | Badge task |
| Tạo thủ công | `POST /wms/task` | Tạo header và lines |
| Sinh từ GR | `POST /wms/task/generate-putaway/{grCode}` | Tạo task theo giao dịch GR còn lại |
| Detail đầy đủ | `GET /wms/task/{id}` | Header và lines |
| Header riêng | `GET /wms/task/{id}/header` | Header/workflow |
| Lines riêng | `GET /wms/task/{id}/lines` | Lưới task lines |
| Cập nhật | `PUT /wms/task/{id}` | Chỉ `status=NEW` và `state=NEW`; xóa line bằng `deleteIds` |
| Xóa task nháp | `DELETE /wms/task/{id}` | Chỉ `status=NEW`, `state=NEW` và chưa có số lượng thực hiện |
| Tìm GR tham chiếu | `POST /wms/task/available-put-away/search` | GR approved còn quantity |
| Lấy dòng GR tham chiếu | `GET /wms/task/available-put-away/{headerId}/lines` | Giao dịch GR còn quantity |
| Giao nhân viên | `PUT /wms/task/{id}/assign?operatorId=...` | Chỉ gán người thực hiện |
| Bắt đầu | `PUT /wms/task/start-request/{id}` | Pre-process, tạo workflow, chuyển `status=PENDING`, `state=IN_PROGRESS` |
| Duyệt workflow | `POST /wms/task/finish-request?status=1` | Chuyển sang APPROVED; PUT_AWAY đủ vị trí đích sẽ tự execute phần còn lại |
| Execute | `POST /wms/task/{id}/execute` | Mobile/Web xác nhận thực tế sau duyệt khi task còn dòng chưa có vị trí đích |
| Execute tương thích | `PUT /wms/task/{id}/execute` | Cùng xử lý như POST |
| Từ chối workflow | `POST /wms/task/finish-request?status=3` | Body `WorkflowRequest`; chặn task đã COMPLETED |
| Hủy yêu cầu duyệt | `PUT /wms/task/cancel-request?status=4` | Body `WorkflowRequest`; hủy task hợp lệ |
| Export dataset | `POST /wms/task/export` | Body `WmsTaskSearch` |

PUT_AWAY cho phép `fromLocationId = toLocationId`, nhưng không dùng nguồn này để trừ
tồn vật lý. Khi hoàn tất, backend luôn tạo hoặc cộng dồn `item_location` tại vị trí
đích và ghi lịch sử `INCREASE`; không có cơ chế no-op chỉ vì nguồn và đích trùng nhau.
Nhiều dòng phân bổ trùng vị trí trong cùng lần duyệt được cộng dồn vào một bản
ghi `item_location`; mỗi dòng vẫn có lịch sử riêng để truy vết. Quy tắc này chỉ
áp dụng cho PUT_AWAY, không áp dụng cho PICKING hoặc TRANSFER.

Một giao dịch GR có thể được tách thành nhiều dòng PUT_AWAY, ví dụ
20 và 30 cùng một vị trí, 40 ở vị trí khác. Backend không giới hạn
số dòng hay cấm trùng vị trí; chỉ chặn khi tổng số lượng của các task
đang hoạt động và lần thực hiện hiện tại vượt số lượng GR gốc.

Với PUT_AWAY, backend luôn lưu `wms_task_line.ref_type=GR`; FE không bắt buộc
truyền `refType`. API dòng GR tham chiếu cũng trả `refType=GR`. Dữ liệu cũ
có `ref_type=null` được tự chuẩn hóa trước `validateSourceLine` khi duyệt.

#### Thứ tự gọi API Inbound theo màn hình

```mermaid
sequenceDiagram
    participant R as "Màn hình REQ-GR"
    participant G as "Màn hình GR"
    participant P as "Màn hình PUT_AWAY"

    R->>R: POST /wms/request/search
    R->>R: POST /wms/request
    R->>R: PUT /wms/request/start-request/{id}
    R->>R: POST /wms/request/finish-request?status=1<br/>{rootId: id}
    G->>G: POST /wms/request/available-inbound/search
    G->>G: GET /wms/request/available-inbound/{id}/lines
    G->>G: POST /inv-header hoặc /inv-header/create
    G->>G: PUT /inv-header/start-request/{id}
    G->>G: POST /inv-header/finish-request?status=1
    P->>P: POST /wms/task/available-put-away/search
    P->>P: GET /wms/task/available-put-away/{id}/lines
    P->>P: POST /wms/task
    P->>P: PUT /wms/task/start-request/{id}
    P->>P: POST /wms/task/finish-request?status=1
    alt "Kế hoạch đã có đủ vị trí đích"
        P->>P: Backend tự execute và ghi item_location/history
    else "Cần Mobile quét vị trí đích"
        P->>P: POST /wms/task/{id}/execute
    end
```

#### API danh mục dùng chung trên các form inbound

Các API này phục vụ combobox/autocomplete, không phải API tham chiếu chứng từ:

| Dữ liệu chọn | Method và endpoint | Input chính | Output dùng trên UI |
|---|---|---|---|
| Item | `POST /item/list/suggest` | `BasicSearch` | Danh sách item gợi ý |
| Item theo kho | `POST /item/list/suggest/{warehouseCode}` | `BasicSearch` | Item có thể dùng tại kho |
| Site | `POST /site/list/search` | `BasicSearch`, pageable | Trang site |
| Kho theo site | `POST /warehouse/site/{siteCode}/search` | `BasicSearch`, pageable | Trang warehouse |
| Kho theo quyền user | `GET /warehouse/by-user` | Query theo controller | Kho user được phép thao tác |
| Vị trí theo kho | `POST /warehouse-location/warehouse/{warehouseCode}/search` | Query `keyword`, `status` + pageable; không có body | Trang location |
| Lot theo item | `POST /lot/item/search` | `itemCode`, `warehouseCode`, `unit` | Lot hợp lệ của item |

Quy tắc phân biệt:

- API danh mục trả đối tượng để người dùng chọn mã.
- `available-inbound` trả REQ-GR còn số lượng để GR tham chiếu.
- `available-put-away` trả GR còn số lượng chưa cất để PUT_AWAY tham chiếu.

## 3. Tạo yêu cầu nhập REQ-GR

### 3.1. API tạo

```http
POST /wms/request
```

Mục đích: ghi nhận kế hoạch nhập, chưa làm tăng tồn.

```json
{
  "header": {
    "code": "REQ-GR-20260725-001",
    "type": "REQ-GR",
    "mode": "DIRECT",
    "orgId": 10001,
    "expectedDate": "2026-07-26T02:00:00Z",
    "supplier": "NCC-001",
    "description": "Nhận 100 EA nguyên vật liệu A"
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-RAW",
      "locationCode": "RECEIVING-01",
      "lotCode": "LOT-20260725-01",
      "reqQuantity": 100,
      "unit": "EA",
      "description": "Nhận theo lô nhà cung cấp"
    }
  ],
  "showError": true
}
```

`locationCode` là vị trí nhận dự kiến, không nhất thiết là vị trí cất cuối cùng.

### 3.2. Workflow

```http
PUT  /wms/request/start-request/{requestId}
POST /wms/request/finish-request?status=1  body {rootId: requestId}
POST /wms/request/finish-request?status=3  body {rootId: requestId}
```

Hệ thống còn giữ API approve/reject trực tiếp để tương thích client cũ. Cấu
hình workflow mới luôn dùng `finish-request`, không gọi hai lần cho cùng hành
động. Xem [Chuẩn API phê duyệt WMS](wms_workflow_api_standard.md).

REQ-GR chỉ là nguồn hợp lệ của GR khi đã duyệt, chưa hủy/đóng và còn dòng có `availableQuantity > 0`.

### 3.3. Dữ liệu tạo ra

| Bảng | Dữ liệu minh họa | Tác dụng |
|---|---|---|
| `wms_request_header` | `id=7001`, `code=REQ-GR-...`, `type=REQ-GR`, `state=NEW` | Header kế hoạch nhận |
| `wms_request_line` | `id=7101`, `header_id=7001`, `req_quantity=100`, `executed_quantity=0` | Nhu cầu theo item/kho/lot |

Tên cột vật lý có thể thay đổi theo migration; quan hệ ID và ý nghĩa nghiệp vụ là phần bắt buộc.

### 3.4. API đầy đủ cho màn hình quản lý REQ-GR

| Chức năng màn hình | API | Lưu ý |
|---|---|---|
| Danh sách có phân trang | `POST /wms/request/search` | Filter `type=REQ-GR` |
| Tạo mới | `POST /wms/request` | Tạo header và lines |
| Mở detail | `GET /wms/request/{id}` | Có thể dùng `pendingOnly` |
| Mở theo mã | `GET /wms/request/code/{code}` | Dùng từ deep link |
| Chỉ tải header | `GET /wms/request/{id}/header` | Phục vụ workflow |
| Chỉ tải lưới dòng | `GET /wms/request/{id}/lines` | Lazy-load |
| Cập nhật toàn phiếu | `PUT /wms/request/{id}` | Chỉ bản nháp `NEW`; hỗ trợ `deleteIds` |
| Lưu riêng lưới dòng | `PUT /wms/request/{id}/lines` | Chỉ thêm/sửa, không xóa dòng |
| Xóa vật lý phiếu nháp | `DELETE /wms/request/{id}` | Chỉ `status=5` NEW |
| Gửi duyệt | `PUT /wms/request/start-request/{id}` | Ghi PO ref usage nếu có |
| Duyệt/từ chối | `POST /wms/request/finish-request?status=1|3` | Callback workflow, ID nằm trong body `rootId` |
| Hủy yêu cầu duyệt | `PUT /wms/request/cancel-request?status=4` | Không dùng cho approved |
| Badge workflow | `GET /wms/request/count-task?type=REQ-GR` | Không thay danh sách |
| Dataset export | `POST /wms/request/export` | Body là search DTO |

Ví dụ cập nhật và xóa một dòng:

```http
PUT /wms/request/7001
```

```json
{
  "header": {
    "type": "REQ-GR",
    "mode": "DIRECT",
    "orgId": 10001,
    "expectedDate": "2026-07-27T02:00:00Z",
    "supplier": "NCC-001",
    "description": "Đổi lịch nhận"
  },
  "lines": [
    {
      "id": 7101,
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-RAW",
      "locationCode": "RECEIVING-01",
      "lotCode": "LOT-20260725-01",
      "reqQuantity": 90,
      "unit": "EA"
    }
  ],
  "deleteIds": [7102],
  "showError": true
}
```

Chỉ ID trong `deleteIds` bị xóa. Không gửi một line không có nghĩa line đó tự bị xóa.

`DELETE /wms/request/{id}` xóa vật lý cả header và lines, vì vậy FE chỉ hiện nút Xóa ở phiếu nháp và cần hộp xác nhận mã phiếu. Phiếu PENDING dùng `cancel-request` hoặc `finish-request?status=3`; phiếu APPROVED không được xóa hoặc hủy bằng các API này.

Với hủy chứng từ GR ở Layer 2, backend chỉ cho duyệt khi chưa có số lượng PUT_AWAY
đã thực hiện. Task cất hàng chưa chạy sẽ được đóng; không giảm `item_location` vì GR
không sinh tồn vị trí. Nếu đã cất một phần, API trả lỗi trạng thái task để không đảo
tồn cấp kho khi tồn vật lý đã được phân bổ xuống vị trí.

Chi tiết mọi endpoint và workflow callback xem [Danh mục API WMS](wms_api_catalog.md).

## 4. Màn hình nhập kho chọn REQ-GR

### 4.1. Tìm header còn khả dụng

```http
POST /wms/request/available-inbound/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "REQ-GR-20260725",
  "type": "REQ-GR",
  "mode": "DIRECT",
  "status": 1
}
```

`WmsRequestSearch` dùng `status` số ít. Chỉ dùng `modes` khi truyền danh sách mode; không gửi `statuses`.

Response minh họa:

```json
{
  "id": 7001,
  "code": "REQ-GR-20260725-001",
  "type": "REQ-GR",
  "mode": "DIRECT",
  "warehouseCode": "WH-RAW",
  "status": 1,
  "state": "IN_PROGRESS",
  "availableLineCount": 1,
  "availableQuantity": 40,
  "requestedQuantity": 100
}
```

API đã lọc giao dịch còn lại. FE không dùng `/wms/request/search` rồi tự tính remaining.

### 4.2. Lấy dòng còn nhận

```http
GET /wms/request/available-inbound/{requestId}/lines
```

```json
[
  {
    "id": 7101,
    "targetLineId": null,
    "itemId": 101,
    "itemCode": "ITEM-001",
    "itemName": "Nguyên vật liệu A",
    "reqQuantity": 100,
    "executedQuantity": 60,
    "availableQuantity": 40,
    "unit": "EA",
    "siteId": 201,
    "siteCode": "SITE-HCM",
    "warehouseId": 301,
    "warehouseCode": "WH-RAW",
    "locationId": 401,
    "locationCode": "RECEIVING-01",
    "lotId": 501,
    "lotCode": "LOT-20260725-01"
  }
]
```

`id=7101` là ID dòng REQ-GR; FE giữ nó để truyền vào `refId` của giao dịch GR.
Các master nguồn luôn đi theo cặp ID/code để FE vừa hiển thị mã vừa kiểm tra và truyền đúng ID.

### 4.3. Tạo GR tham chiếu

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
  "currency": "VND",
  "transDate": "2026-07-25T08:00:00Z",
  "documentDate": "2026-07-25T08:00:00Z",
  "description": "Nhận đợt 1",
  "transactions": [
    {
      "refId": 7101,
      "refHeaderCode": "REQ-GR-20260725-001",
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-RAW",
      "locationCode": "RECEIVING-01",
      "quantity": 60,
      "unit": "EA",
      "lotCode": "LOT-20260725-01"
    }
  ]
}
```

Backend kiểm tra lại nguồn, chiều item/site/warehouse/lot, số dương, company và remaining. Danh sách trên UI chỉ là snapshot.

### 4.4. Dữ liệu sau GR

Giả sử ghi sổ 60/100:

| Vùng dữ liệu | Kết quả minh họa |
|---|---|
| `inv_header` | GR `id=8001`, tham chiếu `REQ-GR-...` |
| `inv_transaction` | `id=8101`, `ref_id=7101`, `quantity=60` |
| `wms_request_line` | `executed_quantity=60`, còn nhận `40` |
| Sổ tồn lõi | Tăng `60 EA` cấp kho, đúng lot; chưa tạo `item_location/history` |
| `wms_request_header` | `IN_PROGRESS`; đủ 100 mới `COMPLETED` |

GR nháp chưa được coi là đã nhập kho. Chỉ workflow/post hợp lệ của Inventory Core mới ghi tăng tồn và executed.

### 4.4. Đóng phần chưa nhận còn lại

Khi REQ-GR yêu cầu 10, GR đã duyệt thực nhận 8 và doanh nghiệp xác nhận không
nhận 2 còn lại:

```http
POST /wms/request/7001/close-inbound-partial
```

```json
{
  "reasonCode": "SUPPLIER_SHORT_DELIVERY",
  "reason": "Nhà cung cấp xác nhận không giao 2 sản phẩm còn lại"
}
```

Kết quả được giữ để audit:

```text
reqQuantity       = 10
executedQuantity  = 8
cancelledQuantity = 2
remaining         = 10 - 8 - 2 = 0
header.status     = APPROVED
header.state      = CLOSED_PARTIAL
```

Chỉ được đóng khi đã nhập thực tế một phần, còn quantity và không có GR
`NEW/PENDING` đang tham chiếu. Sau khi đóng, phiếu vẫn xuất hiện tại màn hình
REQ-GR để tra cứu nhưng bị loại khỏi `available-inbound`; backend cũng từ chối
mọi GR mới dùng snapshot cũ. Nếu REQ-GR tham chiếu PO, ref usage được đối soát
về quantity đã thực nhận thay vì hủy toàn bộ lịch sử.

Đóng thiếu và duyệt GR cùng khóa nguồn
`lock:company_id:{cid}:wms_source:REQ-GR:{requestCode}`. Vì vậy nhiều node không
thể vừa đóng phần còn lại vừa duyệt một GR của cùng REQ-GR. Việc lấy nhiều khóa
được retry tối đa 2 lần sau lần đầu; business exception không bị chạy lại.
Request đóng lặp sau khi phiếu đã `CLOSED_PARTIAL` trả lại trạng thái hiện có và
không cập nhật quantity hoặc PO ref usage lần nữa. Redisson watchdog tự gia hạn
khóa trong khi transaction còn chạy, thay cho lease cố định 30 giây.

Hai trường hợp không dùng API này:

- chưa nhận gì: dùng luồng hủy nghiệp vụ phù hợp;
- đã GR đủ rồi mới trả hàng: tạo chứng từ trả hàng/đảo tồn, không ghi
  `cancelledQuantity` trên REQ-GR.

## 5. Màn hình cất hàng chọn GR

### 5.1. Tìm GR còn cần cất

```http
POST /wms/task/available-put-away/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "GR-20260725",
  "taskType": "PUT_AWAY",
  "status": 1
}
```

Response minh họa:

```json
{
  "id": 8001,
  "code": "GR-20260725-001",
  "status": 1,
  "availableLineCount": 1,
  "receivedQuantity": 60,
  "allocatedQuantity": 20,
  "availableQuantity": 40
}
```

`allocatedQuantity` là phần đã đưa vào task cất hàng còn hiệu lực.

### 5.2. Lấy giao dịch GR còn có thể cất

```http
GET /wms/task/available-put-away/{grHeaderId}/lines
```

```json
[
  {
    "id": 8101,
    "headerId": 8001,
    "headerCode": "GR-20260725-001",
    "itemId": 10001,
    "itemCode": "ITEM-001",
    "itemName": "Nguyên vật liệu A",
    "siteId": 20001,
    "siteCode": "SITE-HCM",
    "warehouseId": 30001,
    "warehouseCode": "WH-RAW",
    "locationId": 40001,
    "locationCode": "RECEIVING-01",
    "lotId": 50001,
    "lotCode": "LOT-20260725-01",
    "receivedQuantity": 60,
    "allocatedQuantity": 20,
    "availableQuantity": 40,
    "unit": "EA"
  }
]
```

`id=8101` là ID giao dịch GR và dùng làm `refId` của dòng task.

### 5.3. Sinh hoặc tạo PUT_AWAY

Nếu thủ công:

```http
POST /wms/task/generate-putaway/{grCode}
```

Hoặc tạo task và chọn đích cất:

```http
POST /wms/task
```

```json
{
  "header": {
    "taskType": "PUT_AWAY",
    "orgId": 10001,
    "operatorId": "putaway.01",
    "description": "Cất hàng khu nguyên vật liệu"
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-RAW",
      "lotCode": "LOT-20260725-01",
      "toLocationCode": "A-01-02-03",
      "quantity": 40,
      "unit": "EA",
      "refType": "GR",
      "refHeaderCode": "GR-20260725-001",
      "refLineId": 8101,
      "refId": 8101,
      "description": "Không xếp chồng quá ba pallet"
    }
  ]
}
```

Mã vị trí đích được resolve thành ID khi lưu; response trả lại cả ID/code. Backend bỏ
qua from location do FE gửi và tự lấy `InvTransaction.locationId` của GR qua `refId`.
GR không location thì `from_location_id` được phép null. Tạo task chỉ dành phần nguồn
cho công việc, chưa sinh tồn vật lý.

### 5.4. Dữ liệu tạo ra

| Bảng | Dữ liệu minh họa |
|---|---|
| `wms_task` | `id=9001`, `task_type=PUT_AWAY`, `org_id=10001`, `state=NEW` |
| `wms_task_line` | `id=9101`, `ref_id=8101`, `from_location_id=40001`, `to_location_id=40002`, `quantity=40`, `executed_quantity=0` |

### 5.5. CRUD màn hình quản lý PUT_AWAY

| Chức năng | API | Điều kiện |
|---|---|---|
| Danh sách | `POST /wms/task/search` | Filter `taskType=PUT_AWAY` |
| Tạo thủ công | `POST /wms/task` | Logistics đã bật |
| Detail | `GET /wms/task/{id}` | Header và lines |
| Header/lines riêng | `GET /wms/task/{id}/header`, `GET /wms/task/{id}/lines` | Lazy-load |
| Cập nhật | `PUT /wms/task/{id}` | Chỉ `status=NEW`, `state=NEW` |
| Xóa vật lý | `DELETE /wms/task/{id}` | Chỉ task nháp chưa thực hiện |
| Giao người làm | `PUT /wms/task/{id}/assign` | Query `operatorId` |
| Bắt đầu | `PUT /wms/task/start-request/{id}` | Chạy pre-process nguồn, tạo workflow và chuyển sang chờ duyệt |
| Duyệt/từ chối workflow | `POST /wms/task/finish-request?status=1|3` | Body `WorkflowRequest`; duyệt PUT_AWAY đủ vị trí sẽ tự ghi nhận di chuyển |
| Execute | `POST /wms/task/{id}/execute` | Mảng execution sau duyệt, dùng khi Mobile/Web phải xác nhận vị trí hoặc số lượng thực tế |
| Đếm/export | `GET /wms/task/count-task`, `POST /wms/task/export` | Phục vụ tab và xuất |

Khi cập nhật task, line chỉ bị xóa nếu ID nằm trong `deleteIds`. `DELETE /wms/task/{id}` không dùng để hoàn tác hàng đã cất; task đã thực hiện phải đi luồng reject/cancel/điều chỉnh được thiết kế.

Sau khi xóa task `NEW`, task lines không còn giữ quantity của GR. Sau khi task bị
`CANCELLED/REJECTED`, các phép tính nguồn cũng phải loại task đó. Vì vậy header/dòng GR
còn số lượng phải xuất hiện lại tại `available-put-away` để người dùng kéo tiếp.
Task `COMPLETED` không được trả quantity về nguồn.

Endpoint `generate-putaway/{grCode}` tìm task theo tham chiếu GR. Nếu còn task hiệu lực
thì trả task đó để giữ idempotency; nếu task cũ đã `CANCELLED/REJECTED` thì tính lại
quantity còn khả dụng và sinh task mã retry `...-R...`. Generate được khóa theo
company + GR xuyên suốt transaction để không tạo task trùng.

## 6. Mobile giao việc và thực thi

### 6.1. API

```http
PUT  /wms/task/{taskId}/assign?operatorId=mobile.user
GET  /wms/task/{taskId}
GET  /wms/task/{taskId}/header
GET  /wms/task/{taskId}/lines
POST /wms/task/{taskId}/execute
```

Payload execute:

```json
[
  {
    "taskLineId": 9101,
    "actualLotCode": "LOT-20260725-01",
    "toLocationCode": "A-01-02-03",
    "actualQuantity": 20,
    "idempotencyKey": "PDA-PUT-20260725-000001",
    "comments": "Cất pallet thứ nhất"
  }
]
```

Mobile tạo khóa mới cho thao tác mới. Khi timeout, retry đúng payload và cùng khóa; không sinh khóa khác chỉ vì chưa nhận response.

### 6.2. Dữ liệu sau execute

Sau lần đầu cất 20/40:

| Vùng dữ liệu | Kết quả |
|---|---|
| `wms_task_line` | `executed_quantity=20` |
| `wms_task` | `state=IN_PROGRESS` |
| Execution ledger | Ghi một lần theo `idempotencyKey` |
| Tồn vị trí | Không giảm nguồn; tạo/cộng 20 ở `A-01-02-03` |
| Lot transaction | Lưu dấu vết lot/vị trí thực tế |
| Tổng tồn kho | Vẫn là 60 |

Đủ 40 thì line/task thành `COMPLETED`. Retry cùng khóa không tăng lần hai.

## 7. API theo màn hình

| Màn hình | API | Công dụng |
|---|---|---|
| Quản lý REQ-GR | `POST /wms/request/search` | Tìm toàn bộ yêu cầu |
| Chi tiết REQ-GR | `GET /wms/request/{id}` | Xem header và lines |
| GR chọn yêu cầu | `POST /wms/request/available-inbound/search` | Chỉ header còn nhận |
| GR chọn dòng | `GET /wms/request/available-inbound/{id}/lines` | Chỉ dòng còn nhận |
| Cất hàng chọn GR | `POST /wms/task/available-put-away/search` | Chỉ GR còn có thể cất |
| Cất hàng chọn dòng | `GET /wms/task/available-put-away/{id}/lines` | Chỉ giao dịch còn có thể cất |
| Điều phối/Mobile | `POST /wms/task/search` | Danh sách task |
| Thực thi | `GET /wms/task/{id}` | Detail task |

## 8. Xử lý lỗi

| Tình huống | FE/Mobile xử lý |
|---|---|
| Nguồn hết khả dụng | Báo dữ liệu thay đổi và reload |
| Vượt remaining | Refresh số còn lại và yêu cầu sửa |
| Sai vị trí/lot | Yêu cầu quét hoặc chọn lại |
| Task đã hoàn tất/hủy | Đóng execute và reload inbox |
| Retry | Dùng lại idempotency key |
| Chưa bật Layer 2 | Hiển thị lỗi cấu hình, không fallback âm thầm |

## 9. Checklist nghiệm thu

- REQ-GR nháp không xuất hiện trong nguồn GR.
- Header hết dòng khả dụng không xuất hiện.
- Nhận từng phần cập nhật đúng executed/available.
- Hai request đồng thời không nhận vượt yêu cầu.
- GR tăng tồn đúng một lần.
- GR hết số có thể cất không xuất hiện ở PUT_AWAY.
- Hai task đồng thời không vượt số giao dịch GR còn lại.
- Task detail trả đủ from/to location ID/code, lot và reference.
- Execute từng phần giữ `IN_PROGRESS`; đủ mới `COMPLETED`.
- Retry cùng idempotency key không ghi lần hai.
- PUT_AWAY chỉ đổi vị trí/trace, không tăng tổng tồn.

## 10. GR không có vị trí và backlog phân bổ cất hàng tự động

Hành vi hiện tại hỗ trợ cả hai loại dòng GR:

- Có hoặc không có `locationId/locationCode`: GR chỉ tăng tồn chính thức cấp kho;
  không tạo `item_location/history` và không chặn duyệt chỉ vì thiếu location.

Nếu `putAwayCreationMode=AUTO_CREATE`, backend luôn thử sinh task sau commit duyệt GR.
Khi mọi dòng có location, location GR được dùng làm đích mặc định và task tự hoàn tất.
Nếu có dòng không location, task vẫn được tạo ở trạng thái `NEW` để người dùng chọn
đích; backend không đoán vị trí. Hủy GR không tác động `item_location` và bị chặn nếu
PUT_AWAY liên quan đã có số lượng thực hiện.

Phần backlog còn lại không phải tự tạo vị trí nhận, mà là tự đề xuất vị trí đích.
Luồng hiện tại đã cho phép GR không location và tạo task `NEW` để người dùng chọn đích.

Creation mode và allocation strategy là hai quyết định độc lập:

- `putAwayCreationMode`: `AUTO_CREATE` hoặc `MANUAL_CREATE`, quyết định cách sinh task.
- Cấu hình tương lai `putAwayAllocationMode` (tên dự kiến): `MANUAL_SELECT` hoặc
  `AUTO_ALLOCATE`, quyết định người dùng chọn hay backend tự chọn `toLocationId`.
- Cấu hình tương lai `putAwayStrategyCode`: chọn bộ luật phân bổ có version/effective date.

Với `AUTO_CREATE + AUTO_ALLOCATE`, sau commit duyệt GR backend sẽ sinh task, chạy
strategy, tự duyệt/thực hiện nếu phân bổ đủ, rồi mới tạo/cộng `item_location` và history
`INCREASE`. Nếu không tìm đủ vị trí/capacity, task phải giữ `NEW` để xử lý tay; không
rollback GR đã duyệt và không ghi tồn vị trí dở dang.

### Hướng mở rộng — Tự đề xuất vị trí đích

Bổ sung Put-away Strategy trả về vị trí đề xuất dựa trên:

- kho, zone và loại vị trí được phép;
- loại hàng, điều kiện bảo quản và quy tắc tương thích;
- sức chứa khả dụng;
- ưu tiên vị trí đang chứa cùng item/lô;
- FIFO/FEFO và thứ tự ưu tiên do khách hàng cấu hình.

Kết quả đề xuất phải được kiểm tra lại tại thời điểm tạo/execute task vì sức chứa
có thể thay đổi đồng thời. Dù chọn tự động, việc duyệt GR chỉ tạo PUT_AWAY; không
tự execute hoặc ghi nhận hàng đã di chuyển khi chưa có xác nhận vật lý.
