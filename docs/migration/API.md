# Migration API Guide

> Cập nhật 2026-10-15: các bảng làm việc của package migrate dùng hậu tố
> `_migrate`. Sáu bảng chuẩn vẫn là `item_site`, `item_site_history`,
> `item_warehouse`, `item_warehouse_history`, `lot_master`, `lot_history`.
> Flyway `V20261015_01__rename_inventory_work_tables_to_migrate.sql` đổi tên
> bảng `_v2` đã có và giữ dữ liệu; nếu cả hai tên cùng tồn tại thì chặn để đối soát.
> URL `/wac/merge-v2`, tên class/DTO và key JSON có V2 được giữ tương thích;
> các SQL chỉ dùng bảng `_migrate`. `targetTable` là nhãn cũ không chọn bảng;
> chỉ `useProd=true` mới chọn bảng gốc trong WAC, merge mặc định `check=true`.

Quy chuẩn package và tên Java method: [`NAMING_CONVENTION.md`](./NAMING_CONVENTION.md).

Tài liệu sử dụng các API migration được tách theo domain trong package
`com.xdp.inv.migrate.controller`.

## Tra soát GR PO chưa sang INV / sync lỗi

`POST /migrate-data/gr-po/sync-audit`

API lấy GR đã duyệt trong schema PO làm nguồn chuẩn, đối chiếu trực tiếp với `inv_header` và bản ghi
`log_sync_data` mới nhất. Mặc định API chỉ trả các phiếu có vấn đề:

- `NOT_IN_INV`: PO đã có phiếu nhưng INV chưa có `inv_header` (bao gồm trường hợp Kafka không đến).
- `SYNC_ERROR`: log xử lý mới nhất là `ERROR`/`FAILED`; response có `message_error`, `stack_trace` và
  thông tin lần chạy lỗi.
- `SYNCED`: đã có `inv_header` và log mới nhất không lỗi; chỉ hiển thị khi truyền state này.

```json
{
  "keyword": "GR_202608",
  "fromDate": "2026-08-01",
  "toDate": "2026-08-31",
  "states": ["NOT_IN_INV", "SYNC_ERROR"],
  "page": 0,
  "size": 50
}
```

`can_sync_again=true` nghĩa là chưa có đầu phiếu INV và có thể đưa mã phiếu vào API `/gr-po/sync`.
Nếu đã có đầu phiếu INV nhưng log lỗi, API trả `suggested_action=INSPECT_AND_RESYNC` để tránh sync trùng.

### Đồng bộ lại nhiều phiếu từ màn hình tra soát

`POST /migrate-data/gr-po/retry-batch`

```json
{
  "codes": ["GR-001", "GR-002", "GR-003"],
  "key": "vip.hieuboy"
}
```

Mỗi mã chạy trong transaction riêng. Nếu một phiếu lỗi, phiếu đó rollback riêng và các phiếu còn lại
vẫn tiếp tục. Response có `total`, `success`, `failed`, `skipped` và `details` đúng một kết quả cho mỗi
mã duy nhất được chọn. Lỗi có `messageError`, `stackTrace` và đồng thời được lưu vào `log_sync_data`.

## Quy ước chung

- Base path: `/migrate-data`
- Method: tất cả API hiện tại dùng `POST`.
- Header bắt buộc theo tenant:

```http
Content-Type: application/json
cid: <company_id>
uid: <user_id>
```

- Các API thay đổi dữ liệu yêu cầu `key`. Chỉ chấp nhận `hieuboy`,
  `vip.hieuboy`, `zimji`; có thể truyền trong JSON hoặc query string
  `?key=vip.hieuboy`. Danh sách được quản lý tập trung bởi `MigrationKeyPolicy`.
- Không chạy đồng thời các API sync, resync, rollback hoặc WAC trên cùng company.
- Luôn chạy chế độ kiểm tra trước nếu API hỗ trợ `check`.

---

## 1. GR-PO migration

### 1.1 Kiểm tra dữ liệu trước khi sync

```http
POST /migrate-data/gr-po/check
```

Kiểm tra phiếu GR bên Mua hàng trước khi chuyển sang Kho. API không ghi dữ liệu.

Kiểm tra một số phiếu:

```json
{
  "codes": [
    "GR_20260714_00002",
    "GR_20260721_00072"
  ],
  "showUsed": true,
  "ignoreCodes": []
}
```

Kiểm tra toàn bộ phiếu chưa sync:

```json
{
  "showUsed": false,
  "ignoreCodes": ["GR_IGNORE_01"]
}
```

`showUsed=true` trả thêm thông tin lot/giao dịch đang sử dụng đối với phiếu đã tồn tại trong Kho.

Trạng thái đã đồng bộ được xác định theo dữ liệu thật tại Kho:

```sql
inv_header.company_id = gr_header.company_id
AND inv_header.code = gr_header.code
```

`gr_header.is_synced` chỉ là marker phụ và không được dùng để loại phiếu khỏi tập sync. Điều kiện
quyết định là tồn tại `inv_header` cùng `company_id + code`: marker `true` nhưng thiếu phiếu INV vẫn
được đưa vào sync; đã có code trong INV thì bỏ qua để không tạo trùng. Trước khi sync, hệ thống còn
đối chiếu lại marker theo phiếu GR-PO hiệu lực để sửa cờ sai do app chết, callback lỗi hoặc rơi Kafka.

### 1.2 Sync GR-PO lần đầu

```http
POST /migrate-data/gr-po/sync
```

Chuyển các phiếu chưa sync từ Mua hàng sang Kho.

Sync một số phiếu:

```json
{
  "key": "vip.hieuboy",
  "codes": [
    "GR_20260714_00002",
    "GR_20260721_00072"
  ],
  "ignoreCodes": [],
  "async": false
}
```

