# Danh mục API và mô hình dữ liệu WMS

> Vị trí tài liệu: nhóm `api`, dùng để tra cứu đầy đủ endpoint.

> Tài liệu tra cứu nhanh. Thứ tự gọi và payload đầu cuối xem trong playbook [Inbound](wms_inbound_api_guide.md), [Outbound](wms_outbound_api_guide.md) và [chuẩn API phê duyệt](wms_workflow_api_standard.md).

Phạm vi catalog được đối chiếu trực tiếp với ba controller trong package `com.xdp.inv.wms`:

- `WmsConfigController`: 2 endpoint;
- `WmsRequestController`: 29 endpoint;
- `WmsTaskController`: 21 endpoint;
- tổng cộng: 52 endpoint WMS.

Các API Inventory Core như `/inv-header` là API liên quan được playbook dẫn ở đúng bước, nhưng không thuộc controller WMS nên không tính vào 52 endpoint trên.

## 1. Quy ước chung

### 1.1. Header

```http
cid: 10001
uid: user.login
Accept-Language: vi
Content-Type: application/json
```

- `cid` xác định company/tenant và là biên bảo mật dữ liệu.
- `uid` phục vụ phân quyền, workflow và audit.
- `Accept-Language` được dùng tại `start-request`; mặc định là `vi`.
- Không truyền company của màn hình này để truy cập ID thuộc company khác.

### 1.2. Phân trang

```http
?page=0&size=20&sort=createDate,desc
```

- `page` bắt đầu từ `0`.
- `size` do UI giới hạn hợp lý; Mobile không tải toàn bộ.
- `sort` có thể lặp theo quy ước Spring nếu cần nhiều trường.

### 1.3. Response

API sử dụng response wrapper chung của nền tảng. Client đọc `data/content/page` theo schema Swagger của phiên bản đang triển khai, không hard-code việc response luôn là mảng thuần.

Quy ước master data dành cho FE:

- response line có `itemId`, `siteId`, `warehouseId`, `locationId`, `lotId` thì trả kèm
  `itemCode`, `siteCode`, `warehouseCode`, `locationCode`, `lotCode` tương ứng;
- task line trả đủ mã site, kho, item, lot, vị trí nguồn và vị trí đích;
- outbound summary và amendment snapshot trả cả ID/code, không yêu cầu FE tự gọi
  từng danh mục để đổi ID sang mã.

Backend nạp master data theo batch/projection. Không gọi client/repository riêng cho từng dòng
response và không dùng `PESSIMISTIC_WRITE` cho các API đọc này.

### 1.4. Xử lý lỗi

| Nhóm lỗi | Ý nghĩa | Hành vi client |
|---|---|---|
| Validation | Thiếu/sai field, số không dương | Hiển thị tại field |
| Not found/tenant | ID không tồn tại hoặc không thuộc company | Đóng detail, reload |
| Conflict/state | Chứng từ đã đổi trạng thái | Reload dữ liệu |
| Remaining/stock | Nguồn không còn đủ | Refresh available endpoint |
| Idempotency | Thao tác đã được ghi nhận | Hiển thị kết quả cũ |
| Configuration | Layer 2/chính sách chưa bật | Báo quản trị cấu hình |

Danh sách tham chiếu không phải cam kết giữ chỗ. Mọi create/execute đều kiểm tra lại trong transaction.

### 1.5. Quyền API

| Nhóm hành động | `ActionMapping` thường dùng |
|---|---|
| GET, search, count, export | VIEW |
| Tạo | CREATE |
| Cập nhật, gửi duyệt, hoàn thành phê duyệt, execute, generate | UPDATE |
| Hủy yêu cầu duyệt (`cancel-request`) | CANCEL hoặc ADMIN |
| DELETE vật lý | DELETE |
| Quyết định amendment/variance | APPROVE |

Ngoài permission tại controller, service còn kiểm tra company, trạng thái và chính sách WMS. Có quyền DELETE không có nghĩa được xóa phiếu khác company hoặc phiếu không còn NEW.

### 1.6. Phân biệt xóa, hủy, từ chối và đóng

| Hành động | Có xóa bản ghi? | Dùng khi | Có giữ audit? |
|---|---:|---|---:|
| `DELETE /wms/request/{id}` | Có | Request còn NEW | Không còn header/lines |
| `PUT /wms/request/cancel-request?status=4` | Không | Hủy yêu cầu duyệt theo workflow | Có |
| `POST /wms/request/finish-request?status=3` | Không | Workflow từ chối request PENDING | Có |
| `POST /wms/request/{id}/reject` | Không | API trực tiếp tương thích cho request NEW/PENDING | Có |
| `POST /wms/request/{id}/close` | Không | API trực tiếp tương thích để hủy/đóng request | Có |
| `POST /wms/request/{id}/close-partial` | Không | REQ-GI approved đã thực hiện một phần | Có |
| `DELETE /wms/task/{id}` | Có | Task còn NEW | Không còn task/lines |
| `PUT /wms/task/cancel-request?status=4` | Không | Hủy yêu cầu duyệt task theo workflow | Có |
| `POST /wms/task/finish-request?status=3` | Không | Workflow từ chối task hợp lệ | Có |
| `POST /wms/task/{id}/reject` | Không | API trực tiếp tương thích cho task chưa COMPLETED | Có |
| `POST /wms/task/{id}/close` | Không | API trực tiếp tương thích; kết thúc theo handler | Có |

