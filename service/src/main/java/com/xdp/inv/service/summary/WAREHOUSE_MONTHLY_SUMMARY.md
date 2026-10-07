# Warehouse Monthly Summary – tồn đầu kỳ, nhập xuất trong kỳ và cuối kỳ

Tài liệu bàn giao tổng hợp code, job, API, tiến độ, retry và kết quả kiểm chứng:
[`JOB_EXECUTION_WMS_HANDOVER.md`](JOB_EXECUTION_WMS_HANDOVER.md).

## 1. Mục đích

`WarehouseMonthlySummary` là checkpoint theo tháng để báo cáo nhập–xuất–tồn không phải quét lại toàn bộ lịch sử từ đầu.

Trước khi rebuild từng tháng, hệ thống chỉ tự kiểm tra và tạo partition tháng còn thiếu cho
`warehouse_monthly_summary`. Luồng này không thay đổi partition của `item_warehouse_history`,
`lot_history` hoặc `item_site_history` vì đây là các bảng lịch sử đang được nhiều nghiệp vụ sử dụng.
Thao tác này idempotent và có PostgreSQL advisory lock nên nhiều công ty chạy đồng thời
không thể tạo trùng partition. Bảng cha phải được khởi tạo sẵn dưới dạng partitioned table;
hệ thống chủ động dừng và báo rõ nếu schema DB chưa được chuyển đổi đúng, thay vì âm thầm
ghi dữ liệu vào sai cấu trúc.

Mỗi dòng đại diện cho đúng một bucket tồn vật lý:

```text
companyId + monthDate + siteId + warehouseId
+ locationType + locationId + itemId
```

Các khóa lưu trữ và join nghiệp vụ chỉ dùng ID (`siteId`, `warehouseId`, `locationId`,
`itemId`). Bảng và query tổng hợp không dùng `siteCode`, `warehouseCode`, `locationCode`
hoặc `itemCode`; mã hiển thị nếu cần phải được tra cứu ở lớp báo cáo bên ngoài.

Để đáp ứng dữ liệu lớn:

- Partition RANGE theo `monthDate`, mỗi tháng chỉ đọc/ghi đúng partition liên quan.
- Index bắt đầu bằng `companyId` và các ID bucket phục vụ pruning/filter.
- Summary được flush theo batch 1.000 dòng, không giữ hàng triệu entity trong persistence context.
- Định giá lại GI sử dụng `UPDATE ... FROM` set-based trong PostgreSQL, không tải toàn bộ
  `lot_transaction` về JVM.
- Mỗi tháng là một transaction độc lập; tháng lỗi rollback và dừng các tháng sau.

### Chạy job trên nhiều node/pod

- `PartitionMaintenanceJob` gọi đích danh partition của `warehouse_monthly_summary`, không
  duyệt hoặc thay đổi các bảng history.
- Scheduled job và manual job dùng chung Redis key `job:partition-create` trên toàn cluster.
- Redisson watchdog tự gia hạn khóa trong suốt execution, không dùng lease time cố định nên
  job dài hơn 30 phút không bị pod khác chạy chồng.
- Pod không lấy được khóa sẽ skip, không thực thi nghiệp vụ.
- PostgreSQL advisory transaction lock tại bảng cha là lớp bảo vệ DDL thứ hai cho cả API
  tạo partition trực tiếp.

- Tồn trực tiếp tại kho: `locationId = null`, `locationType = warehouse`.
- Tồn tại vị trí: `locationId != null`, giữ đúng `locationType` của vị trí.
- Kho và từng vị trí được tính độc lập, không lấy giá bình quân từ `item_site`.

## 2. Các cột và công thức nối kỳ

| Nhóm | Số lượng | Giá trị |
|---|---|---|
| Đầu kỳ | `openingQty` | `openingAmount` |
| Tăng trong kỳ | `importQty` | `importAmount` |
| Giảm trong kỳ | `exportQty` | `exportAmount` |
| Cuối kỳ | `closingQty` | `closingAmount` |

