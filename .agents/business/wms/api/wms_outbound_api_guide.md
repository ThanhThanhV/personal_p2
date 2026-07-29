# Hướng dẫn API WMS Outbound — Phase 1 đến 4

> Phạm vi riêng: `REQ-GI → giữ hàng → PICKING → GI claim lượng đã lấy → ghi sổ GI → đóng/đối soát`.
> Không mô tả REQ-GR, GR hay PUT_AWAY.
>
> Tài liệu này là hợp đồng API theo từng màn hình: danh sách, tạo, sửa, xóa,
> detail, workflow và tham chiếu. Ví dụ xuyên suốt và dữ liệu thay đổi tại từng
> bảng xem [Luồng thực thi WMS Outbound chuẩn](../flows/wms_outbound_execution_model.md).

## 1. Tổng quan

```mermaid
flowchart LR
    A["Phase 1<br/>REQ-GI"] --> B["Phase 2<br/>Gửi duyệt và giữ hàng"]
    B --> C["Approve REQ-GI"]
    C --> E["Phase 3<br/>PICKING từ REQ-GI"]
    E --> D["Phase 4<br/>Tạo GI theo lượng đã lấy"]
    D --> D2["Gửi duyệt GI<br/>claim picked-not-issued"]
    D2 --> F["Duyệt và ghi sổ GI"]
    F --> G["Trừ tồn thực tế"]
    H["Kiểm soát<br/>Amendment / Variance"] -. "điều chỉnh có phê duyệt" .-> C
    H -. "điều chỉnh có phê duyệt" .-> D
    G --> I["Hoàn tất hoặc đóng thiếu"]
```

| Thời điểm | Reservation | Tồn thực tế |
|---|---:|---:|
| Tạo REQ-GI nháp | Chưa đổi | Chưa đổi |
| Gửi duyệt REQ-GI (`start-request`) | Tăng phần giữ | Chưa đổi |
| Approve REQ-GI | Giữ nguyên reservation, chốt approved | Chưa đổi |
| Picking | Ghi nhận lấy hoặc chuyển staging | Chưa xuất khỏi doanh nghiệp |
| Tạo GI nháp tham chiếu | Chưa đổi reservation | Chưa đổi |
| Gửi duyệt GI (`/inv-header/start-request`) | Claim đúng lượng picked-not-issued, không cộng lần hai | Chưa đổi |
| Ghi sổ GI | Giải phần giữ tương ứng | Giảm |

## 2. Điều kiện trước khi dùng

- `enableRequestPlanning=true`.
- `enableAllocation=true`.
- `enableWarehouseLogistics=true` nếu bắt buộc picking.
- `pickingCreationMode=AUTO_CREATE` hoặc `MANUAL_CREATE`.
- `pickingLocationMode=CONFIRM_ONLY` hoặc `MOVE_TO_STAGING`.
- Header: `cid`, `uid`, `Content-Type: application/json`.

Ma trận kích hoạt outbound:

| Request Planning | Allocation | Warehouse Logistics | Luồng áp dụng |
|---:|---:|---:|---|
| Tắt | Tắt | Tắt | GI `DIRECT` của Inventory Core; không REQ-GI, reservation hay Picking |
| Bật | Tắt | Bất kỳ | Có thể dùng REQ-GR inbound, nhưng REQ-GI không được gửi duyệt vì không thể giữ tồn |
| Bật | Bật | Tắt | `REQ-GI → reservation → GI → issue`; GI claim trực tiếp allocation cha, không Picking |
| Bật | Bật | Bật | `REQ-GI → reservation → Picking → GI → issue`; GI chỉ claim lượng picked-not-issued |

Ba cờ là capability dùng chung inbound/outbound, vì vậy backend không cấm toàn cục
mọi tổ hợp. Riêng lúc gửi duyệt REQ-GI, `enableAllocation=true` là điều kiện bắt buộc.

`pickingCreationMode=MANUAL_CREATE` chỉ có nghĩa người dùng chủ động kích hoạt sinh
task. Nó không bắt buộc chọn vị trí thủ công: endpoint sinh task không body sẽ tự
phân bổ, còn body `lines[]` mới dùng các vị trí người dùng chọn từ `locationOptions`.

`pickingCreationMode=AUTO_CREATE` sinh task sau khi duyệt `REQ-GI` và transaction
commit thành công. Không có nhánh tự sinh Picking sau khi gửi duyệt, duyệt hoặc post GI;
GI chỉ tham chiếu/claim Picking và fulfillment đã sinh từ request.

