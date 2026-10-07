# Ma trận dữ liệu nhập – xuất – tồn V2

## 1. Phân định hai nguồn dữ liệu

`warehouse_monthly_summary` là checkpoint đã chốt theo tháng. Bảng này phù hợp để lấy số dư cuối kỳ cũ
và làm số dư đầu kỳ cho tháng tiếp theo, nhưng không được dùng làm nguồn duy nhất của báo cáo khi tháng
hiện tại chưa chạy job hoặc khi phát sinh mới sau lần chốt.

| Phạm vi | Nguồn sử dụng | Lý do |
|---|---|---|
| Tháng quá khứ đã `closed` | `warehouse_monthly_summary` | Đã tính và chốt đủ lượng, giá trị theo bucket kho/vị trí |
| Tồn đầu tháng hiện tại | `closing_qty`, `closing_amount` của tháng đã chốt liền trước | Không phải quét lại toàn bộ lịch sử |
| Phát sinh tháng hiện tại | Header trạng thái 1 và các transaction/history trạng thái khác 0 | Phải nhìn thấy dữ liệu ngay cả khi job tháng chưa chạy |
| Tồn cuối tại thời điểm xem | Tồn đầu checkpoint + tăng realtime - giảm realtime | Phản ánh đúng dữ liệu đang diễn ra |

Báo cáo V2 phải ghép hai nguồn và tuyệt đối không cộng lại giao dịch của tháng đã đọc từ summary.

Endpoint thống nhất cho giao diện:

```http
POST /report-v2/inventory?page=0&size=50
cid: <companyId>
uid: <requester>
Content-Type: application/json
```

## 2. Khóa của một bucket tồn

```text
companyId + siteId + warehouseId + locationType + locationId + itemId + unit
```

- `locationId = null`: tồn trực tiếp tại kho.
- `locationId != null`: tồn tại một vị trí cụ thể.
- Giá bình quân được tính độc lập theo bucket, không lấy giá chung của `item_site`.

## 3. Ma trận ví dụ hai kho

Hàng `SP-A` tại cùng nhà máy, nhưng Kho B và Kho C là hai bucket độc lập.

| Ngày | Kho | Nghiệp vụ | SL | Đơn giá | Thành tiền | Chiều |
|---|---|---|---:|---:|---:|---|
| 05/01 | B | Nhập GR | 10 | 10.000 | 100.000 | Tăng |
| 10/01 | B | Xuất GI AVERAGE | 4 | 10.000 | 40.000 | Giảm |
| 07/01 | C | Nhập GR | 20 | 20.000 | 400.000 | Tăng |
| 15/01 | C | Xuất GI AVERAGE | 5 | 20.000 | 100.000 | Giảm |
| 05/02 | B | Nhập GR | 6 | 15.000 | 90.000 | Tăng |
| 12/02 | B | Xuất GI AVERAGE | 2 | 12.500 | 25.000 | Giảm |
| 18/02 | C | Trả NCC `GI_RET` | 3 | 20.000 | 60.000 | Giảm theo giá gốc |

### Checkpoint tháng 01

| Kho | Đầu SL | Đầu tiền | Nhập SL | Nhập tiền | Xuất SL | Xuất tiền | Cuối SL | Cuối tiền | Giá TB cuối |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| B | 0 | 0 | 10 | 100.000 | 4 | 40.000 | 6 | 60.000 | 10.000 |
| C | 0 | 0 | 20 | 400.000 | 5 | 100.000 | 15 | 300.000 | 20.000 |

### Tháng 02 đang chạy realtime

| Kho | Đầu SL từ T01 | Đầu tiền từ T01 | Nhập SL | Nhập tiền | Xuất SL | Xuất tiền | Cuối SL tạm tính | Cuối tiền tạm tính |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| B | 6 | 60.000 | 6 | 90.000 | 2 | 25.000 | 10 | 125.000 |
| C | 15 | 300.000 | 0 | 0 | 3 | 60.000 | 12 | 240.000 |

Kho B tháng 02:

```text
WAC xuất = (60.000 + 90.000) / (6 + 6) = 12.500
closingQty = 6 + 6 - 2 = 10
closingAmount = 60.000 + 90.000 - 25.000 = 125.000
```

Kho C trả nhà cung cấp dùng đúng giá gốc của lô, không dùng WAC của Kho B hoặc `item_site`.

## 4. Ma trận nghiệp vụ

| Nghiệp vụ | Tăng | Giảm | Giá trị |
|---|---|---|---|
| GR | Lượng nhập | 0 | Giá nhập thực tế |
| GR + hủy GR | Loại cả cặp | Loại cả cặp | Loại cả cặp kể cả khác tháng |
| GI AVERAGE | 0 | Lượng xuất | WAC đúng kho/vị trí |
| Hủy GI | Khôi phục lượng | 0 | Khôi phục giá trị GI gốc |
| GI FIFO/LOT | 0 | Lượng xuất | Giá thực tế của lô |
| GI_RET | 0 | Lượng trả | Giá gốc của lô/chứng từ nhập |
| ADJ-IN | Lượng điều chỉnh | 0 | Giá trị điều chỉnh tăng |
| ADJ-OUT | 0 | Lượng điều chỉnh | WAC hoặc giá lô theo phương pháp giá |
| Hủy điều chỉnh | Đảo chiều chứng từ gốc | Đảo chiều chứng từ gốc | Đảo đúng giá trị gốc |
| TRANSFER SOURCE | 0 | Lượng rời nguồn | Giá trị mang khỏi nguồn |
| TRANSFER TARGET | Lượng vào đích | 0 | Bằng giá trị SOURCE |
| SPLIT/MERGE | Theo command | Theo command | Giữ giá trị thực tế của lô |

## 5. Công thức kiểm soát

```text
closingQty = openingQty + importQty - exportQty
closingAmount = openingAmount + importAmount - exportAmount
openingAverageCost = openingAmount / openingQty
closingAverageCost = closingAmount / closingQty
```

Khi lượng bằng 0, giá trị và giá bình quân phải được đưa về 0. Trong quá trình tính không làm tròn;
chỉ định dạng ở lớp hiển thị.

## 6. Ba trường hợp bắt buộc của báo cáo V2

| Trường hợp | Cách đọc |
|---|---|
| Chỉ xem các tháng đã chốt | Đọc summary, đầu kỳ tháng đầu + tổng nhập/xuất + cuối kỳ tháng cuối |
| Xem riêng tháng hiện tại | Lấy closing tháng trước làm opening, cộng phát sinh realtime từ đầu tháng đến thời điểm xem |
| Xem từ tháng cũ đến hiện tại | Đọc summary đến hết tháng trước, sau đó nối duy nhất phần realtime tháng hiện tại |

Nếu thiếu checkpoint tháng liền trước tháng realtime, API mặc định opening bằng 0 và vẫn tổng hợp các movement trong kỳ.
Trong trường hợp này tồn cuối hoặc giá trị tồn có thể âm nếu kỳ chỉ có nghiệp vụ xuất.

Dataset báo cáo được lấy bằng một statement SQL duy nhất gồm checkpoint, movement theo tháng, master data và
toàn bộ điều kiện tìm kiếm. Phần WAC tuần tự và định dạng response được xử lý tại Java.