Quan hệ bắt buộc giữa hai tháng liên tiếp:

```text
openingQty(tháng N)    = closingQty(tháng N - 1)
openingAmount(tháng N) = closingAmount(tháng N - 1)
```

Giá bình quân dùng định giá phần xuất AVERAGE trong tháng:

```text
issueWac = (openingAmount + increaseAmount)
         / (openingQty + increaseQty)
```

Giá trị cuối kỳ:

```text
closingQty    = openingQty + increaseQty - wacDecreaseQty - fixedDecreaseQty
exportAmount  = wacDecreaseQty × issueWac + fixedDecreaseAmount
closingAmount = openingAmount + increaseAmount - exportAmount
averageCost   = closingAmount / closingQty
```

Khi `closingQty = 0`, hệ thống ép chính xác:

```text
closingAmount = 0
averageCost   = 0
```

`issueWac` có thể khác `averageCost` cuối kỳ trong trường hợp giảm theo giá cố định, điển hình là `GI_RET`.

## 3. Diễn biến dữ liệu mẫu qua nhiều tháng

### Tháng 01 – nhập và xuất bình thường

Bucket: kho B, không có vị trí, hàng X.

```text
Đầu kỳ:       0 cái / 0 đồng
Nhập GR:     10 cái × 10.000 = 100.000
WAC xuất:    100.000 / 10 = 10.000
Xuất GI:      4 cái × 10.000 = 40.000
Cuối kỳ:      6 cái / 60.000
WAC cuối kỳ: 10.000
```

Summary tháng 01:

```text
openingQty=0       openingAmount=0
importQty=10       importAmount=100000
exportQty=4        exportAmount=40000
closingQty=6       closingAmount=60000
averageCost=10000
```

### Tháng 02 – nhận thêm hàng giá khác

```text
Đầu kỳ:       6 cái / 60.000
Nhập GR:      4 cái × 20.000 = 80.000
WAC xuất:    (60.000 + 80.000) / (6 + 4) = 14.000
Xuất GI:      5 cái × 14.000 = 70.000
Cuối kỳ:      5 cái / 70.000
WAC cuối kỳ: 14.000
```

Summary tháng 02:

```text
openingQty=6       openingAmount=60000
importQty=4        importAmount=80000
exportQty=5        exportAmount=70000
closingQty=5       closingAmount=70000
averageCost=14000
```

### Tháng 03 – hủy xuất

Giả sử hủy phiếu GI tháng 02 đã xuất `2 cái × 14.000`:

```text
Đầu kỳ:          5 cái / 70.000
Hủy GI – tăng:   2 cái / 28.000 (đúng giá phiếu GI gốc)
Cuối kỳ:         7 cái / 98.000
WAC cuối kỳ:    14.000
```

Hủy xuất không được định giá lại bằng WAC mới; phải hoàn đúng giá trị của phiếu xuất gốc.

### Trả nhà cung cấp – GI_RET

```text
Đầu kỳ:              10 cái × 10.000 = 100.000
Nhập thêm:           10 cái × 20.000 = 200.000
issueWac trong kỳ:   15.000
GI_RET: trả đúng     10 cái / 200.000 của lần nhập
Cuối kỳ:             10 cái / 100.000
WAC cuối kỳ:         10.000
```

`GI_RET` là giảm theo giá cố định của lô/chứng từ nhập, không phải `10 × 15.000`.

## 4. Quy tắc từng nghiệp vụ

