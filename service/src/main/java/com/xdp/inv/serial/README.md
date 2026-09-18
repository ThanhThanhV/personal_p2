# Serial Inventory

Tài liệu này mô tả cách module `com.xdp.inv.serial` tổ chức code và xử lý vòng
đời serial. Đây là bản hướng dẫn đọc source; đặc tả nghiệp vụ đầy đủ vẫn được quản
lý tại `scm-docs/services/scm-inv/business/wms/flows/serial_inventory_lifecycle.md`.

## 1. Phạm vi hiện tại

Module đang xử lý serial cho sáu loại giao dịch:

| Transaction | Operation nội bộ | Ý nghĩa |
|---|---|---|
| `GR` | `GR` | Nhập serial vào kho |
| `GI` | `GI` | Xuất serial khỏi kho |
| `GI-RET` (`transaction=GI`) | `GI_RET` | Xuất trả serial cho nhà cung cấp |
| `ADJ-IN` | `ADJ_IN` | Điều chỉnh tăng serial vào kho |
| `ADJ-OUT` | `ADJ_OUT` | Điều chỉnh giảm serial khỏi kho |
| `TRANSFER` | `TRANSFER` | Chuyển serial giữa lot/vị trí/kho |

Tên được giữ đồng nhất trên toàn module: transaction `GR/GI/TRANSFER`, enum
`SerialOperation.GR/GI/GI_RET/ADJ_IN/ADJ_OUT/TRANSFER`, handler tại
`handler.gr/gi/adjust/transfer`; không còn lifecycle service trung gian.
Class giữ tiền tố
`GRSerial*`/`GISerial*`/`TransferSerial*`; không tạo thêm tên trung gian khác cho
cùng một nghiệp vụ.

Chỉ item có `serialRequired=true` mới đi qua nghiệp vụ serial. Item không quản lý
serial được bỏ qua và không làm gián đoạn posting kho.

Item là nguồn cấu hình duy nhất để bật/tắt serial. Không thêm feature flag serial
cấp công ty vì việc bật/tắt giữa vòng đời chứng từ có thể tạo master, inventory và
history không nhất quán. Nguồn mã được chọn theo Item:

- `serialSupplierRequired=true`: claim đúng master supplier đã import trước;
- còn lại: gọi MD GenCode bằng refId chính xác `serial` và nhận mã ngay khi lưu nháp;
- supplier thiếu không được tự sinh mã system để bù.

### Snapshot cấu hình theo vòng đời chứng từ

`inv_transaction.data.serialPolicy` là dữ liệu do backend sở hữu, không nhận từ
payload UI. Mỗi dòng lưu ảnh chụp:

```json
{
  "serialPolicy": {
    "version": 1,
    "required": true,
    "sourceType": "supplier",
    "frozen": true
  }
}
```

Quy tắc xử lý khi người dùng thay đổi cấu hình Item:

| Thời điểm | Nguồn cấu hình | Hành vi |
|---|---|---|
| Tạo/cập nhật `NEW` | Item mới nhất | Bật thì tạo/giữ serial; tắt thì giải dữ liệu draft; đổi system/supplier thì dựng lại |
| `start-request` | Item mới nhất | Đối chiếu lần cuối, cân chỉnh rồi lưu `frozen=true` |
| Approve | `inv_transaction.data` | Không đổi hành vi theo Item sau khi phiếu đã gửi duyệt |
| `DOCUMENT-CANCEL` | Transaction của phiếu nguồn | Không dùng cấu hình Item hiện tại; dữ liệu legacy suy ra từ history `ACTIVE` |

Phiếu `PENDING` legacy chưa có snapshot suy ra việc có quản lý serial từ
reservation/history đang lưu trong DB. Approval không fallback về cờ Item hiện
tại, nhờ vậy việc đổi cấu hình sau khi phiếu legacy đã gửi duyệt không đổi hành vi.

Sau mỗi lần lưu snapshot, backend đọc đối chiếu lại cấu hình Item. Nếu Item đổi
giữa lúc lập dữ liệu serial và ghi snapshot, toàn bộ draft được giải rồi dựng lại.
Sau ba lần cấu hình vẫn liên tục thay đổi, request trả
`serial.validate.policy.concurrent.changed` và rollback thay vì để dữ liệu nửa
cũ nửa mới. Cơ chế này không dùng `PESSIMISTIC_WRITE`.

`GI-RET` dùng lifecycle GI nên cũng áp dụng đầy đủ quy tắc snapshot trên. Phiếu
hủy của `GI-RET` tiếp tục lấy dữ liệu từ phiếu xuất trả nguồn.

### Quy hoạch message serial

Message nghiệp vụ serial chỉ nằm trong một khu vực `# Serial` của hai file ngôn
ngữ và dùng tiền tố `serial.validate.<nhom>.*`. Các nhóm hiện tại gồm `cancel`,
`import`, `receipt`, `inventory`, `transfer`, `issue`, `snapshot`, `query`,
`generate`, `selection`, `transformation` và `policy`. Khi bổ sung lỗi mới phải
đặt cạnh nhóm tương ứng trong `ValidationCode`, `message.properties` và
`message_vi.properties`; không chèn message serial ở đầu hoặc cuối file rời rạc.
Mã lỗi `150xx` và message key đã phát hành là contract nên không đổi hoặc tái sử
dụng cho ý nghĩa khác chỉ để sắp xếp lại vị trí.

