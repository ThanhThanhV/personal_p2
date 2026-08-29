# Bảng kê phiếu nhập

## API

- Tìm kiếm phân trang: `POST /report-v2/goods-receipts?page=0&size=10`.
- Export toàn bộ theo cùng bộ lọc: `POST /report-v2/goods-receipts/export`.
- API export trả `List<GoodsReceiptReportHeader>` và không nhận `page`, `size`.

## Cấu trúc dữ liệu trả về

API phân trang theo phiếu (`header`). Mỗi phiếu chứa toàn bộ `details` là các giao dịch/lô
thuộc phiếu trong cùng response. UI không cần và không được phụ thuộc vào một API chi tiết khác.

Các bộ lọc theo vật tư, lô, kho và tài khoản dùng để chọn phiếu. Khi một phiếu khớp, API trả toàn
bộ detail của phiếu đó để tổng header và nội dung chứng từ không bị cắt mất một phần.

Một dòng `detail` giữ các mảng `materialAccounts` và `counterpartAccounts`. Cách này không nhân
bản ghi vật tư khi một giao dịch có nhiều tài khoản Nợ/Có, đồng thời vẫn trả đủ dữ liệu để UI ghép báo cáo.

## Mapping đã chốt

| Cột nghiệp vụ | Nguồn/field response | Ghi chú |
| --- | --- | --- |
| Ngày ct | `inv_header.document_date` / `documentDate` | Thuộc header |
| Mã ct | `inv_header.code` / `documentCode` | Mã chứng từ kho |
| Số ct | `inv_header.document_no` / `documentNumber` | Số chứng từ hiển thị |
| Chứng từ GL | `inv_header.invoice_no` / `glDocumentNumber` | Không phải mã chứng từ kho |
| Diễn giải | `inv_header.description`, dòng giao dịch / `description` | Có ở header và detail |
| Nhà máy | `inv_transaction.site_id` hoặc `lot_transaction.site_id` đích / `siteId`, `siteCode`, `siteName` | Có output và bộ lọc `siteIds` |
| Loại vật tư | `item.goods_type_id`, `category` / `goodsType*` | Không đồng nhất với Ngành hàng |
| Nhóm vật tư | `item.goods_group_id`, `category` / `goodsGroup*` | Bộ lọc và thông tin bổ sung |
| Mã/Tên vật tư | `item.code`, `item.name` / `itemCode`, `itemName` | Thuộc detail |
| Đvt | đơn vị giao dịch / `unit` | Thuộc detail |
| Lô | `lot_master.code` / `lotCode` | Không được hiểu là Serial |
| Số lượng | giao dịch nhận kho / `quantity` | Thuộc detail |
| Giá | giá giao dịch / `unitCost` | Thuộc detail |
| Tiền | giá trị giao dịch / `amount` | Không cộng lặp cả hai vế Nợ/Có |
| Kho nhập | kho của dòng nhận / `warehouse*` | Với điều chuyển là kho đích |
| Vị trí kho | vị trí của dòng nhận / `locationId`, `locationCode`, `locationName` | Null khi giao dịch quản lý ở cấp kho |
| Kho xuất | kho nguồn điều chuyển / `transferWarehouse*` | Chỉ có với nghiệp vụ điều chuyển |
| TK vật tư | `inv_accounting` vế `DEBIT` cơ sở / `materialAccounts` | Áp dụng GR/ADJ-IN |
| TK đối ứng | `inv_accounting` vế `CREDIT` cơ sở / `counterpartAccounts` | Áp dụng GR/ADJ-IN |

## Quy ước chứng từ hủy

