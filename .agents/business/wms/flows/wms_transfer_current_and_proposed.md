# Điều chuyển TRN và phương án tích hợp WMS

> Trạng thái tài liệu: Transfer Phase 0, 1 và 2 đã được triển khai; Phase 3 và 4 là thiết kế tiếp theo.
> Luồng hiện dùng được đến `REQ-TRN -> TRN claim -> ghi sổ TRN`; chưa bật TRANSFER task cho production.
> Tài liệu này không mô tả kiểm kê và không thay đổi phạm vi Outbound Phase 1-4.

## 1. Kết luận nghiệp vụ

TRN hiện tại là **một chứng từ điều chuyển nguyên tử**, không phải hai chứng từ GI và GR độc lập.
Mỗi lần điều chuyển tạo một cặp `LotTransaction` nguồn/đích dùng chung `refCode`. Khi TRN được
duyệt, hệ thống thực hiện trong cùng một phép tính:

- giảm tồn, lô và giá trị tại nguồn;
- tăng tồn, tìm hoặc sinh lô tại đích;
- cập nhật `item_warehouse`, lịch sử tồn, `item_site`, lịch sử giá và hạch toán;
- tính lại giá trung bình tại bucket giá đích khi nguồn và đích thuộc hai bucket giá khác nhau.

Vì vậy WMS nên bổ sung task chuyên biệt `TRANSFER`. Không ghép task `PICKING` của GI và
`PUT_AWAY` của GR để giả lập điều chuyển. Có thể dùng lại hạ tầng `WmsTask`, idempotency,
Redis lock và bộ xử lý `item_location`, nhưng quy tắc xác nhận và ghi sổ phải thuộc handler
điều chuyển riêng.

## 2. Luồng TRN đang có trong Inventory Core

```mermaid
sequenceDiagram
    actor User as Nhân viên kho
    participant API as Inventory API
    participant TX as TransferTransactionHandler
    participant CAL as TransferCalculationHandler
    participant DB as Inventory tables

    User->>API: Tạo InvHeader transaction=TRN
    User->>API: Lưu dòng nguồn và thông tin đích
    API->>TX: Kiểm tra item, lot, kho/vị trí và số lượng
    TX->>DB: Lưu cặp LotTransaction SOURCE/TARGET cùng refCode
    User->>API: start-request / finish-request APPROVED
    API->>CAL: Ghi sổ TRN
    CAL->>DB: Giảm nguồn và tăng đích trong cùng transaction
    CAL->>DB: Cập nhật lot, item_warehouse, item_site và history
```

### 2.1. API thực tế đang dùng

| Mục đích | API | Ghi chú |
|---|---|---|
| Tạo TRN V2 | `POST /inv-header/create` | Payload `InvRequest`; `header.transaction=TRN`; chi tiết nằm trong `lotItem` |
| Sửa header V2 | `PUT /inv-header/update/{id}` | Chỉ dùng khi chứng từ còn cho phép sửa |
| Lưu lại dòng lô | `PUT /lot-transaction/process-save/{invHeaderId}` | Payload `LotTransactionRequest` |
| Xem chi tiết | `GET /inv-header/v2/{id}` | Trả header và các dòng chi tiết |
| Tìm danh sách | `POST /inv-header/list/search` | Màn hình danh sách chứng từ Inventory |
| Gửi duyệt | `PUT /inv-header/start-request/{id}` | Kiểm tra kỳ, dữ liệu và tồn lô đang chờ điều chuyển |
| Hủy yêu cầu duyệt | `PUT /inv-header/cancel-request` | Chỉ hủy workflow, không đồng nghĩa đảo một TRN đã ghi sổ |
| Hoàn tất workflow | `POST /inv-header/finish-request` | Khi trạng thái về APPROVED, calculation ghi sổ TRN |
| Xem dòng lô | `POST /lot-transaction/search` | Lọc theo `invHeaderId`, `refType`, item, lot, kho/vị trí |