### 2.1. Phân loại GI trước khi gọi API PICKING

Chỉ gọi API sinh/execute PICKING khi GI được phân loại `LOCAL_WMS`:

| Trường hợp | Có PICKING? | Ghi chú |
|---|---:|---|
| GI tạo từ REQ-GI | Có, nhưng PICKING phải tạo từ REQ-GI trước | Claim lượng đã lấy khi gửi duyệt |
| GI trực tiếp trên màn hình Inventory | Không tạo Picking mới | Màn Lấy hàng chỉ tham chiếu REQ-GI; dữ liệu Picking legacy đã tồn tại chỉ được giữ để tương thích |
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
| Duyệt workflow | `POST /wms/request/finish-request?status=1` | Body `WorkflowRequest`; PENDING → APPROVED, không giữ lần hai |
| Từ chối workflow | `POST /wms/request/finish-request?status=3` | Body `WorkflowRequest`; giải reservation và REJECTED |
| Hủy yêu cầu duyệt | `PUT /wms/request/cancel-request?status=4` | Body `WorkflowRequest`; chỉ NEW/PENDING |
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
- Màn Picking dùng `available-picking/**`; màn GI dùng `available-outbound/**`.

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
| Gửi duyệt GI | `PUT /inv-header/start-request/{id}` | Claim REQ-GI và đúng lượng Picking chưa xuất |
| Hủy workflow | `PUT /inv-header/cancel-request?status=4` | GI từ REQ-GI chỉ hoàn claim; GI trực tiếp mới hoàn tác Picking do chính GI sở hữu |
| Hoàn tất workflow | `POST /inv-header/finish-request?status=1` | Approved mới trừ tồn thực tế |
| Tạo chứng từ hủy | `POST /inv-header/create/cancel-document` | Body tập ID |
| Import | `POST /inv-header/import-data` | Import GI |
| Export dataset | `POST /inv-header/export` | Body `InvHeaderSearch` |
| Export file | `POST /inv-header/export-data` | Body `ExportRequest` |
| Tham chiếu REQ-GI header | `POST /wms/request/available-outbound/search` | REQ-GI đã Picking còn lượng chưa bị GI claim |
| Tham chiếu REQ-GI lines | `GET /wms/request/available-outbound/{requestId}/lines` | Trả planned/picked/claimed/issued và remainingToClaim |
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
| Chọn REQ-GI header | `POST /wms/request/available-picking/search` | Chỉ trả request còn `remainingToPlan > 0` |
| Chọn REQ-GI lines | `GET /wms/request/available-picking/{requestId}/lines` | Trả `plannedQuantity`, `pickedQuantity`, `remainingToPlan` |
| Đếm tab | `GET /wms/task/count-task?taskType=PICKING` | Badge workflow |
| Sinh từ REQ-GI | `POST /wms/task/generate-picking/request/{requestCode}` | Không body tự phân bổ; `lines[]` chọn vị trí thủ công trước GI |
| Tạo thủ công | `POST /wms/task` | Không áp dụng cho PICKING; màn Lấy hàng chỉ sinh task từ REQ-GI |
| Detail đầy đủ | `GET /wms/task/{id}` | Header và lines cho Web/Mobile |
| Header riêng | `GET /wms/task/{id}/header` | Header/workflow |
| Lines riêng | `GET /wms/task/{id}/lines` | Lưới task lines |
| Cập nhật | `PUT /wms/task/{id}` | Chỉ `status=NEW`, `state=NEW`; Picking nguồn REQ-GI không sửa tham chiếu bằng API legacy |
| Xóa task nháp | `DELETE /wms/task/{id}` | Chỉ task `NEW/NEW` và chưa thực hiện |
| Giao nhân viên | `PUT /wms/task/{id}/assign?operatorId=...` | Chỉ assign |
| Bắt đầu | `PUT /wms/task/start-request/{id}` | Tạo workflow, chuyển `status=PENDING`; `state` vẫn `NEW`, chưa được execute |
| Execute | `POST /wms/task/{id}/execute` | Xác nhận quét/lấy |
| Execute tương thích | `PUT /wms/task/{id}/execute` | Cùng handler với POST |
| Duyệt workflow | `POST /wms/task/finish-request?status=1` | Body `WorkflowRequest`; task phải COMPLETED |
| Từ chối workflow | `POST /wms/task/finish-request?status=3` | Body `WorkflowRequest`; task chưa COMPLETED |
| Hủy yêu cầu duyệt | `PUT /wms/task/cancel-request?status=4` | Body `WorkflowRequest`; hủy task hợp lệ |
| Export dataset | `POST /wms/task/export` | Body `WmsTaskSearch` |

