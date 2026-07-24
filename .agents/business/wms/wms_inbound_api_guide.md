# WMS Inbound API Guide

## Phạm vi

Luồng nhập kho chuẩn:

```text
REQ-GR (yêu cầu nhập) → GR (nhập kho) → PUT_AWAY (cất hàng)
```

- REQ-GR là kế hoạch cần nhận.
- GR ghi nhận hàng đã nhập kho.
- PUT_AWAY đưa hàng từ vị trí nhận về ô kệ; không tạo lại GR và không cộng tồn kho lần hai.
- Tất cả API gửi header `cid`, `uid` và `Content-Type: application/json`.

## Cấu hình

```http
GET  /wms/config
POST /wms/config
```

```json
{
  "companyId": 100,
  "enableRequestPlanning": true,
  "enableAllocation": true,
  "enableWarehouseLogistics": true,
  "putAwayCreationMode": "AUTO_CREATE",
  "pickingCreationMode": "AUTO_CREATE",
  "pickingLocationMode": "CONFIRM_ONLY",
  "allowPartialIssue": true,
  "allowPartialRequestClose": true,
  "overIssuePolicy": "STRICT"
}
```

`putAwayCreationMode` nhận `AUTO_CREATE` hoặc `MANUAL_CREATE`.

## 1. Tạo REQ-GR

```http
POST /wms/request
```

```json
{
  "header": {
    "code": "REQ-GR-20260724-001",
    "type": "REQ-GR",
    "mode": "DIRECT",
    "orgId": 10001,
    "expectedDate": "2026-07-25T02:00:00Z",
    "supplier": "NCC-001",
    "description": "Nhập hàng trực tiếp"
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-HCM",
      "reqQuantity": 100,
      "unit": "EA",
      "lotCode": "LOT-20260724-01"
    }
  ],
  "showError": true
}
```

Workflow:

```http
PUT  /wms/request/start-request/{requestId}
POST /wms/request/{requestId}/approve
POST /wms/request/{requestId}/reject
```

REQ-GR chỉ là nguồn hợp lệ của GR khi đã duyệt và còn số lượng chưa nhận.

## 2. Màn hình GR chọn REQ-GR

Danh sách header có phân trang và còn giao dịch:

```http
POST /wms/request/available-inbound/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "REQ-GR-20260724",
  "modes": ["DIRECT"],
  "statuses": [1]
}
```

Chọn header, lấy đúng các dòng còn nhận:

```http
GET /wms/request/available-inbound/{requestId}/lines
```

FE không dùng API search chung rồi tự trừ số lượng. Backend kiểm tra lại remaining lúc lưu để ngăn hai người cùng nhận vượt yêu cầu.

Tạo GR:

```http
POST /inv-header
```

```json
{
  "transaction": "GR",
  "type": "IN",
  "requestSourceType": "WMS_REQUEST",
  "refType": "REQ-GR",
  "refCode": "REQ-GR-20260724-001",
  "transCode": "GR",
  "transType": "IN",
  "currency": "VND",
  "transDate": "2026-07-24T08:00:00Z",
  "documentDate": "2026-07-24T08:00:00Z",
  "transactions": [
    {
      "refId": 910001,
      "refHeaderCode": "REQ-GR-20260724-001",
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-HCM",
      "locationCode": "RECEIVING-HCM",
      "quantity": 60,
      "unit": "EA",
      "lotCode": "LOT-20260724-01"
    }
  ]
}
```

`refId` là ID dòng REQ-GR từ API available lines. Duyệt GR cập nhật `executedQuantity`; nhận đủ thì REQ-GR thành `COMPLETED`.

## 3. Màn hình cất hàng chọn GR

Danh sách GR đã duyệt và còn lượng chưa cất:

```http
POST /wms/task/available-put-away/search?page=0&size=20&sort=createDate,desc
```

```json
{
  "keyword": "GR-20260724",
  "taskType": "PUT_AWAY"
}
```

Lấy giao dịch còn cất của header:

```http
GET /wms/task/available-put-away/{grHeaderId}/lines
```

Sinh task nếu cấu hình thủ công:

```http
POST /wms/task/generate-putaway/{grCode}
```

Tạo task thủ công có thể truyền:

```json
{
  "header": {
    "taskType": "PUT_AWAY",
    "orgId": 10001,
    "operatorId": "putaway.01",
    "description": "Cất hàng khu nguyên liệu"
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "warehouseCode": "WH-HCM",
      "lotCode": "LOT-20260724-01",
      "fromLocationCode": "RECEIVING-HCM",
      "toLocationCode": "A-01-02-03",
      "quantity": 20,
      "unit": "EA",
      "refType": "GR",
      "refHeaderCode": "GR-20260724-001",
      "refLineId": 910001,
      "refId": 930001,
      "description": "Không xếp chồng quá ba pallet"
    }
  ]
}
```

Giao và thực hiện:

```http
PUT  /wms/task/{taskId}/assign?operatorId=mobile.user
POST /wms/task/{taskId}/execute
```

```json
[
  {
    "taskLineId": 920001,
    "actualLocationCode": "RECEIVING-HCM",
    "toLocationCode": "A-01-02-03",
    "actualLotCode": "LOT-20260724-01",
    "actualQuantity": 20,
    "idempotencyKey": "PDA-PUT-20260724-000001",
    "comments": "Cất lượt 1"
  }
]
```

Mobile phải tái sử dụng cùng `idempotencyKey` khi retry do mất mạng.

## Kiểm thử bắt buộc

- Danh sách REQ-GR và GR phải phân trang.
- Header không còn dòng remaining không được trả về.
- Hai thiết bị cùng chọn nguồn không được lưu vượt remaining.
- Retry cùng idempotency key không ghi số lượng lần hai.
- Cất từng phần giữ task `IN_PROGRESS`; đủ mới `COMPLETED`.
- Task detail trả cả `fromLocationCode`, `toLocationCode`, `orgId`, `description`.
- Mỗi task line trả cả ID/code item, lot, vị trí; `refLineId`, `refId` và
  `description` không bị mất sau create/update.
- GR tăng tồn; PUT_AWAY chỉ xử lý bố trí/dịch chuyển vị trí.
