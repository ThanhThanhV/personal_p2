# Bảng kê phiếu xuất

API `POST /report-v2/goods-issues` phân trang theo `inv_header`, không phân trang theo dòng chi tiết.

## Cấu trúc kết quả

- Một phần tử `rows` là một phiếu xuất (`inv_header`).
- `transactions` chứa toàn bộ `inv_transaction` của phiếu nằm trên trang hiện tại.
- Mỗi transaction có hai mảng độc lập `debitAccounts`, `creditAccounts` lấy từ `inv_accounting`.
- Mỗi transaction có mảng `lots` lấy từ `lot_transaction`; `lotId` nối đúng `lot_master` để trả mã lô xuất.

Việc tổng hợp tài khoản và lô được thực hiện độc lập trước khi nối vào transaction. Cách này tránh phép nhân dòng `số lô x số tài khoản`, vốn làm sai số lượng và thành tiền khi dữ liệu lớn.

## Phạm vi nghiệp vụ

- Mặc định lấy `GI`, `ADJ-OUT`.
- Mặc định loại `GI-RET` vì đây là luồng trả lại làm tăng tồn; truyền `includeReturns=true` khi cần đối soát.
- `TRN` chưa ghép vào báo cáo này vì dữ liệu điều chuyển có thể không có cùng cấu trúc `inv_header -> inv_transaction`; nên triển khai thành luồng nghiệp vụ riêng sau khi chốt quy tắc nguồn/đích.
- Phiếu `DOCUMENT-CANCEL` đảo dấu số lượng và thành tiền xuất.

Các trạng thái đối soát hạch toán: `BALANCED`, `MULTIPLE_ACCOUNTS`, `UNBALANCED`, `MISSING`.
