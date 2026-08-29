# Item History Report V2

## 1. Mục tiêu

`Item History Report V2` là báo cáo lịch sử hàng hóa độc lập với báo cáo cũ.
Toàn bộ mã nguồn nằm trong package:

```text
com.xdp.inv.report.item_history
```

V2 không gọi hoặc phụ thuộc `ReportController`, `ItemHistoryReportService`, DTO hay các query của báo cáo cũ.
Khi phần cũ bị loại bỏ, API V2 vẫn hoạt động độc lập.

Các yêu cầu chính:

- Tổng hợp lịch sử từ nhập, xuất, điều chỉnh, kiểm kê, điều chuyển, tách lô và gộp lô.
- Khử dữ liệu trùng trước khi tổng hợp.
- Lọc, sắp xếp, đếm tổng và phân trang tại PostgreSQL.
- Mỗi lần gọi API chỉ thực thi đúng một SQL statement.
- Hỗ trợ schema động qua cấu hình `DB_SCHEMA`.
- Trả lỗi nghiệp vụ bằng `BusinessException` và `ApplicationConstants.ValidationCode`.

## 2. Cấu trúc mã nguồn

```text
item_history/
├── controller/
│   └── ItemHistoryReportController.java
├── dto/
│   ├── ItemHistoryReportRequest.java
│   ├── ItemHistoryReportResponse.java
│   ├── ItemHistoryReportRow.java
│   ├── ItemHistoryReportSort.java
│   └── ItemUnitExchange.java
├── repository/
│   └── ItemHistoryReportCustomRepository.java
├── service/
│   └── ItemHistoryReportServiceV2.java
└── ITEM_HISTORY_REPORT.md
```

SQL hoàn chỉnh nằm tại:

```text
service/src/main/resources/report/item_history/sql/item_history_report.sql
```

## 3. API

```http
POST /report-v2/item-history
```

### Header

| Header | Kiểu | Bắt buộc | Ý nghĩa |
|---|---|---:|---|
| `cid` | `Long` | Có | ID công ty, bắt buộc lớn hơn 0 |
| `uid` | `String` | Có | Người thực hiện; mặc định `system` |

### Query parameters

| Tham số | Mặc định | Giới hạn | Ý nghĩa |
|---|---:|---:|---|
| `page` | `0` | Từ 0 | Trang hiện tại |
| `size` | `50` | 1–500 | Số dòng mỗi trang |
| `sort` | `TRANSACTION_DATE` | Enum | Cột sắp xếp |
| `direction` | `DESC` | `ASC`, `DESC` | Chiều sắp xếp |

Các giá trị `sort` được hỗ trợ:

- `TRANSACTION_DATE`
- `QUANTITY`
- `AMOUNT`
- `ITEM_CODE`
- `TRANSACTION_CODE`

### Request body

Body không bắt buộc. Khi body rỗng, báo cáo lấy toàn bộ dữ liệu của công ty và áp dụng phân trang.

```json
{
  "keyword": "GR_20260806",
  "fromDate": "2026-08-01T00:00:00+07:00",
  "toDate": "2026-08-31T23:59:59+07:00",
  "itemIds": [567679603092736],
  "siteIds": [123456789],
  "warehouseIds": [987654321],
  "transactionTypes": ["Nhập hàng", "Xuất hàng"],
  "transactionCodes": ["GR_20260806_00004"],
  "batchNumbers": ["LOT-TPK30033-12-08-2026-00001"],
  "canceled": false
}
```

