# Workflow kiểm kê (`inv_audit`)

`InvAuditService` giữ CRUD và API tương thích, chuyển tiếp start/cancel/finish và
callback `updateAudit` sang `InvAuditWorkflowHandler`. Chỉ dùng hai class:
handler điều phối và `InvAuditScopeValidator` dùng chung cho CRUD/workflow.
Chưa tạo handler riêng cho từng trạng thái vì các bước vẫn là cùng một nghiệp vụ.

Handler triển khai `WorkflowHandler<InvAudit>`; start/cancel/finish tuân cùng hợp
đồng với Header. `updateAudit` vẫn là callback riêng. Annotation transaction ở
implementation, facade phải gọi bean Spring; không tự khởi tạo handler hoặc dùng
self-invocation để kỳ vọng transaction mới. Không đặt transaction trên interface
hay bao ngoài finish vì sẽ làm sai thời điểm log kết quả commit.

## Luồng và transaction

| Lệnh | Thứ tự chính |
|---|---|
| `start` | `@Transactional` → khóa audit theo company/id → đọc lại → NEW/RE_OPEN → validate nguồn → gọi workflow → PENDING → save |
| `cancel` | `@Transactional` → validate status → khóa audit → đọc lại → chỉ NEW/PENDING → hủy workflow nếu đã gửi → đổi trạng thái → save |
| `finish` | RequestContextScope → log bao `TransactionTemplate` → khóa audit → đọc lại → guard PENDING/status callback → validate nguồn nếu APPROVED → update trạng thái detail bằng batch → saveAndFlush header → kết thúc transaction → log kết quả → khôi phục context |
| `updateAudit` | `@Transactional` → khóa audit → đọc lại → cập nhật cờ audit → save |

`acquireTransactionLock` yêu cầu transaction đã mở và giữ khóa đến khi transaction
kết thúc. Không chuyển khóa này ra trước `@Transactional` hoặc gọi nội bộ một
method annotation rồi kỳ vọng Spring mở transaction.

Log finish phải bao cả flush/commit: lỗi commit vẫn được ghi ERROR trong transaction
log độc lập. Không đặt annotation transaction bao ngoài method `finish` khiến log
SUCCESS được ghi trước commit nghiệp vụ.

Finish dùng `RequestContextScope` chung với Header: company/requester/requestTime
được gắn trên thread trước log/transaction, còn hiệu lực khi callback JPA flush,
commit/rollback và ghi log, rồi mới khôi phục context caller. Không giả định
RequestContext.of tự gắn ThreadLocal. Scope này không chọn tenant datasource;
tenant phải được HTTP filter hoặc biên Kafka/job chuẩn bị trước transaction.

## Kiểm tra snapshot nguồn

`InvAuditScopeValidator.validateStoredScope` kiểm tra location, detail, lô và Item
theo batch. Lô được collect trực tiếp từ cursor vào Map, đóng stream rồi mới đọc
Item; kiểm tra lại company, nhà máy, kho/vị trí, Item, đơn vị, giá và trạng thái.
Các vòng lặp chỉ tra dữ liệu đã tải, không query từng detail. CRUD tạo detail dùng
lại cùng validator để tránh quy tắc nguồn khác với lúc gửi/duyệt.

Kiểm kê được duyệt là snapshot nguồn của ADJ. Workflow Audit không ghi biến động
tồn kho hay tự tạo phiếu điều chỉnh; không dùng posting của InvHeader ở đây.
Hủy kiểm kê đã duyệt bị chặn để giữ liên kết/hạn mức ADJ. Việc lưu Audit vẫn dùng
JPA hiện hữu; thay đổi này không chuyển Audit sang JDBC hoặc đổi semantics flush.

## Bảo trì và kiểm thử

- Thêm nghiệp vụ audit tại package này; chỉ tách handler khi xuất hiện các nhánh
  thực thi độc lập, dùng lifecycle chung thay vì sao chép service.
- Không để workflow gọi ngược `InvAuditService`.
- Chạy test scope/location/nguồn bất biến, detail status theo `auditId`, lỗi commit
  phải có log ERROR và Spring proxy mở transaction trước khóa.
- Xem [README chung](../README.md) để biết rule format, stream và cách bật test.
