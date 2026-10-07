# Bảng kê phiếu xuất

API `POST /report-v2/goods-issues` phân trang theo `inv_header`, không phân trang theo dòng chi tiết.
API `POST /report-v2/goods-issues/export` trả toàn bộ phiếu theo cùng bộ lọc, không nhận `page`, `size`.

## Cấu trúc kết quả

- Một phần tử `content` là một phiếu xuất (`inv_header`).
- `transactions` chứa toàn bộ `inv_transaction` của phiếu nằm trên trang hiện tại.
- Mỗi transaction có hai mảng độc lập `debitAccounts`, `creditAccounts` lấy từ `inv_accounting`.
- Mỗi transaction có mảng `lots` lấy từ `lot_transaction`; `lotId` nối đúng `lot_master` để trả mã lô xuất.

Việc tổng hợp tài khoản và lô được thực hiện độc lập trước khi nối vào transaction. Cách này tránh phép nhân dòng `số lô x số tài khoản`, vốn làm sai số lượng và thành tiền khi dữ liệu lớn.

## Phạm vi nghiệp vụ

- Mặc định lấy `GI`, `ADJ-OUT`, `TRANSFER`.
- Mặc định loại `GI-RET` vì đây là luồng trả lại làm tăng tồn; truyền `includeReturns=true` khi cần đối soát.
- `TRANSFER` chỉ đọc các `lot_transaction` vế `SOURCE`. Bộ lọc mã lô và từ khóa cũng chỉ xét lô nguồn,
  nên một lô chỉ tồn tại ở đích không thể làm xuất hiện sai phiếu trong bảng kê xuất.
- Phiếu `DOCUMENT-CANCEL` đảo dấu số lượng và thành tiền xuất.

Các trạng thái đối soát hạch toán: `BALANCED`, `MULTIPLE_ACCOUNTS`, `UNBALANCED`, `MISSING`,
`NOT_APPLICABLE`. Điều chuyển cùng nhà máy không phát sinh Nợ/Có nên trả `NOT_APPLICABLE`;
điều chuyển khác nhà máy vẫn bắt buộc đủ và cân bằng hai vế.

Endpoint export không phân trang; với khoảng ngày rộng, client nên truyền bộ lọc ngày để tránh response quá lớn.