Quy tắc khóa tham chiếu Picking:

- Picking sinh từ yêu cầu có `refType=REQ-GI`; `refId` là
  `wms_request_line.id`, tuyệt đối không phải `inv_transaction.id`.
- Picking tương thích luồng GI trực tiếp có `refType=GI`; chỉ trường hợp này
  `refId` mới là `inv_transaction.id`.
- `POST /wms/task` và `PUT /wms/task/{id}` không cho tạo hoặc lập lại dòng PICKING.
  Picking chỉ tham chiếu `REQ-GI` và phải sinh bằng
  `POST /wms/task/generate-picking/request/{requestCode}`;
  muốn lập lại kế hoạch khi task còn nháp thì xóa task nháp và sinh lại.
- Backend tự gán `refType=REQ-GI`; `refId` luôn là `wms_request_line.id`, không
  suy luận hoặc tra sang `inv_transaction.id`.
- Khi `start-request` và khi approve, backend kiểm tra lại toàn bộ chuỗi
  `task line → request line → request header → allocation → fulfillment`.
  Request phải còn `APPROVED/IN_PROGRESS`, allocation và fulfillment phải còn
  active. Nhờ vậy request bị hủy/giải giữ trong lúc chờ duyệt không thể được
  phê duyệt Picking tiếp.
- Approve Picking chỉ mở task sang `IN_PROGRESS`; chưa di chuyển vị trí và chưa
  giảm tồn chính thức. Việc lấy hàng chỉ phát sinh ở API `execute`.

#### Thứ tự gọi API Outbound theo màn hình

```mermaid
sequenceDiagram
    participant R as "Màn hình REQ-GI"
    participant P as "Màn hình PICKING"
    participant G as "Màn hình GI"

    R->>R: POST /wms/request/search
    R->>R: POST /wms/request
    R->>R: PUT /wms/request/start-request/{id}
    R->>R: POST /wms/request/finish-request?status=1<br/>{rootId: id}
    P->>P: POST /wms/request/available-picking/search
    P->>P: GET /wms/request/available-picking/{requestId}/lines
    P->>P: POST /wms/task/generate-picking/request/{requestCode}
    P->>P: POST /wms/task/search
    P->>P: POST /wms/task/{id}/execute
    G->>G: POST /wms/request/available-outbound/search
    G->>G: GET /wms/request/available-outbound/{requestId}/lines
    G->>G: POST /inv-header hoặc /inv-header/create
    G->>G: PUT /inv-header/start-request/{id}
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
- `available-picking` dùng ở màn hình Picking; `availableQuantity = remainingToPlan`.
- `available-outbound` dùng ở màn hình GI; `availableQuantity = remainingToClaim`.
- Picking đọc nguồn từ allocation REQ-GI và `item_location`, không phụ thuộc GI.
- `inventoryLocationId/code` là vị trí tồn chính thức GI phải trừ; `fromLocationId/code` là vị trí vật lý thực lấy.
- Task detail trả thêm `issuedQuantity` và `availableToIssue = picked - issued` cho FE lập GI theo từng lot/vị trí chính thức.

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
POST /wms/request/finish-request?status=1  body {rootId: requestId}
POST /wms/request/finish-request?status=3  body {rootId: requestId}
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

REQ-GI giữ theo bucket tồn chính thức trong `item_warehouse`, không giữ theo
vị trí vật lý A/B/C trong `item_location`. Tồn cấp kho phải gửi `locationId=null`;
tồn cấp vị trí phải gửi đúng location của bucket `item_warehouse`. Backend yêu cầu
khớp chính xác và không fallback giữa hai cấp. Vì vậy payload truyền nhầm vị trí cất
vào `locationId` sẽ bị từ chối thay vì tự đoán một bucket tồn khác.
`item_warehouse_allocation.location_id` luôn lưu location của bucket tồn đã
giữ, không sao chép nhầm vị trí vật lý từ request line.

Ví dụ tồn chính thức `WH01/Z=100`, nhưng Put-away vật lý `A=40, B=35, C=25`:

- REQ-GI truyền `warehouseCode=WH01`, `locationCode=Z`, `quantity=100`;
- Picking chọn/quét A/B/C và các task line vẫn giữ `inventoryLocationCode=Z`;
- GI cuối cùng dùng location Z, không dùng A/B/C.

Nếu tồn chính thức ở cấp kho `WH01/location=null`, REQ-GI chỉ truyền kho và để
location trống; Picking vẫn tự tìm hoặc cho Mobile chọn A/B/C từ `locationOptions`.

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
| Duyệt/từ chối workflow | `POST /wms/request/finish-request?status=1|3` | ID nằm trong body `rootId`; approve không giữ lần hai |
| Hủy yêu cầu duyệt | `PUT /wms/request/cancel-request?status=4` | Chỉ NEW/PENDING |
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

## 4. Màn hình GI — bước cuối sau Picking

> Đọc và thực hiện mục 5 (PICKING từ REQ-GI) trước mục này. Phần GI được đặt trước trong file
> chỉ để gom đầy đủ CRUD Inventory Core, không thể hiện thứ tự nghiệp vụ.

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
  "plannedQuantity": 50,
  "pickedQuantity": 50,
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
    "plannedQuantity": 50,
    "pickedQuantity": 50,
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
    "inventoryLevel": "LOCATION",
    "inventoryLocationRequired": true,
    "inventoryLocationId": 401,
    "inventoryLocationCode": "A-01-02-03",
    "inventoryLocationName": "Kệ A - ô 02-03",
    "lotId": 501,
    "lotCode": "LOT-20260725-01"
  }
]
```

