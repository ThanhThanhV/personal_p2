# Luồng hủy chứng từ kho GR/GI

Tài liệu này mô tả luồng hủy mới trong package
`com.xdp.inv.handler.cancel_document`. Mục tiêu là để khi bảo trì chỉ cần đọc file
này có thể hiểu dữ liệu đầu vào, điều kiện chặn, cách tính lại tồn kho/lịch sử,
cách ghi database và các tích hợp liên quan.

## 1. Phạm vi

Luồng mới xử lý:

- Hủy GR (Goods Receipt/nhập kho).
- Hủy GI (Goods Issue/xuất kho), bao gồm trường hợp một `inv_transaction` xuất
  từ nhiều lot.
- Kiểm tra AP invoice của GR và GI trả hàng (`GI-RET`).
- Hoàn lại liên kết PO/GR, receiving balance và đồng bộ ERP-GL sau commit.
- Tính lại các lịch sử phía sau theo đúng timeline, bao gồm giá bình quân di động
  (WAC) của `item_site`.

Luồng mới không xử lý trực tiếp nghiệp vụ tạo/hủy ADJ hoặc TRANSFER. Tuy nhiên,
`lot_transaction` do ADJ/TRANSFER tạo vẫn được xem là bằng chứng lot đã được sử
dụng và sẽ chặn hủy GR. Với hủy GI, TRANSFER/ADJ được ghi phía sau trên cùng
chuỗi item-site phải được rollback trước.

Các class cũ vẫn được giữ để tham khảo hoặc xóa sau, nhưng đã đánh
`@Deprecated` và không còn đăng ký `@Component`:

- `AbstractDocumentHandler`
- `GRDocumentHandler`
- `GIDocumentHandler`
- `BasicInfoResponse`

Production factory chỉ nhận hai bean mới là `GRDocumentHandlerV2` và
`GIDocumentHandlerV2`.

## 2. Cấu trúc code

| Thành phần | Trách nhiệm |
| --- | --- |
| `DocumentHandlerFactory` | Chọn handler theo `transaction` GR/GI. |
| `AbstractDocumentHandlerV2` | Khung chung cho validate, create và approved. |
| `gr/GRDocumentHandlerV2` | Điều kiện và phép đảo riêng của nhập kho. |
| `gi/GIDocumentHandlerV2` | Điều kiện và phép đảo riêng của xuất kho. |
| `process/CancellationSourceLoader` | Nạp dữ liệu theo ID, gom theo batch trước khi tính. |
| `process/CancellationSourceData` | Snapshot bất biến dùng chung cho một lần hủy. |
| `process/CancellationDownstreamGuard` | Chặn TRANSFER/ADJ phía sau khiến hủy GI không còn an toàn. |
| `process/CancellationLockManager` | Advisory lock và row lock của riêng luồng cancel. |
| `process/InventoryCancellationPlanner` | Trộn movement hủy vào timeline và tính lại toàn bộ history phía sau trong bộ nhớ. |
| `process/CancellationHistoryCreateDateWriter` | Cấp `create_date` riêng, tăng dần cho history mới của cancel. |
| `process/CancellationPlan` | Danh sách các batch update đã tính xong. |
| `process/CancellationPlanWriterImpl` | Ghi master/history theo batch trong một transaction. |
| `process/CancellationExecutionContext` | Cho phép luồng POS/BOM bỏ qua GL ở bước chỉ tính tồn kho. |
| `DocumentResult` | Kết quả trung gian gồm entity tạo mới, master, history và PO usage. |

`CancellationSourceData` dùng khóa theo ID thực tế:

- Lot: `lot_id`.
- Warehouse: unit + item ID + site ID + warehouse ID + location ID.
- Site: unit + item ID + site ID; nếu cấu hình tồn cấp company thì site ID quy
  về `0`.
- AP invoice: GR code + GR transaction ID.

Không dùng map theo code của `BasicInfoResponse` cũ vì code không đủ phân biệt
location, lot và các bản ghi master trong mọi trường hợp.

## 3. Tổng quan vòng đời

```mermaid
flowchart TD
    A["Chứng từ nguồn đã APPROVED"] --> B["create phiếu DOCUMENT-CANCEL"]
    B --> C["Khóa header và kiểm tra toàn bộ dữ liệu nguồn"]
    C --> D["Tạo cancel header/transaction/accounting/lot_transaction đảo"]
    D --> E["Phiếu hủy PENDING - chưa thay đổi tồn kho"]
    E --> F["Approve qua processSync hoặc processCalculationOnlyForPos"]
    F --> G["Khóa lại và đọc trạng thái mới nhất"]
    G --> H["Tính master + history + WAC, chưa ghi DB"]
    H --> I["Batch-save trong một transaction"]
    I --> J["Cancel APPROVED, source.canceled=true"]
    J --> K["Sau commit: PO/receiving/ERP-GL"]
```

