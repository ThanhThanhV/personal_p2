# Serial Inventory

Tài liệu này mô tả cách module `com.xdp.inv.serial` tổ chức code và xử lý vòng
đời serial. Đây là bản hướng dẫn đọc source; đặc tả nghiệp vụ đầy đủ vẫn được quản
lý tại `scm-docs/services/scm-inv/business/wms/flows/serial_inventory_lifecycle.md`.

## 1. Phạm vi hiện tại

Module đang xử lý serial cho ba loại giao dịch:

| Transaction | Operation nội bộ | Ý nghĩa |
|---|---|---|
| `GR` | `GR` | Nhập serial vào kho |
| `GI` | `GI` | Xuất serial khỏi kho |
| `TRANSFER` | `TRANSFER` | Chuyển serial giữa lot/vị trí/kho |

Tên được giữ đồng nhất trên toàn module: transaction `GR/GI/TRANSFER`, enum
`SerialOperation.GR/GI/TRANSFER`, handler tại `handler.gr/gi/transfer` và service
tại `service.gr/gi/transfer`. Class giữ tiền tố
`GRSerial*`/`GISerial*`/`TransferSerial*`; không tạo thêm tên trung gian khác cho
cùng một nghiệp vụ.

Chỉ item có `serialRequired=true` mới đi qua nghiệp vụ serial. Item không quản lý
serial được bỏ qua và không làm gián đoạn posting kho.

Module không xử lý serial cho điều chỉnh tăng/giảm, kiểm kê hoặc trả hàng ở phạm
vi hiện tại. `DOCUMENT-CANCEL` chỉ áp dụng cho `GR` và `GI`; `TRANSFER` không có
nghiệp vụ này.

## 2. Cấu trúc package

```text
com.xdp.inv.serial
├── orchestration           Đầu vào chung, command, dispatcher và registry
├── domain                  Operation và action của serial
├── handler
│   ├── SerialOperationHandler và AbstractSerialLifecycleHandler
│   ├── gr                  GRSerialHandler
│   ├── gi                  GISerialHandler
│   └── transfer            TransferSerialHandler
└── service
    ├── gr                  Draft, approve và reversal của GR
    ├── gi                  Draft, approve và reversal của GI
    ├── transfer            Planning, draft và approve của TRANSFER
    ├── import_data         Import mã serial nhà cung cấp
    └── support             Quy tắc dùng chung cho nhiều nghiệp vụ
```

Package `handler` chỉ nhận action và điều hướng. Package `service` sở hữu nghiệp
vụ, batch và truy cập repository. Phụ thuộc phải giữ một chiều từ
`orchestration` đến `handler`, sau đó đến `service`; service không gọi ngược lại
handler hoặc orchestration.

## 3. Design pattern

### Facade

`SerialFacade` là đầu vào duy nhất cho caller:

```java
serialFacade.create(context, headerId, transactionType);
serialFacade.update(context, headerId, transactionType);
serialFacade.cancel(context, headerId, transactionType);
serialFacade.approve(context, headerId, transactionType);
```

Caller không tự viết `if/else` để chọn GR, GI hay TRANSFER. Facade chuyển
`transactionType` thành `SerialOperation` rồi giao command cho dispatcher.

Loại transaction chưa được module serial hỗ trợ sẽ được bỏ qua ở các thao tác
vòng đời thông thường để giữ tương thích với các nghiệp vụ kho hiện tại.

### Strategy/Handler

Mỗi operation có đúng một handler:

```text
GR       -> GRSerialHandler
GI       -> GISerialHandler
TRANSFER -> TransferSerialHandler
```

`SerialOperationRegistry` nhận toàn bộ handler từ Spring. Nếu hai handler cùng
đăng ký một operation, ứng dụng dừng ngay khi khởi tạo thay vì chọn ngẫu nhiên.

### Dispatcher

`SerialOperationDispatcher` kiểm tra:

- context và `companyId`;
- header và `headerId`;
- operation;
- action;
- handler có hỗ trợ action hay không.

Sau validation, dispatcher gọi đúng handler đã đăng ký.

### Template Method

`AbstractSerialLifecycleHandler` cố định bốn action:

```text
CREATE -> create
UPDATE -> update
CANCEL -> cancel
APPROVE      -> approve
```

