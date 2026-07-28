# Hướng dẫn API WMS Transfer — Phase 0 đến 4

> Phạm vi riêng: `REQ-TRN → giữ hàng → TRN claim → TRANSFER task → posting TRN`.
> Không mô tả REQ-GR/GR/PUT_AWAY, REQ-GI/GI/PICKING hoặc kiểm kê.
>
> Đây là hợp đồng API theo từng màn hình. Ví dụ xuyên suốt và dữ liệu thay đổi
> tại từng bảng xem [Luồng và dữ liệu mẫu WMS Transfer](../flows/wms_transfer_flow_and_data.md).

## 1. Tổng quan

```mermaid
flowchart LR
    A["REQ-TRN"] --> B["Gửi duyệt<br/>giữ tồn nguồn"]
    B --> C["Tạo TRN<br/>chọn REQ-TRN"]
    C --> D["Gửi duyệt TRN<br/>claim hold"]
    D --> E["RELEASED_FOR_TRANSFER"]
    E --> F["TRANSFER task"]
    F --> G["Mobile execute<br/>item_location"]
    G --> H["Posting TRN<br/>tồn + lot + giá"]
```

| Thành phần | Vai trò | Thay đổi tồn? |
|---|---|---:|
| REQ-TRN | Kế hoạch nguồn → đích | Chỉ giữ tồn nguồn |
| TRN | Chứng từ Core điều chuyển nguyên tử | Chỉ thay đổi tồn khi posting |
| TRANSFER task | Xác nhận di chuyển vật lý | Đổi `item_location`, chưa đổi tồn Core |

## 2. Điều kiện trước khi dùng

- Header chung: `cid`, `uid`, `Content-Type: application/json`.
- `enableRequestPlanning=true` để dùng REQ-TRN.
- `enableAllocation=true` để giữ và claim tồn.
- `enableWarehouseLogistics=true` để dùng TRANSFER task.
- `transferCreationMode=AUTO_CREATE` hoặc `MANUAL_CREATE`.
- Nguồn và đích phải là location lá.
- Lô nguồn và lô đích phải tồn tại, đúng item/site/warehouse/location.
- Không dùng `PESSIMISTIC_WRITE`; luồng ghi dùng Redis lock và transaction.

Kiểm tra cấu hình bằng `GET /wms/config`.

### 2.1. Quy ước input/output

| Nhóm API | Input | Dữ liệu nghiệp vụ trả về |
|---|---|---|
| Search REQ-TRN | `WmsRequestSearch` + pageable | `Page<WmsRequestHeaderDTO>` |
| Create/update REQ-TRN | `WmsRequest {header, lines, deleteIds, showError}` | `WmsRequestResponse` |
| Detail REQ-TRN | Path `id/code`, tùy chọn `pendingOnly` | `WmsRequest {header, lines}` |
| Search TRN | `InvHeaderSearch` + pageable | `Page<InvHeaderDTO>` |
| Create/update/detail TRN V2 | `InvRequest` | `InvResponse`/`InvResponseV2` |
| Search TRANSFER | `WmsTaskSearch` + pageable | `Page<WmsTaskDTO>` |
| Generate/execute TRANSFER | `trnCode` hoặc `List<WmsTaskExecutionDTO>` | `WmsTaskDTO` |
| Header/lines task | Path `taskId` | `WmsTaskDTO` hoặc `List<WmsTaskLineDTO>` |
| Reconcile | Path `trnCode` | Boolean |

API search chỉ phục vụ lưới. Khi mở form phải gọi detail/header/lines để lấy đủ
ID/code nguồn, đích, lot, location và workflow config.

## 3. Bản đồ API theo từng màn hình

### 3.1. Màn hình A — Yêu cầu điều chuyển REQ-TRN

| Chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Danh sách | `POST /wms/request/search` | Body đặt `type=REQ-TRN` |
| Đếm tab | `GET /wms/request/count-task?type=REQ-TRN` | Badge workflow |
| Tạo mới | `POST /wms/request` | Tạo header và cặp nguồn → đích |
| Detail đầy đủ | `GET /wms/request/{id}` | Trả `{header, lines}` |
| Detail theo mã | `GET /wms/request/code/{code}` | Mở từ code/deep link |
| Header riêng | `GET /wms/request/{id}/header` | Header và workflow config |
| Lines riêng | `GET /wms/request/{id}/lines` | Lưới line; có `pendingOnly` |
| Sửa cả phiếu | `PUT /wms/request/{id}` | Sửa header/lines, xóa bằng `deleteIds` |
| Sửa riêng lines | `PUT /wms/request/{id}/lines` | Thêm/sửa, không xóa |
| Xóa phiếu nháp | `DELETE /wms/request/{id}` | Chỉ bản nháp đủ điều kiện |
| Gửi duyệt | `PUT /wms/request/start-request/{id}` | Tạo hold `REQ_TRN` |
| Duyệt workflow | `POST /wms/request/finish-request?status=1` | Body `WorkflowRequest`; APPROVED/IN_PROGRESS |
| Từ chối workflow | `POST /wms/request/finish-request?status=3` | Body `WorkflowRequest`; giải hold và reject |
| Hủy yêu cầu duyệt | `PUT /wms/request/cancel-request?status=4` | Body `WorkflowRequest`; đóng phiếu chưa thực hiện |
| Export | `POST /wms/request/export` | Body `WmsRequestSearch` |

