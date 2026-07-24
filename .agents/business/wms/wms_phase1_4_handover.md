# WMS Outbound Phase 1–4 — Handover

## Phạm vi đóng gói

```text
REQ-GI → reservation → GI claim → picking → GI issue
       → amendment / variance / close partial / reconciliation
```

Không bao gồm yêu cầu kiểm kê hoặc yêu cầu điều chuyển.

## Kết quả theo phase

| Phase | Nghiệp vụ | Kết quả |
|---|---|---|
| 1 | REQ-GI | CRUD, workflow, nguồn/dòng còn khả dụng |
| 2 | Giữ hàng và GI | Reserve khi duyệt; GI claim; hủy trả claim |
| 3 | Picking | Task auto/manual, partial execution, lot/location, staging, idempotency |
| 4 | Ngoại lệ | Amendment version, variance có duyệt, đóng thiếu, summary |

## Thành phần Phase 4

Bảng mới:

- `wms_outbound_amendment`
- `wms_outbound_amendment_line`
- `wms_outbound_variance`

Bảng mở rộng:

- `wms_request_header`: audit đóng thiếu và state `CLOSED_PARTIAL`.
- `wms_request_fulfillment`: audit variance.
- `wms_task`: `org_id`, `description`.

Migration:

- `V20260724_05__add_wms_outbound_phase4.sql`
- `V20260724_06__add_wms_task_org_and_description.sql`

## API Phase 4

| Method | Endpoint | Mục đích |
|---|---|---|
| POST | `/wms/request/{id}/amendments` | Tạo amendment |
| GET | `/wms/request/{id}/amendments` | Lịch sử amendment |
| POST | `/wms/request/amendments/{id}/decision` | Quyết định amendment |
| POST | `/wms/request/fulfillments/{id}/variances` | Tạo variance |
| GET | `/wms/request/{id}/variances` | Lịch sử variance |
| POST | `/wms/request/variances/{id}/decision` | Quyết định variance |
| POST | `/wms/request/{id}/close-partial` | Đóng phần còn lại |
| GET | `/wms/request/{id}/outbound-summary` | Đối soát vòng đời |

## Nguyên tắc kỹ thuật

- Không dùng `PESSIMISTIC_WRITE`.
- Mutation dùng Redis multi-lock theo request và chiều tồn, sau đó chạy transaction.
- Repository trả `Stream` khi tầng code map/filter/collect ngay.
- DTO Phase 4 và trường mới của WmsTask có Swagger.
- Factory/mutation nghiệp vụ nằm trong entity/DTO.
- Unique partial index ngăn hai amendment/variance `PENDING`.
- `orgId`, `description` đi xuyên WmsTask entity, DTO, projection, create/update, batch save và search.
- `WmsTaskLine.description`, `refLineId`, `refId` và ID/code item, lot, vị trí
  đi xuyên create/update/detail; batch SQL đã bao gồm description.

## Test chấp nhận

1. Duyệt REQ-GI làm available giảm đúng lượng reserve.
2. GI claim không tăng allocated toàn kho lần hai.
3. Picking partial cập nhật đúng fulfillment và idempotent.
4. Post GI không cộng trùng executed quantity khi retry.
5. Amendment tăng/giảm chỉ áp sau duyệt và rollback nếu thiếu tồn.
6. Variance tăng bị chặn ở STRICT; giảm không thấp hơn picked.
7. Variance đã duyệt không bị post GI ghi đè.
8. Đóng thiếu chặn fulfillment active và chỉ release remaining.
9. Summary đối soát đủ requested/reserved/claimed/picked/issued/variance.
10. WmsTask create/update/search/detail giữ `orgId`, `description`.
11. WmsTaskLine create/update/detail giữ mô tả và đầy đủ tham chiếu nguồn.

## Triển khai

1. Deploy SDK và service cùng phiên bản.
2. Chạy Flyway tới migration `V20260724_06`.
3. Gọi `POST /wms/config` cho từng tenant.
4. Smoke test REQ-GI → GI → picking → GI approve → summary.
5. Chỉ bật `ALLOW_WITH_APPROVAL` sau khi phân quyền duyệt.

Không drop bảng audit khi rollback binary; tắt cờ WMS và giữ dữ liệu lịch sử.

## Lệnh xác minh

```powershell
.\gradlew.bat :service:compileJava
.\gradlew.bat :service:test --tests "com.xdp.inv.wms.*"
git diff --check
rg -n "@Lock|PESSIMISTIC" service/src/main/java/com/xdp/inv/wms
```

Kết quả xác minh ngày 24/07/2026:

- `:service:compileJava`: thành công.
- `:service:test --tests "com.xdp.inv.wms.*"`: thành công.
- `:service:test`: 33 test, 0 failure, 0 error, 0 skipped.
- `git diff --check`: không có lỗi whitespace.
- Không tìm thấy `@Lock` hoặc `PESSIMISTIC` trong phạm vi WMS.
- Không tìm thấy mẫu repository `find...(...).stream()` trực tiếp trong WMS.

## Tài liệu liên quan

- `wms_inbound_api_guide.md`: REQ-GR, GR, PUT_AWAY.
- `wms_outbound_api_guide.md`: REQ-GI, reservation, GI, PICKING, Phase 4.
- `wms_outbound_full_specification.md`: đặc tả nền outbound.
- `wms_master_specification.md`: đặc tả tổng WMS.
