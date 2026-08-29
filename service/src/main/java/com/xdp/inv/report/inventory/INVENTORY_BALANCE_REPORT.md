# Báo cáo nhập-xuất-tồn từ WarehouseMonthlySummary

## 1. Phạm vi

Module mới nằm hoàn toàn trong `com.xdp.inv.report.inventory` và không gọi lại controller, DTO,
service hoặc repository của `inventory-report` cũ. Nguồn số liệu duy nhất là
checkpoint `warehouse_monthly_summary` và các movement đã duyệt trong history/transaction. Summary chỉ cung cấp
tồn đầu kỳ từ `closing` của tháng liền trước; nhập/xuất trong khoảng báo cáo luôn được quét từ dữ liệu nghiệp vụ.
Các bảng `site`, `warehouse`, `warehouse_location`, `item` và `category` cung cấp thông tin hiển thị và lọc.

Luồng báo cáo thực hiện đúng một statement SQL. Statement dùng CTE/lateral để tạo dãy tháng, đọc checkpoint,
tổng hợp số lượng và giá trị của toàn bộ movement, gom scope, join master data và áp dụng các bộ lọc. Java chỉ
chạy valuation WAC tuần tự, enrichment tên đơn vị, tính total, sắp xếp và phân trang trên dataset đã lọc.
Không phát sinh query riêng theo từng tháng hoặc query riêng để tải site/kho/vị trí/hàng hóa/category.
SQL hoàn chỉnh nằm tại `service/src/main/resources/report/inventory/sql/inventory_balance_report.sql`. File này không có query
thành phần được ghép động; có thể copy nguyên file sang DBeaver, thay `{schema}` và bind các named parameter.

Các thành phần:

- `InventoryBalanceReportController`: API và Swagger.
- `InventoryBalanceReportRequest`: toàn bộ bộ lọc, phân trang và sắp xếp.
- `InventoryBalanceReportResponse`, `InventoryBalanceReportRow`, `InventoryBalanceReportTotal`: kết quả.
- `InventoryBalanceReportService`: validation, kỳ mặc định và metadata phân trang.
- `InventoryBalanceReportCustomRepo`: statement SQL duy nhất để lấy checkpoint, movement, master data và lọc.

## 2. API

```http
POST /report-v2/inventory?page=0&size=50
cid: 8399534749773824
uid: system
Content-Type: application/json
```

Response áp dụng cấu hình `config` active có `type=scale`: số lượng làm tròn `HALF_UP`
theo `config.ex` (mặc định 3), tiền và đơn giá theo `config.scale` (mặc định 0).
Phép tính WAC vẫn giữ độ chính xác đầy đủ; chỉ dòng và total trả về mới được làm tròn.

Không truyền payload hoặc truyền `{}` sẽ xem tháng hiện tại đến thời điểm gọi API, scope `WAREHOUSE`, trang 0,
50 dòng và sắp theo mã hàng hóa. Nếu không có checkpoint tháng liền trước, tồn đầu kỳ được xem là 0.

```json
{}
```

Tìm toàn bộ một khoảng theo nhà máy, kho và hàng hóa:

```json
{
  "fromMonth": "2025-12-01",
  "toMonth": "2026-08-01",
  "scope": "WAREHOUSE",
  "siteIds": [656148975712000],
  "warehouseIds": [656232521692928],
  "itemIds": [568052067835136],
  "stockOnly": false,
  "includeZeroRows": false,
  "sortBy": "ITEM_CODE",
  "sortDirection": "ASC"
}
```

Tìm bằng từ khóa và lọc master data:

```json
{
  "keyword": "TPS20078",
  "siteCodes": ["NM-A"],
  "warehouseCodes": ["KHO-NVL"],
  "warehouseTypes": ["MATERIAL"],
  "goodsTypeIds": [100],
  "goodsTypeCodes": ["NVL"],
  "goodsGroupIds": [200],
  "goodsGroupCodes": ["THEP"],
  "pricingMethods": ["AVERAGE"],
  "units": ["KG"]
}
```