FE giữ `id=17101` làm `refId` và không cho nhập mặc định vượt `remainingToClaim`. Backend vẫn kiểm tra lại khi lưu.
Các master nguồn luôn đi theo cặp ID/code để FE vừa hiển thị mã vừa kiểm tra và truyền đúng ID.

Quy tắc map location khi chọn tham chiếu:

- `inventoryLocationRequired=false`, `inventoryLevel=WAREHOUSE`: FE phải để trống `locationId/locationCode` của GI; vị trí A/B/C của Picking chỉ là vị trí vật lý.
- `inventoryLocationRequired=true`, `inventoryLevel=LOCATION`: FE dùng `inventoryLocationId/code`, không dùng `fromLocationId/code` của Picking.
- Backend không tin location FE gửi lên. Khi lưu GI nguồn `WMS_REQUEST`, backend tự gán lại location theo dòng REQ-GI: cấp kho thì xóa location, cấp vị trí thì gán vị trí tồn chính thức. Quy tắc này được chạy lại khi gửi duyệt để sửa an toàn các phiếu nháp cũ.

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

- claim đúng phần allocation của REQ-GI đã được Picking;
- tạo `wms_picking_issue_link` để khóa lượng picked-not-issued cho GI này;
- tạo fulfillment nối request line với GI line;
- không tăng `allocatedGi` lần thứ hai;
- chuyển GI sang PENDING; không sinh Picking ngược lại cho GI từ REQ-GI.

### 4.4. Dữ liệu tạo/cập nhật

| Bảng/vùng dữ liệu | Dữ liệu minh họa |
|---|---|
| `inv_header` | GI `id=18001`, source `WMS_REQUEST`, ref `REQ-GI-...` |
| `inv_transaction` | `id=18101`, `ref_id=17101`, `quantity=30` |
| `wms_request_fulfillment` | Được tạo khi gửi duyệt GI: `id=17601`, request line `17101`, GI line `18101`, `claimed=30`, `state=CLAIMED` |
| Allocation | Phần reservation được gắn với fulfillment/GI; tổng giữ không tăng trùng |
| REQ-GI | `claimedQuantity +30`, `remainingToClaim -30` |

Hủy GI trước khi issue phải trả claim về REQ-GI và giải liên kết đúng một lần.

## 5. Màn hình lấy hàng PICKING — thực hiện trước GI

### 5.0. Chọn REQ-GI làm nguồn

```http
POST /wms/request/available-picking/search?page=0&size=20&sort=createDate,desc
GET  /wms/request/available-picking/{requestId}/lines
```

Header và line đều trả các số lượng sau:

- `requestedQuantity`: tổng yêu cầu.
- `plannedQuantity`: lượng đã kéo vào Picking còn hiệu lực.
- `pickedQuantity`: lượng đã xác nhận lấy thực tế.
- `remainingToPlan`: lượng còn được phép kéo vào Picking mới.
- `availableQuantity`: alias của `remainingToPlan` trên API nguồn Picking.