Tên entity và refId cấu hình GenCode dùng thống nhất
`EntityType.serial.getValue() = "serial"`. Cấu hình MD phải khai báo đúng refId
`serial`; không tạo thêm hằng riêng chỉ khác kiểu chữ hoa/thường.

Một chứng từ cần 100 mã system chỉ gọi MD một lần với `count=100`. Kết quả phải đủ
100 mã hợp lệ và không trùng sau khi trim/chuyển chữ hoa rồi mới tạo dữ liệu batch.
Nếu transaction local rollback sau khi MD đã cấp mã thì dải mã có thể có khoảng
trống; không tái sử dụng mã đã cấp vì có thể gây trùng khi nhiều request đồng thời.

Các biến thể đang được dùng lại theo nhóm transaction:

| Nhóm handler | Các transType điển hình |
|---|---|
| `GR` | `GR`, `GR-PO`, `SR`, `GR-PROD` khi header lưu `transaction=GR` |
| `GI` | `GI`, `GI-SO`, `SI`, `GI-MATERIAL`, `GI-SEMI` khi header lưu `transaction=GI` |
| `GI_RET` | `GI-RET`; dùng base GI nhưng có operation riêng để mở rộng quy tắc trả NCC |
| `ADJ_IN/ADJ_OUT` | Điều chỉnh trực tiếp, hóa đơn và chênh lệch kiểm kê |
| `TRANSFER` | Điều chuyển giữa lot, vị trí hoặc kho |

`transType` mới không cần handler riêng nếu vòng đời serial giống hoàn toàn GR hoặc
GI gốc. Chỉ tạo handler biến thể khi có validation, chọn serial hoặc cách đảo dữ
liệu khác base; caller vẫn phải chuẩn hóa `transaction` về đúng nhóm trước khi gọi
`SerialFacade`.

Kiểm kê dùng `header.type=AUDIT`; chiều chênh lệch vẫn được biểu diễn bằng
`transaction=ADJ-IN` hoặc `ADJ-OUT`, không tạo operation AUDIT riêng. Khi payload
ADJ-OUT có `serials`, handler giữ đúng danh sách serial vật lý; khi không có danh
sách, handler giữ tương thích bằng cách chọn theo quantity và vị trí. Trả nhà cung
cấp `GI-RET` đã được hỗ trợ. `DOCUMENT-CANCEL` áp
dụng cho nhóm nhập/xuất; `GI-RET` dùng cơ chế đảo GI, còn `TRANSFER` không có
nghiệp vụ này.

## 2. Cấu trúc package

```text
com.xdp.inv.serial
├── orchestration           Đầu vào chung, command, dispatcher và registry
├── domain                  Operation và action của serial
├── handler
│   ├── SerialOperationHandler và AbstractSerialLifecycleHandler
│   ├── BaseInboundSerialHandler và BaseOutboundSerialHandler
│   ├── gr                  GRSerialHandler
│   ├── gi                  GISerialHandler, GIRetSerialHandler
│   ├── adjust              AdjustInSerialHandler, AdjustOutSerialHandler
│   ├── transfer            TransferSerialHandler, TransferSerialPlanner
│   ├── cancel_document     Handler đảo chứng từ GR/GI đã duyệt
│   └── import_data         Import mã serial nhà cung cấp
├── query                   Tra cứu read-only
├── validation              Đối soát read-only
└── support                 Quy tắc dùng chung cho nhiều nghiệp vụ
```

Mỗi handler sở hữu lifecycle của đúng operation. Logic thực sự dùng chung mới
được đặt tại `support`; handler không gọi service trung gian rồi chuyển tiếp.

Các kiểu dữ liệu có tên và có khả năng kiểm thử/tái sử dụng không đặt lồng trong
class triển khai. Projection, kế hoạch điều chuyển, khóa vị trí, dữ liệu đảo chứng
từ và tham số batch JDBC nằm ở file riêng. Cách này giúp test tham chiếu trực tiếp
đến kiểu dữ liệu, tránh phụ thuộc tên class chứa và không làm thay đổi hiệu năng
runtime.

Các response giữ JSON phẳng để tương thích UI nhưng dùng base DTO trong SDK:

```text
ItemReferenceDTO
└── InventoryDimensionDTO
    └── InventoryMovementDTO
```

`ItemReferenceDTO` gom `itemId/itemCode/itemName`; `InventoryDimensionDTO` bổ sung
lot, site, warehouse và location; `InventoryMovementDTO` bổ sung các chiều đích
`to*`. `SerialDetailsResponse`, `SerialInventoryResponse`,
`SerialSummaryResponse`, `SerialByHeaderResponse` và `SerialTransactionResponse`
kế thừa đúng tầng cần dùng. Không dùng composition hoặc object JSON lồng vì sẽ
đổi contract từ `warehouseId` thành `warehouse.id`. Các DTO cũ ngoài serial được
chuyển dần khi có test contract, không sửa hàng loạt trong cùng một thay đổi.

## 3. Design pattern

### Facade

`SerialFacade` là đầu vào duy nhất cho caller:

