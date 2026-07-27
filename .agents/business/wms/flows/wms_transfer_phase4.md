# Transfer Phase 4 — posting, hủy và đối soát

> Trạng thái: đã triển khai trong code.
> Phạm vi: `REQ-TRN → TRN → TRANSFER task → posting TRN`.
> Không bao gồm kiểm kê, điều chuyển hai chặng hoặc đảo một TRN đã ghi sổ.
>
> Hợp đồng API đầy đủ xem [WMS Transfer API Guide](../api/wms_transfer_api_guide.md).
> Ví dụ dữ liệu xuyên suốt xem [WMS Transfer Flow and Data](wms_transfer_flow_and_data.md).

## 1. Mục tiêu

Phase 4 bảo đảm tác nghiệp vật lý tại vị trí và posting tồn chính thức không lệch
nhau khi có retry, lỗi tạm thời hoặc hủy chứng từ.

```mermaid
flowchart LR
    TRN["TRN<br/>RELEASED_FOR_TRANSFER"]
    TASK["TRANSFER task"]
    EXEC["Execution ledger<br/>COMPLETED"]
    LOC["item_location<br/>nguồn giảm, đích tăng"]
    POST["Posting TRN"]
    CORE["item_warehouse + lot + giá"]
    DONE["Ledger/Header<br/>POSTED"]

    TRN --> TASK --> EXEC --> LOC --> POST --> CORE --> DONE
    POST -. "lỗi tạm thời" .-> RETRY["Reconciliation"]
    RETRY --> POST
    EXEC -. "hủy trước posting" .-> BACK["Put-back vị trí<br/>CANCELLED"]
```

## 2. Chính sách áp dụng

Gate TRANSFER chỉ áp dụng khi đồng thời thỏa mãn:

- `transaction=TRN`;
- `requestSourceType=WMS_REQUEST`;
- tenant bật `enableWarehouseLogistics=true`;
- không phải `cancel_document`.

TRN `DIRECT`, integration và các luồng Core cũ không bị ép tạo task.

Không dùng `PESSIMISTIC_WRITE`. Execute, cancel và posting dùng Redis multi-lock
theo header, task, lot, source line và khóa `item_location`.

## 3. Điều kiện tạo TRANSFER task

API:

```http
POST /wms/task/generate-transfer/{trnCode}
cid: 1
uid: tester
```

Hệ thống chỉ sinh task khi:

- TRN đang `RELEASED_FOR_TRANSFER`;
- mỗi `refCode` có đúng một SOURCE và một TARGET;
- source/target cùng item và quantity;
- source/target location là location lá, thuộc đúng warehouse;
- source lot khớp item/site/warehouse/location nguồn;
- target lot đã tồn tại và khớp item/site/warehouse/location đích.

Lệnh tạo task được khóa theo header, nên hai request đồng thời không tạo task
trùng. Gọi lại sau khi task đã tồn tại trả task cũ.

### Vì sao target lot phải có trước?

Core TRN có thể sinh target lot trong lúc posting, nhưng TRANSFER task di chuyển
`item_location` trước posting. Nếu task ghi `targetLotId=0/null`, Core có thể sinh
một ID lô khác và làm lệch sổ vị trí.

Vì vậy WMS task từ chối trường hợp chưa xác định target lot. Khả năng auto-create
target lot vẫn giữ cho TRN Core không đi qua task vật lý.

## 4. API thực thi

### 4.1. Danh sách và detail

| Chức năng | API |
|---|---|
| Danh sách/phân trang | `POST /wms/task/search` |
| Detail | `GET /wms/task/{id}` |
| Header | `GET /wms/task/{id}/header` |
| Lines | `GET /wms/task/{id}/lines` |
| Gán người thực hiện | `PUT /wms/task/{id}/assign?operatorId=...` |
| Gửi duyệt task | `PUT /wms/task/start-request/{id}` |
| Callback workflow | `POST /wms/task/finish-request` |

### 4.2. Mobile execute

```http
POST /wms/task/{taskId}/execute
cid: 1
uid: mobile-user
Content-Type: application/json
```

```json
[
  {
    "taskLineId": 71001,
    "actualLocationCode": "A-01-01",
    "actualLotCode": "LOT-A-001",
    "toLocationCode": "B-01-01",
    "actualQuantity": 4,
    "idempotencyKey": "device-01-trn-0001-line-71001-scan-001",
    "comments": "Đã đặt hàng tại vị trí đích"
  }
]
```

Quy tắc:

- `idempotencyKey` bắt buộc và duy nhất trong company;
- retry cùng key và cùng payload không di chuyển tồn lần hai;
- cùng key nhưng khác task, line, source/target location, lot hoặc quantity bị từ chối;
- cho phép execute từng phần nhưng tổng không vượt quantity của line;
- source lot/location và target location phải đúng kế hoạch.

## 5. Execution ledger

Bảng `wms_transfer_execution` lưu từng delta Mobile đã xác nhận:

| Nhóm cột | Mục đích |
|---|---|
| `task_id`, `task_line_id`, `inv_header_id` | Liên kết task và TRN |
| `source_lot_transaction_id`, `target_lot_transaction_id` | Liên kết đúng cặp SOURCE/TARGET |
| source/target site, warehouse, location, lot | Snapshot movement |
| `quantity` | Delta đã thực hiện |
| `idempotency_key` | Chống retry trùng |
| `state` | `COMPLETED`, `POSTED`, `CANCELLED` |