Chi tiết theo vị trí:

```json
{
  "fromMonth": "2026-08-01",
  "toMonth": "2026-08-01",
  "scope": "LOCATION",
  "warehouseIds": [656232521692928],
  "locationIds": [],
  "locationTypes": []
}
```

Danh sách ID rỗng được native repository đổi thành `[-1]`; danh sách chuỗi rỗng đổi thành `["#"]`.
Payload không cần tự truyền hai giá trị này.

## 3. Công thức theo khoảng tháng

Với mỗi bucket nhà máy-kho-hàng hóa-đơn vị (và vị trí nếu `scope=LOCATION`):

```text
openingQty/Amount = closing checkpoint của tháng liền trước fromMonth; bucket không có checkpoint thì bằng 0
importQty/Amount  = tổng movement tăng đã duyệt trong khoảng
exportQty/Amount  = tổng movement giảm đã duyệt trong khoảng
closingQty/Amount = tính tuần tự từng tháng từ opening và movement

closing = opening + import - export
openingAverageCost = openingAmount / openingQty; openingQty = 0 thì bằng 0
closingAverageCost = closingAmount / closingQty; closingQty = 0 thì bằng 0
```

Không cộng `opening` hoặc `closing` của nhiều tháng với nhau. Báo cáo chạy valuation tuần tự theo tháng để
giao dịch nhập ở tháng sau không làm thay đổi giá WAC của phiếu xuất tháng trước.

## 4. Scope kho và vị trí

- `WAREHOUSE`: đọc cả bucket có `location_id IS NULL` và các vị trí con, sau đó gom theo kho.
- `LOCATION`: chỉ đọc bucket có `location_id IS NOT NULL` và bung riêng từng vị trí.

Trong response cấp kho không xuất hiện cột vị trí, nên mỗi bucket nguồn chỉ được cộng đúng một lần vào kho.
Response cấp vị trí không lặp lại bucket tồn trực tiếp tại kho.
Lọc nhà máy vẫn trả từng kho và hàng hóa; lọc kho vẫn trả từng hàng hóa; lọc hàng hóa trả hàng hóa đó
theo từng nhà máy/kho phù hợp.

## 5. Response

Response trả:

- Kỳ yêu cầu: `fromMonth`, `toMonth`.
- Kỳ dữ liệu thực tế: `dataFromMonth`, `dataToMonth`, `includedMonthCount`.
- `completePeriod=false` nếu thiếu bất kỳ tháng `closed` nào trong khoảng yêu cầu.
- `dataClosedAt` là thời điểm checkpoint tháng cuối được chốt; `sourceLastModifiedAt` là lần cập nhật
  tồn hiện tại gần nhất. Khi xem tháng mới nhất mà nguồn thay đổi sau lúc chốt, `staleData=true` và cần
  chạy lại job WarehouseMonthlySummary trước khi dùng số liệu báo cáo.
- `total`: tổng toàn bộ dữ liệu sau filter, không phụ thuộc trang hiện tại.
- `content`: danh sách dòng rộng có đủ số lượng, giá trị và giá bình quân.
- Mỗi dòng trả `itemCode/itemName`, `goodsTypeId/code/name`, `goodsGroupId/code/name`,
  `unit` và `unitName`. Nếu master-data đơn vị tạm thời không khả dụng, `unitName` fallback về `unit`.
- `page`, `size`, `totalElements`, `totalPages`.

`total.mixedUnits=true` nghĩa là kết quả chứa nhiều đơn vị tính. Tổng tiền vẫn có ý nghĩa, nhưng tổng
số lượng giữa KG, EA, CÁI... chỉ là số kỹ thuật và không nên dùng làm chỉ tiêu nghiệp vụ.

## 6. Phân trang và hiệu năng

