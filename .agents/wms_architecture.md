# Kiến trúc WMS hiện hành

> Trạng thái triển khai chi tiết mới nhất: xem wms-handover-2026-07-23.md.

## Ba layer

| Layer | Trách nhiệm | Dữ liệu chính |
| --- | --- | --- |
| Layer 3 | Yêu cầu/lập kế hoạch nhập, xuất, điều chuyển, kiểm kê | wms_request_header, wms_request_line |
| Layer 2 | Cất hàng, giữ hàng, lấy hàng, điều chuyển nội bộ | wms_task, wms_task_detail, item_location |
| Layer 1 | Phiếu kho thực tế, lot, giá vốn, hạch toán | inv_header, inv_transaction, item_warehouse |

Layer được bật/tắt theo TenantWmsConfig. Layer 1 luôn độc lập; Layer 2 và 3 chỉ tham gia khi công ty bật cấu hình tương ứng.

## Quy tắc header và line

- WmsRequestHeader và WmsTask chỉ chứa thông tin chung.
- Item, site, warehouse, location, lot và tham chiếu nằm trên line.
- Model task line hiện hành là WmsTaskLine. Tên bảng vật lý wms_task_detail có thể giữ để tương thích.
- Tham chiếu N:N dùng refType, refHeaderCode và refId trên line.
- Không dùng refLineId hoặc refCode trong WMS.

## Thành phần chính

- WmsRequestService: API và orchestration Layer 3.
- WmsTaskService: API và orchestration Layer 2.
- WmsRequestProcessSaveHandler và WmsTaskProcessSaveHandler: logic save/validate đặc thù.
- BaseWmsRequestWorkflowHandler và BaseWmsTaskWorkflowHandler: fallback concrete.
- Handler đặc thù chỉ cần tạo khi nghiệp vụ khác Base.
- GRPipelineExecutor: cập nhật và kiểm tra liên kết Layer 3 khi GR chạy.
- RedisLockService: khóa phân tán cho task, source line và tồn.

## Nguyên tắc hiệu năng

Không gọi repository, service, cache hoặc API trong vòng lặp hay stream callback. Thu thập IDs/codes, gọi batch một lần, dựng Map, tính toán trong memory và saveAll.

## Trạng thái chưa hoàn tất

- Chuyển ItemLocation hai vế nguồn/đích.
- Redis lock theo khóa tồn vị trí đến sau commit.
- Unique constraint chống duplicate ItemLocation.
- Remaining/fully-used cho nguồn put-away.
- Test concurrency và idempotency.