| Nghiệp vụ | Số lượng | Giá trị |
|---|---|---|
| GR nhập kho | Tăng đúng bucket nhận | Giá giao dịch nhập |
| GR + hủy GR | Loại cả cặp | Loại cả cặp; có thể nằm ở hai tháng khác nhau |
| GI AVERAGE | Giảm bucket xuất | WAC tháng của đúng kho/vị trí |
| Hủy GI | Tăng lại bucket gốc | Đúng giá trị GI gốc |
| GI_RET | Giảm bucket trả | Giá lô/chứng từ nhập được trả |
| ADJ-IN | Tăng | Giá trị điều chỉnh tăng |
| ADJ-OUT AVERAGE | Giảm | WAC tháng của bucket |
| ADJ-OUT FIFO/LOT | Giảm | Giá lô |
| Hủy điều chỉnh | Đảo chiều chứng từ gốc | Đảo đúng giá trị gốc |
| Điều chuyển SOURCE | Giảm nguồn | Giá trị mang khỏi nguồn |
| Điều chuyển TARGET | Tăng đích | Bằng chính xác giá trị SOURCE |
| SPLIT/MERGE | Theo command | Giữ giá trị thực tế của lô |

Điều chuyển luôn là movement giữ giá trị cố định ở cả hai vế, kể cả item dùng
`MOVING_AVERAGE`. SOURCE không được định giá lại bằng WAC tháng vì như vậy giá trị
rời nguồn có thể khác giá trị vào TARGET. Giá trị cặp được lấy từ snapshot
`lot_transaction` mà TRANSFER V2 đã chốt; nhiều cặp lot được cộng đúng một lần
theo `ref_type=SOURCE/TARGET`.

Đối với điều chuyển:

```text
sourceQty    = targetQty
sourceAmount = targetAmount
```

Chuyển nội bộ cùng kho có thể xuất hiện ở báo cáo từng bucket. Khi tổng hợp toàn kho, SOURCE và TARGET cùng kho phải triệt tiêu.

## 5. Thứ tự chứng từ

Với dữ liệu cũ có `trans_date = 00:00:00`, thứ tự ổn định là:

```text
1. Ngày của trans_date
2. Giao dịch tăng/GR trước giao dịch giảm/GI
3. Nếu trans_date không có giờ: create_date
4. Nếu trans_date có giờ thật: giờ của trans_date
5. header ID
6. transaction ID
7. lot transaction/history ID
```

Đối với bình quân tháng, service tổng hợp toàn bộ tăng trước rồi mới định giá giảm AVERAGE. Vì vậy thứ tự ID trong cùng ngày không làm phát sinh âm giả.

## 6. API

### 6.0. Luồng giao diện khuyến nghị

Không gọi API rebuild đồng bộ cho dữ liệu lớn. Giao diện thực hiện:

```text
1. POST submit -> nhận executionId và trạng thái QUEUED
2. GET execution detail theo executionId mỗi 3-5 giây
3. Khi SUCCESS -> gọi /warehouse-monthly-summary/months để xem tổng theo tháng
4. Drill-down bằng /warehouse-monthly-summary/data
5. Khi FAILED -> hiển thị errorMessage; màn kỹ thuật có thể mở stackTrace và các attempt
6. Khi cần chạy lại -> POST `/jobs/executions/{executionId}/retry`; hệ thống dùng lại payload cũ,
   sinh executionId mới và lưu `parentExecutionId` để truy vết.
```

Trạng thái execution:

| Code | Tên | Ý nghĩa |
|---:|---|---|
| 0 | QUEUED | Đã tiếp nhận, đang chờ worker |
| 1 | RUNNING | Worker đang xử lý |
| 2 | SUCCESS | Hoàn thành và đã commit |
| 3 | FAILED | Lỗi; xem errorMessage/stackTrace/attempt |
| 4 | RETRYING | Attempt lỗi tạm thời, framework sẽ thử lại |
| 5 | SKIPPED | Không chạy, thường do pod khác đang giữ distributed lock |

### 6.0.1. Submit rebuild bất đồng bộ

```http
POST /warehouse-monthly-summary/rebuild/submit
cid: 8399534749773824
uid: hieuboy
X-Trigger-Source: UI
Content-Type: application/json
```

Payload toàn bộ khoảng tháng:

```json
{
  "action": "REBUILD_RANGE",
  "fromDate": "2025-12-01",
  "toDate": "2026-08-31"
}
```

Response trả ngay:

```json
{
  "executionId": "WAREHOUSE_MONTHLY_SUMMARY_20260812143000123",
  "jobCode": "warehouse-monthly-summary",
  "status": "QUEUED"
}
```

