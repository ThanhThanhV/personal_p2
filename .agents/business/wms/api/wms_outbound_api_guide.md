# Hướng dẫn API WMS Outbound — Phase 1 đến 4

> Phạm vi riêng: `REQ-GI → giữ hàng → GI claim → PICKING → ghi sổ GI → đóng/đối soát`.
> Không mô tả REQ-GR, GR hay PUT_AWAY.
>
> Tài liệu này là hợp đồng API theo từng màn hình: danh sách, tạo, sửa, xóa,
> detail, workflow và tham chiếu. Ví dụ xuyên suốt và dữ liệu thay đổi tại từng
> bảng xem [Luồng và dữ liệu mẫu WMS Outbound](../flows/wms_outbound_flow_and_data.md).

## 1. Tổng quan

```mermaid
flowchart LR
    A["Phase 1<br/>REQ-GI"] --> B["Gửi duyệt<br/>giữ hàng"]
    B --> C["Approve REQ-GI"]
    C --> D["Phase 2<br/>Tạo GI nháp"]
    D --> D2["Gửi duyệt GI<br/>claim reservation"]
    D2 --> E["Phase 3<br/>PICKING"]
    E --> F["Ghi sổ GI"]
    F --> G["Trừ tồn thực tế"]
    H["Phase 4<br/>Amendment / Variance"] -. "điều chỉnh có phê duyệt" .-> C
    H -. "điều chỉnh có phê duyệt" .-> D
    G --> I["Hoàn tất hoặc đóng thiếu"]
```

| Thời điểm | Reservation | Tồn thực tế |
|---|---:|---:|
| Tạo REQ-GI nháp | Chưa đổi | Chưa đổi |
| Gửi duyệt REQ-GI (`start-request`) | Tăng phần giữ | Chưa đổi |
| Approve REQ-GI | Giữ nguyên reservation, chốt approved | Chưa đổi |
| Tạo GI nháp tham chiếu | Chưa đổi reservation | Chưa đổi |
| Gửi duyệt GI (`/inv-header/start-request`) | Claim phần giữ, không cộng lần hai | Chưa đổi |
| Picking | Ghi nhận lấy hoặc chuyển staging | Chưa xuất khỏi doanh nghiệp |
| Ghi sổ GI | Giải phần giữ tương ứng | Giảm |

## 2. Điều kiện trước khi dùng

- `enableRequestPlanning=true`.
- `enableAllocation=true`.
- `enableWarehouseLogistics=true` nếu bắt buộc picking.
- `pickingCreationMode=AUTO_CREATE` hoặc `MANUAL_CREATE`.
- `pickingLocationMode=CONFIRM_ONLY` hoặc `MOVE_TO_STAGING`.
- Header: `cid`, `uid`, `Content-Type: application/json`.

### 2.1. Phân loại GI trước khi gọi API PICKING

Chỉ gọi API sinh/execute PICKING khi GI được phân loại `LOCAL_WMS`:

| Trường hợp | Có PICKING? | Ghi chú |
|---|---:|---|
| GI tạo từ REQ-GI | Có | Claim reservation khi gửi duyệt |
| GI trực tiếp trên màn hình Inventory | Có, nếu bật Layer 2 | Có thể auto-create hoặc tạo tay |
| GI PO/SO/POS/hệ thống ngoài | Không mặc định | Không làm hỏng luồng tích hợp đang chạy |
| GI tích hợp có `data.wmsExecutionMode=LOCAL_WMS` | Có | Bên gửi chủ động giao kho nội bộ thực hiện |
| GI/GR có `refType=DOCUMENT-CANCEL` | Không sinh PICKING cho chứng từ đảo | Inventory Core xử lý đảo số liệu |
| GI sync có `syncAuto=true` | Không tạo REQ-GI/PICKING hậu kỳ | Chứng từ đã được ghi sổ |

Ví dụ PO gửi lệnh trả hàng để kho nội bộ thực hiện:

```json
{
  "header": {
    "transaction": "GI",
    "transType": "GI-RET",
    "application": "scm-po-service",
    "syncAuto": false,
    "refCode": "PO-2026-0001",
    "data": {
      "wmsExecutionMode": "LOCAL_WMS"
    }
  }
}
```

Nếu `wmsExecutionMode` sai hoặc cố truyền `REVERSAL`, API từ chối; không tự rơi về
`DIRECT`. FE cũng không được tự thêm mode này cho chứng từ đã đến từ hệ thống ngoài.

### 2.2. Quy ước input/output để làm màn hình

Tất cả kết quả được bọc bởi response chuẩn của nền tảng qua `ResponseUtils`.
Bảng dưới mô tả phần dữ liệu nghiệp vụ nằm trong response thành công:

| Nhóm API | Input | Dữ liệu nghiệp vụ trả về |
|---|---|---|
| Search REQ-GI | `WmsRequestSearch` + `page`, `size`, `sort` | `Page<WmsRequestHeaderDTO>` |
| Create/update REQ-GI | `WmsRequest {header, lines, deleteIds, showError}` | `WmsRequestResponse` gồm header đã lưu và thông tin lỗi theo dòng |
| Detail REQ-GI | Path `id` hoặc `code`; tùy chọn `pendingOnly` | `WmsRequest {header, lines}` |
| Outbound summary | Path `requestId` | `WmsOutboundSummaryDTO` gồm requested/reserved/claimed/picked/issued |
| Search GI | `InvHeaderSearch` + pageable | `Page<InvHeaderDTO>` |
| Create/update GI V1 | `InvHeaderDTO` | Entity `InvHeader` đã lưu |
| Create/update/detail GI V2 | `InvRequest {header, item}` | `InvResponse` hoặc `InvResponseV2` gồm header và items |
| Search PICKING | `WmsTaskSearch` + pageable | `Page<WmsTaskDTO>` |
| Create/update PICKING | `WmsTaskRequest {header, lines, deleteIds, showError}` | `WmsTaskResponse` |
| Header/lines PICKING | Path `id` | `WmsTaskDTO` hoặc `List<WmsTaskLineDTO>` |
| Delete REQ-GI/PICKING | Path `id` | Success rỗng; chỉ xóa vật lý khi còn là bản nháp |
| Delete GI | Path `id` | Disable mềm `InvHeader`, không xóa vật lý |

Danh sách chỉ mang dữ liệu phục vụ lưới. Khi mở form sửa, FE phải gọi
detail/header/lines tương ứng; không suy diễn rằng một dòng search đã đủ toàn bộ
line và cấu hình workflow.

### 2.3. Bản đồ API theo từng màn hình

#### Màn hình A — Yêu cầu xuất hàng REQ-GI

| Nhóm chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Danh sách | `POST /wms/request/search` | Phân trang; body đặt `type=REQ-GI` |
| Đếm tab workflow | `GET /wms/request/count-task?type=REQ-GI` | Badge tất cả/chờ duyệt/đã duyệt |
| Tạo mới | `POST /wms/request` | Tạo header và lines, chưa giữ tồn |
| Detail đầy đủ | `GET /wms/request/{id}` | Trả `{header, lines}` |
| Detail theo mã | `GET /wms/request/code/{code}` | Mở từ mã/deep link |
| Header riêng | `GET /wms/request/{id}/header` | Header và workflow config |
| Lines riêng | `GET /wms/request/{id}/lines` | Lưới chi tiết, hỗ trợ `pendingOnly` |
| Sửa cả phiếu | `PUT /wms/request/{id}` | Chỉ NEW; xóa line bằng `deleteIds` |
| Sửa riêng lines | `PUT /wms/request/{id}/lines` | Thêm/sửa, không xóa |
| Xóa phiếu nháp | `DELETE /wms/request/{id}` | Xóa vật lý khi status NEW |
| Gửi duyệt và giữ hàng | `PUT /wms/request/start-request/{id}` | NEW → PENDING, tạo reservation |
| Duyệt | `POST /wms/request/{id}/approve` | PENDING → APPROVED, không giữ lần hai |
| Từ chối | `POST /wms/request/{id}/reject` | Giải reservation và CANCELLED |
| Close | `POST /wms/request/{id}/close` | Chỉ NEW/PENDING |
| Workflow callback hủy | `PUT /wms/request/cancel-request?status=4` | Body `WorkflowRequest` |
| Workflow callback hoàn tất | `POST /wms/request/finish-request?status=1` | Approve/reject |
| Export dataset | `POST /wms/request/export` | Body `WmsRequestSearch` |
| Amendment | `POST /wms/request/{id}/amendments` | Sửa REQ-GI đã approved qua phiên bản |
| Lịch sử amendment | `GET /wms/request/{id}/amendments` | Xem version/snapshot |
| Quyết định amendment | `POST /wms/request/amendments/{amendmentId}/decision` | Duyệt/từ chối |
| Danh sách variance | `GET /wms/request/{id}/variances` | Lịch sử chênh lệch GI |
| Đóng thiếu | `POST /wms/request/{id}/close-partial` | Đóng phần chưa thực hiện |
| Dashboard | `GET /wms/request/{id}/outbound-summary` | Đối soát số lượng |

Tham chiếu nguồn khi tạo REQ-GI:

- Trong package WMS hiện không có `/reference-headers` hoặc `/reference-lines`.
- Nếu REQ-GI được tạo từ SO/DO, API tìm nguồn thuộc service sở hữu SO/DO; FE truyền `refType`, `refHeaderCode`, `refId` vào line.
- API `available-outbound` không dùng trên màn hình tạo REQ-GI; nó dùng ở màn hình GI để chọn REQ-GI đã approved.

Payload danh sách REQ-GI:

```http
POST /wms/request/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "REQ-GI",
  "type": "REQ-GI",
  "status": -1,
  "statusWork": -1
}
```

#### Màn hình B — Xuất kho GI

Màn hình này CRUD bằng Inventory Core và tham chiếu REQ-GI bằng WMS.

| Nhóm chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Danh sách GI | `POST /inv-header/list/search` | Phân trang; filter `transactions=["GI"]` |
| Đếm tab workflow | `GET /inv-header/count-task?transaction=GI` | Badge trạng thái GI |
| Tạo V1 | `POST /inv-header` | Body `InvHeaderDTO` |
| Tạo V2 | `POST /inv-header/create` | Body `InvRequest {header, item}` |
| Header detail V1 | `GET /inv-header/{id}` | Chỉ header DTO |
| Detail V2 | `GET /inv-header/v2/{id}` | Header và items |
| Sửa V1 | `PUT /inv-header/{id}` | Body `InvHeaderDTO` |
| Sửa V2 | `PUT /inv-header/update/{id}` | Body `InvRequest` |
| Disable | `DELETE /inv-header/{id}` | Chỉ chuyển inactive, không xóa vật lý |
| Enable lại | `PUT /inv-header/{id}/enable` | Chuyển active |
| Detail một dòng GI | `GET /inv-transaction/{transactionId}` | Một transaction |
| Toàn bộ dòng GI | `GET /inv-transaction/inv-header/{headerId}` | Danh sách transaction |
| Dòng GI phân trang | `POST /inv-transaction/inv-header/{headerId}/search` | Body `BasicSearch` |
| Dòng GI không phân trang | `POST /inv-transaction/inv-header/{headerId}/list` | Body `BasicSearch` |
| Lưu lưới GI | `PUT /inv-transaction/process-save/{headerId}` | `TransactionRequest`, có `deleteIds` |
| Gửi duyệt GI | `PUT /inv-header/start-request/{id}` | Claim REQ-GI; có thể auto-generate picking |
| Hủy workflow | `PUT /inv-header/cancel-request?status=4` | Hoàn claim/allocation và hủy picking hợp lệ |
| Hoàn tất workflow | `POST /inv-header/finish-request?status=1` | Approved mới trừ tồn thực tế |
| Tạo chứng từ hủy | `POST /inv-header/create/cancel-document` | Body tập ID |
| Import | `POST /inv-header/import-data` | Import GI |
| Export dataset | `POST /inv-header/export` | Body `InvHeaderSearch` |
| Export file | `POST /inv-header/export-data` | Body `ExportRequest` |
| Tham chiếu REQ-GI header | `POST /wms/request/available-outbound/search` | REQ-GI approved còn claim |
| Tham chiếu REQ-GI lines | `GET /wms/request/available-outbound/{requestId}/lines` | Line còn `remainingToClaim` |
| Tạo variance | `POST /wms/request/fulfillments/{fulfillmentId}/variances` | Đề nghị xuất thiếu/vượt |
| Quyết định variance | `POST /wms/request/variances/{varianceId}/decision` | Duyệt/từ chối |

Không trộn V1 và V2 trong một form:

- V1: `POST/PUT /inv-header` và gọi API transaction riêng.
- V2: `POST /inv-header/create`, `PUT /inv-header/update/{id}`, `GET /inv-header/v2/{id}`.

Payload danh sách GI:

```http
POST /inv-header/list/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "#",
  "transactions": ["GI"],
  "tranTypes": ["OUT"],
  "statuses": [-1],
  "statusWork": -1,
  "checkFromDate": false,
  "checkToDate": false
}
```

`InvHeaderSearch` dùng field số nhiều; không áp quy tắc field số ít của `WmsRequestSearch` sang đây.

#### Màn hình C — Điều phối/lấy hàng PICKING

