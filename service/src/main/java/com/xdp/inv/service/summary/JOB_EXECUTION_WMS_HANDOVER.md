# Bàn giao Warehouse Monthly Summary và hệ thống theo dõi Job

## 1. Phạm vi đã hoàn thành

Phần triển khai gồm hai khối dùng chung:

1. `WarehouseMonthlySummary`: dựng tồn đầu kỳ, nhập/xuất trong kỳ, tồn cuối kỳ và giá trị theo
   `companyId + monthDate + siteId + warehouseId + locationType + locationId + itemId`.
2. Job execution framework: tiếp nhận tác vụ dài từ scheduler, API ngoài hoặc giao diện; lưu trạng thái,
   tiến độ, attempt, lỗi và hỗ trợ chạy lại.

Giá bình quân tháng được tính độc lập theo kho/vị trí. Không lấy giá bình quân `item_site` để áp cho
mọi kho trong cùng site.

## 2. Luồng dữ liệu Warehouse Monthly Summary

Mỗi tháng được xử lý theo thứ tự:

```text
closing tháng trước
→ opening tháng hiện tại
→ tổng hợp các giao dịch tăng
→ tổng hợp các giao dịch giảm WAC và giảm giữ giá gốc
→ kiểm tra âm
→ cập nhật giá GI AVERAGE
→ ghi WarehouseMonthlySummary
→ commit tháng
```

Công thức:

```text
issueWac = (openingAmount + importAmount) / (openingQty + importQty)
exportAmount = exportQtyWac × issueWac + fixedExportAmount
closingQty = openingQty + importQty - exportQtyWac - fixedExportQty
closingAmount = openingAmount + importAmount - exportAmount
averageCost = closingAmount / closingQty
```

Nếu `closingQty = 0`, hệ thống ép `closingAmount = 0` và `averageCost = 0`. Không làm tròn trong
calculator; phép chia dùng `BigDecimal` với `MathContext.DECIMAL128`.

### Nghiệp vụ đã bao quát

| Nghiệp vụ | Cách xử lý số lượng | Cách xử lý giá trị |
|---|---|---|
| GR | Tăng bucket nhận | Giá giao dịch nhập |
| Hủy GR | Loại cả phiếu gốc và phiếu hủy | Không tạo nhập/xuất giả giữa hai tháng |
| GI AVERAGE | Giảm bucket xuất | WAC tháng của đúng kho/vị trí |
| Hủy GI | Tăng lại bucket gốc | Hoàn đúng giá trị GI gốc |
| GI_RET | Giảm lượng trả nhà cung cấp | Giữ giá lô/chứng từ nhập được trả |
| ADJ-IN | Tăng | Giá điều chỉnh tăng |
| ADJ-OUT AVERAGE | Giảm | WAC tháng |
| ADJ-OUT FIFO/LOT | Giảm | Giá lô |
| Hủy điều chỉnh | Đảo chiều | Đảo đúng giá trị gốc |
| Transfer SOURCE | Giảm nguồn | Giá trị rời nguồn |
| Transfer TARGET | Tăng đích | Bằng giá trị SOURCE |
| Split/Merge | Theo command | Giữ giá trị thực tế của lô |

Khi rebuild GI AVERAGE, chuỗi tiền được cập nhật:

```text
lot_transaction.unit_cost/total_amount
→ lot_history
→ inv_transaction.total_amount
→ tất cả inv_accounting của inv_transaction
→ inv_header.total_amount
```

## 3. Cơ chế đảm bảo dữ liệu

- Chỉ lấy header đã phê duyệt `status = 1`; transaction/history lấy dữ liệu có hiệu lực theo query nghiệp vụ.
- GR và hủy GR được nhận diện theo `DOCUMENT-CANCEL` và loại theo cặp, kể cả nằm ở hai tháng khác nhau.
- Một bucket bị âm số lượng, hoặc còn lượng nhưng âm giá trị, sẽ ném lỗi có month và đầy đủ ID bucket.
- Tháng lỗi rollback riêng và dừng; các tháng sau không chạy tiếp.
- Opening tháng sau luôn lấy closing đã commit của tháng trước.
- Mỗi công ty có khóa định giá riêng; API WAC và monthly summary không chạy chồng nhau.
- Scheduler, API và các pod tranh cùng distributed job lock; Redisson watchdog giữ khóa suốt job dài.
- Partition chỉ tự tạo cho `warehouse_monthly_summary`, không tác động các bảng history hiện hữu.

“Job SUCCESS” nghĩa là toàn bộ phạm vi yêu cầu đã chạy hết và các transaction tháng đã commit. Nếu dữ
liệu nguồn không hợp lệ, job phải `FAILED` và lưu chi tiết; hệ thống không coi dữ liệu sai là thành công.