Sync toàn bộ phiếu chưa sync:

```json
{
  "key": "vip.hieuboy",
  "ignoreCodes": [],
  "async": false
}
```

Chạy nền:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "async": true
}
```

API tạo/cập nhật `inv_header`, `inv_transaction`, kế toán, lot, warehouse, item/site, history, `ref_usage` và đồng bộ `PoReceivingBalance` sau commit.

Quy tắc an toàn và phạm vi:

- GR từ `scm-po-service` chỉ nhập tồn trực tiếp cấp kho: `location_id = null`,
  `location_type = warehouse`. Trường `location` dạng chuỗi bên PO không phải ID vị trí INV.
- Chỉ `gr_transaction.status = 1` được đồng bộ. Phiếu không có dòng hiệu lực bị từ chối.
- Nợ lấy từ tài khoản tồn kho của nhóm hàng; Có lấy từ `TransCoa.accountRefType = 2`.
  Thiếu `coaId`, `setOfBooksId`, một trong hai tài khoản, hoặc tài khoản không phải tài khoản lá
  đang hoạt động thì toàn batch bị rollback. Không fallback `156/331`.
- `inv_accounting` sinh đúng một dòng `DEBIT` và một dòng `CREDIT` cho mỗi transaction,
  cùng số tiền bằng `inv_transaction.total_amount`. Migration không gọi đẩy GL.
- Sync/resync/rollback thay đổi dữ liệu dùng Redis lock theo tenant và giữ khóa đến khi transaction
  commit/rollback. Unique index nguồn GR-PO là hàng rào idempotency cuối cùng ở DB.
- API chỉ kiểm tra schema, không chạy DDL trong transaction nghiệp vụ. Trước khi dùng cần chạy
  `db/manual/V20260829__secure_gr_po_migration.sql` bởi deployment/DBA.

Quy tắc giá:

```text
final_unit_cost nếu có, ngược lại unit_cost
unit cost × quantity = gr_transaction.total_amount
```

`total_amount_after_tax` không được sử dụng.

### 1.3 Kiểm tra và resync GR-PO đã chuyển sang Kho

```http
POST /migrate-data/gr-po/resync
```

Đối chiếu bằng:

```text
inv_transaction.ref_id = gr_transaction.id
inv_transaction.ref_header_code = gr_header.code
```

Dry-run một số phiếu:

```json
{
  "key": "vip.hieuboy",
  "check": true,
  "codes": [
    "GR_20260714_00002",
    "GR_20260721_00072"
  ]
}
```

Dry-run toàn bộ phiếu đã sync:

```json
{
  "key": "vip.hieuboy",
  "check": true
}
```

Ghi resync:

```json
{
  "key": "vip.hieuboy",
  "check": false,
  "codes": ["GR_20260714_00002"]
}
```

API kiểm tra quantity, giá, tổng dòng, tổng đầu phiếu và mô phỏng toàn bộ lịch sử lot. Nếu lượng mới làm âm tồn tại bất kỳ thời điểm nào, resync bị chặn. Khi ghi thật, hệ thống replay `lot_history`, `item_warehouse_history`, `item_site_history` và cập nhật toàn bộ master tương ứng.

Không tự động xử lý các thay đổi cấu trúc:

- Thêm hoặc xóa `gr_transaction` sau khi đã sync.
- Đổi item, site hoặc warehouse.

Các trường hợp này dùng `/gr-po/adjust` sau khi PO đã lưu thay đổi thành công.

Chi tiết: [`GR_PO_RESYNC.md`](./GR_PO_RESYNC.md).

### 1.4 Điều chỉnh GR-PO đã đồng bộ

```http
POST /migrate-data/gr-po/adjust
```

```json
{
  "key": "vip.hieuboy",
  "code": "GR_20260714_00002",
  "items": [
    {
      "transactionId": 677103431001345,
      "sourceTransactionId": 677103431001300,
      "newQuantity": 12,
      "newUnitCost": 25000,
      "delete": false
    }
  ]
}
```

PO là nguồn sự thật và bắt buộc phải được sửa trước. API này không bao giờ cập nhật ngược
`gr_header`/`gr_transaction`. Payload chỉ là bản xác nhận thay đổi và phải mô tả đúng toàn bộ tập row
đang chênh giữa PO và INV:

- Sửa dòng: truyền `transactionId`, `sourceTransactionId`, đủ `newQuantity/newUnitCost`; các giá trị phải khớp PO.
- Thêm dòng: truyền `sourceTransactionId` của row PO mới, không truyền `transactionId`.
- Xóa dòng: PO phải xóa hoặc đưa row về không hiệu lực trước; truyền `transactionId` cũ và `delete=true`.
- Thay item/site/warehouse/unit được xử lý như xóa dòng INV cũ và tạo dòng INV mới nhưng vẫn giữ quan hệ `ref_id` với row PO.
- Nếu toàn bộ PO và INV đang giống nhau, API từ chối điều chỉnh và yêu cầu sửa/duyệt PO trước;
  không trả thành công giả cho một request không có chênh lệch.

Hệ thống đối chiếu số row, từng `ref_id`, quantity, unit cost, `quantity * cost`, tổng đầu phiếu và
cấu hình tài khoản. Nếu hợp lệ, hệ thống hoàn tác lần duyệt cũ, reconcile `inv_transaction` cùng đúng
một cặp DEBIT/CREDIT về phiếu `status=5`. Người dùng phê duyệt lại để sinh lot/history/tồn mới.
API không gọi GL và không ghi `ref_usage` lúc nháp; `ref_usage` được sinh lại khi phê duyệt.

Điều chỉnh/resync/rollback bị chặn khi:

- Dòng đã mất hoặc trùng cặp DEBIT/CREDIT, thiếu account/COA/SOB hay số tiền hai vế không khớp `inv_transaction.total_amount`.
- PO không còn dòng hiệu lực hoặc tổng `gr_header` không bằng tổng row hiệu lực.
- Chính lot đã được GI, ADJ hoặc TRANSFER sử dụng.
- Cùng item/site đã có bất kỳ movement phía sau: GR/GI, ADJ tăng/giảm hoặc một vế TRANSFER,
  kể cả dùng lot/kho khác; thay GR khi đó sẽ đổi timeline tồn, WAC, giá vốn và hạch toán chứng từ sau.
- Số lượng mới làm âm timeline lot hoặc kho.

### 1.5 Rollback GR-PO migration

```http
POST /migrate-data/gr-po/rollback
```

Kiểm tra khả năng rollback:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "check": true,
  "keepDocument": true
}
```

