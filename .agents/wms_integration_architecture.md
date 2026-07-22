# Kiến trúc tích hợp WMS

## Tham chiếu nguồn

Mọi tích hợp PO, SO, MES hoặc nhập tay dùng cùng cấu trúc line:

- refType: loại nguồn.
- refHeaderCode: mã chứng từ nguồn để tra cứu và hiển thị.
- refId: ID dòng nguồn, là khóa tham chiếu chuẩn.

Header WMS không tham chiếu chứng từ nguồn. Một phiếu WMS có thể tổng hợp nhiều nguồn qua các line.

## API và payload

- Create/update request và task dùng cấu trúc header + lines tương tự InvHeaderService createV2/updateV2.
- Response trả header và danh sách line đã enrich code.
- Enrichment phải dùng API batch nhận tập IDs/codes và trả Map.
- Không gọi API theo từng dòng.

## Workflow dispatch

- Mọi request có BaseWmsRequestWorkflowHandler.
- Mọi task có BaseWmsTaskWorkflowHandler.
- Handler đặc thù có priority cao hơn và supports theo type.
- REQ-GR dùng InboundRequestWorkflowHandler để quản lý PO ref usage.
- PUT_AWAY dùng PutAwayTaskWorkflowHandler.

## Đồng thời và idempotency

- Redis lock theo task và source refId.
- Transaction phải commit trước khi unlock.
- Validate lại quantity ở submit và execute.
- DB unique constraint là lớp bảo vệ cuối chống duplicate.
- Callback retry không được cộng/trừ tồn lần thứ hai.

## Kafka và Layer 1

PO/SO/MES có thể tạo request hoặc phiếu Layer 1 tùy cấu hình công ty. WMS không được bắt buộc Layer 3 hoặc Layer 2 khi tenant không bật.

