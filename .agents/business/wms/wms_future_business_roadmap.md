# WMS Future Business Roadmap

Danh sách các năng lực cần tiếp tục hoàn thiện để WMS vận hành đầy đủ cho nhiều kho, nhiều công ty, nhiều loại hàng và truy xuất end-to-end.

## P0 — nền tảng an toàn

- Integration test với PostgreSQL/Redis thật cho concurrent reservation, GI claim, idempotency retry và rollback transaction.
- Audit trail bất biến cho request, allocation, picking, GI, cancel và adjustment.
- Idempotency cho mọi command mobile/API và outbox/retry cho tích hợp ERP.
- Reconciliation định kỳ giữa `item_warehouse`, `item_location`, allocation, fulfillment, inventory transaction và accounting ledger.
- Phân quyền theo công ty, kho, khu vực, chức năng và segregation of duties.

## P1 — nghiệp vụ kho cốt lõi

- Inbound: ASN, receiving theo PO/không PO, over/short/damage, QC hold, quarantine, put-away rule và reversal.
- Inbound Put-away Strategy: tách `putAwayCreationMode` khỏi cấu hình chọn vị trí đích;
  bổ sung `putAwayAllocationMode` (`MANUAL_SELECT`/`AUTO_ALLOCATE`) và
  `putAwayStrategyCode` có version/effective date theo company/kho.
- Tự phân bổ vị trí sau GR theo zone, loại location, capacity, item/lot, điều kiện bảo
  quản và FIFO/FEFO. Thành công mới tự duyệt/execute PUT_AWAY và ghi
  `item_location/history`; không đủ vị trí thì giữ task `NEW` để làm tay, không rollback GR.
- Hoàn thiện retry Put-away: task `CANCELLED/REJECTED` phải trả quantity về nguồn và
  lần generate tiếp theo phải sinh task retry mới/idempotent, không trả task terminal cũ.
- Outbound: wave/batch picking, packing, carton/HU, staging, loading, shipment và giao hàng thất bại.
- Transfer: liên kho, cross-company, in-transit stock, nhận thiếu/hỏng và đối soát.
- Inventory control: cycle count, physical count, blind count, recount, freeze location, variance approval và adjustment reason.
- Lot/serial/expiry: FEFO/FIFO, serial unique, recall và block lot.
- UOM/packaging: đa cấp, rounding, catch-weight và barcode GS1.
- Put-back, repack, split/merge lot, đổi vị trí và xử lý hàng staging.

## P1 — dữ liệu và truy xuất

- Chuẩn hóa ledger theo item/site/warehouse/location/lot/serial/HU.
- Snapshot cấu hình theo chứng từ để thay đổi config không làm sai lịch sử.
- Trace từ nguồn mua/bán đến receipt, location, picking, shipment, GI, return và accounting.
- Quản lý pallet, handling unit và nested handling unit.
- Hỗ trợ owner/consignment stock và tồn giữ hộ.

## P2 — tối ưu vận hành

- Slotting, replenishment từ bulk sang picking face và tự động tạo wave.
- Phân công picker theo khu vực/năng lực, tối ưu route và dashboard SLA.
- Mobile offline/online sync, scan validation và hỗ trợ thiết bị kho.
- Rule allocation theo customer priority, channel, project và expiry.

## P2 — tích hợp và báo cáo

- API/webhook cho ERP, OMS, TMS, marketplace, carrier và WCS.
- Contract test, backward compatibility, monitoring, dead-letter queue và replay.
- Báo cáo tồn theo thời điểm, valuation, aging, expiry, throughput và productivity.
- Multi-timezone, fiscal period, localization và data retention.

## Tiêu chí hoàn thành

Mỗi nghiệp vụ cần đủ API/quyền, transaction-lock-idempotency, trạng thái, audit, cancel/retry, unit test, integration test DB/Redis thật, đối soát và tài liệu flow.

## Thứ tự đề xuất

`P0 concurrency/audit/reconciliation → inbound/outbound core → lot/serial/UOM → transfer/cycle count → packing/shipment → replenishment/slotting → integrations/analytics`.
