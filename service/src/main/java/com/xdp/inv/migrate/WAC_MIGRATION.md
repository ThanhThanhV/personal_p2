# WAC Migration

Tài liệu này mô tả luồng tính lại giá vốn bình quân di động (Weighted Average Cost - WAC)
trong `WacMigrationService`.

## 1. Phạm vi dữ liệu

Luồng xử lý dữ liệu theo `company_id`, `item_id` và phạm vi `site_id` do cấu hình quyết định:

- `inv_header`, `inv_transaction`: nguồn chứng từ nhập/xuất.
- `item_exchange`: hệ số quy đổi đơn vị.
- `item_site`, `item_site_history`: tồn và lịch sử WAC tại site.
- `lot_transaction`: giá xuất theo lô; chỉ cập nhật dòng có `status = 5`.

Mặc định API làm việc với `item_site_v2` và `item_site_history_v2`. Chỉ sử dụng
`useProd = true` sau khi đã chạy và đối soát thành công trên V2.

## 2. Phạm vi tính giá theo cấu hình

Trước khi quét chứng từ, service đọc bản ghi active mới nhất trong bảng `config` theo:

- `company_id` của request.
- `type = 'item_site'`.
- Giá trị JSON tại `config.type`.

Quy tắc áp dụng:

- `{"type":"SITE"}`: tính WAC riêng từng site và lưu `item_site.site_id` thực tế.
- `{"type":"COMPANY"}`: gộp giao dịch của tất cả site theo item và lưu tại
  `item_site.site_id = 0`.
- Nếu thiếu cấu hình hoặc giá trị không phải `SITE`, mặc định sử dụng `COMPANY`,
  đồng nhất với `ConfigService` hiện hữu.

Ở chế độ `COMPANY`, bộ lọc `siteIds` không được dùng để tính giá một phần vì điều đó
sẽ tạo giá công ty không đầy đủ. Mọi GR/GI của item thuộc company đều tham gia replay.

## 3. Quy đổi số lượng

Không sử dụng `inv_transaction.base_quantity` vì dữ liệu cũ có thể không được ghi nhận.
Số lượng chuẩn được tính từ `inv_transaction.quantity`:

1. Nếu `inv_transaction.unit` bằng `item_site.unit`, giữ nguyên `quantity`.
2. Nếu có chiều quy đổi trực tiếp trong `item_exchange`:

   `convertedQuantity = quantity * directRate`

3. Nếu chỉ có chiều quy đổi ngược:

   `convertedQuantity = quantity / reverseRate`

4. Nếu khác đơn vị nhưng không có hệ số hợp lệ, dừng và rollback toàn bộ transaction.

Khi có nhiều cấu hình trùng nhau, sử dụng bản active (`status = 1`) có
`modified_date` mới nhất, sau đó ưu tiên `id` lớn nhất.

## 4. Khóa tính toán

Giá nhập và số lượng được tổng hợp bằng khóa:

`(inv_header_id, item_site_id)`

Không sử dụng riêng `site_id` vì một chứng từ tại cùng site có thể chứa nhiều item.
Với cấu hình `COMPANY`, `item_site_id` trong khóa luôn trỏ đến bản ghi item-site có
`site_id = 0`, vì vậy giao dịch từ nhiều site được replay chung theo item.

## 5. Replay lịch sử WAC

Các dòng `item_site_history` được nhóm theo `item_site_id` và chạy theo:

`COALESCE(item_site_history.create_date, inv_header.create_date) ASC, history.id ASC`

Trạng thái ban đầu của mỗi item-site:

- `available = 0`
- `runningTotalAmount = 0`
- `averageCost = 0`

### 5.1. Nhập kho - INCREASE

Với số lượng chuẩn `q` và đơn giá nhập `c`:

- `availableNew = availableOld + q`
- `runningAmountNew = runningAmountOld + q * c`
- `averageCostNew = runningAmountNew / availableNew`

`last_cost` và `standard_cost` nhận đơn giá nhập gần nhất lớn hơn 0.

### 5.2. Xuất kho - DECREASE

Phiếu GI sử dụng WAC tại đúng thời điểm phát sinh:

- `c = averageCostOld`
- `availableNew = availableOld - q`
- `runningAmountNew = runningAmountOld - q * c`

Giá GI đã duyệt được đồng bộ từ dòng history tương ứng, không sử dụng
`item_site.average_cost` cuối kỳ. GI chờ duyệt (`status = 2`) có thể sử dụng WAC hiện tại.

Nếu replay làm `available < 0`, hệ thống dừng và rollback để không ghi dữ liệu WAC sai.

## 6. Phiếu hủy

- Phiếu gốc đã hủy có thể có `status = 4`.
- Phiếu hoàn có `ref_type = DOCUMENT-CANCEL` và `ref_code` trỏ tới mã phiếu gốc.
- GR hủy tạo chiều `DECREASE`.
- GI hủy tạo chiều `INCREASE`.
- Chỉ ghép cặp khi `ref_code` khớp chính xác với `code` của phiếu gốc.
- Đơn giá hoàn lấy từ phiếu gốc.

## 7. Audit và version

Đối với `item_site_history`, audit nghiệp vụ lấy theo `inv_header`:

- `create_by = inv_header.create_by`
- `create_date = inv_header.create_date`
- `update_by = inv_header.update_by`

Nếu header thiếu dữ liệu mới fallback về history/transaction cũ.

Mọi bảng được migration cập nhật đều sử dụng:

- `modified_date = NOW()`
- `version = COALESCE(version, 0) + 1`

Nhờ đó có thể xác định chính xác bản ghi vừa được cập nhật bởi lần migration gần nhất.

## 8. Dry run và rebuild V2

- `check = true`: chỉ đọc và tính toán, không seed, delete, rebuild hoặc update dữ liệu.
- `rebuildFromHeader = true`: xóa và dựng lại dữ liệu V2 của đúng `company_id` hiện tại.
- Không tác động dữ liệu V2 của tenant khác.
- Lỗi seed/rebuild không bị bỏ qua; transaction sẽ rollback.

## 9. Trình tự chạy đề nghị

1. Chạy `check = true`, `useProd = false`.
2. Sửa toàn bộ lỗi thiếu cấu hình `item_exchange` hoặc âm tồn.
3. Chạy `check = false`, `useProd = false`, có thể kết hợp `rebuildFromHeader = true`.
4. Đối soát tối thiểu các chuỗi:
   - GR → GI.
   - GR → GI → GR → GI.
   - GR → cancel GR.
   - GI → cancel GI.
   - Giao dịch có đơn vị khác base unit.
5. So sánh `item_site`, `item_site_history`, `inv_transaction`, `lot_transaction`
   và `inv_header.total_amount`.
6. Chỉ sau khi kết quả V2 đúng mới chạy `useProd = true`.

## 10. Kiểm thử

Chạy bộ test migration:

```powershell
.\gradlew.bat :service:test --tests "com.xdp.inv.migrate.*"
```

Kiểm tra định dạng diff:

```powershell
git diff --check
```