Quy tắc giao diện: nút Xóa chỉ xuất hiện ở bản nháp. Các trạng thái đã tham gia workflow phải dùng hành động nghiệp vụ tương ứng.

## 2. Search DTO chuẩn

### 2.1. WMS Request

```json
{
  "ids": [17001],
  "keyword": "REQ-GI",
  "type": "REQ-GI",
  "mode": "DIRECT",
  "modes": ["DIRECT"],
  "status": 1,
  "statusWork": "IN_PROGRESS"
}
```

Các field hợp lệ: `ids`, `keyword`, `type`, `mode`, `modes`, `status`, `statusWork`.

Không dùng: `statuses`, `types`, `states`.

### 2.2. WMS Task

```json
{
  "ids": [19001],
  "taskType": "PICKING",
  "state": "NEW",
  "status": 1,
  "keyword": "GI-20260725",
  "mode": "DIRECT",
  "modes": ["DIRECT"],
  "statusWork": "NEW"
}
```

Các field hợp lệ: `ids`, `taskType`, `state`, `status`, `keyword`, `mode`, `modes`, `statusWork`.

Không dùng: `taskTypes`, `states`, `statuses`.

## 3. API cấu hình

Trước khi dùng API task PICKING cần phân biệt cấu hình tenant và mode của từng GI:

- `enableWarehouseLogistics=true` chỉ bật khả năng vận hành vị trí;
- GI `WMS_REQUEST` hoặc GI trực tiếp của `scm-inv-service` dùng `LOCAL_WMS`;
- GI PO/SO/POS mặc định `DIRECT` để tương thích ngược;
- nguồn tích hợp muốn kho nội bộ thực hiện truyền `data.wmsExecutionMode=LOCAL_WMS`;
- `syncAuto=true` và `DOCUMENT-CANCEL` không tạo kế hoạch PICKING hậu kỳ.

Mode sai hoặc mode `REVERSAL` do client tự truyền bị từ chối.