### 3.1. Tạo phiếu hủy

`AbstractDocumentHandlerV2.create(...)` thực hiện theo thứ tự:

1. Bắt buộc có ít nhất một header.
2. Lấy advisory lock theo company và row lock cho header nguồn.
3. Chỉ nhận chứng từ nguồn đã approved, chưa canceled và không phải bản thân một
   phiếu `DOCUMENT-CANCEL`.
4. Kiểm tra đúng loại handler: GR chỉ vào GR handler, GI chỉ vào GI handler.
5. Chặn tạo trùng phiếu hủy đang nằm trong các trạng thái được phép.
6. Kiểm tra kỳ kho đang mở, mỗi kỳ chỉ gọi dịch vụ kiểm tra một lần trong batch.
7. Nạp toàn bộ transaction, lot, warehouse, site, accounting và AP cần thiết.
8. Chạy validate nghiệp vụ cho toàn bộ batch trước khi tạo bản ghi đầu tiên.
9. Tạo cancel header, cancel transaction và accounting đảo.
10. Với GI, tạo `lot_transaction` đảo theo từng dòng xuất gốc. Với GR không tạo
    `lot_transaction` vì GR chỉ được hủy khi lot chưa từng được sử dụng.
11. Gọi `saveAll` một lần cho từng nhóm header, transaction, accounting và
    lot transaction.

Ở bước này chưa thay đổi `lot_master`, `item_warehouse`, `item_site` hoặc history.

### 3.2. Phê duyệt phiếu hủy

Phiếu hủy mới được tính tồn kho khi đi qua một trong hai entrypoint:

- `InvHeaderService.processSync(...)`: luồng approve thông thường, có GL sau commit.
- `InvHeaderService.processCalculationOnlyForPos(...)`: luồng POS/BOM chỉ tính tồn
  kho ở bước này; `CancellationExecutionContext` tạm bỏ qua GL để bên gọi đồng bộ
  GL ở thời điểm phù hợp.

Cả hai entrypoint đều gọi `DocumentHandler.approved(...)` của handler mới. Không
gọi `approved(...)` của handler deprecated.

Khi approve:

1. Khóa cancel header và source header.
2. Đọc lại trạng thái trực tiếp từ database. Cancel header phải còn `PENDING` và
   source chưa bị đánh `canceled`.
3. Kiểm tra đúng `DOCUMENT-CANCEL`, đúng GR/GI và kỳ đang mở.
4. Nạp snapshot nguồn, khóa tất cả master/history liên quan theo thứ tự cố định.
5. Validate lại nghiệp vụ. Điều kiện có thể đã thay đổi từ lúc tạo nên bước này
   là bắt buộc.
6. Handler dựng movement đảo trong `DocumentResult`, chưa save.
7. Writer cấp timestamp, planner tính toàn bộ timeline và kiểm tra số âm trước
   repository write đầu tiên.
8. Save master/history và batch-update các history phía sau trong cùng transaction.
9. Đổi cancel header thành approved (`status = 1`) và source thành
   `canceled = true`.
10. Chỉ sau commit mới gọi các tích hợp bên ngoài.

Nếu tính toán, validate hoặc ghi database lỗi thì transaction rollback và lỗi được
ném lại cho workflow; không được ghi log rồi coi như approve thành công.

Các method `checkValidate`, `create`, `approved` là `public`, có `@Transactional`
và không `final` để Spring tạo transactional proxy. Test
`AbstractDocumentHandlerV2TransactionTest` bảo vệ quy tắc này.

## 4. Quy tắc hủy GR

### 4.1. Hình dạng dữ liệu

GR nguồn có:

- `inv_header`
- một hoặc nhiều `inv_transaction`
- `inv_transaction.lot_id` trỏ đến lot do lần nhập tạo ra

GR nguồn không cần có `lot_transaction`.

### 4.2. Điều kiện được hủy

Mỗi lot của GR phải thỏa tất cả điều kiện:

- Tồn tại `lot_master`.
- `lot_master.quantity` và `lot_master.available` khác null.
- `available == quantity`: số khả dụng chưa từng bị giảm.
- Tổng quantity của các transaction thuộc lot bằng đúng quantity gốc của lot.
- Lot chưa từng xuất hiện trong bất kỳ `lot_transaction.lot_id` nào.
- Warehouse/site master tồn tại theo đúng bộ ID và unit.
- Warehouse `available` và `on_hand` đủ để trừ.
- Site `available` đủ để trừ.
- Giao dịch GR chưa liên kết AP invoice.

Query kiểm tra lot đã dùng chỉ lọc:

```sql
WHERE lot_transaction.company_id = :companyId
  AND lot_transaction.lot_id IN (:lotIds)
```

Query cố ý không lọc theo `inv_transaction_id`, `inv_header_id`, `ref_type`,
`ref_code` hoặc `status`. Do đó các trường hợp sau đều chặn hủy GR:

- GI: một `inv_transaction` có một hoặc nhiều `lot_transaction`.
- ADJ: có `lot_transaction` sử dụng lot.
- TRN: không có `inv_transaction`; hai dòng SOURCE/TARGET có cùng `ref_code` và
  đều có `lot_id`. Chỉ cần SOURCE hoặc TARGET trỏ đến lot là lot đã được dùng.

Đây là nguyên tắc bảo thủ: `available == quantity` vẫn chưa đủ. Nếu từng tồn tại
lot transaction rồi được hoàn về đúng số lượng, GR vẫn không được hủy tùy tiện.

### 4.3. Dữ liệu thay đổi khi hủy GR

Với quantity hủy là `Q`:

- `lot_master.available -= Q`
- `lot_master.quantity -= Q` trong planner vì đang hoàn tác chính lần nhập đã tạo
  quantity gốc
- `item_warehouse.available -= Q`
- `item_warehouse.on_hand -= Q`
- `item_site.available -= Q`
- Tạo `lot_history` command `DECREASE`
- Tạo `item_warehouse_history` giảm
- Tạo `item_site_history` giảm
- Tính lại mọi history phía sau và WAC site

`lot_master.quantity` mang nghĩa số lượng nhập ban đầu. Nó chỉ giảm khi hủy GR;
hủy GI tuyệt đối không thay đổi trường này.

Sau commit, nếu có PO reference usage:

1. Hoàn lại PO usage.
2. Hủy liên kết GR-PO/FM.
3. Đồng bộ lại receiving balance.
4. Đồng bộ cancel sang ERP-GL, trừ khi entrypoint đang chạy chế độ skip GL.

## 5. Quy tắc hủy GI

### 5.1. Hình dạng dữ liệu

GI nguồn có:

- `inv_header`
- một hoặc nhiều `inv_transaction`
- mỗi `inv_transaction` có thể có nhiều `lot_transaction`

Mỗi `lot_transaction` là lượng thực tế đã xuất từ một lot. Handler không suy đoán
lot theo code và không giả định một transaction chỉ có một lot.

### 5.2. Điều kiện được hủy

- Transaction phải có danh sách `lot_transaction`.
- Mỗi movement phải có lot tồn tại và quantity dương.
- Warehouse/site master phải tồn tại theo đúng ID và unit của movement.
- Với `GI-RET`, giao dịch GR gốc được tham chiếu không được có AP invoice/credit
  note liên quan.
- Không có TRANSFER V2, ADJ-IN hoặc ADJ-OUT được ghi phía sau trên cùng
  `item_site`. Biên phụ thuộc dùng `create_date` và ID, do đó giao dịch backdate
  nhưng được ghi sau vẫn bị chặn.

Hàng rào phụ thuộc chạy hai lần: lúc tạo phiếu hủy và lúc phê duyệt. Nếu có phiếu
chặn, lỗi `8403` trả về code, transaction/transType, ngày giao dịch, item và site.
Người dùng phải rollback phiếu TRANSFER/điều chỉnh phía sau trước rồi mới hủy GI.
Các GR/GI thông thường phía sau vẫn được planner replay; chúng không bị chặn chỉ
vì được ghi sau.

AP key của GI-RET được lần ngược hai cấp khi cần:

```text
cancel transaction -> source GI-RET transaction -> referenced GR transaction
```

Hiện tại code hủy GR/GI chỉ có nghiệp vụ AP qua `SharedInvoiceAPI`. Không có
đoạn xử lý AR riêng trong handler cũ hoặc handler mới để chuyển sang V2. Nếu sau
này bổ sung ràng buộc AR cho GI bán hàng, phải thêm API, khóa định danh và test
riêng; không được mặc định AP đã bao phủ AR.