```java
serialFacade.create(context, header);
serialFacade.update(context, header);
serialFacade.cancel(context, header);
serialFacade.approve(context, headerDTO);
```

`transaction` là nhóm biến động kho chung như `GR`, `GI`, `TRANSFER`, `ADJ-IN`
hoặc `ADJ-OUT`; `transType` là nghiệp vụ chi tiết như `GR-PO`, `GI-RET`. Caller
không tự viết `if/else`: facade ưu tiên biến thể đặc biệt đã có handler, nếu không
thì định tuyến theo nhóm `transaction`.

Facade nhận nguyên `InvHeader` ở luồng entity hoặc `InvHeaderDTO` ở luồng
calculation/sync. Caller không tách và truyền rời `headerId`, `transaction`,
`transType`, tránh ghép nhầm thông tin của hai header khác nhau.
`reverseDocuments` cũng tự đọc transaction từ danh sách header và từ chối batch
trộn nhiều nhóm transaction.

Loại transaction chưa được module serial hỗ trợ sẽ được bỏ qua ở các thao tác
vòng đời thông thường để giữ tương thích với các nghiệp vụ kho hiện tại.

### Strategy/Handler

Mỗi operation có đúng một handler:

```text
GR       -> GRSerialHandler
GI       -> GISerialHandler
TRANSFER -> TransferSerialHandler
GI_RET   -> GIRetSerialHandler
ADJ_IN   -> AdjustInSerialHandler
ADJ_OUT  -> AdjustOutSerialHandler
```

`SerialOperationRegistry` nhận toàn bộ handler từ Spring. Nếu hai handler cùng
đăng ký một operation, ứng dụng dừng ngay khi khởi tạo thay vì chọn ngẫu nhiên.

Các `transType` đặc biệt không tạo thêm package/service khi chưa có khác biệt
nghiệp vụ. `GISerialHandler` và `GIRetSerialHandler` cùng kế thừa
`BaseOutboundSerialHandler`. Base giữ create/update/cancel/approve của cac nghiep
vu giam ton;
subclass chỉ khai báo operation. Khi một biến thể cần xử lý riêng, subclass
override đúng action đó và có thể gọi `super` để kế thừa phần GI gốc.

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

Handler con triển khai action của nghiệp vụ mình. Logic nhập, xuất và điều chuyển
không bị gom trở lại một service lớn.

## 4. Ba bảng serial

| Bảng | Mục đích |
|---|---|
| `serial` | Master định danh serial, item, nguồn sinh mã và trạng thái |
| `serial_inventory` | Vị trí tồn hiện tại của serial theo item/lot/site/kho/location |
| `serial_transaction` | Reservation và lịch sử serial theo header/transaction |

Có thể đọc nhanh theo ba câu hỏi:

```text
serial             -> Serial này là gì, thuộc item nào, nguồn supplier hay system?
serial_inventory   -> Serial hiện còn trong kho không và đang nằm ở đâu?
serial_transaction -> Serial đang bị phiếu nào giữ và đã đi qua chứng từ nào?
```

`serial_transaction` không đặt tên là `serial_history` vì dòng `DRAFT` mới là
reservation tạm thời và có thể bị xóa khi hủy phiếu. Chỉ dòng `ACTIVE` mới là
lịch sử giao dịch đã hoàn tất. Tên bảng đồng thời giữ ba bảng cùng tiền tố
`serial` để dễ nhận diện, vận hành và quản lý migration.

Quy ước trạng thái:

- `DRAFT`: serial hoặc reservation thuộc chứng từ chưa duyệt;
- `ACTIVE`: serial/history đã được duyệt;
- `CANCELLED`: serial master của GR đã được đảo bằng document-cancel.

Mỗi serial luôn đại diện đúng một đơn vị hàng hóa, vì vậy quantity của serial là
`1`. Quantity trên transaction cho biết cần bao nhiêu serial khác nhau.

Ví dụ một dòng GR quantity `100` phải tạo hoặc claim đúng `100` master và ghi
`100` transaction DRAFT. Khi approve thành công mới có `100` inventory. Nếu item
dùng supplier nhưng pool chỉ còn `60`, thao tác fail thiếu `40` và rollback toàn
bộ; không claim dở `60` và không tự sinh system để bù.

`serialCode` là định danh nội bộ bắt buộc của mọi master mới. `SerialService`
legacy từng tạo slot DRAFT bằng `Serial.of(..., null, null, ...)`, vì vậy dữ liệu
cũ có thể còn cả `serialCode` và `supplierSerialCode` cùng null. Luồng mới không
tạo placeholder này: system được cấp mã trước khi insert, supplier cũng được cấp
mã nội bộ khi import. Entity khai báo `serialCode` không nullable; database dùng
`NOT NULL` cùng check format để chặn dữ liệu mới ngay tại schema. Baseline
`V20260917_01__recreate_serial_schema.sql` chỉ chạy khi các bảng serial legacy và
hiện tại đều rỗng; migration không tự đổi mã, copy hoặc xóa lịch sử. Custom JDBC
batch gọi lại invariant của entity trước khi lấy connection; method cũ từng đặt
hai cột mã về null đã bị loại bỏ hoàn toàn vì không còn caller và vi phạm định
danh bắt buộc.