| Method | Endpoint | Công dụng |
|---|---|---|
| GET | `/wms/config` | Lấy cấu hình WMS hiệu lực của company |
| POST | `/wms/config` | Tạo/cập nhật cấu hình Layer 2 |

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
  "overIssuePolicy": "STRICT"
}
```

### 3.1. `GET /wms/config`

| Thuộc tính | Mô tả |
|---|---|
| Body | Không có |
| Query | Không có |
| Response data | `TenantWmsConfig` hiệu lực của company trong `cid` |
| Tác động dữ liệu | Không |
| Khi chưa cấu hình | Trả cấu hình mặc định chỉ bật Layer 1 |

API có thể đọc từ Redis cache rồi fallback database. Không lấy cấu hình của company khác bằng `companyId` trên URL vì company được xác định bằng `cid`.

### 3.2. `POST /wms/config`

| Thuộc tính | Mô tả |
|---|---|
| Body | `TenantWmsConfig` như payload trên |
| Response data | Cấu hình đã chuẩn hóa và lưu |
| Tác động dữ liệu | Tạo/cập nhật bản ghi `config` type `wms_config`, đồng thời cập nhật cache |
| Quyền | UPDATE |

`companyId` trong body không thay thế `cid`. Service lưu theo company trong request context. Các enum không hợp lệ bị từ chối, không lưu một phần.

Không có API DELETE cho cấu hình WMS.

## 4. API WMS Request

### 4.1. CRUD, workflow và tra cứu

| Method | Endpoint | Màn hình/hành động | Body | Tác động chính |
|---|---|---|---|---|
| POST | `/wms/request` | Tạo mới | `WmsRequest` | Tạo header và lines |
| PUT | `/wms/request/{id}` | Cập nhật toàn phiếu | `WmsRequest` | Sửa header, thêm/sửa/xóa dòng được chỉ định |
| PUT | `/wms/request/{id}/lines` | Lưu riêng lưới chi tiết | `WmsRequestLineDTO[]` | Chỉ thêm/sửa dòng |
| DELETE | `/wms/request/{id}` | Xóa phiếu nháp | Không | Xóa vật lý header và lines |
| GET | `/wms/request/{id}` | Detail đầy đủ | Không | Không đổi dữ liệu |
| GET | `/wms/request/{id}/header` | Tải header | Không | Không đổi dữ liệu |
| GET | `/wms/request/{id}/lines` | Tải lưới dòng | Không | Không đổi dữ liệu |
| GET | `/wms/request/code/{code}` | Mở detail theo mã | Không | Không đổi dữ liệu |
| POST | `/wms/request/search` | Màn hình danh sách | `WmsRequestSearch` | Không đổi dữ liệu |
| GET | `/wms/request/count-task` | Badge số lượng workflow | Không | Không đổi dữ liệu |
| POST | `/wms/request/export` | Lấy dataset xuất Excel | `WmsRequestSearch` | Không đổi dữ liệu |
| PUT | `/wms/request/start-request/{id}` | Gửi duyệt | Không | NEW → PENDING; chạy nghiệp vụ gửi duyệt |
| PUT | `/wms/request/cancel-request` | Workflow callback hủy | `WorkflowRequest` | Hủy/từ chối và hoàn nghiệp vụ liên quan |
| POST | `/wms/request/finish-request` | Workflow callback kết thúc | `WorkflowRequest` | Duyệt hoặc từ chối theo `status` |
| POST | `/wms/request/{id}/approve` | Duyệt trực tiếp | Không | PENDING → APPROVED |
| POST | `/wms/request/{id}/reject` | Từ chối trực tiếp | Không | NEW/PENDING → REJECTED/CANCELLED |
| POST | `/wms/request/{id}/close` | Đóng/hủy trực tiếp | Không | NEW/PENDING → CANCELLED |

### 4.1.1. Tạo mới — `POST /wms/request`

Payload đầy đủ:

```json
{
  "header": {
    "code": "REQ-GI-20260725-001",
    "type": "REQ-GI",
    "mode": "DIRECT",
    "autoPush": false,
    "orgId": 10001,
    "supplier": null,
    "expectedDate": "2026-07-26T02:00:00Z",
    "description": "Yêu cầu xuất cho đơn SO-001",
    "cateRequestId": 90001
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "reqQuantity": 50,
      "unit": "EA",
      "secondaryUnit": "BOX",
      "secondaryQuantity": 5,
      "unitPrice": 100000,
      "amount": 5000000,
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-FG",
      "locationCode": "A-01-02-03",
      "lotCode": "LOT-20260725-01",
      "refType": "SO",
      "refHeaderCode": "SO-001",
      "refId": 500001,
      "description": "Giao đợt 1"
    }
  ],
  "deleteIds": [],
  "showError": true
}
```

Điều kiện:

- Layer Request Planning đã bật.
- Có `header`, có ít nhất một line.
- `type` hợp lệ.
- Nếu bỏ `header.code`, backend sinh mã.
- Mã tự truyền không được trùng trong company.
- Master data và số lượng được handler của từng loại yêu cầu kiểm tra.

Response data là `WmsRequestResponse`: chứa header có ID vừa tạo và thông tin lỗi theo dòng nếu chạy chế độ gom lỗi.

Tác động:

- tạo `wms_request_header`;
- tạo `wms_request_line`;
- chưa giữ hoặc thay đổi tồn chỉ vì vừa tạo nháp.

### 4.1.2. Cập nhật toàn phiếu — `PUT /wms/request/{id}`

Chỉ cho phép khi workflow `status` là:

- `5` — NEW;
- `2` — PENDING.

Payload dùng cùng cấu trúc `WmsRequest`, nhưng:

- line có `id` thuộc phiếu: cập nhật;
- line không có `id`: thêm mới;
- chỉ line có ID nằm trong `deleteIds` mới bị xóa;
- line cũ không gửi trong `lines` nhưng cũng không nằm trong `deleteIds` vẫn còn nguyên.

```json
{
  "header": {
    "type": "REQ-GI",
    "mode": "DIRECT",
    "orgId": 10002,
    "expectedDate": "2026-07-27T02:00:00Z",
    "description": "Đổi ngày giao"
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
    },
    {
      "itemCode": "ITEM-002",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-FG",
      "reqQuantity": 5,
      "unit": "EA"
    }
  ],
  "deleteIds": [17102],
  "showError": true
}
```

Không dùng API này để sửa REQ-GI đã approved. Dùng amendment Phase 4.

### 4.1.3. Cập nhật riêng lines — `PUT /wms/request/{id}/lines`

Body là mảng trực tiếp, không bọc `header/lines`:

```json
[
  {
    "id": 17101,
    "itemCode": "ITEM-001",
    "siteCode": "SITE-HCM",
    "warehouseCode": "WH-FG",
    "locationCode": "A-01-02-03",
    "lotCode": "LOT-20260725-01",
    "reqQuantity": 45,
    "unit": "EA",
    "description": "Sửa số lượng dòng"
  },
  {
    "itemCode": "ITEM-002",
    "siteCode": "SITE-HCM",
    "warehouseCode": "WH-FG",
    "reqQuantity": 5,
    "unit": "EA"
  }
]
```

Điều kiện chỉ `NEW`, giống cập nhật toàn phiếu.

API này:

- cập nhật line có ID hợp lệ;
- thêm line không có ID;
- không sửa header;
- không có `deleteIds`, do đó không dùng để xóa dòng.

Muốn xóa dòng, dùng `PUT /wms/request/{id}` và truyền ID trong `deleteIds`.

### 4.1.4. Xóa vật lý — `DELETE /wms/request/{id}`

> Cảnh báo: đây là xóa vật lý phiếu nháp, không phải nút “Hủy yêu cầu”.

| Điều kiện | Kết quả |
|---|---|
| `status=5` NEW | Xóa toàn bộ lines rồi xóa header |
| PENDING/APPROVED/REJECTED/CANCELLED | Bị từ chối |
| ID khác company hoặc không tồn tại | Not found |

API không có body. FE chỉ hiển thị nút Xóa khi `status=5` và phải có hộp xác nhận chứa mã phiếu. Không gọi DELETE sau khi người dùng đã gửi duyệt.

Để hủy phiếu đang NEW/PENDING theo nghiệp vụ và giữ audit, dùng `close`, `reject` hoặc workflow `cancel-request` tùy màn hình.

### 4.1.5. Các API detail

| Endpoint | Query | Response data | Khi dùng |
|---|---|---|---|
| `GET /wms/request/{id}` | `pendingOnly=false` | `{header, lines}` | Màn hình xem/sửa đầy đủ |
| `GET /wms/request/{id}/header` | Không | `WmsRequestHeaderDTO` | Chỉ cần header/workflow |
| `GET /wms/request/{id}/lines` | `pendingOnly=false` | `WmsRequestLineDTO[]` | Lazy-load lưới chi tiết |
| `GET /wms/request/code/{code}` | `pendingOnly=false` | `{header, lines}` | Mở từ mã tham chiếu/deep link |

Khi `pendingOnly=true`, chỉ trả line có `executedQuantity < reqQuantity`. Đây là lọc hiển thị, không khóa hoặc giữ nguồn.

### 4.1.6. Danh sách — `POST /wms/request/search`

```http
POST /wms/request/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "REQ-GI",
  "type": "REQ-GI",
  "mode": "DIRECT",
  "status": 5,
  "statusWork": -1
}
```

Response data là `Page<WmsRequestHeaderDTO>`, không kèm toàn bộ lines. Khi mở một dòng, gọi detail.

`statusWork`:

- `-1`: tất cả theo filter;
- `0`: phiếu tôi tạo;
- `1`: việc cần tôi duyệt;
- `2`: việc tôi đã duyệt.

### 4.1.7. Đếm workflow — `GET /wms/request/count-task`

```http
GET /wms/request/count-task?type=REQ-GI
```

Response:

```json
{
  "countAll": 20,
  "countPending": 4,
  "countApproved": 12,
  "countRequest": 2
}
```

Dùng cho badge/tab, không dùng thay danh sách.

### 4.1.8. Export — `POST /wms/request/export`

Body dùng `WmsRequestSearch`, không có tham số phân trang. Response service hiện là `List<WmsRequestHeaderDTO>` để lớp client/xuất file xử lý tiếp; không giả định đây là stream Excel nhị phân.

### 4.1.9. Gửi duyệt — `PUT /wms/request/start-request/{id}`

Chỉ nhận phiếu `status=5` NEW và không có body.

Tác động theo loại:

- REQ-GR tham chiếu PO: ghi nhận `ref_usage` PO.
- REQ-GI: giữ tồn ngay tại bước này.
- khởi động workflow;
- chuyển `status` sang `2` PENDING.

Nếu workflow khởi động lỗi, nghiệp vụ pre-process phải được rollback/compensate. Không bấm gửi duyệt nhiều lần.

### 4.1.10. Duyệt/từ chối/đóng trực tiếp (API tương thích)

| Endpoint | Trạng thái đầu vào | Trạng thái sau | Nghiệp vụ kèm theo |
|---|---|---|---|
| `POST /wms/request/{id}/approve` | PENDING | APPROVED, `IN_PROGRESS` | REQ-GI không giữ lần hai |
| `POST /wms/request/{id}/reject` | NEW/PENDING | REJECTED, `CANCELLED` | Giải allocation REQ-GI hoặc PO ref usage |
| `POST /wms/request/{id}/close` | NEW/PENDING | CANCELLED | Giải allocation/ref usage |

Request đã APPROVED bị chặn ở `reject` và `close`. Với REQ-GI approved cần đóng phần còn lại, dùng `close-partial`, không dùng `close`.

Không dùng ba endpoint trực tiếp này trong cấu hình workflow mới. Workflow phải
dùng `finish-request?status=1|3` và truyền ID trong `WorkflowRequest.rootId`.

### 4.1.11. Callback workflow

`PUT /wms/request/cancel-request?status=4`

```json
{
  "requestedBy": "manager.01",
  "rootId": 17001,
  "state": "CANCELLED"
}
```

`POST /wms/request/finish-request?status=1`

```json
{
  "requestedBy": "manager.01",
  "rootId": 17001,
  "state": "APPROVED"
}
```

- `rootId` là ID WMS request.
- `finish-request` với `status=1` chạy approve; `status=3` chạy reject.
- Đây là callback cho workflow engine. FE nghiệp vụ thông thường không gọi callback rồi gọi tiếp endpoint approve/reject trực tiếp.
- Response thành công của `finish-request` không có `data`, thống nhất với
  `InvHeaderController`.
- Hợp đồng đầy đủ: [Chuẩn API phê duyệt WMS](wms_workflow_api_standard.md).

### 4.2. API nguồn tham chiếu

| Method | Endpoint | Body/response | Màn hình dùng |
|---|---|---|---|
| POST | `/wms/request/available-inbound/search` | `WmsRequestSearch` → page header ref | GR chọn REQ-GR còn nhận |
| GET | `/wms/request/available-inbound/{id}/lines` | Không → line ref còn nhận | GR chọn dòng còn nhận |
| POST | `/wms/request/available-picking/search` | `WmsRequestSearch` → page header ref | Picking chọn REQ-GI còn `remainingToPlan` |
| GET | `/wms/request/available-picking/{id}/lines` | Không → line ref | Picking chọn dòng; có planned/picked/remainingToPlan |
| POST | `/wms/request/goods-issue-sources/search` | `WmsRequestSearch` → page header ref | GI chọn REQ-GI đã Picking còn `remainingToClaim` |
| GET | `/wms/request/goods-issue-sources/{id}/lines` | Không → line ref | GI chọn dòng; có planned/picked/claimed/issued |
| POST | `/wms/request/available-outbound/search` | Deprecated alias | Dùng `/goods-issue-sources/search` |
| GET | `/wms/request/available-outbound/{id}/lines` | Deprecated alias | Dùng `/goods-issue-sources/{id}/lines` |

Các cặp này thay thế `reference-headers/reference-lines` trong luồng WMS vì chúng có kiểm tra remaining theo đúng nghiệp vụ và join trực tiếp master-data để trả đủ ID/code.

Các API này chỉ đọc và không giữ nguồn. Create GR/GI vẫn kiểm tra lại trong transaction.

### 4.3. Phase 4 outbound

| Method | Endpoint | Body | Response/tác động |
|---|---|---|---|
| POST | `/wms/request/{id}/amendments` | `WmsOutboundAmendmentRequest` | Tạo amendment PENDING, chưa đổi request |
| GET | `/wms/request/{id}/amendments` | Không | Danh sách version và snapshot lines |
| POST | `/wms/request/amendments/{amendmentId}/decision` | `{approved, reason}` | Duyệt áp delta hoặc từ chối |
| POST | `/wms/request/fulfillments/{fulfillmentId}/variances` | `{requestedIssueQuantity, reason}` | Tạo variance PENDING |
| POST | `/wms/request/variances/{varianceId}/decision` | `{approved, reason}` | Duyệt cập nhật claim/GI/picking hoặc từ chối |
| GET | `/wms/request/{id}/variances` | Không | Lịch sử variance của REQ-GI |
| POST | `/wms/request/{id}/close-partial` | `{reason}` | Giải phần chưa claim, state `CLOSED_PARTIAL` |
| GET | `/wms/request/{id}/outbound-summary` | Không | Tổng hợp header/line/fulfillment |

Không có API DELETE amendment hoặc variance. Dấu vết duyệt/từ chối phải được giữ lại.

Payload Phase 4:

```json
{
  "reason": "Khách tăng nhu cầu",
  "lines": [
    {
      "requestLineId": 17101,
      "newQuantity": 55,
      "description": "Tăng dòng hiện tại"
    }
  ]
}
```

Decision amendment/variance:

```json
{
  "approved": true,
  "reason": "Đã kiểm tra và chấp thuận"
}
```

Variance:

```json
{
  "requestedIssueQuantity": 28,
  "reason": "Thiếu 2 EA tại vị trí picking"
}
```

Close partial:

```json
{
  "reason": "Khách chấp nhận giao thiếu phần còn lại"
}
```

## 5. API WMS Task

| Method | Endpoint | Hành động | Body |
|---|---|---|---|
| POST | `/wms/task` | Tạo task thủ công; PICKING chỉ hỗ trợ GI trực tiếp cũ | `WmsTaskRequest` |
| PUT | `/wms/task/{id}` | Sửa task | `WmsTaskRequest` |
| DELETE | `/wms/task/{id}` | Xóa vật lý task nháp | Không |
| POST | `/wms/task/generate-putaway/{grCode}` | Sinh PUT_AWAY từ GR | Không |
| POST | `/wms/task/generate-picking/request/{requestCode}` | Sinh PICKING từ REQ-GI đã duyệt | Không |
| POST | `/wms/task/generate-picking/{giCode}` | Deprecated; sinh PICKING từ GI trực tiếp | Không |
| PUT | `/wms/task/{id}/assign?operatorId=...` | Giao nhân viên | Không |
| POST/PUT | `/wms/task/{id}/execute` | Xác nhận thao tác vật lý | `WmsTaskExecutionDTO[]` |
| POST | `/wms/task/{id}/approve` | Duyệt task đã hoàn thành | Không |
| POST | `/wms/task/{id}/reject` | Từ chối/hủy task chưa hoàn thành | Không |
| POST | `/wms/task/{id}/close` | Đóng task theo handler loại task | Không |
| PUT | `/wms/task/start-request/{id}` | Bắt đầu task/workflow | Không |
| PUT | `/wms/task/cancel-request` | Workflow callback hủy | `WorkflowRequest` |
| POST | `/wms/task/finish-request` | Workflow callback kết thúc | `WorkflowRequest` |
| POST | `/wms/task/search` | Danh sách task | `WmsTaskSearch` |
| GET | `/wms/task/count-task` | Badge workflow | Không |
| POST | `/wms/task/export` | Dataset xuất Excel | `WmsTaskSearch` |
| GET | `/wms/task/{id}` | Detail header và lines | Không |
| GET | `/wms/task/{id}/header` | Chỉ header | Không |
| GET | `/wms/task/{id}/lines` | Chỉ lines | Không |
| POST | `/wms/task/available-put-away/search` | GR còn có thể cất | `WmsTaskSearch` |
| GET | `/wms/task/available-put-away/{headerId}/lines` | Dòng GR còn có thể cất | Không |
| POST | `/wms/task/available-picking/search` | Deprecated; nguồn GI trực tiếp cũ | `WmsTaskSearch` |
| GET | `/wms/task/available-picking/{headerId}/lines` | Deprecated; dòng GI trực tiếp cũ | Không |

### 5.1. Tạo task — `POST /wms/task`

```json
{
  "header": {
    "code": "TSK-PUT-20260725-001",
    "taskType": "PUT_AWAY",
    "orgId": 10001,
    "operatorId": "putaway.01",
    "description": "Cất GR-20260725-001"
  },
  "lines": [
    {
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-RAW",
      "itemCode": "ITEM-001",
      "lotCode": "LOT-20260725-01",
      "fromLocationCode": "RECEIVING-01",
      "toLocationCode": "A-01-02-03",
      "quantity": 20,
      "unit": "EA",
      "refType": "GR",
      "refHeaderCode": "GR-20260725-001",
      "refLineId": 8101,
      "refId": 8101,
      "description": "Pallet số 1"
    }
  ],
  "deleteIds": [],
  "showError": true
}
```

Điều kiện:

- Warehouse Logistics đã bật.
- Có header và ít nhất một line.
- Master data, vị trí nguồn/đích, lot và reference hợp lệ.

Tác động: tạo `wms_task` và `wms_task_line`; chưa execute dịch chuyển vật lý.

### 5.2. Cập nhật task — `PUT /wms/task/{id}`

Chỉ cho phép task có `status=NEW` và `state=NEW`.

- Header hiện cập nhật các trường `orgId`, `operatorId`, `description` khi được truyền.
- Line có ID: cập nhật.
- Line không ID: thêm.
- Line trong `deleteIds`: xóa.
- Line bị bỏ khỏi payload nhưng không nằm trong `deleteIds`: vẫn giữ.

Không sửa task đã approved/completed bằng API này.

### 5.3. Xóa task — `DELETE /wms/task/{id}`

> Đây là xóa vật lý task nháp, không phải reject/cancel.

Chỉ task `status=5` NEW được xóa. Service xóa toàn bộ `wms_task_line` rồi xóa `wms_task`. Task PENDING, APPROVED hoặc đã thực hiện bị chặn.

FE phải:

- chỉ hiện nút Xóa ở task nháp;
- xác nhận bằng mã task;
- dùng reject/cancel cho task đã đi workflow;
- không dùng DELETE để cố hoàn tác PUT_AWAY/PICKING đã execute.

### 5.4. Sinh task từ chứng từ

| Endpoint | Nguồn | Kết quả |
|---|---|---|
| `POST /wms/task/generate-putaway/{grCode}` | GR đã approved, chưa bị cancel, còn quantity | PUT_AWAY với line nguồn từ giao dịch GR |
| `POST /wms/task/generate-picking/request/{requestCode}` | REQ-GI approved còn reservation và tồn vị trí | PICKING mang cả bucket tồn chính thức và vị trí vật lý |
| `POST /wms/task/generate-picking/{giCode}` | Deprecated; GI trực tiếp WMS hợp lệ còn cần lấy | PICKING tương thích luồng cũ; chặn `WMS_REQUEST` |

Các API không có body. Backend khóa theo request/picking-pool và kiểm tra lại phần nguồn đã được task hoặc GI khác dùng để tránh planned trùng/vượt.

### 5.5. Giao việc — `PUT /wms/task/{id}/assign`

```http
PUT /wms/task/19001/assign?operatorId=picker.01
```

Không có body. Response data là `WmsTaskDTO` sau khi gán. API chỉ đổi người thực hiện, không execute.

### 5.6. Execute — `POST` hoặc `PUT /wms/task/{id}/execute`

Cả POST và PUT đi vào cùng một method để tương thích client. Nên chuẩn hóa client mới dùng POST.

```json
[
  {
    "taskLineId": 19101,
    "actualLocationCode": "A-01-02-03",
    "actualLotCode": "LOT-20260725-01",
    "toLocationCode": "STAGING-OUT-01",
    "actualQuantity": 10,
    "comments": "Lần quét 1",
    "idempotencyKey": "PDA-01-20260725-000001",
    "serialNumbers": ["SERIAL-001"],
    "handlingUnitCodes": ["HU-0001"]
  }
]
```

Tác động:

- tăng `executedQuantity` theo delta;
- ghi execution/idempotency/serial/HU với picking;
- cập nhật vị trí/lot theo handler;
- cập nhật task `IN_PROGRESS` hoặc `COMPLETED`;
- không cho tổng executed vượt planned.

### 5.7. Start, approve, reject và close task

| Endpoint | Điều kiện/ý nghĩa |
|---|---|
| `PUT /wms/task/start-request/{id}` | Khóa task và nguồn, chạy pre-process, chuyển task `IN_PROGRESS` |
| `POST /wms/task/{id}/approve` | Chỉ duyệt khi task state đã `COMPLETED`; đặt workflow status APPROVED |
| `POST /wms/task/{id}/reject` | Chặn task đã COMPLETED; chuyển `CANCELLED` theo handler |
| `POST /wms/task/{id}/close` | Hành vi phụ thuộc loại task; PUT_AWAY/PICKING hiện đóng thành `COMPLETED` |

`close` không phải DELETE. Tester phải kiểm tra handler của loại task mới nếu sau này thêm TRANSFER/AUDIT.

Ba API approve/reject/close là API trực tiếp được giữ để tương thích. Cấu hình
workflow mới dùng bộ `start-request`, `cancel-request`, `finish-request` tại mục
5.8.

### 5.8. Callback workflow task

`PUT /wms/task/cancel-request?status=4`

```json
{
  "requestedBy": "manager.01",
  "rootId": 19001,
  "state": "CANCELLED"
}
```

`POST /wms/task/finish-request?status=1` dùng cùng body.

- `rootId` là task ID.
- `finish-request status=1` approve; `status=3` reject.
- Không gọi callback và endpoint trực tiếp cho cùng một quyết định.
- Response thành công của `finish-request` không có `data`, thống nhất với
  `InvHeaderController`.

### 5.9. Danh sách, đếm và export

`POST /wms/task/search?page=0&size=20&sort=createDate,desc`

```json
{
  "taskType": "PICKING",
  "state": "NEW",
  "status": 5,
  "keyword": "GI-20260725",
  "statusWork": -1
}
```

Response là `Page<WmsTaskDTO>` dạng header/projection cho màn hình danh sách.

`GET /wms/task/count-task?taskType=PICKING` trả `countAll`, `countPending`, `countApproved`, `countRequest`.

`POST /wms/task/export` nhận `WmsTaskSearch`, không phân trang và hiện trả `List<WmsTaskDTO>`; không mặc định coi là binary Excel.

### 5.10. Detail task

| Endpoint | Response | Dùng khi |
|---|---|---|
| `GET /wms/task/{id}` | `WmsTaskDTO` có lines | Mở detail/Mobile execute |
| `GET /wms/task/{id}/header` | `WmsTaskDTO` không lines | Chỉ cần header/workflow |
| `GET /wms/task/{id}/lines` | `WmsTaskLineDTO[]` | Lazy-load lưới |

### 5.11. Nguồn PUT_AWAY

`POST /wms/task/available-put-away/search` trả page GR approved, chưa cancel và còn quantity sau khi trừ task active.

`GET /wms/task/available-put-away/{headerId}/lines` kiểm tra lại:

- header tồn tại trong company;
- đúng loại GR;
- status approved;
- chưa có phiếu cancel;
- chỉ trả line `availableQuantity > EPSILON`.

## 6. DTO task dành cho Mobile

### 6.1. Header

Các trường chính:

```json
{
  "id": 19001,
  "companyId": 10001,
  "code": "PICK-20260725-001",
  "taskType": "PICKING",
  "orgId": 10001,
  "operatorId": "picker.01",
  "state": "IN_PROGRESS",
  "description": "Lấy hàng cho GI-20260725-001",
  "lines": []
}
```

### 6.2. Line

```json
{
  "id": 19101,
  "siteId": 20001,
  "siteCode": "SITE-HCM",
  "warehouseId": 30001,
  "warehouseCode": "WH-FG",
  "taskId": 19001,
  "itemId": 10001,
  "itemCode": "ITEM-001",
  "itemName": "Thành phẩm A",
  "lotId": 50001,
  "lotCode": "LOT-20260725-01",
  "fromLocationId": 40001,
  "fromLocationCode": "A-01-02-03",
  "toLocationId": 40002,
  "toLocationCode": "STAGING-OUT-01",
  "quantity": 30,
  "executedQuantity": 10,
  "unit": "EA",
  "refType": "GI",
  "refHeaderCode": "GI-20260725-001",
  "refLineId": 18101,
  "refId": 18101,
  "state": "IN_PROGRESS",
  "description": "Ưu tiên pallet nguyên"
}
```

### 6.3. Execute

```json
[
  {
    "taskLineId": 19101,
    "actualLocationCode": "A-01-02-03",
    "actualLotCode": "LOT-20260725-01",
    "toLocationCode": "STAGING-OUT-01",
    "actualQuantity": 10,
    "comments": "Lần quét 1",
    "idempotencyKey": "PDA-01-20260725-000001",
    "serialNumbers": ["SERIAL-001"],
    "handlingUnitCodes": ["HU-0001"]
  }
]
```

## 7. Bản đồ bảng dữ liệu

```mermaid
erDiagram
    WMS_REQUEST_HEADER ||--o{ WMS_REQUEST_LINE : contains
    WMS_REQUEST_LINE ||--o{ ITEM_WAREHOUSE_ALLOCATION : reserves
    WMS_REQUEST_LINE ||--o{ WMS_REQUEST_FULFILLMENT : fulfills
    INV_HEADER ||--o{ INV_TRANSACTION : contains
    INV_TRANSACTION ||--o{ WMS_REQUEST_FULFILLMENT : targets
    WMS_TASK ||--o{ WMS_TASK_LINE : contains
    INV_TRANSACTION ||--o{ WMS_TASK_LINE : sources
    WMS_TASK_LINE ||--o{ WMS_PICKING_EXECUTION : executes
    WMS_REQUEST_HEADER ||--o{ WMS_OUTBOUND_AMENDMENT : versions
    WMS_OUTBOUND_AMENDMENT ||--o{ WMS_OUTBOUND_AMENDMENT_LINE : snapshots
    WMS_REQUEST_FULFILLMENT ||--o{ WMS_OUTBOUND_VARIANCE : adjusts
```

| Bảng | Chức năng |
|---|---|
| `wms_request_header` | Header REQ-GR/REQ-GI |
| `wms_request_line` | Nhu cầu và tiến độ từng chiều tồn |
| `item_warehouse_allocation` | Giữ tồn REQ-GI và liên kết GI |
| `wms_request_fulfillment` | Claim/picked/issued giữa request line và GI line |
| `wms_task` | Header công việc PUT_AWAY/PICKING |
| `wms_task_line` | Nguồn, đích, lot, planned/executed |
| `wms_picking_execution` | Ledger từng lần picking, gồm idempotency key |
| `wms_picking_execution_code` | Mỗi serial/HU đã quét theo execution |
| `wms_outbound_amendment` | Phiên bản điều chỉnh REQ-GI |
| `wms_outbound_amendment_line` | Snapshot old/new/delta |
| `wms_outbound_variance` | Chênh lệch xuất theo fulfillment |
| `inv_header`, `inv_transaction` | Chứng từ và giao dịch GR/GI lõi |

## 8. Ví dụ truy vết một chuỗi outbound

```text
wms_request_header.id       = 17001
  └─ wms_request_line.id    = 17101
      ├─ allocation.id      = 17501
      └─ fulfillment.id     = 17601
           └─ inv_transaction.id = 18101
                └─ wms_task_line.ref_id = 18101
                     └─ picking execution.task_line_id = 19101
```

Khi điều tra sai số, bắt đầu từ request line, lần theo fulfillment đến GI line rồi đến task/execution. Không ghép bằng mã hiển thị nếu đã có ID.
