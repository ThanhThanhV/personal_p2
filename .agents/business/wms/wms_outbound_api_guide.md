# WMS Outbound API Guide — Phase 1 đến 4

## Thứ tự nghiệp vụ

```text
REQ-GI
  → duyệt và giữ tồn
  → GI tham chiếu và claim reservation
  → PICKING lấy hàng
  → duyệt/post GI để xuất tồn thực tế
  → đóng đủ hoặc đóng thiếu phần còn lại
```

Picking xảy ra trước khi GI xuất kho thực tế. Task lấy kế hoạch từ GI; tồn vật lý theo lot/vị trí được kiểm tra qua `item_location`, execution ledger và lot transaction.

## Phase 1 — REQ-GI

```http
POST /wms/request
```

```json
{
  "header": {
    "code": "REQ-GI-20260724-001",
    "type": "REQ-GI",
    "orgId": 10001,
    "expectedDate": "2026-07-25T02:00:00Z",
    "description": "Giao đơn SO-001"
  },
  "lines": [
    {
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-HCM",
      "locationCode": "A-01-02-03",
      "lotCode": "LOT-20260724-01",
      "reqQuantity": 50,
      "unit": "EA"
    }
  ],
  "showError": true
}
```

```http
PUT  /wms/request/start-request/{requestId}
POST /wms/request/{requestId}/approve
POST /wms/request/{requestId}/reject
```

Duyệt REQ-GI tạo allocation `REQ_GI`, tăng `allocatedGi` và giảm `available`; chưa trừ tồn thực tế.

## Phase 2 — Giữ hàng và GI claim

Màn hình GI lấy nguồn có phân trang:

```http
POST /wms/request/available-outbound/search?page=0&size=20&sort=createDate,desc
GET  /wms/request/available-outbound/{requestId}/lines
```

```json
{
  "keyword": "REQ-GI-20260724",
  "statuses": [1]
}
```

Tạo GI:

```http
POST /inv-header
```

```json
{
  "transaction": "GI",
  "type": "OUT",
  "requestSourceType": "WMS_REQUEST",
  "refType": "REQ-GI",
  "refCode": "REQ-GI-20260724-001",
  "transCode": "GI",
  "transType": "OUT",
  "currency": "VND",
  "transDate": "2026-07-24T09:00:00Z",
  "documentDate": "2026-07-24T09:00:00Z",
  "transactions": [
    {
      "refId": 810001,
      "refHeaderCode": "REQ-GI-20260724-001",
      "itemCode": "ITEM-001",
      "siteCode": "SITE-HCM",
      "warehouseCode": "WH-HCM",
      "locationCode": "A-01-02-03",
      "lotCode": "LOT-20260724-01",
      "quantity": 30,
      "unit": "EA"
    }
  ]
}
```

Fulfillment nối `request line → request allocation → GI line → GI allocation`. Claim GI không tăng `allocatedGi` lần hai. Hủy GI trả claim về request.

## Phase 3 — Picking

```http
POST /wms/task/generate-picking/{giCode}
POST /wms/task/search?page=0&size=20
PUT  /wms/task/{taskId}/assign?operatorId=picker.01
POST /wms/task/{taskId}/execute
```

Task tự tạo mang `description` từ GI; task tạo/sửa thủ công nhận cả `orgId` và `description`.
Mỗi `WmsTaskLine` nhận/trả `description`, `refLineId`, `refId` và cả ID/code của
item, lot, vị trí nguồn/đích.

```json
[
  {
    "taskLineId": 820001,
    "actualLocationCode": "A-01-02-03",
    "actualLotCode": "LOT-20260724-01",
    "toLocationCode": "STAGING-OUT-01",
    "actualQuantity": 10,
    "serialNumbers": ["SERIAL-001"],
    "handlingUnitCodes": ["HU-0001"],
    "idempotencyKey": "PDA-PICK-20260724-000001",
    "comments": "Lấy lượt 1"
  }
]
```

- `CONFIRM_ONLY`: xác nhận tại vị trí nguồn.
- `MOVE_TO_STAGING`: chuyển tồn vị trí sang staging.
- Cho execute từng phần, nhưng tổng không vượt kế hoạch.
- Execution đồng bộ lot transaction theo lot/vị trí thực quét.
- Post GI mới trừ tồn thực tế và chuyển fulfillment thành `ISSUED`.

## Phase 4 — Amendment

REQ-GI đã duyệt không sửa trực tiếp:

```http
POST /wms/request/{requestId}/amendments
```

```json
{
  "reason": "Khách tăng nhu cầu",
  "lines": [
    {
      "requestLineId": 810001,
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

Duyệt amendment áp delta reservation trong cùng transaction. Không được giảm thấp hơn claimed/executed. Mỗi REQ-GI chỉ có một amendment `PENDING`.

## Phase 4 — Xuất thiếu/xuất vượt

Lấy `fulfillmentId` từ summary:

```http
POST /wms/request/fulfillments/{fulfillmentId}/variances
```

```json
{
  "requestedIssueQuantity": 28,
  "reason": "Thiếu 2 sản phẩm khi picking"
}
```

```http
POST /wms/request/variances/{varianceId}/decision
GET  /wms/request/{requestId}/variances
```

Quy tắc:

- Giảm claim cần `allowPartialIssue=true`.
- Số mới không thấp hơn lượng đã pick.
- Tăng claim cần `overIssuePolicy=ALLOW_WITH_APPROVAL` và còn tồn khả dụng.
- Duyệt cập nhật đồng bộ allocation, fulfillment, GI line và picking plan.
- Chỉ áp dụng khi GI còn `PENDING`, nguồn `WMS_REQUEST`.
- Khi post GI, variance đã duyệt được bảo toàn, không bị ghi đè về 0.

## Phase 4 — Đóng thiếu và đối soát

```http
POST /wms/request/{requestId}/close-partial
```

```json
{
  "reason": "Khách chấp nhận giao thiếu"
}
```

Chỉ đóng khi không còn fulfillment `CLAIMED`, `PICKING`, `PICKED`. Hệ thống giải phóng phần chưa claim, không hoàn tác phần đã xuất, rồi chuyển `CLOSED_PARTIAL`.

```http
GET /wms/request/{requestId}/outbound-summary
```

Summary trả theo header, line và fulfillment:

```text
requested → reserved → claimed → picked → issued
                              ↘ variance
```

## Cấu hình khuyến nghị

```json
{
  "enableRequestPlanning": true,
  "enableAllocation": true,
  "enableWarehouseLogistics": true,
  "pickingCreationMode": "AUTO_CREATE",
  "pickingLocationMode": "MOVE_TO_STAGING",
  "allowPartialIssue": true,
  "allowPartialRequestClose": true,
  "overIssuePolicy": "STRICT"
}
```

Chỉ bật `ALLOW_WITH_APPROVAL` khi đã phân quyền người duyệt variance.

## Checklist Tester/Mobile

- Refresh available lines trước khi tạo GI.
- Hai GI đồng thời không được over-claim.
- Retry scan cùng idempotency key chỉ ghi một lần.
- Amendment tăng thiếu tồn phải rollback toàn bộ.
- Amendment giảm dưới claimed/executed phải lỗi.
- STRICT phải chặn variance dương.
- Variance giảm dưới picked phải lỗi.
- Đóng thiếu phải chặn khi còn fulfillment hoạt động.
- Task response/search/detail giữ `orgId`, `description`.
- Task line create/update/detail giữ `description`, `refLineId`, `refId` và các
  ID/code chiều tồn.
- Summary luôn đối soát requested/reserved/claimed/picked/issued.