Rollback thật:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "check": false,
  "keepDocument": false
}
```

Rollback bị chặn nếu lot của phiếu đã được chứng từ khác sử dụng hoặc cùng item/site đã có
bất kỳ movement phía sau. Lỗi trả kèm mã/loại/ngày, thao tác tăng/giảm, item, site, kho,
vị trí và số lượng của chứng từ gây phụ thuộc.

Hai chế độ rollback:

- `keepDocument=false` (mặc định, tương thích hành vi cũ): xóa `inv_accounting`,
  `lot_transaction`, `inv_transaction`, `inv_header`; đồng thời xóa history/lot không còn sử dụng,
  replay các bảng tồn và đặt `gr_header.is_synced=false`.
- `keepDocument=true`: giữ `inv_header`, `inv_transaction`, `inv_accounting`; xóa
  `lot_transaction`, history và lot không còn sử dụng, đặt `inv_transaction.lot_id=null`,
  đưa `inv_header.status=5`; xóa `ref_usage` của lần duyệt cũ và đặt PO `gr_header.is_synced=false`.
  `sync` không tạo trùng vì luôn loại mọi mã đã có `inv_header`; sau khi phiếu được phê duyệt lại,
  bước đối chiếu cờ nhận `status=1` và đặt lại `is_synced=true`.

Sau chế độ giữ phiếu, FE mở phiếu INV và phê duyệt lại theo luồng GR thông thường.
`GRCalculationHandler` sinh lot mới theo từng dòng, tạo lại lot/history/tồn và cập nhật lot mới vào
`inv_transaction.lot_id`. Không gọi lại `/gr-po/sync` vì API sync sẽ nhận diện phiếu INV đang tồn tại.

---

## 2. GR inventory maintenance

### 2.1 Quét chứng từ đang sử dụng lot

```http
POST /migrate-data/gr/scan-used-lots
```

Theo lot:

```json
{
  "lotCode": "LOT-TPS10045-03032026-00001"
}
```

Theo item hoặc phiếu nguồn:

```json
{
  "itemCode": "TPS10045",
  "headerCode": "GR_20260714_00002"
}
```

API chỉ đọc và trả các phiếu GI/TRANSFER/ADJ đang tham chiếu lot.

### 2.2 Điều chỉnh phiếu GR

```http
POST /migrate-data/gr/adjust
```

Điều chỉnh quantity/giá:

```json
{
  "key": "vip.hieuboy",
  "code": "GR_20260714_00002",
  "items": [
    {
      "transactionId": 666451480816909,
      "newQuantity": 12.5,
      "newUnitCost": 9500000,
      "delete": false
    }
  ]
}
```

Xóa dòng:

```json
{
  "key": "vip.hieuboy",
  "code": "GR_20260714_00002",
  "items": [
    {
      "transactionId": 666451480816909,
      "delete": true
    }
  ]
}
```

Có thể xác định dòng bằng `itemId + warehouseId` khi không có `transactionId`, nhưng nên truyền
`transactionId` để không mơ hồ khi có nhiều dòng cùng hàng hóa/kho. API này chỉ dùng cho GR nội bộ,
không đọc và không cập nhật PO. Nếu phiếu là GR-PO, facade chuyển sang adapter GR-PO; gọi trực tiếp
nhầm luồng nội bộ cũng bị chặn trước mọi thao tác ghi.

Adjust/rollback GR nội bộ bị chặn nếu cùng item/site đã có bất kỳ movement phía sau hoặc cặp
`inv_accounting` không còn đúng một DEBIT, một CREDIT và khớp `inv_transaction.total_amount`.
Thông báo trả mã/loại/ngày phiếu phía sau, item/site/kho/vị trí, command và số lượng.

### 2.3 Rollback phiếu GR trong Kho

```http
POST /migrate-data/gr/rollback
```

Kiểm tra:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "keepDocument": true,
  "check": true
}
```

Rollback và giữ đầu phiếu ở trạng thái nháp:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "keepDocument": true,
  "check": false
}
```

Đặt `keepDocument=false` để xóa dữ liệu phiếu nếu nghiệp vụ cho phép.

---

## 3. WAC migration

DTO chung cho nhóm WAC:

```json
{
  "key": "vip.hieuboy",
  "siteIds": [656148975712000],
  "itemIds": [661607243031041],
  "targets": [
    {
      "itemId": 661607243031041,
      "siteId": 656148975712000
    }
  ],
  "check": true,
  "useProd": false,
  "targetTable": "migrate",
  "rebuildFromHeader": false,
  "differenceTolerance": 0.000001,
  "maxDifferenceDetails": 100
}
```

Nếu có `targets`, hệ thống ưu tiên các cặp item/site chính xác và bỏ qua `itemIds/siteIds`.

Tóm tắt các hàm của `WacMigrationService`:

| Hàm | API chính | Phạm vi |
|---|---|---|
| `calculateGrAverageCost` | `/gr/calculate-avg-cost` | Đọc giá GR, dựng các cặp vật lý được chọn và tính WAC item/site |
| `recalculateHistory` | `/wac/recalculate-history` | Replay riêng item-site history và WAC |
| `checkWacDifferences` | `/wac/check-differences` | Đối chiếu read-only master/history và diễn biến WAC |
| `recalculateGr` | `/gr/recalculate-wac` | Alias tương thích cho `recalculateHistory` |
| `recalculateGiCost` | `/gi/recalculate-cost` | Chỉ ghi giá GI vào bảng nguồn khi `useProd=true` và `check=false` |
| `recalculateAll` | `/wac/recalculate-all` | Dựng/replay các cặp được chọn, tính WAC và tùy chọn đồng bộ GI production |

### 3.1 Tính giá nhập trung bình GR

```http
POST /migrate-data/gr/calculate-avg-cost
```

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "rebuildFromHeader": true,
  "rebuildPairs": ["ITEM_SITE", "ITEM_WAREHOUSE", "LOT"],
  "months": ["2026-07", "2026-08"],
  "siteIds": [656148975712000],
  "itemIds": [661607243031041],
  "check": false
}
```

