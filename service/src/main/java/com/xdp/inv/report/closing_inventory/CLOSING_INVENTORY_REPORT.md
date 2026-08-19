# Báo cáo tồn cuối theo kho V2

## API

```http
POST /report-v2/closing-inventory?page=0&size=50
POST /report-v2/closing-inventory/export
cid: <company id>
uid: <requester>
```

Payload kế thừa bộ lọc của `InventoryBalanceReportRequest` và bổ sung `fromDate`, `toDate`
theo định dạng `yyyy-MM-dd`. `toDate` được hiểu là hết ngày và báo cáo hỗ trợ cả ngày giữa tháng.
Vì kết quả chỉ là tồn cuối, `fromDate` dùng để mô tả/kiểm tra kỳ; công thức tồn chỉ phụ thuộc `toDate`.
Không cần truyền `includeZeroRows`: báo cáo luôn trả cả dòng tồn 0 để xác định mặt hàng còn hay đã hết.

## Nguồn dữ liệu độc lập

Query riêng nằm tại `report/closing_inventory/sql/closing_inventory_report.sql`, đọc snapshot lũy kế
gần nhất trong `item_warehouse_history`, giá vốn tại `item_site_history` và master data. Báo cáo không gọi `/report-v2/inventory`, vì vậy
thay đổi engine báo cáo nhập-xuất-tồn không ảnh hưởng luồng này.

Query luôn lấy đủ các kho thuộc nhà máy để tính giá bình quân trước. Bộ lọc kho được áp dụng
sau bước phân bổ, nhờ đó xem riêng một kho vẫn dùng đúng giá bình quân của toàn nhà máy.

Thứ tự xác định thời điểm cuối: `toDate` → `asOf` → cuối `toMonth` → cuối `fromMonth`
→ tháng đã chốt gần nhất. Khi có cả `fromDate` và `toDate`, hệ thống từ chối nếu đầu kỳ lớn hơn cuối kỳ.

Query không cộng lại toàn bộ giao dịch trong khoảng. Nó dùng `DISTINCT ON` để lấy đúng trạng thái
lũy kế cuối cùng trước `toDate` của mỗi `item_warehouse_id`, nên khoảng báo cáo kéo dài nhiều năm
không làm số phép tính tăng tuyến tính theo số tháng.

## Quy tắc định giá

Với item `AVERAGE`, hệ thống hiện định giá xuất ở cấp nhà máy. Vì vậy giá trị thô
`nhập - xuất` tại một kho có thể âm/dương nhưng tổng các kho vẫn đúng. Báo cáo này:

1. Giữ số lượng tồn cuối theo từng kho.
2. Gom `closingQty` và `closingAmount` theo `site + item + base unit`.
3. Tính `siteAverageCost = siteClosingAmount / siteClosingQty`.
4. Phân bổ `warehouseClosingAmount = warehouseClosingQty * siteAverageCost`.
5. Kho hết số lượng luôn có giá trị bằng 0.
6. Phần dư làm tròn được đưa vào kho còn tồn lớn nhất để tổng kho khớp tuyệt đối tổng nhà máy.

`rawWarehouseAmount` và `valuationAdjustment` được trả để đối chiếu:

```text
valuationAdjustment = closingAmount - rawWarehouseAmount
SUM(valuationAdjustment theo site/item/unit) = 0
```

Item không dùng `AVERAGE` giữ nguyên giá trị theo engine tồn kho hiện có.