Native SQL tổng hợp một lần, tính total trước phân trang và vẫn giữ đúng `totalElements` khi page vượt
trang cuối. Sort chỉ nhận enum whitelist, không đưa chuỗi tùy ý vào SQL.

Bảng nguồn partition theo `month_date`; query luôn có `company_id` và khoảng tháng nên PostgreSQL có thể
partition pruning. Mặc định chỉ đọc tháng gần nhất. Truy vấn toàn công ty trong nhiều năm vẫn phải tổng
hợp toàn bộ bucket phù hợp và đương nhiên nặng hơn truy vấn có site/kho/item.

## 7. Validation

- `14001`: thiếu/không hợp lệ `cid`.
- `14002`: `fromMonth > toMonth`.
- `14003`: `sortDirection` khác `ASC`/`DESC`.
- Query param `page >= 0`, `1 <= size <= 500` được Bean Validation kiểm tra; hai trường này không nằm trong JSON body.

## 8. Kiểm thử beta

`InventoryBalanceReportBetaSmokeTest` chạy read-only khi bật `WAREHOUSE_MONTHLY_DB_TEST=true`.
Test đã kiểm tra:

- Native query có dữ liệu thật cho CID beta.
- Báo cáo nhiều tháng cân số lượng và giá trị: `đầu + nhập - xuất = cuối`.
- Lọc đồng thời site-kho-item chỉ trả đúng bucket yêu cầu.
- Page vượt giới hạn vẫn giữ đúng `totalElements`.
- Scope `WAREHOUSE` không trả location và scope `LOCATION` không trộn bucket kho.

## 9. Đối chiếu toàn bộ query của inventory-report cũ

Hai service cũ gọi tám nhóm query giao dịch và hai query snapshot. Module mới không gọi lại các query
này; bảng tổng hợp tháng đã hấp thụ kết quả nghiệp vụ của chúng theo command tăng/giảm.

| Query cũ | Mục đích | Cách warehouse_monthly_summary thay thế |
|---|---|---|
| `loadInboundK[ByFilter]` | GR, lấy lượng/tiền từ `lot_history`, DECREASE mang dấu âm | `item_warehouse_history.command` tạo lượng tăng; nhánh GR trong `money_movement` tạo giá trị tăng. Cặp GR và DOCUMENT-CANCEL bị loại cả hai theo nghiệp vụ đã chốt. |
| `loadOutboundAlertK[ByFilter]` | GI hàng AVERAGE, query cũ phụ thuộc `pricing_period_balance` | Summary định giá phần giảm AVERAGE bằng WAC tháng và lưu `export_amount`; báo cáo chỉ đọc số đã chốt. |
| `loadOtherOutboundK[ByFilter]` | GI hàng không AVERAGE | STANDARD_COST lấy snapshot cost của lớp xuất; MANUAL_SPECIFIC_COST lấy giá vốn thủ công; FIFO/LIFO/FEFO/LOT lấy giá lịch sử lô. Query cũ bản filter đang nhân `ppb.average_cost` dù nhánh này là non-AVERAGE; báo cáo mới không kế thừa sai lệch đó. |
| `loadAdjustment[ByFilter]` | ADJ-IN/ADJ-OUT thường | History quyết định lượng tăng/giảm; money query đảo chiều đúng cho `DOCUMENT-CANCEL`. |
| `loadStockTakeAdjustment[ByFilter]` | ADJ phát sinh từ kiểm kê | Cùng được hấp thụ theo command. Query cũ nạp cả adjustment thường và adjustment kiểm kê rồi deduplicate ở Java, có nguy cơ chọn dòng tùy thứ tự. |
| `loadTransfer[ByFilter]` | Điều chuyển SOURCE/TARGET | Summary đọc trực tiếp `lot_transaction`: SOURCE giảm, TARGET tăng và cùng giá trị. Query cũ bắt buộc join `inv_transaction`, trong khi transfer có case chỉ có `lot_transaction`. |
| `loadLotSplit[ByFilter]` | Tách lô giảm/tăng | Summary đọc `lot_history.action='SPLIT'`, giữ nguyên giá trị lô; tổng kho tự triệt tiêu nếu nguồn/đích cùng bucket. |
| `loadTransferMerge[ByFilter]` | Gộp lô giảm/tăng | Summary đọc `lot_history.action='MERGE'`, giữ nguyên giá trị lô. |
| `findOnHandSnapshotBefore` | Ghi đè tồn đầu cho hàng AVERAGE từ history | Summary dùng `closing` tháng trước làm `opening` tháng sau theo đúng từng bucket kho/vị trí, không quét lại và không cộng lẫn hai cấp. |
| `findLatestAverageCostsBefore` | Lấy giá bình quân cấp item-site để tính tiền đầu kỳ | Summary lưu giá trị theo từng kho/vị trí; tránh lỗi dùng một WAC chung của site cho các kho có giá nhập khác nhau. |