### 5.3. Dữ liệu thay đổi khi hủy GI

Với từng `lot_transaction` có quantity `Q`:

- `lot_master.available += Q`
- Giữ nguyên `lot_master.quantity`
- `item_warehouse.available += Q`
- `item_warehouse.on_hand += Q`
- `item_site.available` cộng tổng Q theo cùng site identity
- Tạo `lot_history` command `INCREASE`
- Tạo warehouse/site history tương ứng
- Tạo cancel `lot_transaction` theo từng movement nguồn để giữ dấu vết lot
- Tính lại mọi history phía sau và WAC site

Với `GI-RET`, receiving balance được đồng bộ lại sau commit.

## 6. Tính lại history và WAC

`InventoryCancellationPlanner` không save. Nó đọc các history active/approved,
trộn history hủy mới vào timeline rồi tính lại từ đầu theo thứ tự:

1. `trans_date` của header/movement
2. `create_date` của history
3. ID của history

Planner xử lý ba chuỗi:

- Warehouse: dựng lại `available`, `on_hand`, `old_data`; giữ `allocated` từ
  master hiện tại và tính `master.available = on_hand - allocated`.
- Lot: dựng lại `available`, cập nhật `quantity` nếu là hủy GR, trạng thái và
  `total_amount`.
- Site: dựng lại quantity, `average_cost`, `last_cost`, `standard_cost` và
  `old_data` cho mọi history phía sau.

Giá movement của TRANSFER không được gom qua `inv_transaction.site_id` nguồn.
Planner đọc trực tiếp từng `lot_transaction` SOURCE/TARGET, nhóm theo site thực
tế của từng phía và dùng giá trị cố định `quantity × unit_cost_at_time/unit_cost`.
Nhờ vậy một transaction tự phân bổ nhiều cặp lot không bị nhân đôi giá ở nguồn
hoặc bỏ thiếu giá ở đích.

Nếu bất kỳ warehouse, lot hoặc site quantity nào âm, planner dừng trước lần ghi
repository đầu tiên.

Phép tính dùng `BigDecimal`. Code hủy không gọi `setScale`, không chuyển qua
`double` và không tự làm tròn theo số chữ số nghiệp vụ. Với phép chia thập phân vô
hạn, `MathContext.DECIMAL128` được dùng để tạo giá trị BigDecimal khả dụng; giá trị
sau đó được gán trực tiếp. Scale cuối cùng khi lưu vẫn chịu định nghĩa cột database.

## 7. Chống trùng `history.create_date`

Các báo cáo có thể lấy lệch nếu nhiều history có cùng `create_date`. Phần xử lý
này chỉ áp dụng trong `cancel_document`, không sửa repository dùng chung và không
đụng luồng GR/GI/ADJ/TRN bình thường.

Trước khi planner chạy, `CancellationHistoryCreateDateWriter.prepare(...)`:

1. Lấy `MAX(create_date)` theo company cho từng bảng history.
2. Chọn cursor lớn hơn giữa MAX hiện tại và thời điểm hiện tại.
3. Sắp history mới theo ID.
4. Cộng thêm 1 microsecond cho từng history mới.

Planner dùng chính timestamp này để sắp timeline. Sau khi custom repository insert,
`rewrite(...)` batch-update lại đúng timestamp đã tính. Advisory lock của cancel
giúp hai request hủy cùng company không cùng cấp một dãy timestamp.

Timestamp được bảo đảm tăng dần trong từng bảng history của các bản ghi do luồng
cancel mới tạo. Không có cam kết thay đổi timestamp của dữ liệu cũ hoặc dữ liệu do
handler ngoài `cancel_document` tạo.

## 8. Transaction, lock và đồng thời

### 8.1. Lock hiện có

Trong một transaction approve/create:

- PostgreSQL transaction advisory lock theo khóa
  `cancel-document:{companyId}` tuần tự hóa các yêu cầu cancel trong cùng company.
- Header/cancel header/source header được `FOR UPDATE` theo ID tăng dần.
- Khi approve, row lock được lấy cho `item_site`, `item_warehouse`, `lot_master`,
  rồi các bảng history liên quan, luôn cùng thứ tự và `ORDER BY id`.
- Sau khi có khóa, trạng thái pending/canceled được đọc lại từ database để chặn
  approve hai lần bằng DTO cũ.

Các tập ID lớn được chia chunk 3.500 để tránh danh sách bind parameter quá lớn.

### 8.2. Phạm vi bảo đảm