## 5. Luồng GR — Goods Receipt

### Create

`GRSerialHandler` tải toàn bộ transaction và item theo tập. Với mỗi
item quản lý serial, service tạo đúng số định danh theo quantity:

```text
GR quantity = 2
-> 2 serial master DRAFT
-> 2 serial_transaction DRAFT
```

Serial system được sinh master có mã ngay; serial nhà cung cấp claim master đã
có mã thật từ pool import trước. Cả hai đều có transaction DRAFT từ bước này.
Nếu pool supplier không đủ quantity, toàn bộ thao tác bị từ chối và rollback;
không tự sinh mã system để bù phần thiếu.

### Update

Service chia transaction thành ba nhóm:

- transaction mới: tạo toàn bộ slot;
- transaction bị xóa hoặc đổi item: xóa dữ liệu draft cũ và tạo lại khi cần;
- transaction giữ lại: tăng hoặc giảm số slot theo quantity mới.

Các thao tác xóa và ghi chạy theo tập hoặc batch, không gọi repository từng serial.

### Cancel

Hủy GR chưa duyệt sẽ:

- xóa history `DRAFT`;
- trả master supplier về pool chưa gắn chứng từ;
- chỉ xóa master `DRAFT` do hệ thống tự sinh;
- không tạo hoặc thay đổi `serial_inventory`.

### Import serial nhà cung cấp

`SerialImportHandler` hỗ trợ hai chế độ trên cùng API:

- không có `headerId`: tạo trước master supplier từ `itemCode + supplierSerialCode`;
- có `headerId`: thay snapshot supplier của GR hoặc ADJ-IN; master đã có được tái
  sử dụng, mã supplier chưa có được cấp `serialCode` nội bộ, tạo master và claim
  ngay trong cùng transaction.

Mỗi master mới luôn giữ hai vai trò mã tách biệt:

- `serialCode`: mã nội bộ do MD GenCode refId `serial` cấp, không nhận từ file import;
- `supplierSerialCode`: mã vật lý do nhà cung cấp/người dùng nhập, có thể để trống
  với serial system;
- `sourceType`: chỉ ghi nguồn `system` hoặc `supplier`, không thay thế hai cột mã.

Payload mới nên gửi `supplierSerialCode`. Trường `serialCode` trong API import vẫn
được chấp nhận như mã nhà cung cấp để tương thích UI cũ. Khi import 5.000 dòng,
handler xin cả dải 5.000 mã nội bộ trong một lần và ghi master bằng một batch;
không gọi MD hoặc database theo từng dòng. Dữ liệu legacy có thể còn cùng một giá
trị ở hai cột và được giữ nguyên để đối soát.

Quy tắc xử lý:

- trim hai đầu và chuyển sang chữ hoa;
- từ chối khoảng trắng bên trong và ký tự không hợp lệ;
- kiểm tra thiếu, thừa hoặc trùng mã;
- item `serialSupplierRequired=true` không có snapshot sẽ tự claim pool đã import;
- nếu không gửi danh sách mà pool thiếu, trả
  `serial.validate.receipt.supplier_pool.not_enough` và hướng dẫn import trước
  hoặc gửi danh sách cùng phiếu; lỗi `serial.validate.import.quantity.not_enough`
  chỉ dùng khi chính payload serial gửi kèm thiếu số lượng;
  nếu UI gửi snapshot thì chỉ dùng đúng danh sách đó, tái sử dụng master có sẵn và
  tạo master còn thiếu, không auto-claim pool trước;
- item không tích supplier được MD GenCode cấp nguyên một dải mã system bằng key
  `SERIAL` ngay khi lưu GR;
- `transactionCheckId` và `lotCode` cho phép map chính xác khi cùng item có nhiều dòng;
- claim/release dùng update có điều kiện và kiểm tra số dòng ảnh hưởng, không dùng
  pessimistic lock.

GI, TRANSFER và ADJ-OUT cho phép quét bằng `serialCode` hoặc
`supplierSerialCode`; toàn bộ mã được tìm bằng một truy vấn theo tập. Nếu một chuỗi
đồng thời trỏ tới hai master khác nhau thì request bị từ chối là mơ hồ, không tự
chọn một bản ghi.

### Approve

Nhánh approve trong `GRSerialHandler`:

1. Tải transaction, item, serial và history theo tập.
2. Kiểm tra mọi master đã có `serialCode` hệ thống; riêng item supplier phải có
   thêm `supplierSerialCode`. Hai trường hợp thiếu trả hai message riêng để không
   nhầm dữ liệu hệ thống với dữ liệu nhà cung cấp.
3. Đối chiếu version để phát hiện create/import/approve đồng thời.
4. Chuyển master và history sang `ACTIVE` bằng batch.
5. Tạo `serial_inventory` tại đúng vị trí nhập bằng batch.

Nếu số dòng activate không khớp snapshot đã đọc, toàn bộ posting bị rollback.

### Document cancel GR

`GRSerialCancelDocumentHandler` chỉ cho phép đảo khi serial vẫn còn đúng vị trí
nhập ban đầu. Khi hợp lệ:

- xóa inventory có điều kiện;
- chuyển master sang `CANCELLED`;
- ghi history đảo gắn với transaction hủy.

Không xóa lịch sử đã duyệt.

## 6. Luồng GI — Goods Issue

### Create

`BaseOutboundSerialHandler` chọn đủ serial `AVAILABLE` cho toàn bộ transaction
trong một lần và tạo reservation `DRAFT` bằng batch. Inventory chưa bị xóa.

### Update

Reservation cũ được giải rồi kế hoạch được tạo lại trong cùng transaction. Nếu
việc chọn hoặc ghi reservation mới lỗi, transaction rollback và không để phiếu ở
trạng thái nửa cũ, nửa mới.

### Cancel

Hủy GI chưa duyệt chỉ xóa reservation `DRAFT`. Serial master và inventory vẫn giữ
nguyên.

### Approve

Nhánh approve trong `BaseOutboundSerialHandler` không xóa reservation rồi chọn lại
serial khác. Handler sử dụng đúng serial phiếu đang giữ:

1. Tải reservation theo header.
2. Tải inventory theo tập serial ID.
3. Kiểm tra lại item/lot/site/kho/location và quantity.
4. Xóa inventory bằng điều kiện snapshot.
5. Giải reservation và ghi history `ACTIVE` bằng batch.

Nếu serial đã bị luồng khác di chuyển, số dòng xóa không khớp và toàn bộ giao dịch
bị rollback.

### Document cancel GI

`GISerialCancelDocumentHandler` chỉ khôi phục khi serial chưa tồn tại trong
`serial_inventory`. Inventory được tạo lại đúng vị trí xuất ban đầu và history đảo
được ghi theo batch.

## 7. Luồng GI-RET — xuất trả nhà cung cấp

`GI-RET` được PO gửi sang sau khi hàng đã nhập bằng `GR-PO`. Header lưu
`transaction=GI` để dùng calculation xuất kho, còn `transType=GI-RET` giữ đúng
nghiệp vụ trả nhà cung cấp. `SerialFacade` luôn ưu tiên `transType` khi định tuyến
sang `GIRetSerialHandler`; handler này kế thừa `BaseOutboundSerialHandler` nên không sao
chép service hoặc truy vấn của GI.

Vòng đời serial:

- create: chọn serial đang tồn đúng item/lot/site/kho/location của hàng trả và
  tạo reservation `DRAFT` theo batch;
- update: giải reservation cũ một lần rồi chọn lại theo dữ liệu mới nhất;
- cancel: chỉ giải reservation, không xóa inventory;
- approve: kiểm tra lại đúng serial đã giữ, xóa inventory có điều kiện và ghi
  history `ACTIVE` theo batch.

`GI-RET` có thể có một `inv_transaction` đi qua nhiều `lot_transaction`; cơ chế
chọn tồn dùng cùng `SerialInventorySelectionSupport` của GI nên gom toàn bộ nhu
cầu lot/vị trí trước khi truy vấn. Không có database call theo từng serial.

Với dữ liệu PO đồng bộ:

- `syncAuto=false`: lưu phiếu NEW rồi tạo reservation trong cùng transaction;
- `syncAuto=true`: posting số lượng/giá xong sẽ tạo reservation, đóng băng
  `serialPolicy` rồi approve serial ngay trong cùng transaction; luồng này không
  đi qua `start-request` nhưng vẫn phải lưu `frozen=true`;
- lỗi thiếu serial, reservation race hoặc snapshot inventory thay đổi làm ném
  exception ra ngoài và rollback cả tồn kho, lot, giá, header và serial.

Document-cancel của `GI-RET` là đảo một nghiệp vụ xuất nên dùng
`GISerialCancelDocumentHandler`: khôi phục serial về đúng vị trí nguồn và ghi history
đảo, không xóa lịch sử đã duyệt.

## 8. Luồng TRANSFER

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

`TransferSerialPlanner` kiểm tra các cặp lot và tổng quantity.
`TransferSerialHandler` chọn serial tại từng source lot rồi ghi reservation:

```text
lot_id/source warehouse/location
to_lot_id/to_warehouse_id/to_location_id
state = DRAFT
```

Inventory vẫn ở nguồn cho đến khi approve.

### Cancel

Hủy TRANSFER chưa duyệt chỉ giải reservation, không di chuyển inventory.

### Approve

Nhánh approve trong `TransferSerialHandler`:

1. Bỏ qua nếu callback đã có history `ACTIVE`.
2. Dùng đúng reservation `DRAFT` hiện tại.
3. Kiểm tra lại route nguồn và đích.
4. Kiểm tra snapshot inventory tại nguồn.
5. Di chuyển toàn bộ inventory bằng một JDBC batch.
6. Activate toàn bộ history bằng một JDBC batch.

TRANSFER không có nghiệp vụ `DOCUMENT-CANCEL`. `cancel` của TRANSFER chỉ dùng cho
phiếu chưa duyệt và không được sử dụng để đảo một điều chuyển đã phê duyệt.

## 9. Luồng ADJ-IN, ADJ-OUT loại kiểm kê trên InvHeader