| Nhóm chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Danh sách | `POST /wms/task/search` | Filter `taskType=PICKING`, có phân trang |
| Đếm tab | `GET /wms/task/count-task?taskType=PICKING` | Badge workflow |
| Sinh từ GI | `POST /wms/task/generate-picking/{giCode}` | Tạo task cho GI còn cần lấy |
| Tạo thủ công | `POST /wms/task` | Tạo header và lines |
| Detail đầy đủ | `GET /wms/task/{id}` | Header và lines cho Web/Mobile |
| Header riêng | `GET /wms/task/{id}/header` | Header/workflow |
| Lines riêng | `GET /wms/task/{id}/lines` | Lưới task lines |
| Cập nhật | `PUT /wms/task/{id}` | Chỉ `status=NEW`, `state=NEW`; `deleteIds` để xóa line |
| Xóa task nháp | `DELETE /wms/task/{id}` | Chỉ task `NEW/NEW` và chưa thực hiện |
| Giao nhân viên | `PUT /wms/task/{id}/assign?operatorId=...` | Chỉ assign |
| Bắt đầu | `PUT /wms/task/start-request/{id}` | Tạo workflow, chuyển `PENDING/IN_PROGRESS` |
| Execute | `POST /wms/task/{id}/execute` | Xác nhận quét/lấy |
| Execute tương thích | `PUT /wms/task/{id}/execute` | Cùng handler với POST |
| Approve | `POST /wms/task/{id}/approve` | Task phải COMPLETED |
| Reject | `POST /wms/task/{id}/reject` | Task chưa COMPLETED |
| Close | `POST /wms/task/{id}/close` | Hủy task chưa hoàn tất, chuyển `status/state=CANCELLED` |
| Workflow callback hủy | `PUT /wms/task/cancel-request?status=4` | Body `WorkflowRequest` |
| Workflow callback hoàn tất | `POST /wms/task/finish-request?status=1` | Approve/reject |
| Export dataset | `POST /wms/task/export` | Body `WmsTaskSearch` |

#### Thứ tự gọi API Outbound theo màn hình

```mermaid
sequenceDiagram
    participant R as "Màn hình REQ-GI"
    participant G as "Màn hình GI"
    participant P as "Màn hình PICKING"

    R->>R: POST /wms/request/search
    R->>R: POST /wms/request
    R->>R: PUT /wms/request/start-request/{id}
    R->>R: POST /wms/request/{id}/approve
    G->>G: POST /wms/request/available-outbound/search
    G->>G: GET /wms/request/available-outbound/{id}/lines
    G->>G: POST /inv-header hoặc /inv-header/create
    G->>G: PUT /inv-header/start-request/{id}
    P->>P: POST /wms/task/search
    P->>P: POST /wms/task/{id}/execute
    G->>G: POST /inv-header/finish-request?status=1
```

#### API danh mục dùng chung trên các form outbound

| Dữ liệu chọn | Method và endpoint | Input chính | Output dùng trên UI |
|---|---|---|---|
| Item | `POST /item/list/suggest` | `BasicSearch` | Danh sách item gợi ý |
| Item theo kho | `POST /item/list/suggest/{warehouseCode}` | `BasicSearch` | Item có thể dùng tại kho |
| Site | `POST /site/list/search` | `BasicSearch`, pageable | Trang site |
| Kho theo site | `POST /warehouse/site/{siteCode}/search` | `BasicSearch`, pageable | Trang warehouse |
| Kho theo quyền user | `GET /warehouse/by-user` | Query theo controller | Kho user được phép thao tác |
| Vị trí lấy hàng | `POST /warehouse-location/warehouse/{warehouseCode}/search` | Query `keyword`, `status` + pageable; không có body | Trang location |
| Lot theo item | `POST /lot/item/search` | `itemCode`, `warehouseCode`, `unit` | Lot hợp lệ của item |

Quy tắc phân biệt:

- API danh mục chỉ phục vụ chọn item/site/kho/vị trí/lot.
- API nguồn SO/DO thuộc service sở hữu SO/DO, không thuộc WMS.
- `available-outbound` chỉ dùng trên GI để chọn REQ-GI approved còn số lượng.
- Picking đọc nguồn từ fulfillment/GI đã claim, không lấy tùy ý từ toàn bộ tồn kho.

## 3. Phase 1 — Yêu cầu xuất REQ-GI

### 3.1. Tạo yêu cầu

```http
POST /wms/request
```

```json
{
  "header": {
    "code": "REQ-GI-20260725-001",
    "type": "REQ-GI",
    "mode": "DIRECT",
    "orgId": 10001,
    "expectedDate": "2026-07-26T02:00:00Z",
    "description": "Giao đơn SO-001"
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-FG",
      "locationCode": "A-01-02-03",
      "lotCode": "LOT-20260725-01",
      "reqQuantity": 50,
      "unit": "EA",
      "description": "Ưu tiên lot theo kế hoạch"
    }
  ],
  "showError": true
}
```

REQ-GI mô tả nhu cầu. Việc tạo nháp không giữ và không trừ tồn.

### 3.2. Gửi duyệt và phê duyệt

```http
PUT  /wms/request/start-request/{requestId}
POST /wms/request/{requestId}/approve
POST /wms/request/{requestId}/reject
```

