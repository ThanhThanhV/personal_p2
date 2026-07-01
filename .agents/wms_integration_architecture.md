# Kiến Trúc Tích Hợp Microservices (WMS Integration Architecture)

Tài liệu này trình bày thiết kế kiến trúc phân lớp, khử liên kết (Decoupling) và hướng sự kiện (Event-Driven Architecture) của **scm-inv-service** để tích hợp mượt mà với các phân hệ khác như **Mua hàng (PMSx)**, **Bán hàng (SO/OMSx)**, và **Quản lý sản xuất (MESx)**.

---

## 1. Sơ Đồ Kiến Trúc Tổng Quan (Decoupled Microservices Topology)

Hệ thống tuân thủ nghiêm ngặt nguyên tắc **Decoupled Database (Cơ sở dữ liệu độc lập)**. Các Microservices không chia sẻ database và không gọi trực tiếp (Synchronous HTTP) nhau trong các luồng nghiệp vụ cốt lõi để tránh hiệu ứng domino (một dịch vụ chết kéo theo cả hệ thống chết).

```
   ┌────────────────────────────────────────────────────────┐
   │                  Hệ thống Microservices               │
   ├───────────────┬──────────────────────┬─────────────────┤
   │ Mua hàng (PO) │ Sản xuất (MESx/PROD) │ Bán hàng (SO)   │
   └───────┬───────┴──────────┬───────────┴────────┬────────┘
           │                  │                    │
           └──────────┐       │       ┌────────────┘
               (Kafka Event | JSON Payload)
                      │       │       │
                      ▼       ▼       ▼
                ┌───────────────────────────┐
                │       Kafka Broker        │
                │  (Topics: sync-po, so...) │
                └─────────────┬─────────────┘
                              │
                              ▼
                ┌───────────────────────────┐
                │    SCM Inventory WMS      │
                │    (scm-inv-service)      │
                ├───────────────────────────┤
                │ - WmsRequestService       │  ◄── Tầng tiếp nhận Yêu cầu (L3)
                │ - WmsOperationService     │  ◄── Tầng thực thi Vận hành (L2)
                │ - Core Inventory Engine   │  ◄── Tầng Hạch toán vật lý (L1)
                └───────────────────────────┘
```

---

## 2. 3 Giải Pháp Thiết Kế Đảm Bảo Tích Hợp "Trôi Chảy" (Key Integration Patterns)

### A. Mô Hình Yêu Cầu Đa Hình (Polymorphic Planning Request Schema)
Chúng ta **không** thiết kế các bảng dữ liệu riêng lẻ cho từng dịch vụ gọi sang (như `po_request`, `so_request`, `mes_request`). Thay vào đó, WMS thiết kế một cặp bảng duy nhất đại diện cho Layer 3: `inv_request_header` và `inv_request_line`.
Mô hình này hỗ trợ đa hình (Polymorphism) bằng cách lưu trữ các thuộc tính định danh nguồn gốc:
*   `type`: Loại yêu cầu WMS (`REQ-GR` - Nhập, `REQ-GI` - Xuất, `REQ-TRN` - Chuyển, `REQ-ADJ` - Điều chỉnh).
*   `ref_type`: Nguồn của yêu cầu (`PO` - Mua hàng, `SO` - Bán hàng, `PRODUCTION` - Sản xuất, `RETURN` - Khách trả hàng).
*   `ref_code`: Mã chứng từ gốc của phân hệ bên ngoài (ví dụ: số đơn PO, số lệnh sản xuất).

**Lợi ích**: Khi tích hợp thêm phân hệ **Sản xuất (MESx)**, chúng ta **không cần sửa Database**, không cần viết Entity mới. MESx chỉ cần đẩy dữ liệu vào `inv_request_header` với `ref_type = "PRODUCTION"` và `type = "REQ-GR"` (Nhập kho thành phẩm) hoặc `type = "REQ-GI"` (Xuất NVL cho sản xuất).

---