### Khác biệt dấu và cách trình bày

Query cũ mang giao dịch giảm dưới dạng số âm, sau đó service dùng `abs()` để hiển thị xuất và cộng số âm
vào tồn cuối. Summary lưu `import` và `export` đều là số dương; báo cáo mới tính rõ ràng:

```text
closing = opening + import - export
```

Cặp GI–DOCUMENT-CANCEL và GR–DOCUMENT-CANCEL được loại cả hai phía, kể cả khi hai chứng từ nằm ở
hai tháng khác nhau; chúng không tạo nhập/xuất giả trong báo cáo. Điều chuyển `TRN`/`TRANSFER` luôn nằm ở
nhóm giá trị xuất cố định: SOURCE giảm, TARGET tăng và hai vế giữ cùng giá trị. Vì vậy cơ cấu cột
nhập/xuất theo từng tháng có thể khác query cũ, nhưng tồn cuối và giá trị cuối phải đúng diễn biến kho.

### Những lỗi cũ không được mang sang

- Hai nhánh query có/không có filter không cùng nguồn giá GI AVERAGE: nhánh không filter ưu tiên
  `lot_transaction.unit_cost` rồi mới dùng `item_site_history`, trong khi nhánh filter lấy
  `pricing_period_balance.average_cost`. Cùng một kỳ và cùng bộ lọc vì thế có thể trả hai giá trị khác nhau.
- `loadAdjustment` để lượng và tiền `ADJ-OUT` dương, còn `loadStockTakeAdjustment` lại đổi chúng sang âm;
  service cũ phải suy luận dấu theo loại giao dịch và deduplicate nên kết quả phụ thuộc nhánh query được giữ lại.
- Deduplicate bằng `(transactionCode, lotId, itemId, siteId, warehouseId)` có thể làm mất nhiều dòng cùng lô.
- Điều chuyển chỉ có `lot_transaction` có thể bị mất do inner join `inv_transaction`.
- Nhánh non-AVERAGE bản filter vẫn dùng `pricing_period_balance.average_cost`.
- Snapshot đầu kỳ cộng các dòng kho/vị trí có nguy cơ trộn hai cấp.
- WAC đầu kỳ cấp site làm sai báo cáo đứng riêng từng kho.
- Query tải toàn bộ giao dịch về Java rồi mới group, không phù hợp dữ liệu hàng triệu dòng.

### Giới hạn có chủ đích

`warehouse_monthly_summary` chỉ lưu tổng tăng và tổng giảm, không lưu riêng các cột điều chỉnh,
điều chuyển, tách và gộp. Vì vậy báo cáo mới là báo cáo nhập-xuất-tồn tổng hợp. Nếu cần báo cáo chi tiết
từng loại chuyển động như `inventory-report-detail` cũ, phải mở rộng fact/summary riêng; không được quay
lại quét toàn bộ bảng giao dịch trong API báo cáo tổng hợp này.
