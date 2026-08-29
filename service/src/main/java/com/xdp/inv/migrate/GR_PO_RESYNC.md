# GR-PO resync

## Mục đích

`POST /migrate-data/gr-po/resync` đối chiếu các phiếu GR-PO đã được chuyển sang Kho. Quan hệ nguồn được xác định bằng:

- `inv_transaction.ref_id = gr_transaction.id`
- `inv_transaction.ref_header_code = gr_header.code`

API không xóa và tạo lại giao dịch Kho. ID của `inv_header`, `inv_transaction` và `lot_master` được giữ nguyên để các phiếu nhập, hủy nhập, xuất, hủy xuất và điều chuyển phía sau vẫn giữ được chuỗi trace.

## Chạy kiểm tra toàn bộ

```json
{
  "key": "vip.hieuboy",
  "check": true
}
```

Kết quả trả về số dòng đã quét, các thay đổi về quantity/unit cost/total amount và lỗi cấu trúc. Chế độ này không cập nhật dữ liệu.

## Resync toàn bộ dòng thay đổi

```json
{
  "key": "vip.hieuboy",
  "check": false
}
```

Có thể truyền `codes` để giới hạn danh sách phiếu.

## Dữ liệu được cập nhật và replay

Khi chỉ quantity hoặc giá thay đổi, hệ thống cập nhật tại chỗ:

1. `inv_transaction`, `inv_accounting`, tổng tiền `inv_header`.
2. Dòng nguồn trong `lot_history`, `lot_transaction`, `item_warehouse_history` và `ref_usage`.
3. Replay `item_warehouse_history` theo thời gian chứng từ và cập nhật `item_warehouse`.
4. Replay `lot_history` theo thời gian chứng từ và cập nhật `lot_master`.
5. Gom lại dòng nguồn `item_site_history`, replay WAC không làm tròn và cập nhật `item_site`.
6. Đồng bộ lại `PoReceivingBalance` sau khi transaction chính commit.

Mọi lịch sử đều áp dụng đúng command: `INCREASE` cho nhập/hủy xuất và `DECREASE` cho xuất/hủy nhập.

## Đối chiếu tổng tiền

API đối chiếu ở cả hai cấp:

1. Từng dòng: thử `unit_cost * quantity` trước; nếu không khớp thì thử
   `final_unit_cost * quantity`. Một trong hai giá phải bằng `gr_transaction.total_amount`.
2. Đầu phiếu: `gr_header.total_amount` phải bằng tổng `gr_transaction.total_amount`.
3. Dữ liệu Kho: `inv_header.total_amount` phải bằng tổng tiền hợp lệ nhận từ các dòng GR.

Nếu (1) hoặc (2) lệch, dữ liệu nguồn PO không nhất quán nên resync bị chặn. Nếu chỉ (3) lệch, API báo trong `headerDifferences` và cập nhật lại `inv_header.total_amount` khi `check=false`.

## Ràng buộc an toàn

Toàn bộ resync chạy trong một transaction. Nếu một dòng không hợp lệ hoặc lượng mới làm âm tồn tại bất kỳ thời điểm nào trong lịch sử kho/lô, transaction bị rollback.

Kiểm tra dependency và âm tồn được thực hiện ngay cả khi `check=true`. Nếu sau GR đã có bất kỳ
movement nào cùng item/site (GR/GI, ADJ tăng/giảm hoặc TRANSFER nguồn/đích), resync ghi dữ liệu bị
chặn và trả chi tiết phiếu phía sau. Phải xử lý các phiếu theo thứ tự mới nhất về cũ trước khi resync GR.

Khi hết hàng, resync đặt `lot_master.available = 0`, `lot_master.quantity = 0`, `lot_master.total_amount = 0` và `lot_master.status = 0`. Nếu một giao dịch hủy xuất xuất hiện sau đó làm tồn tăng lại, replay đặt `status = 1` và tính lại tổng giá trị tồn của lô.

Các thay đổi cấu trúc sau được báo trong `structuralErrors` và không tự động ghi dữ liệu:

- Thêm hoặc xóa dòng `gr_transaction` sau khi đã sync.
- Đổi item, site hoặc warehouse của dòng đã sync.
- Quantity không dương, thiếu đơn giá/tổng tiền hoặc `price * quantity != total_amount`.

Các trường hợp cấu trúc phải được xử lý theo quy trình nghiệp vụ riêng vì có thể thay đổi lot đã được nhiều chứng từ phía sau tham chiếu.
Quy trình riêng là: sửa PO trước, sau đó gọi `/migrate-data/gr-po/adjust` với toàn bộ row chênh lệch.
API adjust xác minh lại PO, hoàn tác tồn cũ và đưa phiếu INV về `status=5` để phê duyệt lại;
tuyệt đối không sửa ngược bảng PO.

## Quy trình production đề nghị

1. Gọi `check=true` và lưu response làm bằng chứng trước thay đổi.
2. Xử lý hết `structuralErrors`; chỉ tiếp tục khi bằng 0.
3. Gọi cùng payload với `check=false`.
4. Gọi lại `check=true`; `changedTransactions` phải bằng 0.
5. Chạy `/migrate-data/wac/check-differences` để đối chiếu WAC toàn cục nếu cần.
