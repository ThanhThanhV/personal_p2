# Bàn giao và triển khai WMS

## 1. Phạm vi bàn giao

Đã có luồng:

- REQ-GR → GR → PUT_AWAY;
- REQ-GI Phase 1–4 → reservation → PICKING → GI → issue;
- amendment, variance, đóng thiếu và outbound summary;
- API tham chiếu có phân trang và chỉ trả nguồn còn khả dụng;
- Swagger cho DTO WMS và dữ liệu task phục vụ Web/Mobile.

Chưa thuộc gói này:

- yêu cầu kiểm kê;
- yêu cầu điều chuyển;
- các phase của kiểm kê/điều chuyển.

## 2. Checklist kỹ thuật trước release

- Chạy toàn bộ migration trên database staging.
- Kiểm tra index/unique constraint của request, fulfillment, task, execution và amendment/variance.
- Redis hoạt động và application kết nối được.
- Không cấu hình fallback làm mất khóa nghiệp vụ.
- Không có repository dùng `PESSIMISTIC_WRITE`.
- Build và toàn bộ test pass.
- Kiểm tra controller chỉ đi qua facade; nghiệp vụ mới không được nhét lại vào `WmsRequestService`/`WmsTaskService`. Xem [kiến trúc service](../overview/wms_service_architecture.md).
- Swagger deploy đúng version với service.
- Quyền approve/reject/amendment/variance được gán đúng vai trò.
- Các producer PO/SO/POS đã thống nhất `wmsExecutionMode`: không truyền là DIRECT;
  chỉ truyền `LOCAL_WMS` khi thực sự giao kho nội bộ giữ/lấy hàng.
- Không cho producer truyền `REVERSAL`; hệ thống chỉ suy ra mode này từ `DOCUMENT-CANCEL`.

## 3. Bật WMS cho doanh nghiệp

```http
POST /wms/config
```

Khuyến nghị khởi động kiểm soát:

```json
{
  "companyId": 10001,
  "enableRequestPlanning": true,
  "enableAllocation": true,
  "enableWarehouseLogistics": true,
  "putAwayCreationMode": "MANUAL_CREATE",
  "pickingCreationMode": "MANUAL_CREATE",
  "pickingLocationMode": "CONFIRM_ONLY",
  "allowPartialIssue": false,
  "allowPartialRequestClose": false,
  "overIssuePolicy": "STRICT"
}
```

Sau khi người dùng quen vận hành:

- cân nhắc `AUTO_CREATE`;
- bật `MOVE_TO_STAGING` khi đã chuẩn hóa staging;
- chỉ bật partial/over issue sau khi phân quyền người duyệt.

`pickingCreationMode` chỉ quyết định thời điểm/hình thức kích hoạt sinh task:

- `MANUAL_CREATE`: người dùng chủ động gọi API sinh Picking;
- `AUTO_CREATE`: hệ thống tự kích hoạt theo lifecycle đã cấu hình.

Nó không quyết định cách chia vị trí. Khi gọi API sinh Picking, không body vẫn tự
phân bổ vị trí; body `lines[]` mới là phương án người dùng chọn vị trí/lô/số lượng.

Việc bật `enableWarehouseLogistics` không tự ép mọi GI tích hợp đi qua PICKING. Đây là
chủ ý tương thích ngược; cần cấu hình payload tại đúng producer nếu muốn chuyển một luồng
PO/SO sang WMS nội bộ.

## 4. Dữ liệu master bắt buộc

- Cơ cấu org/site đúng company.
- Kho có quản lý vị trí nếu bật logistics.
- Vị trí receiving, storage, staging có trạng thái sử dụng.
- Item có đơn vị tính và quy tắc lot/serial phù hợp.
- Lot tồn tại hoặc có quy tắc tạo lot.
- Tồn đầu kỳ và allocation cũ đã được đối soát.

## 5. Thứ tự rollout

```mermaid
flowchart LR
    A["Migration"] --> B["Master data"]
    B --> C["WMS config"]
    C --> D["Phân quyền"]
    D --> E["Smoke test Inbound"]
    E --> F["Smoke test Outbound"]
    F --> G["Pilot user"]
    G --> H["Mở rộng"]
```

Không bật đồng loạt trước khi smoke test được cả một chuỗi Inbound và Outbound trên chính company đó.

## 6. Quan sát vận hành

Theo dõi:

- lỗi Redis lock và thời gian giữ lock;
- conflict do nguồn hết remaining;
- execution retry/trùng key;
- execution-code trống với item không serial/HU là hợp lệ; issue-link chỉ được có sau khi GI claim;
- chênh lệch requested/reserved/claimed/picked/issued;
- task tồn `IN_PROGRESS` quá lâu;
- fulfillment không thể chuyển `ISSUED`;
- migration/constraint violation.

Dashboard nghiệp vụ dùng:

```http
GET /wms/request/{requestId}/outbound-summary
```

## 7. Rollback an toàn

- Không xóa migration đã chạy.
- Không xóa allocation/task/fulfillment để “sửa số”.
- Dừng tạo giao dịch mới cho company cần xử lý.
- Ghi nhận ID request/GI/task liên quan.
- Đối soát theo chuỗi ID trong [API catalog](../api/wms_api_catalog.md).
- Chỉ chạy script sửa dữ liệu sau khi được review và có bản sao lưu.

Tắt cờ tính năng không tự hoàn tác giao dịch đã ghi sổ.

## 8. Tiêu chí chấp nhận release

- Test suite tự động pass.
- Bộ case trọng yếu trong [kịch bản kiểm thử](../testing/wms_test_scenarios.md) pass trên staging.
- Không có số âm hoặc giữ trùng.
- Retry Mobile không ghi trùng.
- Task response đủ ID/code/reference/description.
- Tester đối soát được một chuỗi Inbound và Outbound đến bảng dữ liệu.
- Dev Web/Mobile dùng đúng endpoint `available-*`.
- Không dùng các endpoint Picking từ GI cũ đã bị rào code cho phát triển mới.
- DevOps có phương án giám sát Redis, database và log.
- Luồng hồi quy PO return (`GI-RET`), SO/POS, `syncAuto` và `DOCUMENT-CANCEL` đã pass.

## 9. Câu commit đề xuất

```text
docs(wms): chuẩn hóa tài liệu inbound outbound api test và triển khai
```