Khi execute thành công:

1. ghi ledger `COMPLETED`;
2. giảm `item_location` nguồn;
3. tăng `item_location` đích;
4. ghi hai dòng `item_location_history`;
5. cập nhật task line và fulfillment sang `PICKING/PICKED`.

Các thao tác trên cùng một transaction. Lỗi bất kỳ sẽ rollback toàn bộ.

## 6. Gate posting

TRN WMS chỉ được posting khi tổng ledger `COMPLETED` của từng SOURCE bằng quantity
của SOURCE.

Khi execution cuối hoàn tất:

1. transaction execute commit;
2. hệ thống thử posting TRN;
3. Core cập nhật `item_warehouse`, `lot_master`, `lot_history`, `item_site`, giá
   và các history liên quan;
4. fulfillment giải phóng hold và cập nhật tiến độ REQ-TRN;
5. ledger chuyển `POSTED`;
6. `inv_header.data.wmsTransferExecutionState=POSTED`.

Gate cũng được kiểm tra trong `processSync`, nên các entry path khác không thể
bypass rồi posting một TRN WMS chưa hoàn tất task.

## 7. Retry và reconciliation

Nếu execution đã commit nhưng posting lỗi tạm thời:

- không rollback movement vật lý đã hoàn tất;
- không yêu cầu Mobile execute lại;
- TRN giữ `RELEASED_FOR_TRANSFER`;
- ledger giữ `COMPLETED`.

API retry:

```http
POST /wms/task/reconcile-transfer/{trnCode}
cid: 1
uid: tester
```

Kết quả:

- `true`: TRN đã POSTED hoặc vừa posting thành công;
- `false`: chưa đủ execution hoặc trạng thái không phù hợp.

Nếu header đã POSTED nhưng ledger chưa đổi trạng thái do dữ liệu cũ/lỗi đồng bộ,
reconciliation sửa ledger sang `POSTED`.

## 8. Hủy và put-back

### 8.1. Hủy trước execute

`PUT /inv-header/cancel-request` sẽ:

- đóng task và task line;
- hủy fulfillment/child allocation;
- trả claim về allocation REQ-TRN cha;
- không thay đổi `item_location`.

### 8.2. Hủy sau execute, trước posting

Trong cùng transaction:

1. đọc batch ledger `COMPLETED`;
2. giảm tồn vị trí đích;
3. trả lại tồn vị trí nguồn;
4. ghi history đảo với `cancelled=true`;
5. chuyển ledger/task/line sang `CANCELLED`;
6. trả claim về REQ-TRN;
7. đánh dấu header transfer `CANCELLED`.

Put-back kiểm tra `onHand - allocated` ở vị trí đích. Nếu hàng đích đã bị nghiệp
vụ khác giữ và không còn đủ khả dụng, hệ thống từ chối hủy để tránh âm tồn.

### 8.3. Sau posting

Không dùng cancel-request để đảo TRN đã POSTED. Việc đảo tồn, giá và history chính
thức phải dùng chứng từ điều chuyển ngược hoặc `cancel_document` của Core.

## 9. Bảng dữ liệu theo luồng

| Bước | Bảng | Kết quả |
|---|---|---|
| Duyệt REQ-TRN | `item_warehouse_allocation` | Hold loại `REQ_TRN` |
| Gửi duyệt TRN | allocation + `wms_request_fulfillment` | Claim sang allocation con `TRN` |
| Release | `inv_header` | `RELEASED_FOR_TRANSFER` |
| Tạo task | `wms_task`, `wms_task_line` | Kế hoạch nguồn và đích |
| Execute | `wms_transfer_execution` | Ledger `COMPLETED` |
| Execute | `item_location`, `item_location_history` | Movement vị trí |
| Posting | Core inventory tables | Giảm nguồn, tăng đích, chuyển lot/giá |
| Hoàn tất | ledger, header, fulfillment | `POSTED`, release hold, cập nhật request |

`item_location` là sổ vận hành vị trí. `item_warehouse` và `lot_master` là sổ tồn
chính thức. Hai nhóm chỉ hội tụ sau khi posting TRN thành công.

## 10. Checklist tester

- Không tạo task khi target lot chưa có hoặc sai vị trí.
- Gọi đồng thời generate cùng TRN chỉ có một task.
- Execute partial/full cập nhật đúng nguồn và đích.
- Retry cùng idempotency key không đổi tồn.
- Cùng key nhưng payload khác bị từ chối.
- Chưa đủ task thì TRN chưa posting.
- Đủ task thì posting đúng một lần.
- Posting lỗi rồi reconcile không chạy movement lần hai.
- Hủy sau `PICKING/PICKED` trả đúng vị trí và claim.
- Không hủy được TRN đã POSTED bằng cancel-request.
- TRN DIRECT/integration/cancel_document không bị gate.
- Không có `PESSIMISTIC_WRITE`.

## 11. Giới hạn chủ động

- Chỉ hỗ trợ một chặng nguyên tử.
- Chưa có `PICKED → IN_TRANSIT → RECEIVED`.
- Chưa tự sinh PUT_AWAY sau khi tới staging.
- WMS task yêu cầu target lot có sẵn.
- Chưa tự đảo một TRN đã POSTED.