Advisory lock hiện chỉ thuộc package `cancel_document`; theo yêu cầu phạm vi,
không có thay đổi lock trong `com.xdp.inv.handler.sync_calculation`.

Vì vậy:

- Cancel với cancel cùng company được tuần tự hóa.
- Các row mà cancel đã khóa được database bảo vệ khỏi update đồng thời trong lúc
  transaction cancel đang giữ khóa.
- Không được hiểu advisory lock này là một protocol chung mà mọi GR/GI/ADJ/TRN
  đều chủ động lấy trước khi đọc. Muốn bảo đảm thứ tự từ thời điểm đọc cho toàn bộ
  luồng tạo kho và cancel cần một thay đổi riêng trong `sync_calculation`; việc đó
  nằm ngoài phạm vi triển khai này.

### 8.3. Một transaction ghi dữ liệu

`CancellationPlanWriterImpl.write(...)` dùng connection gắn với Spring transaction,
không gọi `commit()` thủ công:

1. Chuẩn bị timestamp.
2. Planner hoàn tất toàn bộ phép tính.
3. Mỗi nhóm master/history gọi custom repository đúng một lần.
4. Custom repository dùng JDBC batch.
5. Các update history phía sau dùng `batchUpdate`, chia 3.500 dòng/batch.
6. Header status và source canceled được update trong cùng transaction.

Nếu một bước lỗi, toàn bộ thay đổi database rollback cùng nhau.

PO/receiving/ERP-GL chạy trong `afterCommit`. Vì database đã commit, lỗi integration
sau commit không thể rollback tồn kho; cần theo dõi log và cơ chế retry của hệ
thống tích hợp nếu cuộc gọi ngoài thất bại.

## 9. Số lần gọi DB/API và batch

Luồng mới tránh query repository theo từng dòng nghiệp vụ:

- Transaction được nạp theo tập header ID.
- Lot được nạp theo tập lot ID.
- Warehouse/site được nạp theo tập item/site/warehouse ID rồi lọc bằng identity.
- Accounting được nạp theo tập transaction ID, chỉ khi tạo phiếu hủy.
- AP invoice gọi một lần cho tập GR code.
- Kiểm tra lot đã dùng của GR dùng một query `lot_id IN (...)`.
- Planner query history theo tập master ID và chia chunk 3.500.
- Master/history được save theo nhóm; update lịch sử phía sau dùng JDBC batch
  chunk 3.500.
- Kiểm tra kỳ mở gọi một lần cho mỗi kỳ khác nhau trong request batch.

Không có vòng lặp gọi repository một lần cho từng lot khi kiểm tra lot đã sử dụng.

## 10. Ví dụ dữ liệu

### 10.1. Hủy GR chưa từng dùng

Trước hủy:

| Dữ liệu | Giá trị |
| --- | ---: |
| GR-001 quantity | 10 |
| lot.quantity | 10 |
| lot.available | 10 |
| warehouse.on_hand | 10 |
| warehouse.available | 10 |
| site.available | 10 |
| Số `lot_transaction` tham chiếu lot | 0 |

Sau approve hủy:

| Dữ liệu | Giá trị |
| --- | ---: |
| lot.quantity | 0 |
| lot.available | 0 |
| warehouse.on_hand | 0 |
| warehouse.available | 0 |
| site.available | 0 |
| lot history mới | DECREASE 10 |

### 10.2. GR không được hủy vì lot đã dùng

Lot nhập 10, sau đó xảy ra một trong các trường hợp:

- GI xuất 4 từ lot.
- ADJ tạo một `lot_transaction` cho lot.
- TRN tạo SOURCE/TARGET cùng `ref_code`, trong đó có dòng mang `lot_id` này.

Dù sau đó `available` có được hoàn về 10, query vẫn tìm thấy lot trong
`lot_transaction`, nên GR bị chặn. Việc cùng `ref_code`, không có
`inv_transaction_id`, khác `ref_type` hoặc khác status không làm mất dấu sử dụng.

### 10.3. Hủy một GI xuất từ hai lot

Trước hủy:

| Lot | quantity gốc | available | GI đã xuất |
| --- | ---: | ---: | ---: |
| LOT-A | 10 | 6 | 4 |
| LOT-B | 20 | 17 | 3 |

Warehouse/site đang có 23. Khi hủy GI:

| Lot | quantity sau hủy | available sau hủy |
| --- | ---: | ---: |
| LOT-A | 10 | 10 |
| LOT-B | 20 | 20 |