### B. Cơ Chế Bất Đồng Bộ & Đảm Bảo Idempotency (Event-Driven & Idempotency)
Tất cả các lệnh đồng bộ từ các microservices khác đều truyền qua **Kafka Broker**:
1.  **Chống mất mát tin nhắn (At-Least-Once Delivery)**: Nhờ Kafka, nếu dịch vụ WMS bận hoặc bảo trì, tin nhắn vẫn được lưu trên hàng đợi và xử lý ngay khi WMS khởi động lại.
2.  **Đảm bảo Idempotency (Trùng lặp dữ liệu)**: Mã yêu cầu `requestCode` được chuẩn hóa theo quy tắc:
    $$\text{requestCode} = \text{"REQ-"} + \text{refType} + \text{"-"} + \text{refCode}$$
    Trước khi tạo yêu cầu mới, hệ thống kiểm tra tồn tại của `requestCode` thông qua Index duy nhất trong Database. Nếu trùng, hệ thống sẽ bỏ qua hoặc cập nhật (Idempotent), ngăn ngừa việc ghi đè hoặc sinh rác dữ liệu khi Kafka gửi trùng tin nhắn.

---

### C. Open-Closed Principle (OCP) Với Strategy Pattern
Khi trạng thái yêu cầu thay đổi (Ví dụ: Duyệt yêu cầu), mỗi loại dịch vụ gốc (PO, SO, MESx) cần có những nghiệp vụ xử lý đi kèm khác nhau. Chúng ta giải quyết bằng cách áp dụng **Strategy Pattern**:

```java
public interface WmsRequestTransitionHandler {
    boolean supports(String requestType);
    void onApprove(RequestContext context, InvRequestHeader header);
    void onClose(RequestContext context, InvRequestHeader header);
}
```

*   `OutboundRequestTransitionHandler` tự động giữ hàng (Allocation) cho `REQ-GI` (SO).
*   `InboundRequestTransitionHandler` xử lý nhập kho cho `REQ-GR` (PO).
*   **Dễ dàng mở rộng**: Khi tích hợp **Quản lý sản xuất (MESx)**, chúng ta chỉ cần tạo thêm class mới `ProductionRequestTransitionHandler implements WmsRequestTransitionHandler` và định nghĩa logic đặc thù của sản xuất (ví dụ: tự động giải phóng định mức NVL - BOM khi lệnh sản xuất bị hủy). Hệ thống tự động quét và nạp Bean mới này vào danh sách chạy của `WmsRequestTransitionService` thông qua cơ chế Dependency Injection của Spring Boot mà **không cần chỉnh sửa một dòng code cũ nào**.

---

## 3. Kịch Bản Tích Hợp Chi Tiết Với Module Sản Xuất (MESx Example)

Khi phòng Sản xuất ra lệnh xuất NVL từ kho để đưa vào chuyền máy, hệ thống MESx bắn một sự kiện Kafka hoặc gọi API sang WMS:

### Dữ liệu gửi sang:
*   Mã Lệnh Sản xuất: `PROD-2026-8888`
*   Loại yêu cầu: Xuất NVL sản xuất (`type = REQ-GI`, `ref_type = PRODUCTION`)
*   Vật tư yêu cầu: 500 kg Hạt nhựa PP.

### Luồng xử lý tự động trong WMS:
1.  **Bước 1**: [WmsRequestService](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/request/service/WmsRequestService.java) đón nhận tin nhắn, sinh `requestCode = "REQ-PRODUCTION-PROD-2026-8888"` ở trạng thái `NEW`.
2.  **Bước 2**: Khi quản đốc phân xưởng ký duyệt lệnh sản xuất, hệ thống gọi API `approve()`.
3.  **Bước 3**: [WmsRequestTransitionService](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/request/service/WmsRequestTransitionService.java) điều phối đến `ProductionRequestTransitionHandler`. Handler này tự động gọi xuống tầng giữ hàng (Allocation) để khóa 500 kg hạt nhựa PP trên kệ kho nguyên liệu để phục vụ riêng cho lệnh sản xuất này, không cho phép đơn hàng bán lẻ khác lấy mất.
4.  **Bước 4**: Thủ kho đi gom hạt nhựa PP thực tế bằng Picking List (Layer 2). Gom xong quét mã vạch và WMS tự động xuất kho `GI` (Layer 1) hạch toán trừ tồn kho vật lý và tính giá vốn hạt nhựa PP xuất đi.