Handler con chỉ liên kết action với service nghiệp vụ của mình. Logic nhập, xuất
và điều chuyển không bị gom trở lại một service lớn.

## 4. Ba bảng serial

| Bảng | Mục đích |
|---|---|
| `serial` | Master định danh serial, item, nguồn sinh mã và trạng thái |
| `serial_inventory` | Vị trí tồn hiện tại của serial theo item/lot/site/kho/location |
| `inv_transaction_serial` | Reservation và lịch sử serial theo header/transaction |

Quy ước trạng thái:

- `DRAFT`: serial hoặc reservation thuộc chứng từ chưa duyệt;
- `ACTIVE`: serial/history đã được duyệt;
- `CANCELLED`: serial master của GR đã được đảo bằng document-cancel.

Mỗi serial luôn đại diện đúng một đơn vị hàng hóa, vì vậy quantity của serial là
`1`. Quantity trên transaction cho biết cần bao nhiêu serial khác nhau.

## 5. Luồng GR — Goods Receipt

### Create

`GRSerialDraftService` tải toàn bộ transaction và item theo tập. Với mỗi
item quản lý serial, service tạo đúng số slot theo quantity:

```text
GR quantity = 2
-> 2 serial master DRAFT
-> 2 inv_transaction_serial DRAFT
```

Serial hệ thống và serial nhà cung cấp đều có slot từ bước này. Serial nhà cung
cấp có thể chưa có mã thật cho đến khi import.

### Update

Service chia transaction thành ba nhóm:

- transaction mới: tạo toàn bộ slot;
- transaction bị xóa hoặc đổi item: xóa dữ liệu draft cũ và tạo lại khi cần;
- transaction giữ lại: tăng hoặc giảm số slot theo quantity mới.

Các thao tác xóa và ghi chạy theo tập hoặc batch, không gọi repository từng serial.

### Cancel

Hủy GR chưa duyệt sẽ:

- xóa history `DRAFT`;
- xóa serial master `DRAFT` tương ứng;
- không tạo hoặc thay đổi `serial_inventory`.

### Import serial nhà cung cấp

`SerialImportService` nhận toàn bộ danh sách mã supplier của phiếu GR:

- trim hai đầu và chuyển sang chữ hoa;
- từ chối khoảng trắng bên trong và ký tự không hợp lệ;
- kiểm tra thiếu, thừa hoặc trùng mã;
- chỉ chấp nhận item `serialRequired=true` và `systemSerial=false`;
- import lại sẽ xóa mã cũ bằng batch rồi gán tập mã mới bằng batch trong cùng
  transaction.

### Approve

`GRSerialApprovalService`:

1. Tải transaction, item, serial và history theo tập.
2. Cấp một dải sequence cho toàn bộ serial system của phiếu.
3. Kiểm tra serial supplier đã có mã thật.
4. Chuyển master và history sang `ACTIVE` bằng batch.
5. Tạo `serial_inventory` tại đúng vị trí nhập bằng batch.

Nếu số dòng activate không khớp snapshot đã đọc, toàn bộ posting bị rollback.

### Document cancel GR

`GRSerialReversalService` chỉ cho phép đảo khi serial vẫn còn đúng vị trí
nhập ban đầu. Khi hợp lệ:

- xóa inventory có điều kiện;
- chuyển master sang `CANCELLED`;
- ghi history đảo gắn với transaction hủy.

Không xóa lịch sử đã duyệt.

## 6. Luồng GI — Goods Issue

### Create

`GISerialDraftService` chọn đủ serial `AVAILABLE` cho toàn bộ transaction
trong một lần và tạo reservation `DRAFT` bằng batch. Inventory chưa bị xóa.

### Update

Reservation cũ được giải rồi kế hoạch được tạo lại trong cùng transaction. Nếu
việc chọn hoặc ghi reservation mới lỗi, transaction rollback và không để phiếu ở
trạng thái nửa cũ, nửa mới.

### Cancel

Hủy GI chưa duyệt chỉ xóa reservation `DRAFT`. Serial master và inventory vẫn giữ
nguyên.

### Approve

`GISerialApprovalService` không xóa reservation rồi chọn lại serial khác.
Service sử dụng đúng serial phiếu đang giữ:

