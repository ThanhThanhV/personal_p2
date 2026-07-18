# Report và Warehouse Monthly Summary

Tài liệu này ghi lại thiết kế đang dùng cho module `report`, nguồn dữ liệu tồn kho và cách vận hành `WarehouseMonthlySummaryService`. Khi thay đổi handler, bảng lịch sử hoặc cách tính giá, phải rà lại tài liệu và các query liên quan.

## 1. Module report

Module Gradle `report` chứa toàn bộ báo cáo mới, nhưng endpoint vẫn giữ tiền tố `/report-v2` để không xung đột API cũ. Controller dùng chung là `ReportController`.

Các API hiện có:

- `POST /report-v2/inventory-report`: báo cáo nhập xuất tồn tổng hợp.
- `POST /report-v2/inventory-report-detail`: báo cáo nhập xuất tồn chi tiết theo loại nghiệp vụ.
- `POST /report-v2/item-history-report`: lịch sử hàng hóa.

`page`, `size`, `sort` truyền bằng query parameter qua `Pageable`; điều kiện nghiệp vụ truyền trong request body. Điều kiện chung gồm `reportDate` hoặc `fromDate`/`toDate`, `siteCodes`, `warehouseCodes`, `itemCodes`. Item history bổ sung `lotCodes`, `transactionCodes`, `canceled`.

`InventoryReportRequest.useMonthlySummary` là cờ do client truyền:

- `false` hoặc `null`: tính tồn đầu bằng toàn bộ lịch sử như báo cáo cũ.
- `true`: lấy tồn cuối của tháng trước từ `warehouse_monthly_summary`, rồi chỉ cộng biến động từ đầu tháng đến `fromDate`.
- Nếu mốc tháng chưa có bản ghi active và `closed=true`, query tự quay về cách tính toàn bộ lịch sử. Không dùng cấu hình application để bật ngầm.

## 2. Nguyên tắc định danh

Khóa tổng hợp tồn là:

`companyId + siteId + warehouseId + locationId + itemId`

Các quan hệ bắt buộc:

- `warehouse.site_id` phải đúng `siteId` của giao dịch.
- location nếu có phải thuộc đúng company và warehouse.
- `locationId` và `locationCode` không được tự lấy từ warehouse.
- Khi không có location, hai trường location vẫn là `null`; riêng `locationType` được phép mang type của warehouse theo nghiệp vụ hiện tại.

## 3. Nguồn sự thật của biến động

| Nghiệp vụ | Số lượng | Giá trị |
|---|---|---|
| GR | `item_warehouse_history`; command quyết định tăng/giảm, gồm cả dòng đảo khi hủy | `lot_history.total_amount` |
| GI | `item_warehouse_history` | `lot_history.quantity * lot_transaction.unit_cost`; fallback `lot_history.unit_cost` |
| ADJ-IN/ADJ-OUT | `item_warehouse_history` | `lot_history.total_amount` |
| TRN | `item_warehouse_history` tại nguồn và đích | `lot_transaction.quantity * unit_cost` tại source/target |
| SPLIT/MERGE | `lot_history` vì nghiệp vụ không ghi `item_warehouse_history` | `lot_history.total_amount` |

Mọi khoảng thời gian dùng dạng nửa mở `[fromDate, toDate)`. Với ngày kết thúc người dùng truyền, service đổi thành đầu ngày kế tiếp để lấy đủ toàn bộ ngày.

GI phải ưu tiên `lot_transaction.unit_cost` vì handler đã xác định giá xuất thực tế theo AVERAGE/FIFO/LIFO/FEFO/LOT tại thời điểm xuất. Không lấy một lịch sử giá tương lai. Việc nối lot transaction phải gồm company, inv transaction, lot, site, warehouse, location và quantity để tránh nhân dòng.

SPLIT/MERGE phải dùng `lot_history.trans_date`. Không dùng ngày của chứng từ gốc và không nối tất cả lot theo header, vì sẽ nhân số lượng khi một chứng từ có nhiều lần tách/gộp.

## 4. Chứng từ hủy

Luồng hủy GR/GI tạo một `inv_header` mới với `ref_type = 'DOCUMENT-CANCEL'`, `ref_code` trỏ tới code của chứng từ gốc và giữ ngày giao dịch của chứng từ gốc. Handler đồng thời tạo các dòng lịch sử có command đảo chiều:

- Hủy GR: `DECREASE`.
- Hủy GI: `INCREASE`.