Cũng có thể dùng endpoint job chung:

```http
POST /jobs/warehouse-monthly-summary/submit
```

```json
{
  "params": {
    "action": "REBUILD_MONTH",
    "year": 2026,
    "month": 6
  }
}
```

### 6.0.2. Theo dõi job

```http
GET /jobs/catalog
GET /jobs/statuses
GET /jobs/executions?jobCode=warehouse-monthly-summary&status=1&page=0&size=20
GET /jobs/executions/{executionId}
GET /jobs/get-logs?jobCode=warehouse-monthly-summary&page=0&size=20
POST /jobs/executions/{executionId}/retry
```

- `/executions`: mỗi dòng là một lần chạy để dựng danh sách màn hình.
- `/statuses`: danh mục mã/tên trạng thái để dựng bộ lọc mà không hard-code trên giao diện.
- `/executions/{executionId}`: master cùng toàn bộ attempt/retry, message và stack trace.
- `/get-logs`: log kỹ thuật dạng phẳng, dùng cho màn quản trị sâu.
- Scheduled execution cũng xuất hiện trong danh sách; manual async có dòng master `attempt=0`.
- `triggerSource` phân biệt `SCHEDULER`, `API`, `UI`, `RETRY`; tất cả vẫn dùng chung bảng log.
- Tiến độ gồm `estimatedRecords`, `processedRecords`, `progressPercent`, `currentStep`, `heartbeatTime`.
  Warehouse Monthly cập nhật sau mỗi tháng commit; job dữ liệu lớn sau này gọi cùng progress service theo batch.
- QAS/PROD dùng `ddl-auto=none`: chạy script
  `db/manual/V20260812__extend_job_execution_tracking.sql` trước khi deploy phiên bản có theo dõi tiến độ.
- Nếu pod chết giữa chừng, watchdog nhả distributed lock; bộ đối soát sẽ chuyển execution cũ sang
  `FAILED` thay vì để giao diện treo `RUNNING`. Payload gốc vẫn nằm trong `params` để submit lại.

### 6.0.3. Xem kết quả thành công

Tổng hợp sẵn theo tháng, không bắt giao diện tự cộng các bucket:

```http
GET /warehouse-monthly-summary/months?fromMonth=2025-12-01&toMonth=2026-08-01&warehouseId=656250479417088
```

Drill-down có phân trang, toàn bộ bộ lọc dùng ID:

```http
GET /warehouse-monthly-summary/data?fromMonth=2026-06-01&toMonth=2026-06-01&siteId=656148975712000&warehouseId=656250479417088&itemId=1753518093597909&page=0&size=50
```

### 6.0.4. Báo cáo tổng hợp linh hoạt

```http
POST /warehouse-monthly-summary/report/search?page=0&size=50
cid: 8399534749773824
uid: system
Content-Type: application/json
```

Endpoint chuẩn V2 tương đương là `POST /report-v2/warehouse-monthly-summary?page=0&size=50`.
Hai endpoint dùng cùng service trong package `report.warehouse_monthly`. Response đọc cấu hình
`config(type=scale)`: số lượng dùng `config.ex` (mặc định 3), tiền và đơn giá dùng
`config.scale` (mặc định 0), làm tròn `HALF_UP` mà không thay đổi checkpoint trong DB.

Theo tháng, nhà máy, kho và hàng hóa:

```json
{
  "fromMonth": "2025-12-01",
  "toMonth": "2026-08-01",
  "siteIds": [656148975712000],
  "warehouseIds": [],
  "locationTypes": [],
  "locationIds": [],
  "itemIds": [],
  "groupBy": ["MONTH", "SITE", "WAREHOUSE", "ITEM"]
}
```

Tổng hợp cả giai đoạn theo kho và hàng hóa:

```json
{
  "fromMonth": "2025-12-01",
  "toMonth": "2026-08-01",
  "groupBy": ["WAREHOUSE", "ITEM"]
}
```

