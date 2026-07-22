# Kế hoạch phát triển WMS hiện hành

> Không dùng checklist cũ với InvRequest/InvOperation. Model hiện hành là WmsRequestHeader, WmsRequestLine, WmsTask và WmsTaskLine.

## Đã hoàn thành hoặc đã triển khai

- Cấu trúc WMS ba layer theo tenant config.
- Header chỉ chứa thông tin chung.
- Tham chiếu line-level bằng refType, refHeaderCode, refId.
- Chuẩn hóa WmsTaskLine.
- Loại refCode và refLineId khỏi WMS.
- Batch enrichment cho request/task.
- Loại các N+1 đã phát hiện trong search.
- Workflow Base fallback và handler đặc thù.
- Redis multi-lock cho execute task và source line.
- Kiểm tra phân bổ put-away tại submit và execute.
- Compile service thành công.

## Ưu tiên P0

- Hoàn thiện DECREASE nguồn và INCREASE đích cho ItemLocation.
- Thêm item-location Redis locks giữ đến sau commit.
- Unique constraint chống duplicate ItemLocation, gồm lotId null.
- Bọc submit put-away trong source-line Redis locks.
- Bảo đảm approve/retry idempotent.

## Ưu tiên P1

- API trả sourceQuantity, allocatedQuantity, executedQuantity, remainingQuantity, fullyUsed.
- Sinh task tiếp theo theo remaining thay vì trả task completed cũ.
- Validation site/warehouse/location ngay create/update.
- Kiểm tra đúng maxLocationType.
- Rà unused dependency.
- Rà không DB/API call trong mọi loop/callback.

## Kiểm thử bắt buộc

- Hai task đồng thời dùng cùng refId.
- Submit và execute đồng thời.
- Partial put-away nhiều lần.
- Nguồn bằng đích.
- Đổi vị trí lúc execute.
- lotId null.
- Callback approve lặp.
- Transaction rollback không để mất lock hoặc cập nhật dở.
- Tenant chỉ Layer 1, 1+2, 1+3 và đủ ba layer.

## Điều kiện hoàn tất

- Compile và test thành công.
- Không có N+1 trong WMS.
- Không âm tồn nguồn.
- Không duplicate ItemLocation.
- Tổng allocated/executed không vượt source.
- Tắt WMS không ảnh hưởng Layer 1.
