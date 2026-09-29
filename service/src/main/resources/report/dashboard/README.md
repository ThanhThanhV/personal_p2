# Bản đồ SQL dashboard kho

Mỗi file `.sql` là **một câu query độc lập** để copy vào BI; không cần chạy file
khác trước. “Đi cùng” bên dưới nghĩa là các chart/KPI thuộc cùng một cụm hiển thị,
không phải quan hệ phụ thuộc SQL.

## SQL nào đi với SQL nào?

| Cụm dashboard | SQL nên đặt cùng nhau | Vai trò và cột trả về |
| --- | --- | --- |
| Tổng quan tồn kho | [Chi tiết theo kho và vật tư](inventory/inventory_dashboard_detail.sql) + [Tổng tồn](inventory/inventory_dashboard_total.sql) | Bảng chi tiết trả `Kho`, `Vật tư/hàng hóa`, `Số lượng tồn kho`, `Giá trị tồn kho`; thẻ tổng trả hai chỉ tiêu sau. Chi tiết là **top 100 theo số lượng**, tổng cộng toàn bộ dữ liệu đã lọc, không chỉ top 100. |
| KPI tồn kho riêng | [Số lượng tồn](inventory/inventory_quantity_kpi.sql) + [Giá trị tồn](inventory/inventory_value_kpi.sql) | Mỗi file trả một thẻ: `SỐ LƯỢNG HÀNG TỒN KHO` hoặc `SUM(inventory_value)`. Hai giá trị này trùng ý nghĩa với hai cột tương ứng của **Tổng tồn** khi dùng cùng bộ lọc và cùng thời điểm đọc. Chỉ chọn một cách trình bày để tránh hiển thị KPI lặp. |
| Tỷ lệ hàng tồn kho theo kho | [Giá trị theo kho](inventory/inventory_warehouse_value.sql) | `warehouse`, `SUM(inventory_value)`; sắp xếp giá trị giảm dần, tối đa 100 kho. SQL trả giá trị tuyệt đối, phần trăm của biểu đồ tròn do BI tính trên các kho được hiển thị. |
| Thiết lập dự phòng hàng tồn kho | [Giá trị và giữ chỗ](inventory_group/inventory_group_value_reserve.sql) + [Tỷ lệ giữ chỗ](inventory_group/inventory_group_reserve_ratio.sql) | Cùng chiều `Nhóm sản phẩm`. File thứ nhất trả `Hàng tồn kho`, `Dự phòng hàng tồn kho`; file thứ hai trả `% Dự phòng hàng  tồn kho` = giá trị giữ chỗ / giá trị tồn. “Dự phòng” ở đây **là hàng giữ chỗ**, không phải dự phòng giảm giá kế toán. |
| Giá trị tồn theo nhóm | [Giá trị theo nhóm](inventory_group/inventory_group_stock_value.sql) | `group`, `Giá trị tồn kho`; về ý nghĩa, giá trị này tương ứng cột `Hàng tồn kho` ở cụm trên khi cùng bộ lọc. Dùng cho chart riêng nếu không cần hiển thị hàng giữ chỗ. |
| Doanh số bán hàng và tỷ lệ hàng tồn kho | [Số lượng bán](inventory_sales/inventory_group_sales_quantity.sql) + [Tỷ lệ tồn/bán](inventory_sales/inventory_group_stock_sales_ratio.sql) | Cùng chiều `Nhóm sản phẩm`. File thứ nhất trả `Số lượng bán` ròng (không phải doanh thu tiền); file thứ hai trả `Tỷ lệ tồn kho` = số lượng tồn hiện tại / số lượng bán ròng. Tỷ lệ là số thập phân: `0.5` nghĩa là 50%; mẫu số bằng 0 trả `NULL`. |

## Phạm vi và tham số chung

- `:companyId` bắt buộc, lấy từ tenant đã phân quyền. `:type`, `:warehouse`,
  `:site` là text tùy chọn; `NULL` hoặc chuỗi rỗng nghĩa là không lọc.
- `:type` tìm gần đúng theo mã hoặc tên của **loại hàng** (`goods-type`) **hoặc**
  **nhóm hàng** (`goods-group`). `:warehouse` và `:site` tìm gần đúng theo mã
  hoặc tên tương ứng. Các file trong cùng một cụm phải được bind cùng giá trị lọc.
- Báo cáo tồn chỉ đọc `item_warehouse.location_id IS NULL` và lô cùng cấp kho.
  Bucket `warehouse_id + location_id` là cấp vị trí **riêng**, không được gom lên
  bucket chỉ có `warehouse_id`. Báo cáo bán chỉ tính giao dịch có history cấp kho.
- **Chưa có bộ lọc ngày:** tồn và hàng giữ chỗ là số dư lúc chạy SQL; số lượng bán
  là lũy kế giao dịch bán đã duyệt (GI-SO/GI-POS/SI trừ SR). Do đó tỷ lệ tồn/bán
  hiện là *tồn hiện tại / bán lũy kế*, không phải tỷ lệ của một tháng. `LIMIT`
  của bảng/chart chỉ giới hạn số nhóm trả về, không thay thế lọc thời gian.
- Giá trị tồn của phương pháp bình quân dùng giá hiện tại; các phương pháp theo
  lô dùng lô/giá gốc hoặc snapshot giá chuẩn. Fallback khi thiếu dữ liệu giá là
  ước tính, cần đối soát nếu dùng làm số kế toán. Hai lần chạy SQL riêng có thể
  lệch nhau nếu phát sinh giao dịch ở giữa.

Muốn dashboard theo `fromDate`–`toDate` và tồn đầu kỳ từ
`warehouse_monthly_summary`, cần thay cơ chế truy vấn của các file trên; không
thể chỉ thêm điều kiện ngày vào số dư master hiện tại.