Các chiều cho phép: `MONTH`, `SITE`, `WAREHOUSE`, `LOCATION`, `ITEM`. Đơn vị tính luôn là chiều ngầm
định để không cộng chung KG với EA/CÁI. Khi bỏ `MONTH`, opening lấy từ tháng đầu, nhập/xuất cộng toàn
khoảng và closing lấy từ tháng cuối; hệ thống không cộng dồn opening/closing qua nhiều tháng. Response
trả đủ số lượng, giá trị và `averageCost` cuối kỳ.

Nếu không truyền `groupBy`, mặc định là `SITE,WAREHOUSE,ITEM`: lọc nhà máy vẫn trả các kho và hàng hóa,
lọc kho vẫn trả các hàng hóa, còn toàn bộ `fromMonth` đến `toMonth` được tổng hợp thành một kỳ. Chỉ thêm
`MONTH` khi giao diện cần một dòng riêng cho từng tháng.

Nếu không truyền cả `fromMonth` và `toMonth`, API tự lấy tháng `closed` gần nhất đang có dữ liệu của công ty.
Nếu chỉ truyền một trong hai trường, API hiểu là xem đúng tháng đó. Muốn xem toàn bộ một giai đoạn thì truyền
đủ tháng đầu và tháng cuối; không có giá trị chuỗi đặc biệt kiểu `ALL` cho thời gian.

API này dùng một câu native cố định tại
`resources/report/warehouse_monthly/sql/warehouse_monthly_report.sql`, được
`WarehouseMonthlyReportRepository` nạp từ classpath. Service không nối chuỗi
SQL theo payload và không chạy thêm câu count: tổng số dòng được trả bằng `COUNT(*) OVER()` trong cùng
query. Có thể copy nguyên câu SQL trong annotation sang PostgreSQL, thay các tham số `:...` để chạy
`EXPLAIN (ANALYZE, BUFFERS)` hoặc đối chiếu trực tiếp.

API cũ `POST /warehouse-monthly-summary` và `POST /jobs/{jobCode}/run` vẫn chạy đồng bộ
để kiểm thử/quản trị, không nên dùng cho giao diện hoặc rebuild lịch sử dài.

### Endpoint chung

```http
POST /warehouse-monthly-summary
cid: <companyId>
uid: <người thực hiện>
Content-Type: application/json
```

### 6.1. Rebuild một tháng

```json
{
  "action": "REBUILD_MONTH",
  "year": 2026,
  "month": 6
}
```

Nếu tháng 06 có phiếu hủy GR/GI tham chiếu chứng từ gốc tháng 03, service tự lùi
về tháng 03 và rebuild liên tục đến tháng 06. Việc lùi tháng áp dụng cho cả
`transaction=GR` và `transaction=GI`, đồng thời bắt buộc loại chứng từ hủy phải
khớp loại chứng từ gốc.

Ví dụ response:

```json
{
  "success": true,
  "requestedMonth": "2026-06",
  "rebuiltFromMonth": "2026-03",
  "rebuiltMonths": 4
}
```

### 6.2. Rebuild toàn bộ lịch sử hoặc một dải tháng

```json
{
  "action": "REBUILD_RANGE",
  "fromDate": "2025-01-01",
  "toDate": "2026-08-31"
}
```

Nên bắt đầu từ tháng có giao dịch kho đầu tiên. Mỗi tháng commit độc lập; nếu một tháng lỗi, chạy lại từ tháng lỗi sau khi sửa nguồn.

### 6.2.1. Quy tắc sau migration dữ liệu tháng cũ

- Rollback giữ chứng từ hoặc sync lại TRANSFER vẫn còn đủ header/history để đối
  soát, nhưng quản trị vẫn phải rebuild từ tháng hiệu lực của phiếu đến tháng
  hiện tại sau khi hoàn tất chuỗi migration.
- Rollback xóa hẳn chứng từ không để lại `DOCUMENT-CANCEL`; job không thể suy ra
  tự động tháng của dữ liệu đã bị xóa. Bắt buộc gọi `REBUILD_RANGE` với
  `fromDate` thuộc tháng chứng từ trước migration.