Khi gọi `start-request` thành công:

- kiểm tra tồn khả dụng;
- tạo allocation loại `REQ_GI`;
- tăng lượng giữ outbound;
- giảm `available`, nhưng chưa giảm `on-hand`;
- chuyển workflow status từ NEW sang PENDING.

Sau đó `approve` chuyển PENDING sang APPROVED/`IN_PROGRESS` và không giữ thêm lần hai.
REQ-GI approved mới trở thành nguồn hợp lệ để tạo GI.

### 3.3. Dữ liệu tạo/cập nhật

Ví dụ yêu cầu 50:

| Bảng/vùng dữ liệu | Dữ liệu minh họa |
|---|---|
| `wms_request_header` | `id=17001`, `type=REQ-GI`, `state=NEW/IN_PROGRESS` |
| `wms_request_line` | `id=17101`, `req_quantity=50`, `executed_quantity=0` |
| `item_warehouse_allocation` | Sau gửi duyệt: allocation `REQ_GI`, `quantity=50`, tham chiếu dòng `17101` |
| Tổng hợp tồn | `on-hand` giữ nguyên; `allocatedGi +50`; `available -50` |

Nếu không đủ tồn, transaction gửi duyệt phải rollback toàn bộ; không để dòng giữ một phần ngoài ý muốn.

### 3.4. API đầy đủ cho màn hình quản lý REQ-GI

| Chức năng màn hình | API | Lưu ý |
|---|---|---|
| Danh sách có phân trang | `POST /wms/request/search` | Filter `type=REQ-GI` |
| Tạo mới | `POST /wms/request` | Chưa giữ tồn |
| Detail đầy đủ | `GET /wms/request/{id}` | Header và lines |
| Detail theo mã | `GET /wms/request/code/{code}` | Deep link/tích hợp |
| Header/lines riêng | `GET /wms/request/{id}/header`, `GET /wms/request/{id}/lines` | Lazy-load |
| Cập nhật toàn phiếu | `PUT /wms/request/{id}` | Chỉ NEW; có `deleteIds` |
| Lưu riêng lines | `PUT /wms/request/{id}/lines` | Thêm/sửa, không xóa |
| Xóa vật lý | `DELETE /wms/request/{id}` | Chỉ status NEW |
| Gửi duyệt và giữ hàng | `PUT /wms/request/start-request/{id}` | NEW → PENDING |
| Approve/reject | `POST /wms/request/{id}/approve`, `POST /wms/request/{id}/reject` | Approve không giữ lần hai |
| Close | `POST /wms/request/{id}/close` | Chỉ NEW/PENDING |
| Đóng thiếu approved | `POST /wms/request/{id}/close-partial` | Luồng Phase 4 riêng |
| Badge/export | `GET /wms/request/count-task`, `POST /wms/request/export` | Hỗ trợ danh sách |

REQ-GI approved không sửa bằng `PUT` và không DELETE. Muốn đổi số lượng dùng amendment; muốn kết thúc phần còn lại dùng close-partial.

Ví dụ cập nhật phiếu nháp:

```json
{
  "header": {
    "type": "REQ-GI",
    "mode": "DIRECT",
    "orgId": 10001,
    "expectedDate": "2026-07-27T02:00:00Z",
    "description": "Đổi lịch giao"
  },
  "lines": [
    {
      "id": 17101,
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-FG",
      "locationCode": "A-01-02-03",
      "lotCode": "LOT-20260725-01",
      "reqQuantity": 45,
      "unit": "EA"
    }
  ],
  "deleteIds": [17102],
  "showError": true
}
```

Chi tiết điều kiện từng endpoint xem [Danh mục API WMS](wms_api_catalog.md).

## 4. Phase 2 — Màn hình GI chọn REQ-GI và claim

### 4.1. Tìm header còn có thể claim

```http
POST /wms/request/available-outbound/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "REQ-GI-20260725",
  "type": "REQ-GI",
  "status": 1
}
```

Không gửi `statuses`. API chỉ trả REQ-GI đã duyệt và còn `remainingToClaim > 0`.

Response minh họa:

```json
{
  "id": 17001,
  "code": "REQ-GI-20260725-001",
  "type": "REQ-GI",
  "status": 1,
  "state": "IN_PROGRESS",
  "availableLineCount": 1,
  "requestedQuantity": 50,
  "claimedQuantity": 20,
  "issuedQuantity": 0,
  "remainingToClaim": 30
}
```

### 4.2. Lấy dòng còn có thể claim

```http
GET /wms/request/available-outbound/{requestId}/lines
```