API tính giá GR/hủy GR, sau đó dựng và replay các cặp V2 được chọn. ID master/history
ưu tiên giữ nguyên từ production; chạy lại dùng upsert nên không nhân đôi dữ liệu. Không truyền
`rebuildPairs` nghĩa là chạy đủ `ITEM_SITE`, `ITEM_WAREHOUSE`, `LOT`.

Truyền `check=true` để chỉ kiểm tra, không ghi dữ liệu. Mặc định luôn vào V2; chỉ
`useProd=true` mới cho phép chọn production.

### 3.2 Tính lại WAC history

```http
POST /migrate-data/wac/recalculate-history
```

Alias cũ:

```http
POST /migrate-data/gr/recalculate-wac
```

Rebuild toàn bộ V2:

`rebuildFromHeader=true` dùng ngày và movement từ đầu phiếu. Đặt `false` để giữ
movement hiện có và replay theo `trans_date/create_date` của từng dòng history.

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "targetTable": "migrate",
  "check": false,
  "rebuildFromHeader": true
}
```

Dry-run production:

```json
{
  "key": "vip.hieuboy",
  "useProd": true,
  "check": true,
  "rebuildFromHeader": false
}
```

API chỉ ghi `item_site` và `item_site_history` của bảng mục tiêu; không cập nhật giá giao dịch GI.

### 3.3 Kiểm tra chênh lệch WAC

```http
POST /migrate-data/wac/check-differences
```

Kiểm tra toàn bộ production:

```json
{
  "key": "vip.hieuboy",
  "useProd": true,
  "differenceTolerance": 0.000001,
  "maxDifferenceDetails": 100
}
```

Kiểm tra toàn bộ V2:

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "targetTable": "migrate",
  "differenceTolerance": 0.000001,
  "maxDifferenceDetails": 100
}
```

API luôn read-only và tự ép `check=true`.

### 3.4 Đồng bộ giá xuất GI

```http
POST /migrate-data/gi/recalculate-cost
```

Dry-run từ V2:

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "targetTable": "migrate",
  "check": true
}
```

Ghi theo bảng production:

```json
{
  "key": "vip.hieuboy",
  "useProd": true,
  "check": false
}
```

API cập nhật giá xuất trên `lot_transaction`, `inv_transaction`, `inv_accounting` và tổng `inv_header` GI.
Nếu `useProd` thiếu hoặc khác `true`, bước này luôn bị ép thành read-only kể cả khi gửi `check=false`.

### 3.5 Chạy WAC tất cả các bước

```http
POST /migrate-data/wac/recalculate-all
```

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "targetTable": "migrate",
  "rebuildFromHeader": true,
  "rebuildPairs": ["ITEM_SITE", "ITEM_WAREHOUSE", "LOT"],
  "check": false
}
```

`rebuildPairs` hỗ trợ:

- `ITEM_SITE`: dựng `item_site_migrate`, `item_site_history_migrate`, replay tồn cấp site và WAC.
- `ITEM_WAREHOUSE`: dựng `item_warehouse_migrate`, `item_warehouse_history_migrate`, replay tồn theo kho/vị trí.
- `LOT`: dựng `lot_master_migrate`, `lot_history_migrate`, replay tồn theo từng lô.

Không truyền `rebuildPairs` nghĩa là chạy cả ba cặp. Có thể chỉ chạy một số cặp, ví dụ:

```json
{
  "key": "vip.hieuboy",
  "targetTable": "migrate",
  "rebuildFromHeader": true,
  "rebuildPairs": ["ITEM_WAREHOUSE", "LOT"],
  "targets": [
    {"itemId": 1753518093597300, "siteId": 663087947882240}
  ],
  "check": false
}
```

Nguồn movement được chọn theo nghiệp vụ: GR lấy tổng lượng từ `inv_transaction` và phân bổ lô
khởi tạo từ `lot_master`; GI và ADJ lấy phân bổ từng lô từ `lot_transaction`. Transfer không dùng
`inv_transaction`, mà ghép SOURCE/TARGET bằng cùng `ref_code` và xác định chiều bằng `ref_type`.
Các movement khác như reserve, split, merge, close được giữ từ history nguồn. ID master và history
migrate ưu tiên giữ nguyên ID nguồn để đối chiếu trực tiếp production/migrate. Chỉ sinh Snowflake mới nếu
ID nguồn bị thiếu hoặc xung đột với dữ liệu công ty khác; khóa cha được remap theo ID thực tế.

Mặc định API luôn sử dụng migrate. `targetTable="prod"` không thể bật production; chỉ
`useProd=true` mới cho phép ghi vào bảng production.

Ma trận movement được replay:

| Luồng | Command | Ảnh hưởng |
|---|---|---|
| Nhập GR | `INCREASE` | Tăng site, kho, lô và cộng giá trị nhập vào WAC |
| Hủy nhập GR | `DECREASE` | Giảm đúng lượng/giá trị của phiếu gốc |
| Xuất GI | `DECREASE` | Giảm kho/lô, dùng WAC tại đúng thời điểm xuất |
| Hủy xuất GI | `INCREASE` | Hoàn lại lượng và giá trị vốn của phiếu xuất gốc |
| Điều chỉnh tăng | `INCREASE` | Tăng lượng; giá trị lấy từ giao dịch điều chỉnh |
| Điều chỉnh giảm | `DECREASE` | Giảm lượng; trừ giá trị giao dịch điều chỉnh |
| Chỉ điều chỉnh đơn giá | Theo loại ADJ, `quantity=0` | Không đổi tồn, chỉ thay đổi giá trị và WAC |
| Điều chuyển nguồn | `DECREASE` | Giảm đúng lot/kho/site nguồn |
| Điều chuyển đích | `INCREASE` | Tăng đúng lot/kho/site đích với giá chuyển |

Mỗi nhóm điều chuyển phải có đủ nguồn giảm và đích tăng, đồng thời tổng lượng phải cân bằng.
Nếu thiếu một vế hoặc lệch lượng, API báo lỗi và rollback toàn bộ.

Với transfer đã duyệt, mọi TARGET bắt buộc có `lot_id > 0`. TARGET ban đầu có `lot_id=0` phải
được luồng phê duyệt tạo lot mới và cập nhật ngược ID trước khi migration chạy. Mỗi `ref_code`
được kiểm tra độc lập, hỗ trợ một cặp có nhiều lot SOURCE và nhiều lot TARGET.

Với GI/ADJ có một giao dịch phân bổ qua nhiều lot, từng `lot_transaction.lot_id` được replay riêng.
Với GR có nhiều lot, tổng `lot_master.quantity` phải bằng `inv_transaction.quantity`; nếu số lượng
GR đã đổi nhưng chưa có phân bổ mới cho từng lot, API báo lỗi thay vì tự chia phần chênh lệch.

API sẽ rollback toàn bộ nếu có history mồ côi, command không hợp lệ, một movement không map
được sang history, map trùng không xác định được, hoặc tồn bị âm tại bất kỳ mốc thời gian nào.
Sau khi dựng xong nên gọi lại cùng payload với `"check": true` để đối chiếu master với dòng
history cuối và kiểm tra âm tồn mà không ghi dữ liệu.

Có thể đồng bộ lại theo một hoặc nhiều tháng của `inv_header.trans_date`:

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "rebuildPairs": ["ITEM_SITE", "ITEM_WAREHOUSE", "LOT"],
  "months": ["2026-07", "2026-08"],
  "check": false
}
```

History thuộc các tháng được chọn sẽ được thay thế/upsert theo cùng ID nguồn, sau đó toàn bộ
timeline migrate hiện có được replay lại để giữ đúng số dư đầu kỳ và diễn biến các tháng sau. Có thể
chạy lại cùng payload nhiều lần mà không sinh thêm bản ghi trùng.

Audit history được chuẩn hóa: `create_date=inv_header.trans_date`, `create_by` ưu tiên người tạo
đầu phiếu, `update_by` lấy từ header `uid` của request và `modified_date=NOW()`.

Trước khi đọc/ghi, API tự tạo bảng *_migrate còn thiếu bằng cấu trúc bảng nguồn với `INCLUDING ALL`.
Các DDL tương đương được thực thi tự động là:

```sql
CREATE TABLE scm_inv_service.item_site_migrate
  (LIKE scm_inv_service.item_site INCLUDING ALL);
CREATE TABLE scm_inv_service.item_site_history_migrate
  (LIKE scm_inv_service.item_site_history INCLUDING ALL);
CREATE TABLE scm_inv_service.item_warehouse_migrate
  (LIKE scm_inv_service.item_warehouse INCLUDING ALL);
CREATE TABLE scm_inv_service.item_warehouse_history_migrate
  (LIKE scm_inv_service.item_warehouse_history INCLUDING ALL);
CREATE TABLE scm_inv_service.lot_master_migrate
  (LIKE scm_inv_service.lot_master INCLUDING ALL);
CREATE TABLE scm_inv_service.lot_history_migrate
  (LIKE scm_inv_service.lot_history INCLUDING ALL);
```

### 3.6 Merge snapshot migrate sang bảng gốc

```http
POST /migrate-data/wac/merge-v2
```

Luôn chạy kiểm tra trước (đây cũng là mặc định):

```json
{
  "key": "vip.hieuboy",
  "pairs": ["ITEM_SITE", "ITEM_WAREHOUSE", "LOT"],
  "check": true,
  "allowEmptySource": false
}
```

Sau khi kiểm tra số lượng `toInsert`, `toUpdate`, `toDelete` và `negativeV2Rows`, đổi
`check=false` để ghi. Với mỗi cặp, API upsert toàn bộ cột theo ID V2, xóa history rồi master
của cùng `company_id` nếu ID không còn trong V2, và đối chiếu lại toàn bộ giá trị V1/V2.
Tất cả cặp chạy trong một transaction và dùng khóa theo company; bất kỳ lỗi nào đều rollback.
API từ chối ghi nếu V2 có tồn âm, history mồ côi, xung đột ID với company khác hoặc cấu trúc
cột V1/V2 không giống nhau.

Nếu cả master/history V2 của một cặp đều rỗng nhưng V1 còn dữ liệu, `check=false` bị chặn để
tránh xóa trắng ngoài ý muốn. Chỉ đặt `allowEmptySource=true` khi việc xóa toàn bộ cặp của company
là chủ đích.

ID V2 ưu tiên kế thừa ID nguồn. History dựng mới từ header có thể nhận Snowflake ID mới; khi
merge, snapshot migrate là nguồn chuẩn nên ID mới được thêm vào bảng gốc và ID cũ không còn trong V2
được xóa.

---

## 4. GI maintenance

### 4.1 Rollback history GI

```http
POST /migrate-data/gi/rollback
```

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001",
  "keepDocument": true,
  "check": true
}
```