- Warehouse `available/on_hand`: 23 + 4 + 3 = 30.
- Site available: 23 + 7 = 30.
- Tạo hai lot history INCREASE lần lượt 4 và 3.
- Tạo hai warehouse history.
- Tạo một site history quantity 7 cho cùng site identity.
- `lot_master.quantity` của cả hai lot giữ nguyên.

### 10.4. Mười phiếu nhập và hủy phiếu thứ năm

#### 10.4.1. Dữ liệu giả định

Giả sử cùng một item, site, warehouse, location, unit; `allocated = 0` và tồn đầu
kỳ bằng 0. Có 10 GR ở 10 `trans_date` tăng dần. Mỗi GR nhập 10 đơn vị vào một lot
riêng, không lot nào có `lot_transaction`:

| Phiếu | Lot | Ngày tương đối | Quantity | Unit cost | Amount |
| --- | --- | ---: | ---: | ---: | ---: |
| GR-01 | LOT-01 | D1 | 10 | 100 | 1.000 |
| GR-02 | LOT-02 | D2 | 10 | 110 | 1.100 |
| GR-03 | LOT-03 | D3 | 10 | 120 | 1.200 |
| GR-04 | LOT-04 | D4 | 10 | 130 | 1.300 |
| GR-05 | LOT-05 | D5 | 10 | 140 | 1.400 |
| GR-06 | LOT-06 | D6 | 10 | 150 | 1.500 |
| GR-07 | LOT-07 | D7 | 10 | 160 | 1.600 |
| GR-08 | LOT-08 | D8 | 10 | 170 | 1.700 |
| GR-09 | LOT-09 | D9 | 10 | 180 | 1.800 |
| GR-10 | LOT-10 | D10 | 10 | 190 | 1.900 |

Sau 10 phiếu và trước khi hủy:

- `item_warehouse.on_hand = 100`
- `item_warehouse.available = 100`
- `item_site.available = 100`
- `item_site.average_cost = 145`
- `item_site.last_cost = 190`
- `item_site.standard_cost = 190`
- Mỗi lot có `quantity = 10`, `available = 10`, status active.

Timeline site trước hủy:

| History | Movement | Quantity tích lũy | Amount tích lũy | Average cost |
| --- | ---: | ---: | ---: | ---: |
| GR-01 | +10 @ 100 | 10 | 1.000 | 100 |
| GR-02 | +10 @ 110 | 20 | 2.100 | 105 |
| GR-03 | +10 @ 120 | 30 | 3.300 | 110 |
| GR-04 | +10 @ 130 | 40 | 4.600 | 115 |
| GR-05 | +10 @ 140 | 50 | 6.000 | 120 |
| GR-06 | +10 @ 150 | 60 | 7.500 | 125 |
| GR-07 | +10 @ 160 | 70 | 9.100 | 130 |
| GR-08 | +10 @ 170 | 80 | 10.800 | 135 |
| GR-09 | +10 @ 180 | 90 | 12.600 | 140 |
| GR-10 | +10 @ 190 | 100 | 14.500 | 145 |

#### 10.4.2. Vị trí của movement hủy trong timeline

Cancel header sao chép `trans_date = D5` của GR-05. History cancel có
`create_date` mới và duy nhất, lớn hơn history gốc GR-05. Thứ tự planner là
`trans_date`, `create_date`, ID, nên timeline trở thành:

```text
GR-01 -> GR-02 -> GR-03 -> GR-04 -> GR-05
      -> CANCEL-GR-05 -> GR-06 -> GR-07 -> GR-08 -> GR-09 -> GR-10
```

Movement GR-05 gốc vẫn được giữ để bảo toàn audit. Luồng hủy thêm một movement
`DECREASE 10 @ 140` ngay sau nó; không xóa history GR-05.

Sau movement cancel:

- Quantity: `50 - 10 = 40`
- Amount: `6.000 - 10 × 140 = 4.600`
- Average cost: `4.600 / 40 = 115`

#### 10.4.3. `item_warehouse` và `item_warehouse_history`

Vì `allocated = 0`, cả `on_hand` và `available` chạy cùng nhau. History GR-01 đến
GR-05 giữ kết quả cũ. Thêm một history cancel sau GR-05; tất cả history GR-06 đến
GR-10 được update lại tại chỗ:

| History | Command | Quantity movement | Old on_hand/available mới | On_hand/available mới | Giá trị cũ trước replay |
| --- | --- | ---: | ---: | ---: | ---: |
| GR-01 | INCREASE | 10 | 0 | 10 | 10 |
| GR-02 | INCREASE | 10 | 10 | 20 | 20 |
| GR-03 | INCREASE | 10 | 20 | 30 | 30 |
| GR-04 | INCREASE | 10 | 30 | 40 | 40 |
| GR-05 | INCREASE | 10 | 40 | 50 | 50 |
| CANCEL-GR-05 | DECREASE | 10 | 50 | 40 | chưa tồn tại |
| GR-06 | INCREASE | 10 | 40 | 50 | 60 |
| GR-07 | INCREASE | 10 | 50 | 60 | 70 |
| GR-08 | INCREASE | 10 | 60 | 70 | 80 |
| GR-09 | INCREASE | 10 | 70 | 80 | 90 |
| GR-10 | INCREASE | 10 | 80 | 90 | 100 |

Master cuối cùng:

```text
item_warehouse.on_hand   = 90
item_warehouse.allocated = 0
item_warehouse.available = on_hand - allocated = 90
```

`old_data` của history cancel phản ánh trạng thái 50 trước khi giảm. `old_data`
của GR-06 đến GR-10 cũng được planner ghi lại theo số mới 40, 50, 60, 70, 80;
không giữ snapshot sai trước khi replay.

#### 10.4.4. `item_site` và `item_site_history`

Site history là nơi quantity và WAC được replay. Các số mới sau hủy:

| History | Movement | Old quantity mới | Quantity mới | Amount mới | Average cost mới | Last/standard cost |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| GR-01 | +10 @ 100 | 0 | 10 | 1.000 | 100 | 100 |
| GR-02 | +10 @ 110 | 10 | 20 | 2.100 | 105 | 110 |
| GR-03 | +10 @ 120 | 20 | 30 | 3.300 | 110 | 120 |
| GR-04 | +10 @ 130 | 30 | 40 | 4.600 | 115 | 130 |
| GR-05 | +10 @ 140 | 40 | 50 | 6.000 | 120 | 140 |
| CANCEL-GR-05 | -10 @ 140 | 50 | 40 | 4.600 | 115 | 140 |
| GR-06 | +10 @ 150 | 40 | 50 | 6.100 | 122 | 150 |
| GR-07 | +10 @ 160 | 50 | 60 | 7.700 | 128.3333333333333333333333333333333 | 160 |
| GR-08 | +10 @ 170 | 60 | 70 | 9.400 | 134.2857142857142857142857142857143 | 170 |
| GR-09 | +10 @ 180 | 70 | 80 | 11.200 | 140 | 180 |
| GR-10 | +10 @ 190 | 80 | 90 | 13.100 | 145.5555555555555555555555555555556 | 190 |

Master cuối cùng lấy từ trạng thái cuối timeline:

```text
item_site.available     = 90
item_site.average_cost  = 145.5555555555555555555555555555556
item_site.last_cost     = 190
item_site.standard_cost = 190
```

Các history GR-06 đến GR-10 không được insert lại. Planner batch-update các trường
`available`, `average_cost`, `last_cost`, `standard_cost` và `old_data` trên những
record hiện có. Chỉ `CANCEL-GR-05` là history mới.

#### 10.4.5. `lot_master` và `lot_history`

Mỗi GR dùng một lot riêng nên timeline của lot độc lập với nhau. Hủy LOT-05 không
làm thay đổi `lot_history` của LOT-06 đến LOT-10; phần cần replay phía sau chỉ xảy
ra trên cùng `lot_id`.

| Lot | Master trước hủy `(quantity, available, status)` | History mới | Master sau hủy `(quantity, available, status)` |
| --- | --- | --- | --- |
| LOT-01 | (10, 10, active) | không | (10, 10, active) |
| LOT-02 | (10, 10, active) | không | (10, 10, active) |
| LOT-03 | (10, 10, active) | không | (10, 10, active) |
| LOT-04 | (10, 10, active) | không | (10, 10, active) |
| LOT-05 | (10, 10, active) | DECREASE 10 | (0, 0, inactive) |
| LOT-06 | (10, 10, active) | không | (10, 10, active) |
| LOT-07 | (10, 10, active) | không | (10, 10, active) |
| LOT-08 | (10, 10, active) | không | (10, 10, active) |
| LOT-09 | (10, 10, active) | không | (10, 10, active) |
| LOT-10 | (10, 10, active) | không | (10, 10, active) |

Timeline riêng của LOT-05:

| History LOT-05 | Command | Quantity | Available sau movement |
| --- | --- | ---: | ---: |
| GR-05 gốc | INCREASE | 10 | 10 |
| CANCEL-GR-05 | DECREASE | 10 | 0 |