## 4. Job execution dùng chung

Mỗi lần gọi tạo một dòng master trong `job_execution_log` với `attempt = 0`. Các lần chạy/retry nội bộ
dùng cùng `executionId` và có `attempt = 1..n`.

Nguồn kích hoạt:

| triggerSource | Nguồn |
|---|---|
| `SCHEDULER` | Lịch chạy trong ứng dụng |
| `API` | Hệ thống ngoài gọi API |
| `UI` | Người dùng bấm chạy trên giao diện |
| `RETRY` | Chạy lại một execution cũ |

Dữ liệu lưu gồm:

- `executionId`, `jobCode`, `companyId`, `runBy`, payload `params`.
- `triggerSource`, `parentExecutionId`.
- Trạng thái, attempt, maxAttempts, start/end/duration.
- `estimatedRecords`, `processedRecords`, `progressPercent`, `currentStep`, `heartbeatTime`.
- `errorMessage`, `stackTrace`, tổng thành công/thất bại.

Warehouse Monthly cập nhật progress sau mỗi tháng commit. Framework `JobProgressReporter` cho phép job
lớn khác cập nhật theo batch hoặc theo số bản ghi mà không đổi API giao diện.

Nếu pod chết, Redis watchdog nhả khóa. Bộ recovery kiểm tra execution cũ và chuyển sang `FAILED` khi
không còn distributed lock, tránh trạng thái `RUNNING` vô hạn.

## 5. API đầy đủ cho tích hợp và giao diện

### 5.1. Submit Warehouse Monthly chạy nền

```http
POST /warehouse-monthly-summary/rebuild/submit
cid: 8399534749773824
uid: hieuboy
X-Trigger-Source: UI
Content-Type: application/json
```

```json
{
  "action": "REBUILD_RANGE",
  "fromDate": "2025-12-01",
  "toDate": "2026-08-31"
}
```

Hoặc submit qua API job chung:

```http
POST /jobs/warehouse-monthly-summary/submit
cid: 8399534749773824
uid: external-system
X-Trigger-Source: API
```

```json
{
  "params": {
    "action": "REBUILD_MONTH",
    "year": 2026,
    "month": 8
  }
}
```

Response trả ngay `executionId`, `jobCode`, `QUEUED`.

### 5.2. Quản lý execution

| API | Mục đích |
|---|---|
| `GET /jobs/catalog` | Danh sách job, cron, timezone, enabled |
| `GET /jobs/statuses` | Danh mục trạng thái cho giao diện |
| `GET /jobs/executions` | Danh sách execution có phân trang và bộ lọc |
| `GET /jobs/executions/{executionId}` | Master, attempt, progress, lỗi và stack trace |
| `GET /jobs/executions/{executionId}/retries` | Các lần chạy lại trực tiếp từ execution |
| `POST /jobs/executions/{executionId}/retry` | Dùng payload cũ, sinh execution mới |
| `GET /jobs/get-logs` | Log kỹ thuật dạng phẳng |

`GET /jobs/executions` hỗ trợ `jobCode`, `status`, `triggerSource`, `parentExecutionId`, `fromDate`,
`toDate`, `page`, `size`, `sort`.

Không cho retry execution đang `QUEUED`, `RUNNING` hoặc `RETRYING`. Lần retry có `parentExecutionId`
trỏ về execution cũ để trace.

### 5.3. Xem kết quả dữ liệu

Các response danh sách đều phải thể hiện kỳ: `monthDate` là ngày đầu tháng, kèm `fromDate` và `toDate`
đối với API `CALCULATE_BALANCE` có thể truy vấn một đoạn ngày trong tháng. Các API đọc bảng summary
(`data`, `data/search`, `months`, `months/search`) lấy trực tiếp `monthDate` đã chốt trong bảng.

Tổng theo tháng:

```http
GET /warehouse-monthly-summary/months?fromMonth=2025-12-01&toMonth=2026-08-01&warehouseId=656250479417088
```

Drill-down bucket, có phân trang:

```http
GET /warehouse-monthly-summary/data?fromMonth=2026-08-01&toMonth=2026-08-01&siteId=656148975712000&warehouseId=656250479417088&itemId=1753518093597909&page=0&size=50
```

Báo cáo tổng hợp linh hoạt dùng `POST /warehouse-monthly-summary/report/search`, hỗ trợ lọc nhiều
nhà máy/kho/vị trí/hàng hóa và chọn các chiều `MONTH`, `SITE`, `WAREHOUSE`, `LOCATION`, `ITEM`.
Kết quả có phân trang và trả đồng thời số lượng, giá trị cùng giá bình quân cuối kỳ.
Câu báo cáo là native SQL cố định tại
`resources/report/warehouse_monthly/sql/warehouse_monthly_report.sql`, do
`WarehouseMonthlyReportRepository` thực thi và dùng window count để
chỉ truy cập cơ sở dữ liệu một lần và thuận tiện copy sang PostgreSQL kiểm tra kế hoạch thực thi.