`ADJ-IN` kế thừa `BaseInboundSerialHandler`, dùng cùng cơ chế tăng tồn của GR:
tạo/cân chỉnh/xóa slot DRAFT và khi duyệt kích hoạt master, history rồi tạo
inventory. Serial supplier của ADJ-IN dùng chung API import và các quy tắc chuẩn
hoa/chống trùng của GR. `ADJ-OUT` kế thừa `BaseOutboundSerialHandler`, dùng cùng cơ chế giảm
tồn của GI: giữ serial khi tạo/sửa, giải reservation khi hủy và xóa đúng inventory
đã giữ khi duyệt.

Trong tài liệu này, "kiểm kê" chỉ có nghĩa là phiếu `InvHeader type=AUDIT`.
Module serial không đọc, ghi hoặc mở rộng `InvAudit`/`InvAuditDetail`. Kiểm kê
không phải operation serial độc lập. Ví dụ:

```text
type=AUDIT, transaction=ADJ-IN, quantity=2
-> tao va kich hoat 2 serial tang ton

type=AUDIT, transaction=ADJ-OUT, quantity=2
-> giu va xuat 2 serial dang ton
```

`SerialFacade` giữ lại `type=AUDIT` trong command và định tuyến theo chiều
`transaction`. `AdjustInSerialHandler` và `AdjustOutSerialHandler` hỗ trợ đủ bốn
action `CREATE`, `UPDATE`, `CANCEL`, `APPROVE` qua base tăng/giảm tồn. Tất cả điểm
kiểm tra item trong GR, GI, TRANSFER, điều chỉnh, import, document-cancel và API
đối soát đều gọi `SerialItemPolicy`; không có nhánh kiểm tra cấu hình cấp công ty.

Kiểm thử hồi quy của kiểm kê xác nhận:

- chênh lệch tăng cấp đủ mã system bằng một lần gọi MD rồi ghi master/history batch;
- chênh lệch giảm giữ đúng inventory khi tạo và dùng lại reservation khi duyệt;
- `type=AUDIT` không bị mất khi đi qua facade;
- item không bật serial được bỏ qua, item supplier và system không đi nhầm nguồn.

Một transaction điều chỉnh có thể có nhiều lot transaction; serial được xử lý
theo `inv_transaction` và vị trí lot hiện hành, không query hoặc ghi từng serial.
Payload tạo/cập nhật điều chỉnh nhận `serials` ở cấp `InvRequest` hoặc
`InvHeaderDTO`. Với ADJ-OUT, mỗi mã được chuẩn hóa rồi tải master và inventory theo
tập; handler kiểm tra đúng item, transaction, lot, site, kho, vị trí và quantity
trước khi tạo reservation. Ví dụ tồn có `SN001`, `SN002` nhưng kiểm kê xác định
thiếu `SN001` thì payload ADJ-OUT phải gửi `SN001`; approve xóa đúng inventory đã
giữ, không tự chọn lại `SN002`.

Danh sách serial là dữ liệu của payload tạo/cập nhật chính `InvHeader` điều chỉnh.
Không liên kết quy tắc này với API hoặc bảng của phân hệ `InvAudit`.

Approve serial được gọi ngay sau batch tồn kho trong cùng Spring transaction.
Nếu thiếu serial, tranh chấp reservation hoặc snapshot vị trí thay đổi thì lỗi
được ném ra ngoài và rollback cả lot, item warehouse, header và ba bảng serial.
ADJ-IN, ADJ-OUT và AUDIT không có `DOCUMENT-CANCEL`.

Luồng điều chỉnh từ hóa đơn cũng dùng cùng handler: `syncAuto=false` lưu phiếu và
tạo DRAFT; `syncAuto=true` lưu posting rồi tạo và approve serial trước commit.
Không có transaction riêng cho `type=INVOICE`.

## 10. Ví dụ xuyên suốt

Mặt hàng `PHONE`, quantity `2`, serial `SN001` và `SN002`.

```text
GR create
  serial:                  SN001 DRAFT, SN002 DRAFT
  serial_transaction: 2 dòng DRAFT
  serial_inventory:       chưa có

GR approve tại KHO-A
  serial:                  SN001 ACTIVE, SN002 ACTIVE
  serial_transaction: 2 dòng ACTIVE
  serial_inventory:       SN001@KHO-A, SN002@KHO-A

TRANSFER create KHO-A -> KHO-B
  serial_transaction: thêm 2 reservation DRAFT
  serial_inventory:       vẫn ở KHO-A

TRANSFER approve
  serial_transaction: reservation thành ACTIVE
  serial_inventory:       SN001@KHO-B, SN002@KHO-B

GI create tại KHO-B
  serial_transaction: thêm 2 reservation DRAFT
  serial_inventory:       vẫn ở KHO-B

GI cancel
  serial_transaction: xóa 2 reservation DRAFT
  serial_inventory:       vẫn ở KHO-B

GI create + approve
  serial_transaction: 2 history ACTIVE
  serial_inventory:       không còn SN001/SN002
```

## 11. Transaction, batch và race condition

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
- Item đổi `false -> true`, `true -> false` hoặc `system <-> supplier` khi phiếu
  còn `NEW` sẽ giải/cân chỉnh draft và lưu snapshot mới.
- Item đổi sau `start-request` không làm approve đổi tập serial đã giữ.
- `DOCUMENT-CANCEL` đọc snapshot/history của phiếu nguồn, không đọc cờ Item hiện tại.