| Trường | Cách lọc |
|---|---|
| `keyword` | Tìm không phân biệt hoa thường trên mã/tên hàng, site, kho, lô, giao dịch và số chứng từ |
| `fromDate` | Bao gồm giao dịch tại thời điểm bắt đầu |
| `toDate` | Bao gồm giao dịch tại thời điểm kết thúc |
| `itemIds` | Danh sách ID hàng hóa |
| `siteIds` | Danh sách ID nhà máy |
| `warehouseIds` | Danh sách ID kho |
| `transactionTypes` | Danh sách loại giao dịch đã diễn giải |
| `transactionCodes` | Danh sách mã giao dịch |
| `batchNumbers` | Danh sách mã/số lô |
| `canceled` | `null` lấy mọi trạng thái; `true` hoặc `false` lọc chính xác |

### Response

```json
{
  "content": [
    {
      "itemId": 123,
      "itemCode": "TPK30033",
      "itemName": "Tên hàng hóa",
      "siteId": 456,
      "siteCode": "06QTMELLOW",
      "siteName": "Mellow",
      "warehouseId": 789,
      "warehouseCode": "MLBEP0101",
      "warehouseName": "Kho Mellow",
      "transactionType": "Nhập hàng",
      "lotId": 101,
      "batchNumber": "LOT-TPK30033-12-08-2026-00001",
      "transactionCode": "GR_20260806_00004",
      "documentNumber": "DOC-001",
      "transactionDate": "2026-08-06T00:00:00",
      "quantity": 1.000,
      "unitCost": 290000,
      "amount": 290000,
      "canceled": false,
      "refCode": null,
      "refType": null,
      "baseUnit": "PCS",
      "exchangeUnit": "BOX",
      "unitExchanges": [
        {
          "id": 102,
          "fromUnit": "BOX",
          "toUnit": "PCS",
          "rate": 12,
          "locked": false
        }
      ]
    }
  ],
  "page": 0,
  "size": 50,
  "totalElements": 8543,
  "totalPages": 171
}
```

Swagger được khai báo tại controller và trên toàn bộ request, response, row DTO và sort enum.

## 4. Luồng xử lý

```text
HTTP request
  → ItemHistoryReportController
  → ItemHistoryReportServiceV2
      → kiểm tra cid, khoảng ngày, direction
  → ItemHistoryReportCustomRepository.search(...)
  → NamedParameterJdbcTemplate.query(...) đúng 1 lần
  → item_history_report.sql
  → map result set thành ItemHistoryReportRow
  → ItemHistoryReportResponse
```

Repository lấy `totalElements` bằng `COUNT(*) OVER ()` trong cùng result set, vì vậy không có count query riêng.
Scale số lượng và tiền cũng được đọc từ `config` trong cùng statement, không gọi `ConfigService`.
Danh sách quy đổi được aggregate theo item từ `item_exchange` trong CTE `item_exchange_units`, nên không có
query phụ và không làm nhân số dòng giao dịch. `baseUnit` là `item.unit`; `exchangeUnit` là đơn vị được dùng
trên giao dịch; `unitExchanges` là toàn bộ quy tắc quy đổi active của item.

## 5. Nguồn dữ liệu và quy tắc dấu

| Nguồn | Loại hiển thị | Quy tắc số lượng/giá trị |
|---|---|---|
| Goods receipt (`GR`) | `Nhập hàng` | Tăng dương, giảm âm |
| Goods issue (`GI`) | `Xuất hàng` | Xuất giảm âm, hoàn tăng dương |
| Adjustment | `Điều chỉnh tăng/giảm` | `ADJ-IN` dương, `ADJ-OUT` âm |
| Stock take | `Điều chỉnh tăng/giảm` | Giữ quy tắc tương thích báo cáo cũ |
| Transfer | `Điều chuyển từ/đến` | Nguồn âm, đích dương |
| Lot split | `Tách lô giảm/Lô tách mới` | Lô giảm âm, lô mới dương |
| Lot merge | `Gộp lô giảm/Gộp lô tăng` | Lô giảm âm, lô nhận dương |