1. Tải reservation theo header.
2. Tải inventory theo tập serial ID.
3. Kiểm tra lại item/lot/site/kho/location và quantity.
4. Xóa inventory bằng điều kiện snapshot.
5. Giải reservation và ghi history `ACTIVE` bằng batch.

Nếu serial đã bị luồng khác di chuyển, số dòng xóa không khớp và toàn bộ giao dịch
bị rollback.

### Document cancel GI

`GISerialReversalService` chỉ khôi phục khi serial chưa tồn tại trong
`serial_inventory`. Inventory được tạo lại đúng vị trí xuất ban đầu và history đảo
được ghi theo batch.

## 7. Luồng TRANSFER

Một `inv_transaction` có thể có nhiều cặp `lot_transaction`. Mỗi cặp được ghép
bằng `refCode` và phải có:

- đúng một dòng `source`;
- đúng một dòng `target`;
- cùng transaction và item;
- quantity nguồn bằng quantity đích.

Ví dụ một transaction quantity `2` có thể gồm:

```text
PAIR-01: LOT-A/KHO-A -> LOT-B/KHO-B, quantity 1
PAIR-02: LOT-C/KHO-A -> LOT-D/KHO-B, quantity 1
```

### Create và update

`TransferSerialPlanningService` kiểm tra các cặp lot và tổng quantity.
`TransferSerialDraftService` chọn serial tại từng source lot rồi ghi reservation:

```text
lot_id/source warehouse/location
to_lot_id/to_warehouse_id/to_location_id
state = DRAFT
```

Inventory vẫn ở nguồn cho đến khi approve.

### Cancel

Hủy TRANSFER chưa duyệt chỉ giải reservation, không di chuyển inventory.

### Approve

`TransferSerialApprovalService`:

1. Bỏ qua nếu callback đã có history `ACTIVE`.
2. Dùng đúng reservation `DRAFT` hiện tại.
3. Kiểm tra lại route nguồn và đích.
4. Kiểm tra snapshot inventory tại nguồn.
5. Di chuyển toàn bộ inventory bằng một JDBC batch.
6. Activate toàn bộ history bằng một JDBC batch.

TRANSFER không có nghiệp vụ `DOCUMENT-CANCEL`. `cancel` của TRANSFER chỉ dùng cho
phiếu chưa duyệt và không được sử dụng để đảo một điều chuyển đã phê duyệt.

## 8. Ví dụ xuyên suốt

Mặt hàng `PHONE`, quantity `2`, serial `SN001` và `SN002`.

```text
GR create
  serial:                  SN001 DRAFT, SN002 DRAFT
  inv_transaction_serial: 2 dòng DRAFT
  serial_inventory:       chưa có

GR approve tại KHO-A
  serial:                  SN001 ACTIVE, SN002 ACTIVE
  inv_transaction_serial: 2 dòng ACTIVE
  serial_inventory:       SN001@KHO-A, SN002@KHO-A

TRANSFER create KHO-A -> KHO-B
  inv_transaction_serial: thêm 2 reservation DRAFT
  serial_inventory:       vẫn ở KHO-A

TRANSFER approve
  inv_transaction_serial: reservation thành ACTIVE
  serial_inventory:       SN001@KHO-B, SN002@KHO-B

GI create tại KHO-B
  inv_transaction_serial: thêm 2 reservation DRAFT
  serial_inventory:       vẫn ở KHO-B

GI cancel
  inv_transaction_serial: xóa 2 reservation DRAFT
  serial_inventory:       vẫn ở KHO-B

GI create + approve
  inv_transaction_serial: 2 history ACTIVE
  serial_inventory:       không còn SN001/SN002
```

## 9. Transaction, batch và race condition

- Facade là biên `@Transactional` của use case serial.
- JDBC custom repository lấy connection qua `DataSourceUtils`, vì vậy dùng cùng
  Spring transaction với JPA và posting kho.
- Exception serial phải được ném ra ngoài; không bắt rồi chỉ ghi log.
- Không query, save hoặc delete database theo từng serial trong vòng lặp.
- Vòng lặp Java chỉ xây dựng kế hoạch và bind parameter cho batch.
- Unique serial code ngăn hai request tạo/import cùng mã.
- Unique reservation `DRAFT` ngăn hai phiếu giữ cùng serial.
- Unique serial inventory ngăn một serial tồn tại đồng thời ở hai vị trí.
- Update/delete theo snapshot phát hiện inventory bị thay đổi giữa lúc đọc và ghi.
- Approve lặp của TRANSFER không di chuyển serial lần thứ hai.