Ví dụ hai người cùng tạo GI giữ `SN001`:

```text
Request A đọc thấy SN001 AVAILABLE
Request B đọc thấy SN001 AVAILABLE
Request A khóa SN001, kiểm tra lại inventory rồi ghi reservation DRAFT
Request B chờ khóa, kiểm tra lại thấy DRAFT của A và nhận serial.validate.reservation.conflict
```

Không dùng `PESSIMISTIC_WRITE` và không dùng database trigger. Các lớp bảo vệ chính
là transaction, advisory lock được code chủ động gọi theo tập, truy vấn đối chiếu
lại sau khóa, batch update có điều kiện và unique index tại database.

## 12. Phạm vi và quy tắc mở rộng

`SerialOperation` hiện có `GR`, `GI`, `GI_RET`, `ADJ_IN`, `ADJ_OUT` và `TRANSFER`.
Không khai báo operation AUDIT riêng vì chiều biến động đã nằm ở ADJ-IN/ADJ-OUT.

Khi có yêu cầu mở rộng mới, phải xác nhận vòng đời và dữ liệu trước rồi mới:

1. Thêm `SerialOperation` rõ nghĩa.
2. Tạo handler riêng cho nghiệp vụ đó; biến thể đặc biệt kế thừa handler gốc.
3. Chỉ đưa logic thật sự dùng chung vào package `support`.
4. Không gọi ngược `SerialService` cũ từ code mới.
5. Không thêm bảng serial riêng cho từng operation.
6. Bổ sung lỗi qua `ApplicationConstants.ValidationCode` với key
   `serial.validate.*`.
7. Test create, update, cancel, approve, race condition và dữ liệu lớn.
8. Chỉ thêm `DOCUMENT-CANCEL` khi nghiệp vụ xác nhận cần; hiện chỉ GR và GI có.

## 13. Chống mơ hồ mã và biến đổi sản phẩm có serial

### Hai namespace mã serial

`serialCode` và `supplierSerialCode` vẫn là hai cột độc lập nhưng một chuỗi mã
không được thuộc hai master khác nhau trong cùng company. Application kiểm tra
cả hai cột bằng một query theo tập sau khi khóa toàn bộ `company + normalizedCode`.
Mọi insert/update định danh đi qua `SerialInventoryCustomRepo`; không dùng
`PESSIMISTIC_WRITE` hoặc trigger database.

Dữ liệu legacy mơ hồ làm migration dừng để người vận hành đối soát; migration
không tự đổi mã vật lý. Cùng một giá trị ở hai cột của chính một master vẫn không
mơ hồ vì cả hai cách quét đều trỏ tới cùng một định danh.

### REPLACE - đổi serial/thay thế thiết bị

`POST /serial/replace` thực hiện 1-1:

1. serial nguồn phải `ACTIVE`, còn đúng một inventory `AVAILABLE`, quantity=1 và
   không bị chứng từ DRAFT giữ;
2. hệ thống cấp `serialCode` mới qua MD GenCode refId `serial`; caller có thể truyền
   `replacementSupplierSerialCode` cho tem vật lý mới;
3. master cũ chuyển `REPLACED`, inventory được chuyển nguyên item/lot/site/kho/
   location sang master mới;
4. hai dòng history `SOURCE`/`TARGET` cùng `transformationId` ghi liên kết hai chiều.

Update state có version và xóa inventory có snapshot. Reservation GI/ADJ-OUT/
TRANSFER và REPLACE dùng cùng advisory lock theo tập serial, nên request thua race
phải tải lại thay vì để reservation mồ côi.

### SPLIT/MERGE - tách/gộp sản phẩm

Serial luôn đại diện đúng một đơn vị. Vì vậy API serial không được tự biến một
inventory thành N inventory hoặc ngược lại; làm vậy sẽ lệch `item_warehouse`, lot,
giá và accounting. Luồng chuẩn gồm hai phần:

```text
SPLIT 1 -> N
  GI/ADJ-OUT serial cha -> GR/ADJ-IN cac serial con -> POST /serial/split

MERGE N -> 1
  GI/ADJ-OUT cac serial thanh phan -> GR/ADJ-IN serial thanh pham -> POST /serial/merge
```

Handler kiểm tra nguồn `ACTIVE`, đã hết tồn và giao dịch ACTIVE cuối là GI hoặc
ADJ-OUT; đích `ACTIVE` và đang có inventory. Sau đó handler ghi từng cạnh quan hệ
hai chiều vào `serial_transaction` theo một batch. Một `referenceCode` chỉ thuộc
một `transformationId` trong cùng company/type. Không query hoặc insert từng serial.

Sau khi serial đã tham gia REPLACE/SPLIT/MERGE, DOCUMENT-CANCEL của chứng từ nguồn
bị chặn để không phá lineage. Chi tiết serial trả thêm transformation type, role,
serial liên quan, reference và reason để UI dựng toàn bộ cây nguồn-đích.

## 14. Giai đoạn cuối - query, API và rào code legacy

`SerialQueryHandler` là đầu mối read-only cho ba API tra cứu danh sách, danh sách
theo chứng từ và chi tiết serial. Handler tự dùng filter mặc định khi body rỗng và
mọi repository call đều có `companyId` lấy từ `RequestContext`.