```json
[
  {
    "id": 17101,
    "itemId": 101,
    "itemCode": "ITEM-001",
    "itemName": "Thành phẩm A",
    "reqQuantity": 50,
    "claimedQuantity": 20,
    "issuedQuantity": 0,
    "remainingToClaim": 30,
    "allocationIds": [17501],
    "unit": "EA",
    "siteId": 201,
    "siteCode": "SITE-HCM",
    "warehouseId": 301,
    "warehouseCode": "WH-FG",
    "locationId": 401,
    "locationCode": "A-01-02-03",
    "lotId": 501,
    "lotCode": "LOT-20260725-01"
  }
]
```

FE giữ `id=17101` làm `refId` và không cho nhập mặc định vượt `remainingToClaim`. Backend vẫn kiểm tra lại khi lưu.
Các master nguồn luôn đi theo cặp ID/code để FE vừa hiển thị mã vừa kiểm tra và truyền đúng ID.

### 4.3. Tạo GI tham chiếu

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
  "currency": "VND",
  "transDate": "2026-07-25T09:00:00Z",
  "documentDate": "2026-07-25T09:00:00Z",
  "description": "Xuất đợt 1",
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

Tạo GI nháp:

- lưu header và giao dịch tham chiếu REQ-GI;
- chưa claim reservation;
- chưa trừ tồn khi GI còn nháp/pending.

Khi gọi `PUT /inv-header/start-request/{id}`:

- claim đúng phần allocation của REQ-GI;
- tạo fulfillment nối request line với GI line;
- không tăng `allocatedGi` lần thứ hai;
- chuyển GI sang PENDING và có thể tự sinh PICKING theo cấu hình.

### 4.4. Dữ liệu tạo/cập nhật

| Bảng/vùng dữ liệu | Dữ liệu minh họa |
|---|---|
| `inv_header` | GI `id=18001`, source `WMS_REQUEST`, ref `REQ-GI-...` |
| `inv_transaction` | `id=18101`, `ref_id=17101`, `quantity=30` |
| `wms_request_fulfillment` | Được tạo khi gửi duyệt GI: `id=17601`, request line `17101`, GI line `18101`, `claimed=30`, `state=CLAIMED` |
| Allocation | Phần reservation được gắn với fulfillment/GI; tổng giữ không tăng trùng |
| REQ-GI | `claimedQuantity +30`, `remainingToClaim -30` |

Hủy GI trước khi issue phải trả claim về REQ-GI và giải liên kết đúng một lần.

## 5. Phase 3 — Lấy hàng PICKING

### 5.1. Sinh task

```http
POST /wms/task/generate-picking/{giCode}
```

Hoặc task tự sinh theo `pickingCreationMode=AUTO_CREATE`.

```http
POST /wms/task/search?page=0&size=20
```

Payload tìm task:

```json
{
  "taskType": "PICKING",
  "state": "NEW",
  "keyword": "GI-20260725"
}
```

`WmsTaskSearch` dùng `taskType` và `state` số ít; không gửi `taskTypes` hoặc `states`.

Task sinh ra có:

- `orgId`, `operatorId`, `description`;
- dòng nguồn theo GI/fulfillment;
- item, warehouse, lot, vị trí nguồn/đích bằng cả ID và code;
- `refLineId`, `refId`, `description`.

### 5.2. Dữ liệu task

| Bảng | Dữ liệu minh họa |
|---|---|
| `wms_task` | `id=19001`, `task_type=PICKING`, `state=NEW`, `description=...` |
| `wms_task_line` | `id=19101`, `ref_id=18101`, `quantity=30`, `executed_quantity=0`, from location/lot |
| `wms_request_fulfillment` | `state=PICKING` khi bắt đầu theo quy tắc |

### 5.3. Giao và thực thi

```http
PUT  /wms/task/{taskId}/assign?operatorId=picker.01
GET  /wms/task/{taskId}
POST /wms/task/{taskId}/execute
```

```json
[
  {
    "taskLineId": 19101,
    "actualLocationCode": "A-01-02-03",
    "actualLotCode": "LOT-20260725-01",
    "toLocationCode": "STAGING-OUT-01",
    "actualQuantity": 10,
    "serialNumbers": ["SERIAL-001"],
    "handlingUnitCodes": ["HU-0001"],
    "idempotencyKey": "PDA-PICK-20260725-000001",
    "comments": "Lấy pallet thứ nhất"
  }
]
```

Chế độ vị trí:

| Cấu hình | Hành vi |
|---|---|
| `CONFIRM_ONLY` | Xác nhận hàng đúng tại vị trí nguồn; `toLocationCode` có thể để trống |
| `MOVE_TO_STAGING` | Chuyển tồn vị trí sang staging; phải có đích hợp lệ |

Cho phép execute từng phần nhưng tổng executed không vượt planned. `idempotencyKey` là bắt buộc cho picking Mobile.