- `ref_type = 'DOCUMENT-CANCEL'` xác định đây là chứng từ hủy.
- Khi đó, `ref_code` là mã chứng từ bị hủy và được trả ở `canceledDocumentCode`.
- Với các `ref_type` khác, API không trả `ref_code` dưới một field tham chiếu chung.
- `cancellationDocument` cho UI biết rõ ý nghĩa của `canceledDocumentCode`.
- Dòng của chứng từ hủy được đảo dấu `quantity` và `amount`; phiếu gốc và phiếu hủy vì vậy triệt
  tiêu khi tổng hợp phát sinh. `unitCost` vẫn giữ số dương để thể hiện đơn giá gốc.
- Dòng điều chuyển đọc `lot_transaction` đích/nguồn ở status `1` hoặc `5`. Dữ liệu beta xác nhận
  chứng từ TRN đã duyệt vẫn lưu cặp `source`/`target` ở status `5`.
- Với `TRANSFER`, báo cáo ghép từng TARGET với SOURCE cùng `ref_code`. Điều chuyển cùng nhà máy trả
  `accountingStatus=NOT_APPLICABLE` và `accountingBalanced=false`; khác nhà máy vẫn phải có đủ Nợ/Có
  và cân bằng. Việc khử trùng `inv_transaction_id` bảo đảm nhiều cặp lô không nhân số tiền hạch toán.

## Tổng số lượng theo phiếu

- Nếu mọi detail có cùng đơn vị (không phân biệt hoa/thường), `totalQuantity` là tổng số lượng.
- Nếu phiếu có nhiều đơn vị, `mixedUnits=true` và `totalQuantity=null`; không cộng các đại lượng
  khác đơn vị thành một con số gây hiểu nhầm.

## Các cột tạm thiếu, chưa đưa vào DTO

Các cột dưới đây chưa có mapping nguồn dữ liệu được chốt. Chúng được chủ động bỏ khỏi DTO và
Swagger để UI không đọc nhầm một field gần giống thành dữ liệu nghiệp vụ chính thức:

- Mã khách
- Tên khách
- Ngành hàng
- Nhãn hàng
- Serial
- Mã nx
- Vụ việc
- Bộ phận
- Số lsx
- Hợp đồng

Không tự suy diễn các cột trên từ `tags`, `data`, `vendorId`, `CoElement`, mã lô hoặc các field
tham chiếu khác. Chỉ bổ sung DTO/query sau khi có mapping bảng và quy tắc nghiệp vụ được xác nhận.

## Bộ lọc chưa triển khai

- Khách hàng: chưa có mapping cho mã/tên khách.
- Chi tiết lô Có/Không: response hiện luôn trả chi tiết giao dịch/lô để UI có đủ dữ liệu; chưa có
  chế độ gộp dòng phía database.
- Các cột tạm thiếu nêu trên: chưa cung cấp bộ lọc tương ứng.

## Lưu ý dữ liệu lớn

- Phân trang áp dụng theo phiếu, còn `details` của mỗi phiếu luôn được trả đầy đủ.
- Mặc định lấy 10 phiếu/trang và giới hạn tối đa 50 phiếu/trang vì một phiếu có thể có khoảng
  1.000 giao dịch. UI nên dùng `size` nhỏ khi khoảng ngày rộng.
- Query chỉ tổng hợp JSON tài khoản cho các header đã vào trang, không tổng hợp trước cho toàn bộ
  chứng từ của công ty.
- Query luôn trả đúng `totalElements`, kể cả khi client yêu cầu một trang nằm sau trang cuối.
- Khi không truyền `keyword`, query bỏ qua biểu thức tìm kiếm ghép chuỗi để giảm CPU.
- Endpoint export không phân trang; với khoảng ngày rộng, client nên truyền bộ lọc ngày để tránh response quá lớn.
- Dòng dùng để lọc header là `NOT MATERIALIZED`; sau khi phân trang, query chỉ nạp detail của các
  header trong trang vào một CTE `MATERIALIZED` và tái sử dụng cho tổng phiếu, tài khoản và output.
  Nhờ vậy tập giao dịch lớn không bị đọc lại nhiều lần ở các nhánh sau phân trang.