`PUT /lot-transaction/process-save-by-transfer/{invHeaderId}` đang bị comment trong controller;
không đưa endpoint này vào tích hợp mới.

### 2.2. Cấu trúc một dòng điều chuyển

Client gửi dòng nguồn và đối tượng `lotTransactionTransferDTO` mô tả đích. Ví dụ rút gọn:

```json
{
  "transactions": [
    {
      "checkId": 1,
      "itemCode": "ITEM-01",
      "siteCode": "SITE-A",
      "warehouseCode": "WH-A",
      "locationCode": "A-01-01",
      "lotCode": "LOT-001",
      "quantity": 10,
      "unit": "EA",
      "lotTransactionTransferDTO": {
        "itemCode": "ITEM-01",
        "siteCode": "SITE-B",
        "warehouseCode": "WH-B",
        "locationCode": "B-01-01",
        "quantity": 10,
        "unit": "EA"
      }
    }
  ],
  "deleteIds": []
}
```

Với API tạo V2, collection tương ứng nằm trong `lotItem.transactions`; với API lưu lại chi
tiết, collection là `transactions` ngay trên `LotTransactionRequest`. Mỗi dòng nguồn có đúng
một đối tượng đích.

Handler chuẩn hóa thành hai bản ghi:

| Thuộc tính | Dòng nguồn | Dòng đích |
|---|---|---|
| `action` | `TRANSFER` | `TRANSFER` |
| `refCode` | Cùng mã cặp điều chuyển | Cùng mã cặp điều chuyển |
| `refType` | `source` | `target` |
| Tồn | Giảm khi ghi sổ | Tăng khi ghi sổ |
| Lô | Phải tồn tại và đủ số lượng | Dùng lô chỉ định, tự tìm hoặc sinh lô mới |

## 3. Quy tắc nguồn, đích, lô và giá

### 3.1. Cấp lưu trữ

Core hiện chỉ chấp nhận hai dạng:

- kho sang kho: cả nguồn và đích đều không có `locationId`;
- vị trí sang vị trí: cả nguồn và đích đều có `locationId`.

Core từ chối kho sang vị trí, vị trí sang kho và nguồn trùng đích. Nguồn phải khớp nơi đang
giữ `LotMaster`; số lượng nguồn phải đủ sau khi quy đổi về đơn vị cơ sở.

### 3.2. Tồn chính thức và tồn vận hành

| Bảng | Vai trò trong thiết kế |
|---|---|
| `item_warehouse` | Sổ tồn chính thức; TRN ghi sổ giảm nguồn và tăng đích |
| `lot_master`, `lot_history` | Số lượng/value theo lô và lịch sử tăng giảm của TRN |
| `item_site`, history | Bucket tính giá; có thể tính lại giá trung bình tại đích |
| `item_location` | Sổ vị trí vật lý của WMS; task TRANSFER sẽ di chuyển nguồn sang đích |
| `lot_transaction` | Cặp giao dịch nguồn/đích của chứng từ TRN |

Một task vật lý hoàn tất không được tự coi là TRN đã ghi sổ. Ngược lại, khi Layer 2 yêu cầu
thực thi nội bộ, TRN không được duyệt trước khi task vật lý hoàn tất.

### 3.3. Giá và lô đích

- Nếu target lot đã tồn tại và đã có giá, `mergeLot` giữ giá của target lot.
- Nếu target lot mới hoặc giá bằng 0, target lot nhận giá nguồn.
- Giá trung bình có trọng số được xử lý tại `item_site` khi chuyển sang bucket giá khác;
  không nên hiểu `mergeLot` là phép tính giá trung bình của lô.
- `autoFindTargetLot=true` cho phép tìm lô phù hợp; nếu không có lô đích, calculation có thể
  sinh lô và cập nhật lại dòng target.

## 4. Phần WMS đã triển khai và khoảng trống còn lại

Các cấu trúc và nghiệp vụ sau đã dùng được:

- `WmsRequestType.REQ_TRN`;
- `WmsTaskType.TRANSFER`, prefix `TSK-TRN-`;
- dòng `WmsRequestLine` có nguồn `site/warehouse/location/lot` và đích
  `toSite/toWarehouse/toLocation`;
- `TransferRequestProcessSaveHandler` kiểm tra một dòng nguyên tử nguồn → đích;
- API tham chiếu REQ-TRN trả đúng một dòng, đủ ID/code nguồn và đích;
- gửi duyệt REQ-TRN giữ tồn nguồn theo kho/vị trí và lô;
- gửi duyệt TRN tham chiếu REQ-TRN chuyển quyền giữ từ allocation cha sang allocation con;
- hủy TRN nháp/chờ duyệt trả claim về REQ-TRN; ghi sổ thành công giải phóng lượng giữ,
  cập nhật fulfillment và tiến độ request;
- mọi điểm thay đổi tồn/claim dùng Redis multi-lock và transaction, không dùng
  `PESSIMISTIC_WRITE`.

Các khoảng trống của Phase 3-4:

1. `generateTransferTask` hiện chưa đọc đúng cặp `LotTransaction` để trở thành API production;
2. controller chưa expose endpoint tạo TRANSFER task theo hợp đồng mới;
3. chưa có `TransferTaskProcessSaveHandler`, vì vậy hoàn thành task chưa di chuyển
   `item_location` theo đúng cặp nguồn/đích và chưa gate việc ghi sổ TRN;
4. chưa có execution ledger/idempotency cho Mobile và cơ chế put-back sau khi đã di chuyển
   vật lý;
5. chưa có handler sync TRN tương đương GR/GI cho nguồn tích hợp.

## 5. Luồng WMS đề xuất

```mermaid
flowchart LR
    REQ["REQ-TRN<br/>nguồn -> đích"]
    TRN["TRN nháp<br/>cặp lot transaction"]
    HOLD["Kiểm tra/giữ nguồn"]
    TASK["TRANSFER task<br/>quét nguồn, đích, lot, qty"]
    LOC["Di chuyển item_location"]
    POST["Duyệt và ghi sổ TRN"]
    STOCK["Giảm nguồn + tăng đích<br/>lot, giá, item_warehouse"]

    REQ --> TRN --> HOLD --> TASK --> LOC --> POST --> STOCK
```

Trình tự chuẩn cho `LOCAL_WMS`:

1. tạo và duyệt REQ-TRN, mỗi line mô tả một cặp nguồn -> đích;
2. tạo TRN nháp tham chiếu các line còn khả dụng của REQ-TRN;
3. khi gửi duyệt TRN, khóa nghiệp vụ bằng Redis và kiểm tra lại tồn nguồn;
4. sinh một task TRANSFER từ các cặp `LotTransaction` của TRN;
5. Mobile quét đúng location/lot nguồn, location đích và số lượng thực tế;
6. hoàn thành task thì di chuyển `item_location` đúng một lần;
7. chỉ sau khi task hoàn tất mới cho phép ghi sổ TRN;
8. ghi sổ thành công thì cập nhật fulfillment và đóng REQ-TRN khi đủ số lượng.

Không dùng `PESSIMISTIC_WRITE`. Chống đồng thời bằng transaction, Redis lock theo khóa tồn
nguồn và idempotency key của lần quét Mobile.

## 6. Quan hệ với lấy hàng và cất hàng

| Nghiệp vụ | Chứng từ lõi | Task vật lý | Quan hệ với TRANSFER |
|---|---|---|---|
| Xuất kho | GI | PICKING | Có thể dùng chung cách quét nguồn/idempotency, nhưng PICKING kết thúc bằng GI |
| Nhập kho | GR | PUT_AWAY | Có thể dùng chung cách quét đích, nhưng PUT_AWAY không thay đổi tồn chính thức |
| Điều chuyển | TRN | TRANSFER | Một task có cả nguồn và đích; kết thúc bằng ghi sổ TRN nguyên tử |