Không loại chứng từ gốc chỉ vì trường `canceled=true`; báo cáo cũ lấy cả chứng từ gốc và chứng từ `DOCUMENT-CANCEL`, sau đó hai command triệt tiêu nhau. Với hủy GI, `lot_history.inv_transaction_id` có thể tham chiếu giao dịch gốc thay vì `inv_transaction` mới của chứng từ hủy. Vì vậy query report phải nhận diện `DOCUMENT-CANCEL` bằng `inv_header.ref_type` và ghép thêm lot, item, site, warehouse, location. Giá trị đảo của GI ưu tiên `lot_transaction.unit_cost` trên chứng từ hủy.

Monthly quantity lấy command đảo từ `item_warehouse_history`. Monthly amount của GI tìm `lot_transaction` trong cùng cancel header theo item/lot/site/warehouse/location/quantity và ưu tiên match chính xác `inv_transaction_id` nếu có.

## 5. Công thức monthly summary

Theo từng khóa tổng hợp:

```text
openingQty    = closingQty của tháng trước
openingAmount = closingAmount của tháng trước

closingQty    = openingQty + importQty - exportQty
closingAmount = openingAmount + importAmount - exportAmount
averageCost   = closingAmount / closingQty, scale 6, HALF_UP
```

Sai số tuyệt đối tối đa `0.000001` được coi là phần dư làm tròn. Khi rebuild:

- closing quantity âm quá sai số: dừng và báo lỗi.
- quantity bằng 0 nhưng amount còn lớn hơn sai số: dừng và báo lỗi, không tự che mất chênh lệch.
- quantity và amount đều chỉ còn sai số nhỏ: chuẩn hóa amount về 0.

Chỉ summary `status=1` và `closed=true` mới được dùng làm tồn đầu. Rebuild một tháng cũ sẽ đặt tất cả tháng sau thành `closed=false`; các tháng sau phải rebuild tuần tự vì số đầu kỳ đã thay đổi.

## 6. Quy trình backfill và vận hành

1. Xác định tháng đầu tiên có `lot_history` active, command `INCREASE`/`DECREASE` của company.
2. Chạy `REBUILD_MONTH` từ tháng đó, tuần tự từng tháng, không bỏ khoảng trống.
3. Chỉ bật `useMonthlySummary=true` cho báo cáo sau khi tháng ngay trước kỳ báo cáo đã `closed=true`.
4. Nếu sửa/hủy/chèn lùi giao dịch quá khứ, rebuild tháng bị ảnh hưởng rồi rebuild lại toàn bộ các tháng sau đã bị mở khóa.
5. Job đầu tháng rebuild tháng liền trước, không rebuild tháng hiện tại chưa kết thúc.

## 7. Đối soát trước khi bật production

Phải chạy trên bản sao dữ liệu thực tế hoặc staging có đủ GR, GI, ADJ, TRN, hủy, SPLIT và MERGE:

- So sánh báo cáo cùng request khi `useMonthlySummary=false` và `true`.
- So sánh tổng `closingQty` tháng cuối với tổng `item_warehouse.on_hand` theo đúng khóa, đồng thời đối soát riêng location chịu SPLIT/MERGE.
- So sánh tổng closing amount với tổng giá trị lot còn khả dụng theo phương pháp giá của item/site.
- Kiểm tra tổng tăng trừ tổng giảm của transfer trong cùng company bằng 0 khi không lọc site/kho.
- Kiểm tra riêng cặp chứng từ gốc và `DOCUMENT-CANCEL`: tổng số lượng và giá trị phải bằng 0 ở đúng item/site/warehouse/location.
- Chạy `EXPLAIN (ANALYZE, BUFFERS)` cho ba báo cáo với bộ lọc phổ biến và kỳ dài trước khi chốt index production.

Compile Java chỉ xác nhận mapping và cú pháp phía ứng dụng; native SQL vẫn cần chạy integration test trên PostgreSQL có schema thật.

## 8. Điểm cần giữ khi phát triển tiếp

- Không đổi source of truth sang `warehouse_monthly_summary` cho kỳ hiện tại; bảng này chỉ là mốc tồn đã chốt.
- Không tự fallback location sang warehouse.
- Không cộng cả `item_warehouse_history` và `lot_history` cho cùng GR/GI/ADJ/TRN; sẽ nhân đôi.
- Khi thêm nghiệp vụ làm thay đổi lot nhưng không đi qua item warehouse history, phải bổ sung nhánh riêng giống SPLIT/MERGE.
- Khi thay đổi cách handler ghi unit cost, phải cập nhật đồng thời query amount của report và summary.
- Native query lớn phải phân trang ở DB và không thực hiện truy vấn phụ theo từng dòng response.
