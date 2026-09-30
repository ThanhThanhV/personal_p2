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

## Ví dụ dữ liệu thật trên dev local

Mẫu dưới đây được đọc chỉ bằng `SELECT` từ dev local, tenant
`company_id = 137`. Chỉ lấy bucket cấp kho, tức `item_warehouse.location_id IS NULL`.
Các ID dài là ID nội bộ; mã và tên là dữ liệu để đối chiếu trên dashboard.

| Mã vật tư | Tên vật tư | Cách tính giá | Site | Kho | Số lượng cấp kho | Giá nguồn |
| --- | --- | --- | --- | --- | ---: | ---: |
| `IP_ZIMJI_001` | Iphone 10 Pro Max | `FIFO` | `NM_HP_01` – Nhà máy Hùng Thắng | `WH_HP_01` – Kho Văn Úc | 20 BAO | Lô `677119359640064`: 20 × 1.000.000 |
| `FB-BEV_000368` | Rượu nếp truyền thống Việt Nam | `MOVING_AVERAGE` | `06QTGINZA` – 06QT-GINZA | `GZSAK0101` – Kho sake mới | 5 CAI | `item_site.average_cost = 44.285,714286` |
| `TPS-000377` | Komucha cam đào sả | `AVERAGE_PERIOD` | `06QTGINZA` – 06QT-GINZA | `MLBEP0101` – Kho bếp Mellow SiX | 100 CHAI | `item_site.average_cost = 22.000` |

### Một dòng được tính tiền như thế nào?

**FIFO – Iphone 10 Pro Max**

Nguồn:

```text
item_warehouse
  company_id = 137
  site_id = 677102219674880
  warehouse_id = 677102509389056
  item_id = 643885243717376
  location_id IS NULL
  on_hand = 20

item.pricing_method = FIFO

lot_master
  lot_id = 677119359640064
  available = 20
  unit_cost = 1.000.000
  location_id IS NULL
```

Công thức SQL:

```text
Giá trị tồn = SUM(lot_master.available × lot_master.unit_cost)
            = 20 × 1.000.000
            = 20.000.000
```

Ở phương pháp theo lô, SQL không lấy `item_site.average_cost` để thay giá lô.

**MOVING_AVERAGE – Rượu nếp truyền thống Việt Nam**

Nguồn:

```text
item_warehouse.on_hand = 5
item_site.average_cost = 44.285,714286
item.pricing_method = MOVING_AVERAGE
```

Công thức SQL:

```text
Giá trị tồn = item_warehouse.on_hand × item_site.average_cost
            = 5 × 44.285,714286
            = 221.428,571430
```

Nếu không có giá tại site, SQL hiện fallback lần lượt về giá công ty
`site_id = 0`, `item.last_cost`, rồi `item.standard_cost`, cuối cùng là 0.

**AVERAGE_PERIOD – Komucha cam đào sả**

```text
Giá trị tồn = 100 × 22.000 = 2.200.000
```

### Các bảng tham gia vào giá trị tồn

**Bảng nào chứa giá?** Trước hết SQL đọc `item.pricing_method`, rồi chọn đúng
nguồn giá theo bảng sau. Mọi giá ở đây là **đơn giá**; số tiền báo cáo là đơn
giá nhân số lượng, không lấy một cột “giá trị tồn kho” có sẵn.

| `item.pricing_method` | Số lượng lấy từ | Đơn giá lấy từ, theo đúng thứ tự SQL hiện tại | Công thức |
| --- | --- | --- | --- |
| `NO_COST` | `item_warehouse.on_hand` | Không lấy giá | Giá trị bằng 0 |
| `MOVING_AVERAGE`, `AVERAGE_PERIOD` | `item_warehouse.on_hand` | 1. `item_site.average_cost` của đúng `site_id`; 2. `item_site.average_cost` của `site_id = 0`; 3. `item.last_cost`; 4. `item.standard_cost`; 5. 0 | `on_hand × đơn giá được chọn` |
| `STANDARD_COST` | `lot_master.available` của từng lô còn hàng | 1. `lot_transaction.standard_cost` dương đầu tiên của lô, thuộc `inv_header.status = 1`; 2. `inv_transaction.standard_cost` của giao dịch gắn với lô; 3. `item.standard_cost`; 4. 0 | `SUM(lot.available × giá chuẩn từng lô)`. Nếu không có lô phù hợp, SQL fallback `on_hand × item.standard_cost`. |
| `FIFO`, `LIFO`, `FEFO`, `LOT`, `MANUAL_SPECIFIC_COST` và phương pháp theo lô còn lại | `lot_master.available` của từng lô còn hàng | `lot_master.unit_cost` của chính lô; NULL thì 0 | `SUM(lot.available × lot.unit_cost)`. Nếu không có lô phù hợp, SQL fallback `on_hand × item.last_cost` (NULL thì 0). |