Nên gọi `check=true` trước để nhận danh sách `affectedWarehouseIds`, `affectedItemSiteIds`,
`affectedLotIds`, `affectedGrCodes`, các bảng được giữ và dữ liệu sẽ xóa. Gọi lại với
`check=false`; cả hai chế độ đều xóa history kho, allocation thực thi cũ, `ref_usage`,
hoàn tồn và replay WAC:

- `keepDocument=true` (mặc định): giữ `inv_header`, `inv_transaction`, `lot_transaction`,
  `inv_accounting`; đưa trạng thái về `5/1/5/5` để sinh/phê duyệt lại.
- `keepDocument=false`: xóa hẳn theo thứ tự FK `inv_accounting → lot_transaction →
  inv_transaction → inv_header` sau khi đã qua toàn bộ dependency validation.
- Migration này không can thiệp GL.

Rollback và điều chỉnh GI đã duyệt dùng nguyên tắc **phần đuôi timeline**: chỉ được thực hiện
khi không có bất kỳ chứng từ nào phát sinh sau chạm cùng `item_site`, kho/vị trí hoặc lô.
Việc rollback GI làm tăng lại tồn có thể không gây âm số lượng, nhưng vẫn thay đổi WAC và nguồn
giá vốn của các chứng từ phía sau; do đó không dùng điều kiện “tồn cuối vẫn dương” để cho qua.

| Phát sinh sau GI | Kết quả |
|---|---|
| Không có movement, lot reference hoặc allocation phía sau | Cho rollback/adjust |
| `ADJ-IN` hoặc `ADJ-OUT` chạm cùng site/kho/vị trí/lô | Chặn; xử lý ADJ phía sau trước |
| `TRANSFER` dùng cùng lô hoặc cùng bucket kho/vị trí | Chặn; rollback TRANSFER trước |
| `GR`, `GI` hoặc giao dịch kho khác chạm cùng dữ liệu | Chặn; xử lý theo thứ tự mới nhất trước |
| Phiếu chưa duyệt đã chọn lô | Chặn theo `lot_transaction` |
| Phiếu khác tham chiếu GI qua `ref_code`/`ref_header_code` | Chặn đến khi xử lý chứng từ tham chiếu |
| Allocation `HOLD`/`CONFIRMED` còn lượng giữ | Chặn đến khi release giữ chỗ |
| `GI-RET` có AP invoice/credit note trên giao dịch GR gốc | Chặn; xử lý chứng từ AP trước |

Thông báo lỗi trả mã phiếu phụ thuộc, loại giao dịch, trạng thái, history/lot transaction/allocation,
item, site, kho, vị trí và lô để xác định chính xác dữ liệu cần xử lý trước. Các API ghi GI dùng
Redis lock chung theo header, item-site, item-warehouse và lot; sau khi lấy khóa, rollback đọc lại
trạng thái header để tránh dùng snapshot cũ.

### 4.2 Sinh lại dữ liệu GI nháp

```http
POST /migrate-data/gi/regenerate
```

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001"
}
```

Dùng cho phiếu nháp `status=5`; sinh lại phân bổ lot và bút toán kế toán.
API chặn nếu vẫn còn history của lần duyệt trước hoặc allocation `HOLD/CONFIRMED`; phải rollback
và release dữ liệu cũ hoàn toàn trước khi regenerate.

- LOT/MANUAL giữ danh sách lô đích danh của chứng từ nháp để sinh lại đúng lô.
- FIFO/FEFO/LIFO và các phương pháp tự động bỏ phân bổ cũ, tìm lại
  `lot_master` theo thứ tự giá và có thể sinh nhiều `lot_transaction`.
- Luồng dùng chính `GITransactionHandler` như khi lưu phiếu: kiểm tra item, unit quy đổi,
  site/kho/vị trí, tồn lô, giá xuất và cặp tài khoản. Xóa lot/accounting cũ
  trước khi ghi kết quả mới; có validation error thì rollback toàn bộ và không báo thành công.

### 4.3 Xóa phiếu GI

```http
POST /migrate-data/gi/delete
```

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001"
}
```

Chỉ cho phép các trạng thái `2, 3, 4, 5`; không xóa phiếu đã duyệt `status=1`. Nếu phiếu đang chờ duyệt, hệ thống hoàn lại allocated.
Nếu phiếu mang trạng thái nháp/chờ nhưng vẫn còn history tồn kho đã duyệt, API fail-closed và yêu
cầu rollback history trước, không xóa chứng từ để tránh tạo history mồ côi.

### 4.4 Điều chỉnh GI

```http
POST /migrate-data/gi/adjust
```

Điều chỉnh quantity/giá/lot:

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001",
  "items": [
    {
      "transactionId": 670041256064016,
      "newQuantity": 5,
      "newUnitCost": 125000,
      "newLotId": 661607525347882,
      "delete": false
    }
  ]
}
```

Xóa một dòng:

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001",
  "items": [
    {
      "transactionId": 670041256064016,
      "delete": true
    }
  ]
}
```

`transactionId` là bắt buộc và không được xuất hiện trùng trong một request. `newQuantity` và
`newUnitCost` dùng `BigDecimal`; số lượng phải lớn hơn `0`, muốn bỏ dòng phải truyền
`delete=true`. Phiếu phải còn ít nhất một giao dịch sau điều chỉnh.