Nếu đích TRN là vị trí lưu trữ cuối cùng thì không sinh PUT_AWAY tiếp. Nếu doanh nghiệp muốn
điều chuyển đến khu nhận/staging rồi cất vào ô kệ, đó là luồng hai chặng riêng:

`TRANSFER -> receiving/staging -> PUT_AWAY nội bộ`.

Chỉ bổ sung luồng này sau khi có cấu hình rõ ràng; không tự sinh PUT_AWAY cho mọi TRN.

## 7. Giới hạn mô hình một chặng

TRN hiện ghi giảm nguồn và tăng đích đồng thời. Nó không biểu diễn được khoảng thời gian
“đã rời kho nguồn nhưng kho đích chưa nhận”. Điều chuyển liên kho có thời gian vận chuyển cần
một thiết kế tương lai, ví dụ:

- kho/vị trí transit và trạng thái `PICKED -> IN_TRANSIT -> RECEIVED`; hoặc
- hai chứng từ posting độc lập được liên kết chặt chẽ.

Không đưa mô hình hai chặng vào lần triển khai đầu tiên nếu nghiệp vụ hiện tại vẫn yêu cầu
nguồn giảm và đích tăng trong cùng lần duyệt.

### 7.1. TRN cấp kho khi doanh nghiệp bật quản lý vị trí

Core cho phép điều chuyển kho -> kho mà không có location. Tuy nhiên task Mobile không thể
trừ/cộng `item_location` nếu không biết ô nguồn và ô đích. Thiết kế đầu tiên phải chọn một
trong hai chính sách, không được tự suy đoán:

- `CONFIRM_ONLY`: TRN cấp kho chỉ xác nhận số lượng, không di chuyển `item_location`;
- `REQUIRE_LOCATION`: khi `enableWarehouseLogistics=true`, bắt buộc chọn location lá ở cả
  nguồn và đích trước khi sinh task.

Khuyến nghị dùng `REQUIRE_LOCATION` cho kho đang quản lý ô kệ. `CONFIRM_ONLY` chỉ dành cho
kho không theo dõi tồn vị trí hoặc luồng tích hợp bên ngoài đã thực hiện vật lý.

### 7.2. Trạng thái giữa thực thi vật lý và ghi sổ

Task có thể đã di chuyển hàng vật lý nhưng callback duyệt TRN gặp lỗi tạm thời. Không được
hủy task hoặc di chuyển lại ngay khi retry. Cần lưu dấu vết `POSTING_PENDING` hoặc trạng thái
tương đương, sau đó retry ghi sổ với cùng khóa nghiệp vụ:

```mermaid
stateDiagram-v2
    [*] --> NEW
    NEW --> IN_PROGRESS: nhận task
    IN_PROGRESS --> EXECUTED: quét đủ và di chuyển item_location
    EXECUTED --> POSTING_PENDING: chờ/đang ghi sổ TRN
    POSTING_PENDING --> COMPLETED: TRN ghi sổ thành công
    POSTING_PENDING --> POSTING_PENDING: retry idempotent
    NEW --> CANCELLED: chưa di chuyển vật lý
    IN_PROGRESS --> CANCELLED: chưa có execution hiệu lực
```

Đây là state machine đề xuất; enum/table hiện tại chưa có đủ các trạng thái trung gian này.
Nếu không muốn mở rộng state, phải có execution/posting ledger riêng để phân biệt “đã di
chuyển vật lý” với “đã ghi sổ”.

## 8. Kế hoạch triển khai riêng cho điều chuyển