- Không chỉ rebuild tháng hiện tại vì opening của tháng đó đang kế thừa checkpoint
  cũ. Các tháng phải được chạy liên tục để bảo toàn quan hệ opening/closing.

### 6.3. Xem báo cáo một tháng

```json
{
  "action": "CALCULATE_BALANCE",
  "fromDate": "2026-06-01",
  "toDate": "2026-06-30"
}
```

`toDate` có bao gồm ngày được truyền. Đầu kỳ ngày 01/06 lấy từ closing tháng 05.

### 6.4. Xem báo cáo cả năm

```json
{
  "action": "CALCULATE_BALANCE",
  "fromDate": "2026-01-01",
  "toDate": "2026-12-31"
}
```

Để xem năm 2026 chính xác, tối thiểu phải có summary tháng 12/2025. Tốt nhất rebuild từ tháng giao dịch đầu tiên đến tháng 12/2026 trước khi query.

### 6.5. Xem một khoảng ngày giữa tháng

```json
{
  "action": "CALCULATE_BALANCE",
  "fromDate": "2026-06-10",
  "toDate": "2026-06-20"
}
```

Opening ngày 10/06 được tính bằng:

```text
closing tháng 05
+ tăng từ 01/06 đến trước 10/06
- giảm từ 01/06 đến trước 10/06
```

API chỉ cộng số tiền đã chốt trên giao dịch; không tái định giá một đoạn con của tháng.

## 7. Rebuild khác query báo cáo như thế nào?

| Action | Ghi dữ liệu | Định giá lại GI AVERAGE | Mục đích |
|---|---:|---:|---|
| `REBUILD_MONTH` | Có | Có | Chốt lại một tháng |
| `REBUILD_RANGE` | Có | Có | Dựng lịch sử liên tục nhiều tháng |
| `CALCULATE_BALANCE` | Không | Không | Chỉ đọc báo cáo |

Khi rebuild, giá được cập nhật theo chuỗi:

```text
lot_transaction
→ lot_history
→ inv_transaction
→ tất cả inv_accounting của transaction
→ tổng inv_header
```

## 8. Khóa và batch

Các API định giá dùng chung khóa:

```text
lock:inventory-valuation:company:{companyId}
```

- Một công ty chỉ chạy một tiến trình định giá/rebuild tại một thời điểm.
- Công ty khác có thể chạy song song.
- Redisson watchdog tự gia hạn khóa cho batch dài.
- Mỗi tháng là một DB transaction riêng.
- Update lot, transaction, accounting và header dùng batch.
- API và job dùng cùng service nên không chạy chồng nhau.

## 9. Checklist đối chiếu sau khi chạy

```text
opening tháng N = closing tháng N-1
closingQty >= 0
closingAmount >= 0 khi closingQty > 0
closingQty = 0 => closingAmount = 0
sum lot quantity = inv_transaction quantity sau quy đổi
sum lot amount = inv_transaction totalAmount
sum inv_transaction amount = inv_header totalAmount
inv_accounting amount = inv_transaction totalAmount
transfer SOURCE quantity/amount = TARGET quantity/amount
```

Nếu một bucket lỗi, thông báo phải chứa tối thiểu:

```text
month, siteId, warehouseId, locationType, locationId, itemId,
openingQty, importQty, exportQty, closingQty,
openingAmount, importAmount, exportAmount, closingAmount
```

## 10. Cách chạy khuyến nghị lần đầu

1. Xác định tháng có giao dịch kho đầu tiên.
2. Chạy `REBUILD_RANGE` từ tháng đó đến hiện tại.
3. Nếu lỗi, sửa dữ liệu nguồn theo bucket/chứng từ được báo và chạy lại từ tháng lỗi.
4. Query từng tháng để đối chiếu.
5. Query cả năm và kiểm tra tổng các tháng bằng báo cáo năm.
6. Sau khi khớp mới bật job tự động chốt tháng trước.