Với phiếu đã duyệt (`status=1`), API không sửa trực tiếp history/lô bằng một bộ công thức riêng.
Trong cùng một DB transaction, API thực hiện tuần tự:

1. Chặn nếu có movement, lot reference hoặc allocation của chứng từ khác phát sinh phía sau.
2. Rollback vật lý GI về nháp, hoàn tồn và allocation của lần duyệt cũ.
3. Áp dụng input điều chỉnh theo `transactionId`.
4. Dùng `GITransactionHandler` để sinh lại toàn bộ `lot_transaction` và `inv_accounting`.
5. Dùng calculation/approval GI chuẩn để cập nhật lot, warehouse, item-site và histories.
6. Đưa phiếu lại trạng thái duyệt; migration không gọi đồng bộ GL.

Quy tắc phân bổ và giá:

| Pricing method | Lô | Giá xuất |
|---|---|---|
| `NO_COST` | Tự phân bổ đủ số lượng | `0` |
| `STANDARD_COST` | Tự phân bổ đủ số lượng | Giá chuẩn cấu hình trên item/item-site; thiếu giá thì chặn |
| `MOVING_AVERAGE`, `AVERAGE_PERIOD` | Tự phân bổ đủ số lượng | `item_site.average_cost` tại thời điểm tái duyệt |
| `FIFO`, `LIFO`, `FEFO` | Tự tìm và có thể sinh nhiều dòng lô | Giá của từng lớp lô |
| `LOT` | Chỉ đúng một lô đích danh | Giá gốc của lô |
| `MANUAL_SPECIFIC_COST` | Chỉ đúng một lô đích danh | Cho nhập `newUnitCost`; bỏ trống giữ giá xuất cũ |

Nhóm tự động hỗ trợ cả tăng và giảm số lượng: phân bổ cũ bị bỏ và engine tìm lại lô từ đầu,
có thể sinh 1, 5, 20 hoặc nhiều `lot_transaction` miễn tổng lượng lô bằng đúng lượng giao dịch.
LOT/MANUAL không tự tìm lô khác; nếu lô đích danh không đủ tồn thì toàn bộ điều chỉnh bị rollback.
`newUnitCost` chỉ hợp lệ với `MANUAL_SPECIFIC_COST`; truyền giá cho phương pháp khác bị chặn.

Tiền được tính từ dưới lên: tổng từng `lot_transaction` → `inv_transaction.total_amount` và
`unit_cost = total_amount / quantity` → tổng các transaction thành `inv_header.total_amount`;
`inv_accounting.amount` được sinh lại từ cùng giá trị giao dịch để chuẩn bị cho chức năng GL.

Phiếu nháp `status=5` dùng cùng canonical save pipeline nhưng không rollback và không tái duyệt;
vì vậy cũng sửa/xóa được giao dịch từng phân bổ qua nhiều lô. Phiếu chờ duyệt `status=2` giữ
cơ chế điều chỉnh reservation: chênh lệch lượng được đối chiếu với `allocated_gi/available`
trước khi cập nhật, không được làm tồn khả dụng âm.

### 4.5 Rollback TRANSFER V2 đã phê duyệt

```http
POST /migrate-data/transfer/rollback
cid: 137
uid: <user-id>
Content-Type: application/json
```

Luôn chạy dry-run trước:

```json
{
  "key": "vip.hieuboy",
  "codes": ["TRF-2026-0001"],
  "keepDocument": true,
  "check": true
}
```

- `keepDocument=true`: xóa ba bảng history, hoàn nguyên các master, giữ
  `inv_header`, `inv_transaction`, `inv_accounting`, `lot_transaction`; header
  về `status=5`, transaction về `1`, accounting/lot transaction về `5`, riêng
  `lot_transaction` vế `target` về `lot_id=0` để lần duyệt sau dựng lại lô đích.
- `keepDocument=false`: ngoài history còn xóa chứng từ theo thứ tự
  `inv_accounting → lot_transaction → inv_transaction → inv_header`.
- Lô nguồn hiện đang `status=0` vẫn được tìm bằng `lot_history.lot_id` và được
  hoàn lại `quantity`, `available`, `unit_cost`, `total_amount`, trạng thái.
- Master đích có trước được trả đúng snapshot `old_data`; master do chính phiếu
  tạo mới được xóa.
- Nếu có movement không thuộc batch rollback phát sinh sau history đầu tiên của
  batch trên bất kỳ item-site, item-warehouse hoặc lot nào, API dừng toàn bộ.
  Muốn rollback nhiều phiếu liên tiếp phải truyền cả chuỗi phiếu tạo thành phần
  đuôi liên tục của lịch sử.
- Chặn cả GI/SO đang `HOLD`/`CONFIRMED` trên kho nguồn hoặc đích dù chưa xuất và
  chưa sinh history. Thông báo trả allocation ID, loại, header/transaction ID,
  số lượng giữ/đã dùng/còn lại và thông tin kho-vị trí.
- Chặn cả phiếu nháp/chờ đã có `lot_transaction` trỏ vào lô nguồn/đích dù chưa
  giữ kho hoặc chưa duyệt, tránh xóa lô đích rồi để tham chiếu mồ côi.
- Trước khi ghi, master hiện tại phải khớp tuyệt đối history cuối của TRANSFER.
  Nếu writer legacy/direct SQL đã đổi item-site, item-warehouse hoặc lot mà
  không ghi history, API vẫn phát hiện và dừng.
- Migration TRANSFER chỉ xử lý chứng từ và tồn kho; không publish, hủy, cập nhật
  metadata hoặc can thiệp GL. GL do luồng chuyên trách khác xử lý.

Sau khi dry-run hợp lệ, đổi `check=false`. Không dùng endpoint này cho `TRANSFER`
legacy hoặc phiếu chưa duyệt.

Ma trận quyết định an toàn:

| Phát sinh sau TRANSFER | Kết quả rollback |
|---|---|
| Nguồn có GR hoặc ADJ-IN | Chặn vì snapshot nguồn và WAC đã đổi |
| Đích đã GI, TRANSFER tiếp hoặc ADJ-OUT | Chặn tuyệt đối; trả chi tiết phiếu đã tiêu thụ |
| Đích có GR/ADJ-IN hoặc ADJ-OUT | Chặn vì chuỗi WAC/history đã đổi, dù tồn hiện tại vẫn đủ |
| GI/SO mới chỉ giữ chỗ | Chặn cho đến khi allocation được release/cancel |
| Phiếu nháp/chờ đã chọn lô nguồn/đích | Chặn đến khi xóa/đổi dòng tham chiếu lô |
| Writer sửa master không có history | Chặn do master lệch snapshot history cuối |
| Không có bất kỳ phát sinh nào | Cho phép rollback theo mode đã chọn |

### 4.6 Đồng bộ lại TRANSFER V2 nháp/chờ duyệt

```http
POST /migrate-data/transfer/sync
cid: 137
uid: <user-id>
Content-Type: application/json
```

Luôn dry-run trước:

```json
{
  "key": "vip.hieuboy",
  "codes": ["TRF-2026-0001"],
  "check": true
}
```

Nếu kết quả hợp lệ, gọi lại với `check=false`. API chỉ nhận phiếu
`transaction=TRANSFER`, chưa canceled và có `status=5` hoặc `status=2`; trạng
thái khác bị chặn. Đây là engine JDBC riêng của package migration, không gọi
`TransferV2CalculationHandler` hoặc `InvHeaderService.finishRequest`.

Trình tự xử lý:

1. Lấy Redis lock chung của header, item-site, item-warehouse và lot nguồn; đọc
   lại trạng thái sau lock và khóa các master DB bằng `FOR UPDATE`.
2. Chặn nếu phiếu còn history cũ, thiếu transaction, cặp SOURCE/TARGET không cân,
   tổng lượng lot khác lượng giao dịch, trộn cấp kho/vị trí, điều chuyển chính nó,
   target đã có lot hoặc lot nguồn không đủ tồn/đổi giá. Tồn khả dụng của từng
   lot còn được trừ lượng đang bị các chứng từ trạng thái `2/5` khác giữ; tổng
   lượng của nhiều dòng trong chính batch sync cũng được cộng trước khi so tồn.
3. Kiểm tra chính sách hạch toán: cùng nhà máy không có Nợ/Có; khác nhà máy bắt
   buộc đúng một cặp DEBIT/CREDIT, đủ COA/SOB, mã tài khoản khớp transaction và
   cả hai tài khoản phải là tài khoản cấp lá đang hoạt động từ MD.
4. Với mỗi cặp, giảm lot nguồn và tạo một lot đích mới; mã lot migration có dạng
   `MTR-<headerId>-<targetLotTransactionId>`. Cập nhật lại `lot_id`, giá lớp lot
   và trạng thái của cả hai dòng lot transaction.
5. Giảm/tăng đúng bucket `item_warehouse` cấp kho hoặc vị trí và sinh hai history.
6. Gom các cặp theo `inv_transaction`: nguồn chỉ giảm lượng, không tính lại giá;
   đích khác pricing bucket tính WAC từ tổng giá trị các lớp lot. Cùng pricing
   bucket trừ rồi cộng lại nên lượng và giá cuối không đổi nhưng vẫn có đủ trace.
7. Tính tiền từ lớp lot lên `inv_transaction`, `inv_accounting` và `inv_header`,
   chuyển chứng từ về `status=1`, rồi đối soát lại số dòng history, cặp lot,
   tổng tiền Nợ/Có và tồn âm. Bất kỳ sai lệch nào rollback toàn transaction.

Response dry-run trả `headerIds`, `transactionIds`, `pairCount`, danh sách lot
đích dự kiến, số history từng bảng và tổng tiền từng header. Migration không
publish GL; lifecycle GL được xử lý ở phase tích hợp riêng.

---

## 5. Quy trình khuyến nghị

### GR-PO lần đầu

```text
/gr-po/check → /gr-po/sync → /gr-po/check
```

### GR-PO đã sửa dữ liệu nguồn

```text
/gr-po/resync check=true
→ xử lý structuralErrors nếu có
→ /gr-po/resync check=false
→ /gr-po/resync check=true
→ /wac/check-differences nếu cần đối soát toàn cục
```

### Thử nghiệm WAC V2

```text
/wac/recalculate-history (useProd=false, rebuildFromHeader=true)
→ /wac/check-differences (useProd=false)
```

### Production WAC

```text
backup/đối soát
→ /wac/check-differences (useProd=true)
→ /wac/recalculate-history (useProd=true, check=true)
→ duyệt kết quả
→ chạy check=false trong khung bảo trì
→ /wac/check-differences lần cuối
```

## Migrate dữ liệu Item/lô/HSD

Đã có API `POST /migrate-data/item-expiry/sync` trong package migrate, mặc định
`check=true`, chạy theo batch/checkpoint. Hướng dẫn đầy đủ, payload và demo nằm
trong [ITEM_EXPIRY_MIGRATION.md](./ITEM_EXPIRY_MIGRATION.md). Không chạy SQL backfill
thủ công; DDL và đổi tên bảng `_v2` → `_migrate` vẫn giữ tại Flyway SQL.

Schema HSD: `POST /migrate-data/item-expiry/schema`, mặc định chỉ check.
Có thể bổ sung schema thiếu theo allowlist; `/sync` kiểm tra schema trước dữ liệu.
Payload, khóa/rollback và demo các bảng: [ITEM_EXPIRY_MIGRATION.md](./ITEM_EXPIRY_MIGRATION.md).