Các mã `itemCode`, `siteCode`, `warehouseCode`, `locationCode`, `lotCode` được join trực tiếp từ bảng master-data trong query tham chiếu; FE vẫn nhận đồng thời ID và code.

Response line minh họa:

```json
{
  "id": 17101,
  "itemId": 101,
  "itemCode": "ITEM-001",
  "siteId": 201,
  "siteCode": "SITE-HCM",
  "warehouseId": 301,
  "warehouseCode": "WH-FG",
  "locationId": 401,
  "locationCode": "A-01-02-03",
  "locationName": "Kệ A - tầng 01 - ô 02-03",
  "fromLocationId": 401,
  "fromLocationCode": "A-01-02-03",
  "fromLocationName": "Kệ A - tầng 01 - ô 02-03",
  "toLocationId": 901,
  "toLocationCode": "STAGING-OUT-01",
  "toLocationName": "Khu chờ xuất 01",
  "lotId": 501,
  "lotCode": "LOT-20260725-01",
  "reqQuantity": 100,
  "plannedQuantity": 50,
  "pickedQuantity": 40,
  "issuedQuantity": 0,
  "remainingToPlan": 50,
  "availableQuantity": 50,
  "allocationIds": [17501],
  "locationOptions": [
    {
      "fromLocationId": 401,
      "fromLocationCode": "A-01-02-03",
      "fromLocationName": "Kệ A - tầng 01 - ô 02-03",
      "locationType": "STORAGE",
      "lotId": 501,
      "lotCode": "LOT-20260725-01",
      "onHand": 40,
      "physicalAvailable": 35,
      "suggestedQuantity": 35
    },
    {
      "fromLocationId": 402,
      "fromLocationCode": "B-01-01-01",
      "fromLocationName": "Kệ B - tầng 01 - ô 01-01",
      "locationType": "STORAGE",
      "lotId": 501,
      "lotCode": "LOT-20260725-01",
      "onHand": 20,
      "physicalAvailable": 20,
      "suggestedQuantity": 15
    }
  ]
}
```

`fromLocationId/code/name` trên row là vị trí nguồn tham chiếu của REQ-GI;
`toLocationId/code/name` là vị trí đích riêng đã lưu trên row, ví dụ staging.
`locationOptions` lấy từ `item_location` hiện hành và có thể chứa các vị trí vật lý
khác trong cùng site/kho/item/lot. Backend không truy ngược phiếu cất hàng.

Trên row REQ-GI, location nguồn là bucket tồn chính thức người lập yêu cầu đã chọn;
nó không phải vị trí Mobile phải quét. Mobile chỉ chọn/quét các phần tử trong
`locationOptions`. Sau khi sinh task, `inventoryLocationId/code/name` giữ bucket
chính thức còn `fromLocationId/code/name` giữ vị trí vật lý đã chọn.

`physicalAvailable` chỉ trừ kế hoạch Picking đã lưu và lượng đã lấy chưa xuất,
bao gồm cả trạng thái `PICKED` và `PARTIALLY_ISSUED`. Việc dựng
`suggestedQuantity` không làm giảm `physicalAvailable` của row khác. Các bản ghi
`item_location` trùng khóa site/kho/vị trí/item/lot được gom thành một option.
`fromLocationName` được trả kèm code để Web/Mobile không phải query master-data thêm.
Nếu row đã có `toLocationId`, task Picking kế thừa vị trí đích này và chế độ
`MOVE_TO_STAGING` chỉ chấp nhận mã đích Mobile quét khớp với vị trí đã lập kế hoạch.

Không dùng `reqQuantity - plannedQuantity` ở FE. Khi GI đang claim một phần, reservation đã giảm tương ứng nên backend phải loại phần GI open-claim khỏi lượng Picking chưa claim để tránh trừ kép.

### 5.1. Sinh task

```http
POST /wms/task/generate-picking/request/{requestCode}
```

Có hai cách gọi cùng một endpoint:

- Không truyền body: backend tự phân bổ toàn bộ lượng còn lại qua các vị trí vật lý khả dụng.
- Truyền `lines`: Web/Mobile chọn một hoặc nhiều vị trí từ `locationOptions`; có thể tạo Picking một phần.

Ví dụ REQ-GI một dòng 100, hàng vật lý nằm ở A=40, B=35, C=25:

```json
{
  "lines": [
    { "requestLineId": 17101, "fromLocationId": 401, "lotId": 501, "quantity": 40 },
    { "requestLineId": 17101, "fromLocationId": 402, "lotId": 501, "quantity": 35 },
    { "requestLineId": 17101, "fromLocationId": 403, "lotId": 501, "quantity": 25 }
  ]
}
```