Ví dụ hai người cùng tạo GI giữ `SN001`:

```text
Request A đọc thấy SN001 AVAILABLE
Request B đọc thấy SN001 AVAILABLE
Request A ghi reservation DRAFT thành công
Request B vi phạm unique reservation và nhận serial.validate.reservation.conflict
```

Không dùng `PESSIMISTIC_WRITE`. Các lớp bảo vệ chính là transaction, batch update
có điều kiện và unique index tại database.

## 10. Phạm vi và quy tắc mở rộng

`SerialOperation` hiện chỉ có `GR`, `GI` và `TRANSFER`. Không khai báo trước enum,
handler hoặc service cho điều chỉnh, kiểm kê và trả hàng khi chưa có nghiệp vụ
serial được phê duyệt.

Khi có yêu cầu mở rộng mới, phải xác nhận vòng đời và dữ liệu trước rồi mới:

1. Thêm `SerialOperation` rõ nghĩa.
2. Tạo handler và service riêng cho nghiệp vụ đó.
3. Chỉ đưa logic thật sự dùng chung vào package `service.support`.
4. Không gọi ngược `SerialService` cũ từ code mới.
5. Không thêm bảng serial riêng cho từng operation.
6. Bổ sung lỗi qua `ApplicationConstants.ValidationCode` với key
   `serial.validate.*`.
7. Test create, update, cancel, approve, race condition và dữ liệu lớn.
8. Chỉ thêm `DOCUMENT-CANCEL` khi nghiệp vụ xác nhận cần; hiện chỉ GR và GI có.

## 11. Giai đoạn cuối - query, API và rào code legacy

`SerialQueryService` là đầu mối read-only cho ba API tra cứu danh sách, danh sách
theo chứng từ và chi tiết serial. Service tự dùng filter mặc định khi body rỗng và
mọi repository call đều có `companyId` lấy từ `RequestContext`.

`SerialValidationService` cung cấp ảnh chụp đối soát read-only cho một chứng từ:

- tổng quantity của item có `serialRequired=true`;
- số history `DRAFT` và `ACTIVE`;
- số master ở trạng thái phù hợp với lifecycle;
- số serial trong tập đang còn inventory hiện tại;
- danh sách mismatch gồm message key, expected và actual.

Với chứng từ đã duyệt, số inventory hiện tại chỉ là thông tin tham khảo. Không dùng
con số này để kết luận dữ liệu sai vì serial có thể đã được xuất hoặc điều chuyển
tiếp bởi chứng từ khác. API không tự sửa, sinh lại hoặc xóa dữ liệu.

Controller phục vụ song song hai base path:

```text
/wms/serial/**   API tương thích ngược cho UI hiện tại
/serial/**       API chuẩn mới
```

`POST /test` được giữ làm alias tương thích nhưng đã chuyển thành kiểm tra
read-only. Endpoint rõ nghĩa mới là `GET /validate/{headerId}`; cả hai trả cùng
kết quả từ `SerialValidationService`. Import tiếp tục đi qua `SerialFacade`.

Sau khi query và API không còn caller cũ, toàn bộ `SerialService` cùng hai test
legacy của service này được comment để giữ dấu vết đối chiếu nhưng không còn được
Spring khởi tạo hoặc Java biên dịch. Nghiệp vụ chạy thực tế chỉ đi qua package
`com.xdp.inv.serial`.

Swagger của cụm serial dùng tiếng Việt có dấu cho tên nhóm, mô tả API, request và
response; riêng `@Parameter` trong controller giữ tiếng Anh theo convention hiện
tại của project. Các schema chính gồm `SerialFilter`, `ImportSerials`,
`SerialDTO`, `ImportResult`, `SerialSummaryResponse`, `SerialByHeaderResponse`,
`SerialDetailsResponse`, `SerialInventoryResponse` và `SerialValidationResult`.
Mỗi field có mô tả, ví dụ và tập giá trị cho enum/state khi áp dụng.

API chi tiết không trả trực tiếp entity persistence. `serial_inventory` được map
sang `SerialInventoryResponse` trước khi ra contract; tên field JSON hiện tại được
giữ nguyên để không ảnh hưởng UI cũ.