Planner đặt `LOT-05.total_amount = available × unit_cost = 0` và status inactive.
Các lot khác không bị cộng/trừ chéo.

#### 10.4.6. Header và kết quả tổng thể

Sau khi transaction commit:

- Cancel header của GR-05 có status approved.
- Header GR-05 gốc có `canceled = true`.
- GR-01..GR-04 và GR-06..GR-10 giữ trạng thái approved, không canceled.
- Tổng tồn vật lý còn 90.
- Tổng amount WAC còn 13.100.
- Average cost cuối là
  `145.5555555555555555555555555555556`.
- Warehouse history và site history phía sau GR-05 đã được batch-update.
- Lot history chỉ thêm movement cho LOT-05 vì mỗi phiếu dùng lot riêng.

Kết quả không phải lấy average hiện tại rồi trừ tùy ý. Planner chèn movement đảo
vào đúng vị trí của GR-05 và replay tất cả movement phía sau theo timeline.

## 11. Test bảo vệ

Các test chính:

- `DocumentHandlerFactoryV2Test`: factory chọn handler mới.
- `AbstractDocumentHandlerV2TransactionTest`: entrypoint transactional không final.
- `GRDocumentHandlerV2Test`: lot đã dùng, balance thay đổi, AP, quantity và query
  không phụ thuộc inv transaction/ref type/status.
- `GIDocumentHandlerV2Test`: hoàn đúng movement, một GI nhiều lot và GI-RET có AP.
- `GIDocumentHandlerV2LifecycleGuardTest`: chứng minh create và approved đều chạy
  lại hàng rào phụ thuộc trước khi tạo/tính/ghi dữ liệu.
- `CancellationDownstreamGuardTest`: chặn TRANSFER/ADJ phía sau, kiểm tra lại khi
  approve và bảo vệ hợp đồng SQL theo thứ tự ghi.
- `InventoryCancellationPlannerTransferQueryTest`: SOURCE/TARGET được định giá
  theo site của từng phía, không gom qua site nguồn của inv_transaction.
- `CancellationPlanWriterTest`: planner chạy trước write, save theo nhóm và chia
  batch 3.500.
- `CancellationHistoryCreateDateWriterTest`: timestamp mới tăng dần và rewrite batch.
- `CancellationTenReceiptsWacTest`: ví dụ 10 GR, hủy GR thứ 5 và WAC phía sau.
- `CancelDocumentV2BetaSmokeTest`: audit beta read-only khi bật biến môi trường.

Lần chạy gần nhất khi cập nhật tài liệu:

```text
.\gradlew.bat :service:test
193 tests, 0 failures, 0 errors, 12 skipped
BUILD SUCCESSFUL
```

Beta CID `8399534749773824` mới chỉ được audit read-only, chưa thực hiện approve
hủy thật. Kết quả audit tại thời điểm chạy trước:

- 937 GR header đang active.
- 4.934 GR lot.
- 3.347 lot đã được dùng.
- 3.133 lot có `available != quantity`.
- 1.329 lot đạt điều kiện lot-level.
- 19 GR header đạt điều kiện cho toàn bộ lot.
- Không có balance null hoặc âm.
- Có 12 lot `available > quantity`, cần xem như dữ liệu bất thường.

Số liệu beta có thể thay đổi theo thời gian; không dùng các con số này thay cho
validate trực tiếp trong transaction khi approve.

## 12. Checklist khi sửa tiếp

Trước khi thay đổi luồng này, cần giữ các nguyên tắc:

- Không gọi handler deprecated từ handler mới.
- Không đưa `BasicInfoResponse` trở lại luồng mới.
- Không save trước rồi chạy replay để sửa dữ liệu.
- Không thêm điều kiện inv transaction/ref type/status vào query lot đã dùng.
- Không thay đổi `lot_master.quantity` khi hủy GI.
- Luôn tính lại history phía sau khi chèn movement hủy vào giữa timeline.
- Không sắp chỉ bằng `create_date`; phải có `trans_date`, `create_date`, ID.
- Không dùng `setScale`, `double` hoặc tự làm tròn số nghiệp vụ.
- Mọi master/history phải nằm trong cùng transaction và được ghi theo batch.
- External integration chỉ chạy sau commit.
- Không mở rộng lock sang `sync_calculation` trong một thay đổi chỉ thuộc
  `cancel_document` nếu chưa thống nhất thiết kế chung.
- Chạy `:service:test` và `git diff --check` trước khi bàn giao.