### 5.4. Dữ liệu sau picking

Sau khi lấy đủ:

| Vùng dữ liệu | Kết quả |
|---|---|
| `wms_task_line` | `executed_quantity=30` |
| `wms_task` | `state=COMPLETED` |
| Fulfillment | `picked_quantity=30`, `state=PICKED` |
| Execution ledger | Dấu vết vị trí/lot/serial/HU và idempotency |
| Lot transaction | Đồng bộ theo lot và vị trí thực quét |
| Tồn vị trí | Chuyển sang staging nếu cấu hình |
| Tổng tồn doanh nghiệp | Chưa giảm cho đến khi GI ghi sổ |

### 5.5. CRUD màn hình điều phối PICKING

| Chức năng | API | Điều kiện |
|---|---|---|
| Danh sách | `POST /wms/task/search` | Filter `taskType=PICKING` |
| Sinh từ GI | `POST /wms/task/generate-picking/{giCode}` | GI còn cần lấy |
| Tạo thủ công | `POST /wms/task` | Logistics đã bật |
| Detail | `GET /wms/task/{id}` | Header và lines |
| Header/lines riêng | `GET /wms/task/{id}/header`, `GET /wms/task/{id}/lines` | Lazy-load |
| Cập nhật | `PUT /wms/task/{id}` | Chỉ `status=NEW`, `state=NEW` |
| Xóa vật lý | `DELETE /wms/task/{id}` | Chỉ task nháp chưa thực hiện |
| Assign | `PUT /wms/task/{id}/assign?operatorId=...` | Không execute |
| Start | `PUT /wms/task/start-request/{id}` | Tạo workflow, chuyển `PENDING/IN_PROGRESS` |
| Execute | `POST /wms/task/{id}/execute` hoặc `PUT /wms/task/{id}/execute` | Client mới nên dùng POST |
| Approve/reject/close | `POST /wms/task/{id}/approve`, `POST /wms/task/{id}/reject`, `POST /wms/task/{id}/close` | Theo state |
| Badge/export | `GET /wms/task/count-task`, `POST /wms/task/export` | Hỗ trợ danh sách |

Không DELETE task picking đã execute để “làm lại”. DELETE chỉ dành cho task nháp; dữ liệu execution và vị trí cần luồng hoàn tác nghiệp vụ riêng.

## 6. Ghi sổ GI

GI chỉ được ghi sổ khi điều kiện WMS/picking của doanh nghiệp đã đáp ứng.

Kết quả:

| Vùng dữ liệu | Thay đổi |
|---|---|
| Inventory Core | Giảm tồn thực tế theo dòng GI |
| Allocation | Giải số đã issue |
| Fulfillment | `issued_quantity` tăng, `state=ISSUED` |
| REQ-GI line | `executed/issued` tăng |
| REQ-GI header | Đủ toàn bộ thì `COMPLETED`; còn lại thì `IN_PROGRESS` |

Không được chạy lại logic trừ tồn khi nhận callback/workflow retry.

## 7. Phase 4 — Amendment REQ-GI đã duyệt

Không sửa trực tiếp REQ-GI đã duyệt.

### 7.1. Tạo đề nghị

```http
POST /wms/request/{requestId}/amendments
```

```json
{
  "reason": "Khách tăng nhu cầu giao",
  "lines": [
    {
      "requestLineId": 17101,
      "newQuantity": 55,
      "description": "Tăng dòng hiện tại"
    },
    {
      "itemId": 10002,
      "siteId": 20001,
      "warehouseId": 30001,
      "locationId": 40001,
      "lotId": 50002,
      "unit": "EA",
      "newQuantity": 10,
      "description": "Bổ sung dòng mới"
    }
  ]
}
```

Quy ước:

- dòng hiện tại truyền `requestLineId` và tổng `newQuantity`;
- dòng mới bỏ `requestLineId`, truyền đủ chiều tồn và unit;
- chỉ một amendment `PENDING` trên một REQ-GI;
- không giảm dưới phần đã claim/đã thực hiện.

### 7.2. Duyệt/từ chối và tra cứu

```http
POST /wms/request/amendments/{amendmentId}/decision
GET  /wms/request/{requestId}/amendments
```

```json
{
  "approved": true,
  "reason": "Đã kiểm tra tồn"
}
```

### 7.3. Dữ liệu

| Bảng | Dữ liệu |
|---|---|
| `wms_outbound_amendment` | Version, reason, `PENDING/APPROVED/REJECTED`, người/thời điểm quyết định |
| `wms_outbound_amendment_line` | Snapshot old/new/delta từng dòng |
| `wms_request_line` | Chỉ đổi hoặc thêm khi amendment được duyệt |
| Allocation | Áp delta trong cùng transaction; lỗi thì rollback toàn bộ |