| Bảng | Cột cụ thể | Có trực tiếp tạo ra tiền không? |
| --- | --- | --- |
| `item_warehouse` | `company_id`, `site_id`, `warehouse_id`, `item_id`, `location_id`, `unit`, `on_hand`, `allocated`, `status` | **Không chứa đơn giá**. `on_hand` là số lượng để nhân giá; `allocated` là lượng giữ chỗ. Chỉ lấy `location_id IS NULL`. |
| `item` | `pricing_method`, `last_cost`, `standard_cost`, `goods_type_id`, `goods_group_id` | Có hai **giá fallback** `last_cost` và `standard_cost`; `pricing_method` chọn nhánh công thức. |
| `item_site` | `company_id`, `site_id`, `item_id`, `unit`, `average_cost`, `status` | **Có**: `average_cost` là giá chính của bình quân. Đây là giá theo site, không có `warehouse_id`. |
| `lot_master` | `id`, `site_id`, `warehouse_id`, `item_id`, `location_id`, `unit`, `available`, `unit_cost`, `inv_transaction_id` | **Có**: `unit_cost` là giá chính của FIFO/LIFO/FEFO/LOT/MANUAL; `available` là lượng còn trong lô để nhân. |
| `lot_transaction` | `lot_id`, `standard_cost`, `create_date`, `inv_header_id` | **Có**: giá chuẩn snapshot ưu tiên cho `STANDARD_COST`. |
| `inv_transaction` | `id`, `standard_cost` | **Có**: giá chuẩn fallback của lô trong nhánh `STANDARD_COST`. `total_amount` không được SQL dashboard hiện tại dùng làm giá trị tồn. |
| `inv_header` | `id`, `status` | Không chứa giá được nhân trong công thức này; dùng để chọn snapshot giá chuẩn của chứng từ còn hiệu lực. |
| `category` | `type`, `code`, `name` | Không chứa giá; dùng cho loại/nhóm hàng và bộ lọc `:type`. |
| `site`, `warehouse` | `id`, `code`, `name` | Không chứa giá; xác định phạm vi và tên hiển thị. |

Vì `item_site.average_cost` chỉ có khóa site + item, hai kho cùng site của
một vật tư bình quân có thể dùng **cùng một đơn giá** dù số lượng mỗi kho khác
nhau. Ngược lại, hàng theo lô lấy giá riêng từ từng lô của đúng kho.

Ví dụ đọc trực tiếp trên dev local (`company_id = 137`):

| Mã vật tư | Dòng số lượng | Dòng giá được SQL chọn | Tiền ra báo cáo |
| --- | --- | --- | ---: |
| `IP_ZIMJI_001` – Kho Văn Úc | `item_warehouse.on_hand = 20`; lô `lot_master.available = 20` | `lot_master.unit_cost = 1.000.000` | 20.000.000 |
| `FB-BEV_000368` – Kho sake mới | `item_warehouse.on_hand = 5` | `item_site.average_cost = 44.285,714286` | 221.428,571430 |
| `TPS-000377` – Kho bếp Mellow SiX | `item_warehouse.on_hand = 100` | `item_site.average_cost = 22.000` | 2.200.000 |

**Lưu ý đối soát:** giá bình quân trong dashboard là giá hiện tại của
`item_site`; giá trị lịch sử/chốt kỳ cần tính từ
`warehouse_monthly_summary` và phát sinh, không thể dùng các giá hiện tại
để suy ngược. Các fallback chỉ là ước tính khi thiếu lớp giá chuẩn.

Giá trị giữ chỗ trong báo cáo dự phòng không lấy thêm một giá mới: SQL lấy
`item_warehouse.allocated / item_warehouse.on_hand` rồi nhân với giá trị tồn
cùng bucket:

```text
Giá trị giữ chỗ = Giá trị tồn × allocated / on_hand
```

Ví dụ một bucket có tồn 100, đã giữ 20 và giá trị tồn 2.200.000 thì hàng giữ
chỗ là `2.200.000 × 20 / 100 = 440.000`. Đây là giá trị hàng đang giữ chỗ,
không phải khoản dự phòng giảm giá kế toán.