| Phase | Phạm vi | Điều kiện hoàn thành |
|---|---|---|
| Transfer Phase 0 | Gia cố TRN Core: validate cặp SOURCE/TARGET, cộng gộp tồn theo lot, transaction/rollback và Redis lock | Không ghi sổ cặp lỗi; nhiều dòng cùng lot không vượt tồn; lỗi batch được rollback |
| Transfer Phase 1 | REQ-TRN CRUD, workflow, validate một line nguồn -> đích, API tham chiếu | Không ghép dòng theo item; còn số lượng mới được chọn |
| Transfer Phase 2 | Tạo/claim TRN từ REQ-TRN, reservation nguồn, fulfillment, Redis lock | Không claim vượt yêu cầu hoặc tồn khả dụng |
| Transfer Phase 3 | Sinh và thực thi TRANSFER task từ `LotTransaction`, Mobile idempotency, `item_location` | Quét lại không cộng/trừ hai lần; nguồn/đích đúng lot và location |
| Transfer Phase 4 | Gate ghi sổ, lot/giá/history, cancel/put-back, retry và reconciliation | Task và TRN nhất quán sau lỗi, hủy và chạy lại |

Phase 0, 1 và 2 đã hoàn thành trong code. Phase 3 và 4 chưa được bật production. Đây là các
phase riêng của điều chuyển, không phải Phase 1-4 Outbound.

## 9. Kết quả gia cố Transfer Phase 0

Phase 0 đã hoàn thiện các phần lõi sau:

- `validateTransaction` đã nhận diện đúng `TRN`, vì vậy phiếu không có `LotTransaction`
  không thể gửi duyệt;
- mỗi `refCode` phải có đúng một SOURCE và một TARGET, hoặc một SOURCE chứa TARGET lồng
  trong payload sync; hệ thống từ chối refCode trùng và số lượng hai vế không khớp;
- số lượng của tất cả dòng SOURCE cùng lot được quy đổi batch về đơn vị cơ sở rồi cộng gộp
  trước khi so với tồn khả dụng và lượng đang chờ của các phiếu khác;
- gửi duyệt và duyệt TRN được bảo vệ bằng Redis multi-lock theo `lot`, `item_site`,
  `item_warehouse` và header; khóa được gom batch rồi sắp xếp, không query trong vòng lặp;
- GR/GI khi duyệt cũng dùng chung khóa `item_site` theo ID để không lost-update với TRN ở
  một kho khác nhưng cùng hàng hóa/nhà máy;
- `TransferTransactionHandler` chỉ tự mở/commit JDBC transaction khi connection không thuộc
  transaction Spring; lỗi batch local được rollback trước khi trả lỗi;
- lưu chi tiết TRN dùng chung khóa header với gửi duyệt/duyệt, tránh vừa sửa SOURCE/TARGET
  vừa chuyển trạng thái workflow;
- đã có test hồi quy cho cặp SOURCE/TARGET, refCode trùng, lệch quantity, cộng nhiều dòng
  cùng lot, rollback batch và Redis concurrency.

Lưu ý: map quantity theo `item_site` trong calculation vẫn dùng `put` có chủ đích vì
`processItemSiteForTransfer` cập nhật tuần tự từng dòng. Đổi trực tiếp sang `merge` tại vị trí
đó sẽ cộng lại số đã xử lý và làm sai tồn. Việc cộng gộp cần thiết đã được thực hiện tại bước
validation theo lot.

Các phần sau không thuộc Phase 0:

- chưa có reversal handler chuyên biệt cho TRN đã ghi sổ;
- REQ-TRN reservation/fulfillment đã được hoàn thiện ở Phase 2;
- TRANSFER task và execution ledger thuộc Phase 3-4;
- cần test tích hợp database cho khác bucket giá, auto-create lot, retry post và cancel/đảo.

Không được bật `generateTransferTask` hiện có cho production trước khi các mục trên được xử lý.

## 10. Kết quả Transfer Phase 1 và Phase 2

### 10.1. Phase 1 — lập yêu cầu và chọn tham chiếu