## 8. Phase 4 — Variance xuất thiếu/xuất vượt

Lấy `fulfillmentId` từ outbound summary.

```http
POST /wms/request/fulfillments/{fulfillmentId}/variances
```

```json
{
  "requestedIssueQuantity": 28,
  "reason": "Thiếu 2 EA tại vị trí picking"
}
```

```http
POST /wms/request/variances/{varianceId}/decision
GET  /wms/request/{requestId}/variances
```

Decision dùng payload:

```json
{
  "approved": true,
  "reason": "Quản lý kho xác nhận"
}
```

Quy tắc:

- giảm claim cần `allowPartialIssue=true`;
- số mới không thấp hơn lượng đã pick;
- tăng claim cần `overIssuePolicy=ALLOW_WITH_APPROVAL` và còn tồn;
- chỉ áp dụng khi GI còn pending và có nguồn `WMS_REQUEST`;
- duyệt cập nhật đồng bộ allocation, fulfillment, GI line và picking plan.

Dữ liệu được lưu tại `wms_outbound_variance`, gồm số claim cũ, số đề nghị, chênh lệch, lý do, state và dấu vết duyệt.

## 9. Phase 4 — Đóng thiếu

```http
POST /wms/request/{requestId}/close-partial
```

```json
{
  "reason": "Khách chấp nhận giao thiếu phần còn lại"
}
```

Điều kiện:

- `allowPartialRequestClose=true`;
- không còn fulfillment `CLAIMED`, `PICKING`, `PICKED`;
- không hoàn tác phần đã issue;
- giải phần chưa claim và chuyển request sang `CLOSED_PARTIAL`.

## 10. Đối soát tổng hợp

```http
GET /wms/request/{requestId}/outbound-summary
```

Response rút gọn:

```json
{
  "requestId": 17001,
  "requestCode": "REQ-GI-20260725-001",
  "requestState": "IN_PROGRESS",
  "requestedQuantity": 50,
  "reservedQuantity": 50,
  "claimedQuantity": 30,
  "pickedQuantity": 30,
  "issuedQuantity": 0,
  "remainingToClaim": 20,
  "remainingToIssue": 50,
  "varianceQuantity": 0,
  "lines": []
}
```

Màn hình dashboard và tester dùng API này để đối soát, không tự cộng từ nhiều danh sách.

## 11. API theo màn hình

| Màn hình | API chính |
|---|---|
| Quản lý REQ-GI | `POST /wms/request/search`, `GET /wms/request/{id}` |
| GI chọn REQ-GI | `POST /wms/request/available-outbound/search` |
| GI chọn dòng | `GET /wms/request/available-outbound/{id}/lines` |
| Điều phối picking | `POST /wms/task/search`, `POST /wms/task/generate-picking/{giCode}` |
| Mobile picking | `GET /wms/task/{id}`, `PUT /wms/task/{id}/assign`, `POST /wms/task/{id}/execute` |
| Điều chỉnh yêu cầu | `POST /wms/request/{id}/amendments`, `GET /wms/request/{id}/amendments` |
| Duyệt adjustment | `POST /wms/request/amendments/{id}/decision` |
| Chênh lệch GI | `POST /wms/request/fulfillments/{id}/variances`, `POST /wms/request/variances/{id}/decision` |
| Đóng thiếu | `POST /wms/request/{id}/close-partial` |
| Dashboard | `GET /wms/request/{id}/outbound-summary` |

## 12. Checklist nghiệm thu Outbound

- Gửi duyệt REQ-GI giữ tồn đúng một lần; approve không giữ lần hai; lỗi rollback toàn bộ.
- REQ-GI hết remaining không xuất hiện trong danh sách GI.
- Hai GI đồng thời không claim vượt reservation.
- Tạo GI nháp chưa claim; gửi duyệt GI claim nhưng không tăng `allocatedGi` lần hai.
- Hủy GI trả claim đúng một lần.
- Picking sai vị trí/lot hoặc vượt planned bị từ chối.
- Retry cùng idempotency key không tăng executed/picked.
- `CONFIRM_ONLY` và `MOVE_TO_STAGING` cập nhật vị trí đúng cấu hình.
- Ghi sổ GI mới giảm tổng tồn và chuyển fulfillment `ISSUED`.
- Amendment không giảm dưới claimed/executed.
- Amendment lỗi tồn rollback cả request và allocation.
- Variance dương bị chặn ở `STRICT`.
- Variance âm không thấp hơn picked.
- Đóng thiếu bị chặn khi còn fulfillment hoạt động.
- Summary đối soát đúng requested/reserved/claimed/picked/issued.