Payload danh sách:

```http
POST /wms/request/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "REQ-TRN",
  "type": "REQ-TRN",
  "status": -1,
  "statusWork": -1
}
```

Payload tạo:

```json
{
  "header": {
    "code": "REQ-TRN-20260727-001",
    "type": "REQ-TRN",
    "mode": "DIRECT",
    "orgId": 10001,
    "description": "Chuyển hàng từ WH-A sang WH-B"
  },
  "lines": [
    {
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
      "toSiteId": 11001,
      "toSiteCode": "SITE-HCM",
      "toWarehouseId": 12002,
      "toWarehouseCode": "WH-B",
      "toLocationId": 13002,
      "toLocationCode": "B-01-01",
      "reqQuantity": 50,
      "unit": "EA"
    }
  ],
  "deleteIds": [],
  "showError": true
}
```

Một line là một cặp nguyên tử. Backend không gộp các line chỉ vì cùng item.

### 3.2. Màn hình B — Chứng từ điều chuyển TRN

| Chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Danh sách TRN | `POST /inv-header/list/search` | Filter `transactions=["TRN"]` |
| Đếm tab | `GET /inv-header/count-task?transaction=TRN` | Badge workflow |
| Tạo V1 | `POST /inv-header` | Body `InvHeaderDTO` |
| Tạo V2 | `POST /inv-header/create` | Body `InvRequest` |
| Header V1 | `GET /inv-header/{id}` | Chỉ header |
| Detail V2 | `GET /inv-header/v2/{id}` | Header và lot items |
| Sửa V1 | `PUT /inv-header/{id}` | Body `InvHeaderDTO` |
| Sửa V2 | `PUT /inv-header/update/{id}` | Body `InvRequest` |
| Disable | `DELETE /inv-header/{id}` | Disable mềm |
| Enable | `PUT /inv-header/{id}/enable` | Kích hoạt lại |
| Search lot lines | `POST /lot-transaction/search` | Phân trang SOURCE/TARGET |
| Lưu cặp lot | `PUT /lot-transaction/process-save/{headerId}` | `LotTransactionRequest` |
| Xóa lot lines | `PUT /lot-transaction/delete-by` | Chỉ trước release |
| Test calculation | `POST /lot-transaction/test-calculate/{headerId}` | Kiểm tra, không thay posting thật |
| Trace lot | `GET /lot-transaction/trace-lineage/{lotCode}` | Truy vết lô |
| Gửi duyệt | `PUT /inv-header/start-request/{id}` | Claim hold REQ-TRN |
| Hủy workflow/TRN | `PUT /inv-header/cancel-request?status=4` | Trả claim hoặc put-back |
| Callback duyệt | `POST /inv-header/finish-request?status=1` | Release task, chưa posting ngay |
| Tạo chứng từ hủy | `POST /inv-header/create/cancel-document` | Dùng cho Core, không sinh task đảo |
| Import/export | `/inv-header/import-data`, `/export`, `/export-data` | Tiện ích danh sách |
| REQ-TRN còn khả dụng | `POST /wms/request/available-transfer/search` | Header approved còn lượng |
| Lines còn khả dụng | `GET /wms/request/available-transfer/{id}/lines` | Dòng chưa claim/execute hết |

`PUT /lot-transaction/process-save-by-transfer/{id}` đang bị comment/deprecated,
không gọi từ FE. Dùng endpoint `process-save` chung.

Payload search TRN:

```json
{
  "keyword": "TRN",
  "transactions": ["TRN"],
  "statuses": [-1],
  "statusWork": -1,
  "checkFromDate": false,
  "checkToDate": false
}
```

Payload cặp SOURCE/TARGET rút gọn:

```json
{
  "showError": true,
  "deleteIds": [],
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
```

Sau approve workflow, TRN WMS có `status=APPROVED` và
`data.wmsTransferExecutionState=RELEASED_FOR_TRANSFER`.

### 3.3. Màn hình C — TRANSFER task/Mobile

| Chức năng | Method và endpoint | Ý nghĩa |
|---|---|---|
| Sinh task từ TRN | `POST /wms/task/generate-transfer/{trnCode}` | Idempotent theo mã task |
| Danh sách | `POST /wms/task/search` | Body `taskType=TRANSFER` |
| Đếm tab | `GET /wms/task/count-task?taskType=TRANSFER` | Badge workflow |
| Detail | `GET /wms/task/{id}` | DTO task kèm lines |
| Header | `GET /wms/task/{id}/header` | Header/workflow config |
| Lines | `GET /wms/task/{id}/lines` | Nguồn và đích đầy đủ ID/code |
| Gán nhân viên | `PUT /wms/task/{id}/assign?operatorId=...` | Gán người thực hiện |
| Gửi workflow | `PUT /wms/task/start-request/{id}` | NEW → PENDING |
| Duyệt workflow | `POST /wms/task/finish-request?status=1` | Body `WorkflowRequest`; cho phép execute |
| Từ chối workflow | `POST /wms/task/finish-request?status=3` | Chỉ khi chưa có execution |
| Hủy yêu cầu duyệt | `PUT /wms/task/cancel-request?status=4` | Body `WorkflowRequest` |
| Execute | `POST` hoặc `PUT /wms/task/{id}/execute` | Partial/full, idempotent |
| Reconcile posting | `POST /wms/task/reconcile-transfer/{trnCode}` | Retry sau lỗi posting |
| Export | `POST /wms/task/export` | Body `WmsTaskSearch` |