API danh sách trả trực tiếp `id/code/name` của item, site, kho và vị trí; lot hiện
chỉ có `id/code` theo mô hình `LotMaster`. Với TRANSFER, response trả cả bộ thông
tin nguồn và đích. API chi tiết cũng trả master, item, tồn hiện tại và lịch sử đã
làm giàu nên UI không phải gọi danh mục để map lại. Tất cả phần làm giàu được JOIN
trong query hoặc truy vấn đơn theo master, không gọi database theo từng dòng.

`SerialFilter` hỗ trợ keyword, master state, source type, item/lot/site/kho/vị trí,
trạng thái còn tồn và reservation. Tra cứu theo chứng từ hỗ trợ thêm transaction,
transType, history state, header status và khoảng thời gian giao dịch. Keyword chỉ
tìm gần đúng trên mã serial, mã supplier và mã item; API theo chứng từ tìm thêm mã
chứng từ. Site, kho, vị trí và lot dùng bộ lọc ID riêng để tránh một khối `OR` lớn
qua nhiều bảng.

Hai API danh sách dùng `SerialQueryCustomRepo` với `NamedParameterJdbcTemplate`
để sinh predicate động theo cùng phong cách custom repository của service. Filter
không có giá trị sẽ không xuất hiện trong SQL; không dùng sentinel `#`, `-1` hoặc
điều kiện `OR` để vô hiệu hóa filter. State, source type, transaction và transType
được chuẩn hóa tại biên rồi so sánh trực tiếp để dùng B-tree index. Keyword escape
`%`, `_` và ký tự escape trước khi bind, không nối input trực tiếp vào query.

Tìm chứa chuỗi vẫn cần `LOWER(column) LIKE '%keyword%'` để tương thích dữ liệu cũ
khác kiểu chữ. Flyway tạo functional GIN trigram index đúng biểu thức này cho mã
serial, mã supplier, mã item và mã chứng từ. Reservation dùng `EXISTS` để một
serial không bị nhân bản theo số dòng lịch sử; count query chỉ join inventory khi
filter thực sự cần bảng tồn hiện tại. Thứ tự phân trang luôn có
`createDate DESC, id DESC` để ổn định khi nhiều dòng cùng thời điểm.

`SerialValidationHandler` cung cấp ảnh chụp đối soát read-only cho một chứng từ:

- tổng quantity của item có `serialRequired=true`;
- số history `DRAFT` và `ACTIVE`;
- số master ở trạng thái phù hợp với lifecycle;
- số serial trong tập đang còn inventory hiện tại;
- danh sách mismatch gồm message key, expected và actual.

Với chứng từ đã duyệt, số inventory hiện tại chỉ là thông tin tham khảo. Không dùng
con số này để kết luận dữ liệu sai vì serial có thể đã được xuất hoặc điều chuyển
tiếp bởi chứng từ khác. API không tự sửa, sinh lại hoặc xóa dữ liệu.

Controller chỉ công khai base path chuẩn:

```text
/serial/**
```

Hai đầu export đồng bộ dùng cùng `SerialFilter` và query động của màn hình:

```text
POST /serial/export
POST /serial/export-by-header
```

`/export` trả toàn bộ `SerialSummaryResponse`; `/export-by-header` trả toàn bộ
`SerialByHeaderResponse`. Hai đầu không phân trang, không chạy count query và trả
danh sách DTO để UI tạo Excel. Có thể truyền `serialIds` để chỉ xuất các dòng đã
chọn. Export không gọi database theo từng serial. Worker export phân tán chưa nằm
trong phạm vi hiện tại.

`POST /test` được giữ làm alias tương thích nhưng đã chuyển thành kiểm tra
read-only. Endpoint rõ nghĩa mới là `GET /validate/{headerId}`; cả hai trả cùng
kết quả từ `SerialValidationHandler`. Import tiếp tục đi qua `SerialFacade`.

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

### Trạng thái vòng đời dùng để vận hành

API search và details tổng hợp trạng thái từ ba bảng, không lưu thêm cột dẫn xuất:

| Trạng thái | Ý nghĩa |
|---|---|
| `PRE_REGISTERED` | Master supplier đã import, chưa gắn GR |
| `PENDING_RECEIPT` | Đã gắn phiếu tăng tồn DRAFT, chưa có inventory |
| `IN_STOCK` | Có đúng một `serial_inventory` AVAILABLE |
| `RESERVED` | Còn inventory nhưng đang có GI/TRANSFER/ADJ-OUT DRAFT giữ |
| `OUT_OF_STOCK` | Master ACTIVE, không còn inventory sau giao dịch giảm tồn |
| `CANCELLED` | Master đã bị DOCUMENT-CANCEL GR hủy |
| `INCONSISTENT` | Tổ hợp master, history và inventory không hợp lệ |

Một serial chỉ được coi là đã hết kho khi master `ACTIVE`, không còn inventory và
lịch sử ACTIVE cuối là GI/GI-RET/ADJ-OUT. Không được chỉ kiểm tra inventory null vì
supplier vừa import và GR chờ duyệt cũng chưa có inventory.