Kết quả là một `wms_task` và ba `wms_task_line`; Mobile quét lần lượt A, B, C.
FE không gửi `requestAllocationId`, `inventoryStockId` hoặc `inventoryLocationId`.
Backend tự ánh xạ các khóa này và kiểm tra lại trong Redis lock: đúng dòng REQ-GI,
đúng pool site/kho/item/vị trí/lô, không vượt `physicalAvailable` và không vượt
reservation còn lại. Vị trí/lô Mobile quét cũng phải khớp task line đã lập.

```http
POST /wms/task/search?page=0&size=20
```

Payload tìm task:

```json
{
  "taskType": "PICKING",
  "state": "NEW",
  "keyword": "REQ-GI-20260725"
}
```

`WmsTaskSearch` dùng `taskType` và `state` số ít; không gửi `taskTypes` hoặc `states`.

Task sinh ra có:

- `orgId`, `operatorId`, `description`;
- dòng nguồn theo REQ-GI/allocation;
- item, warehouse, lot, vị trí nguồn/đích bằng cả ID và code;
- `inventoryStockId`, `inventoryLocationId/code/name` là bucket tồn chính thức;
- `fromLocationId/code/name` là vị trí lấy vật lý, `toLocationId/code/name` là vị trí đích;
- `refLineId`, `refId`, `description`.

### 5.2. Dữ liệu task

| Bảng | Dữ liệu minh họa |
|---|---|
| `wms_task` | `id=19001`, `task_type=PICKING`, `state=NEW`, `description=...` |
| `wms_task_line` | `id=19101`, `ref_type=REQ-GI`, `ref_id=17101`, `request_allocation_id=17501`, `inventory_stock_id=...`, `inventory_location_id=...`, from location/lot vật lý |
| `wms_request_fulfillment` | `document_type=PICKING`, `state=PICKING_PLANNED` rồi `PICKING/PICKED` |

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
| Chọn header nguồn | `POST /wms/request/available-picking/search` | REQ-GI approved còn `remainingToPlan` |
| Chọn line nguồn | `GET /wms/request/available-picking/{id}/lines` | Không trả line đã được kéo hết |
| Sinh từ REQ-GI | `POST /wms/task/generate-picking/request/{requestCode}` | REQ-GI approved còn reservation; body chọn vị trí là tùy chọn |
| Tạo thủ công | `POST /wms/task` | Không áp dụng cho PICKING |
| Detail | `GET /wms/task/{id}` | Header và lines |
| Header/lines riêng | `GET /wms/task/{id}/header`, `GET /wms/task/{id}/lines` | Lazy-load |
| Cập nhật | `PUT /wms/task/{id}` | Chỉ `status=NEW`, `state=NEW` |
| Xóa vật lý | `DELETE /wms/task/{id}` | Chỉ task nháp chưa thực hiện |
| Assign | `PUT /wms/task/{id}/assign?operatorId=...` | Không execute |
| Start | `PUT /wms/task/start-request/{id}` | Tạo workflow, chuyển `status=PENDING`; `state=NEW` cho tới khi approve |
| Execute | `POST /wms/task/{id}/execute` hoặc `PUT /wms/task/{id}/execute` | Client mới nên dùng POST |
| Duyệt/từ chối workflow | `POST /wms/task/finish-request?status=1|3` | Body `WorkflowRequest`, theo state |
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
| Picking chọn REQ-GI | `POST /wms/request/available-picking/search`, `GET /wms/request/available-picking/{id}/lines` |
| GI chọn REQ-GI | `POST /wms/request/available-outbound/search` |
| GI chọn dòng | `GET /wms/request/available-outbound/{id}/lines` |
| Điều phối picking | `POST /wms/task/search`, `POST /wms/task/generate-picking/request/{requestCode}` |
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
- Hai lần kéo Picking đồng thời không vượt `remainingToPlan`; kiểm tra lại diễn ra trong Redis lock và transaction.
- Picking 50, GI đang claim 40 không bị trừ kép: phần kế hoạch chưa claim là 10, phần còn lập Picking là 50.
- Picking phải tồn tại trước GI từ REQ-GI; gửi duyệt GI chỉ claim lượng picked-not-issued.
- GI dùng `inventoryLocationId` chính thức, không lấy nhầm `fromLocationId` vật lý làm bucket trừ tồn.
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