Các bộ lọc lưu trữ dùng ID, không dùng code.

### 5.4. API đồng bộ

`POST /jobs/{jobCode}/run` vẫn dành cho kiểm thử/quản trị và hiện cũng tạo master execution đầy đủ.
Không dùng API đồng bộ cho dữ liệu lớn vì kết nối HTTP phải chờ đến khi hoàn tất.

`POST /warehouse-monthly-summary` là API nghiệp vụ đồng bộ cũ. Giao diện và hệ thống ngoài muốn rebuild
phải dùng `/rebuild/submit` hoặc `/jobs/{jobCode}/submit` để có execution, progress và retry đầy đủ.
`CALCULATE_BALANCE` là thao tác đọc, không submit thành job rebuild.

## 6. Trạng thái

| Mã | Tên | Ý nghĩa |
|---:|---|---|
| 0 | QUEUED | Đã tiếp nhận, chờ worker |
| 1 | RUNNING | Đang xử lý |
| 2 | SUCCESS | Hoàn thành và commit |
| 3 | FAILED | Lỗi; xem message, stack trace và attempt |
| 4 | RETRYING | Lỗi tạm thời, đang chờ thử lại |
| 5 | SKIPPED | Pod khác đang giữ khóa hoặc điều kiện nghiệp vụ bỏ qua |

## 7. Kết quả kiểm chứng

### Kiểm thử tự động

- Công thức opening/import/export/closing và chuyển tiếp qua tháng.
- Kho và vị trí là hai bucket độc lập.
- Chặn xuất vượt tồn và giá trị âm.
- GI_RET khôi phục giá bình quân trước lần nhập được trả.
- Hủy GI hoàn đúng giá trị xuất gốc.
- Transfer mang chính xác lượng/tiền từ SOURCE sang TARGET.
- Cặp GR/hủy GR không tạo movement.
- Khóa cùng công ty, khóa nhiều pod và Redisson watchdog.
- Submit nền, pod khác giữ lock, retry giữ payload cũ.
- Progress giữ số lượng `Long` và tính phần trăm hai chữ số.

### Kiểm chứng dữ liệu beta đã thực hiện

CID `8399534749773824`, phạm vi 2025-12 đến 2026-08:

```text
rebuiltMonths = 9
summaryRows = 9264
partitionCount >= 9
negativeRows = 0
```

SQL smoke test thực tế được bảo vệ bằng `WAREHOUSE_MONTHLY_DB_TEST=true`; khi không truyền biến này,
Gradle chỉ chạy test công thức/service và không tự kết nối beta. Vì vậy mỗi lần sửa query native hoặc
trước khi lên PROD cần bật bộ biến `AUDIT_DB_*`, `AUDIT_CID` và chạy lại smoke test.

## 8. Điều kiện chốt dữ liệu trước PROD

Chỉ kết luận dữ liệu một CID đã chuẩn sau khi execution `SUCCESS` và các đối chiếu sau đều đạt:

```text
opening(N) = closing(N-1)
closingQty >= 0
closingQty = 0 => closingAmount = 0
closingQty > 0 => closingAmount >= 0
sum lot quantity = inv_transaction quantity sau quy đổi
sum lot amount = inv_transaction totalAmount
sum inv_transaction amount = inv_header totalAmount
inv_accounting amount = inv_transaction totalAmount
transfer SOURCE quantity/amount = TARGET quantity/amount
```

Kết quả beta nêu trên xác nhận bộ dữ liệu đã chạy tại thời điểm kiểm tra không âm. Nó không thay thế
việc chạy lại audit sau khi dữ liệu nguồn GR/GI bị người dùng sửa.

## 9. Triển khai schema

Beta có thể dùng Hibernate update. QAS/PROD đang `ddl-auto=none`, phải chạy trước:

```text
service/src/main/resources/db/manual/V20260812__extend_job_execution_tracking.sql
```

Script idempotent, bổ sung cột trigger/retry/progress/heartbeat và index phục vụ màn hình execution.

## 10. Giới hạn chủ động

- Chưa cung cấp nút cancel/kill job. Dừng cưỡng bức giữa transaction định giá có rủi ro; chỉ retry sau
  khi execution kết thúc hoặc recovery đánh dấu thất bại.
- Progress của Warehouse Monthly theo số tháng đã commit. Muốn hiển thị sâu đến số dòng trong một tháng,
  cần bổ sung callback theo batch nhưng không phải đổi schema hay API.
- Dữ liệu nguồn sai sẽ làm job thất bại có chi tiết, không tự sửa đoán dữ liệu nghiệp vụ.