`UNION` trong CTE `raw_transactions` loại các dòng giống hoàn toàn. CTE `grouped` sau đó tổng hợp theo đầy đủ
chiều giao dịch, bao gồm hàng hóa, site, kho, lô, chứng từ, ngày, loại, trạng thái hủy, tham chiếu và đơn vị.
Khi nhiều lớp giá được gom vào cùng một dòng, `unitCost = tổng amount / tổng quantity`; không cộng các đơn giá
với nhau. Nếu tổng quantity bằng 0 thì `unitCost=null` để tránh chia cho 0 và tránh tạo một giá không có ý nghĩa.

## 6. Validation và message

Không throw text trực tiếp. Service sử dụng các mã sau:

| Code | ValidationCode | Message key |
|---:|---|---|
| `14004` | `item_history_report_company_required` | `item_history_report.company.required` |
| `14005` | `item_history_report_invalid_period` | `item_history_report.period.invalid` |
| `14006` | `item_history_report_invalid_sort_direction` | `item_history_report.sort_direction.invalid` |

Message được khai báo đồng thời trong:

- `service/src/main/resources/language/message.properties`
- `service/src/main/resources/language/message_vi.properties`

## 7. Kiểm thử

### Unit test một statement

```powershell
.\gradlew.bat :service:test `
  --tests com.xdp.inv.report.item_history.ItemHistoryReportCustomRepositoryTest
```

Test xác nhận `NamedParameterJdbcTemplate.query(...)` chỉ được gọi đúng một lần.

### Smoke test beta

Smoke test mặc định bị tắt và chỉ chạy khi:

```text
ITEM_HISTORY_BETA_DB_TEST=true
AUDIT_DB_URL=<beta JDBC URL>
AUDIT_DB_USER=<beta user>
AUDIT_DB_PASSWORD=<beta password>
AUDIT_CID=<company ID>
```

Lệnh test:

```powershell
.\gradlew.bat :service:test `
  --tests com.xdp.inv.report.item_history.ItemHistoryReportV2BetaSmokeTest
```

Test chỉ đọc dữ liệu, không insert/update/delete.

## 8. Kết quả kiểm chứng beta ngày 2026-08-17

CID kiểm thử: `8399534749773824`.

- Query thực thi thành công trên PostgreSQL beta.
- Trang đầu trả đủ `50` dòng.
- Tổng số dòng sau tổng hợp: `8.543`.
- Các trường item, site, warehouse, quantity và amount đều map thành công.

Một số dữ liệu mẫu:

| Item | Transaction | Type | Warehouse | Quantity | Unit cost | Amount |
|---|---|---|---|---:|---:|---:|
| `TPK30033` | `GR_20260806_00004` | Nhập hàng | `MLBEP0101` | 1.000 | 290000 | 290000 |
| `TPK30041` | `GR_20260806_00004` | Nhập hàng | `MLBEP0101` | 1.000 | 35000 | 35000 |
| `TPS20061` | `GR_20260806_00005` | Nhập hàng | `MLBEP0101` | 1.000 | 100000 | 100000 |
| `TPC50030` | `GR_20260806_00006` | Nhập hàng | `MLBEP0101` | 2.062 | 535000 | 1103170 |
| `TPK30002` | `GR_20260806_00007` | Nhập hàng | `MLBEP0101` | 5.000 | 37000 | 185000 |

## 9. Lưu ý bảo trì

- Không thêm query phụ để lấy count, config hoặc master data; mọi dữ liệu báo cáo phải tiếp tục nằm trong statement hiện tại.
- Không nối V2 vào controller/service báo cáo cũ.
- Khi thêm filter mới, dùng named parameter và sentinel như repository hiện tại; không nối trực tiếp input vào SQL.
- Khi thêm cột sort, giữ biểu thức `CASE` cố định trong SQL để tránh SQL injection.
- Mọi lỗi nghiệp vụ mới phải có `ApplicationConstants.ValidationCode` và message key tương ứng.
- Sau khi sửa SQL, luôn chạy unit test và smoke test beta read-only trước khi triển khai.