- REQ-TRN dùng CRUD/workflow chung của WMS request.
- Mỗi `WmsRequestLine` là một cặp nguồn → đích, không ghép dòng theo item.
- Nguồn bắt buộc có lot và phải khớp item/site/kho/vị trí của `LotMaster`.
- Nguồn và đích phải cùng cấp: kho → kho hoặc vị trí → vị trí; không được trùng nhau.
- API `POST /wms/request/available-transfer/search` trả header còn khả dụng.
- API `GET /wms/request/available-transfer/{requestId}/lines` trả dòng còn khả dụng,
  đầy đủ ID/code nguồn và đích cho FE tạo cặp `LotTransaction`.

### 10.2. Phase 2 — reservation, claim và fulfillment

```mermaid
sequenceDiagram
    actor User as Người dùng
    participant REQ as REQ-TRN
    participant HOLD as Allocation
    participant TRN as Chứng từ TRN
    participant CORE as Transfer calculation

    User->>REQ: Gửi duyệt
    REQ->>HOLD: Tạo REQ_TRN hold theo stock + lot
    User->>TRN: Tạo TRN từ dòng còn khả dụng
    User->>TRN: Gửi duyệt
    TRN->>HOLD: Claim REQ_TRN → TRN
    alt Hủy TRN NEW/PENDING
        TRN->>HOLD: Trả claim về REQ_TRN
    else Ghi sổ thành công
        TRN->>CORE: Giảm nguồn + tăng đích
        CORE->>HOLD: Release hold, ghi TRANSFERRED
        CORE->>REQ: Cập nhật executed/completed
    end
```

Quy tắc dữ liệu:

- `item_warehouse_allocation.type=REQ_TRN` là lượng request đang giữ;
- `type=TRN` là allocation con của chứng từ, `ref_id` trỏ allocation cha;
- `lot_id` bảo đảm giữ đúng lot nguồn;
- `wms_request_fulfillment.document_type=TRN` liên kết request line, source
  `LotTransaction`, allocation cha/con và lượng claim/đã chuyển;
- claim không tăng `allocatedGi` lần hai, chỉ chuyển quyền sở hữu lượng đã giữ;
- hủy claim không thay đổi tổng lượng giữ; ghi sổ thành công mới giảm lượng giữ;
- API tham chiếu tính `available = requested - executed - activeClaim`;
- request line và lot nguồn dùng đơn vị của lot; Phase 2 không tự quy đổi allocation.

Mọi thao tác reserve/claim/cancel/complete đều chạy trong transaction và dưới Redis lock
theo request line, lot và khóa tồn liên quan. Không có repository/client call trong vòng lặp
và không dùng khóa pessimistic.

## 11. Các quyết định cho Phase 3-4

| Câu hỏi | Khuyến nghị ban đầu | Lý do |
|---|---|---|
| Có cho đổi item nguồn sang item đích? | Không, WMS Transfer chỉ cùng item | Core có khả năng đổi item nhưng đây gần với chuyển đổi sản phẩm hơn điều chuyển kho |
| Điều chuyển liên kho một hay hai chặng? | Giữ một chặng như TRN hiện tại | Bảo toàn hành vi nguồn giảm/đích tăng nguyên tử đang dùng |
| TRN cấp kho khi bật quản lý vị trí? | Bắt buộc location nguồn và đích | Mobile phải biết nơi lấy và nơi đặt; tránh lệch `item_location` |
| Lô đích do người dùng chọn hay tự sinh? | Cấu hình, mặc định giữ mã lô nguồn | Phù hợp truy vết nhưng vẫn dùng được `autoFindTargetLot` hiện có |
| Khi nào ghi sổ TRN? | Sau execution vật lý, retry idempotent | Không tăng tồn đích chính thức trước khi hàng được chuyển |
| Có tự sinh PUT_AWAY sau TRN? | Không | Chỉ sinh khi đích là receiving/staging và có cấu hình hai chặng |
| Có dùng PICKING cho bước lấy nguồn? | Không tạo task PICKING riêng | Dùng lại validator/scanner, nhưng task nghiệp vụ vẫn là TRANSFER |

Các quyết định liên quan task vật lý phải được chốt trước khi triển khai Phase 3.