Không dùng `POST /wms/task` để tạo TRANSFER thủ công. Service chủ động từ chối
TRANSFER không sinh từ TRN, nhằm giữ đúng cặp `LotTransaction` và fulfillment.

Payload search:

```json
{
  "keyword": "TSK-TRN",
  "taskType": "TRANSFER",
  "state": "NEW",
  "status": -1,
  "statusWork": -1
}
```

Payload execute:

```json
[
  {
    "taskLineId": 41001,
    "actualLocationCode": "A-01-01",
    "actualLotCode": "LOT-A-001",
    "toLocationCode": "B-01-01",
    "actualQuantity": 20,
    "idempotencyKey": "PDA-01-TRN-001-L41001-001",
    "comments": "Chuyển đợt 1"
  }
]
```

Response line quan trọng cho FE:

```json
{
  "id": 41001,
  "taskId": 40001,
  "itemId": 10001,
  "itemCode": "ITEM-001",
  "siteId": 11001,
  "siteCode": "SITE-HCM",
  "warehouseId": 12001,
  "warehouseCode": "WH-A",
  "fromLocationId": 13001,
  "fromLocationCode": "A-01-01",
  "lotId": 14001,
  "lotCode": "LOT-A-001",
  "toSiteId": 11001,
  "toSiteCode": "SITE-HCM",
  "toWarehouseId": 12002,
  "toWarehouseCode": "WH-B",
  "toLocationId": 13002,
  "toLocationCode": "B-01-01",
  "toLotId": 14002,
  "toLotCode": "LOT-B-001",
  "quantity": 30,
  "executedQuantity": 20,
  "unit": "EA",
  "refType": "TRN",
  "refHeaderCode": "TRN-20260727-001"
}
```

## 4. Quy tắc trạng thái

```mermaid
stateDiagram-v2
    [*] --> REQ_NEW
    REQ_NEW --> REQ_HOLD: start-request
    REQ_HOLD --> TRN_CLAIM: TRN start-request
    TRN_CLAIM --> RELEASED: workflow approved
    RELEASED --> EXECUTING: task execute partial
    EXECUTING --> POSTED: execute đủ + posting thành công
    EXECUTING --> RELEASED: posting lỗi, chờ reconcile
    RELEASED --> CANCELLED: cancel + put-back
```

- Task execution ledger: `COMPLETED`, `POSTED`, `CANCELLED`.
- Header transfer: `RELEASED_FOR_TRANSFER`, `POSTED`, `CANCELLED`.
- Không đủ execution thì không posting.
- Đã POSTED thì không cancel bằng `cancel-request`.

## 5. Idempotency và lỗi FE cần xử lý

- `idempotencyKey` bắt buộc cho mỗi lần quét.
- Cùng key + cùng payload: trả thành công, không đổi tồn lần hai.
- Cùng key + payload khác: trả lỗi.
- Sai lot/location nguồn hoặc location đích: trả lỗi validation.
- Target lot chưa tồn tại/không đúng đích: không sinh task.
- Posting lỗi sau execute: không gửi lại execution với key mới; gọi reconcile.
- Put-back không đủ hàng khả dụng tại đích: hủy bị từ chối để tránh âm tồn.

## 6. API không thuộc màn hình Transfer

- `/wms/task/available-put-away/**`: chỉ cho PUT_AWAY.
- `/wms/task/available-picking/**`: API PICKING từ GI trực tiếp cũ, đã deprecated.
- `/wms/request/available-inbound/**`: chỉ REQ-GR.
- `/wms/request/available-picking/**` và `/wms/request/goods-issue-sources/**`: chỉ REQ-GI.
- `/reference-headers`, `/reference-lines`: không tồn tại trong package WMS.

## 7. Thứ tự gọi API khuyến nghị

1. CRUD và approve REQ-TRN.
2. Màn hình TRN gọi `available-transfer` để chọn phần còn lại.
3. Tạo/lưu cặp SOURCE-TARGET rồi gửi duyệt TRN.
4. Callback approve release TRN; AUTO_CREATE có thể sinh task sau commit.
5. Nếu MANUAL_CREATE, gọi `generate-transfer/{trnCode}`.
6. Lấy detail/lines task, approve và execute từ Mobile.
7. Execution cuối tự thử posting.
8. Nếu header còn RELEASED dù task đủ, gọi `reconcile-transfer`.
9. Dùng cancel-request chỉ trước khi POSTED.
