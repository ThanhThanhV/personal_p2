# 01. TỔNG QUAN KIẾN TRÚC VÀ QUY HOẠCH HỆ THỐNG WMS & INVENTORY SERVICE

> **Tài liệu Master 1/2**: Tài liệu tổng quan về kiến trúc 3 tầng (3-Layer Architecture), quy hoạch package/module, danh mục Service, danh mục Repository và các quy tắc định danh chuẩn trong hệ thống **scm-inv-service**.

---

## 1. MÔ HÌNH KIẾN TRÚC PHÂN TẦNG (3-LAYER WMS ARCHITECTURE)

Hệ thống quản lý kho được tổ chức theo mô hình **3 Tầng độc lập và linh hoạt**, cho phép cấu hình theo từng Doanh nghiệp (`TenantWmsConfig`):

```
+-----------------------------------------------------------------------------------+
| LAYER 3: REQUEST PLANNING LAYER (Tầng Kế Hoạch & Yêu Cầu Kho)                     |
| - Nhiệm vụ: Tiếp nhận và phê duyệt yêu cầu Nhập kho (REQ-GR), Xuất kho (REQ-GI),   |
|   Điều chuyển (REQ-TRN).                                                          |
| - Core Entities: WmsRequestHeader, WmsRequestLine                                 |
| - API Endpoint Prefix: /wms/request/**                                             |
| - Services: WmsRequestService, WmsRequestWorkflowService, WmsOutboundAllocation   |
| - Repositories: WmsRequestHeaderRepo, WmsRequestLineRepo                          |
+-----------------------------------------------------------------------------------+
                                      │
                                      ▼
+-----------------------------------------------------------------------------------+
| LAYER 2: LOGISTICS & LOCATION ALLOCATION LAYER (Tầng Vận Hành Real-time & Vị Trí) |
| - Nhiệm vụ: Phân công và thực thi lệnh cất hàng (PUT_AWAY), lấy hàng (PICKING),   |
|   chuyển vị trí (TRANSFER). Quản lý tồn kho chi tiết theo Vị trí (Location).      |
| - Core Entities: WmsTask, WmsTaskLine, ItemLocation, ItemWarehouseAllocation      |
| - API Endpoint Prefix: /wms/task/**, /item-locations/**                          |
| - Services: WmsTaskService, ItemLocationService, PutAway/Picking Process Handlers  |
| - Repositories: WmsTaskRepo, WmsTaskLineRepo, ItemLocationRepo, ItemLocationHistoryRepo|
+-----------------------------------------------------------------------------------+
                                      │
                                      ▼
+-----------------------------------------------------------------------------------+
| LAYER 1: CORE PHYSICAL STOCK & ACCOUNTING LAYER (Tầng Hạch Toán Tồn Kho & Giá Vốn)|
| - Nhiệm vụ: Hạch toán tồn kho tổng (onHand, available), quản lý Lô hàng (Lot),    |
|   tính toán Giá vốn di động (Moving Average) và ghi nhận bút toán kế toán (GL).   |
| - Core Entities: InvHeader, InvTransaction, LotMaster, LotTransaction, ItemWarehouse|
| - API Endpoint Prefix: /inv-header/**, /inv-transactions/**                        |
| - Services: InvHeaderService, InvTransactionService, CalculationHandlerFactory    |
| - Repositories: InvHeaderRepo, InvTransactionRepo, ItemWarehouseRepo, LotMasterRepo|
+-----------------------------------------------------------------------------------+
```

---

## 2. QUY HOẠCH CẤU TRÚC MA NGUỒN (PACKAGE & MODULE INDEX)

Các lớp xử lý chính được chia theo các package nghiệp vụ tại `service/src/main/java/com/xdp/inv`:

### A. Sub-system WMS Request (`com.xdp.inv.wms.request.*`)
- `controller.WmsRequestController`: Endpoint REST API cho Yêu cầu kho.
- `service.WmsRequestService`: Xử lý CRUD, validate và tìm kiếm Yêu cầu kho.
- `service.workflow.WmsRequestWorkflowService`: Chuyển đổi trạng thái vòng đời Request.
- `service.outbound.WmsOutboundAllocationService`: Phân bổ và giữ tồn kho (`allocated_gi`).
- `repository.WmsRequestHeaderRepo` & `WmsRequestLineRepo`: Thao tác dữ liệu bảng request.

### B. Sub-system WMS Operations & Task (`com.xdp.inv.wms.operation.*`)
- `controller.WmsTaskController`: Endpoint REST API cho Tác vụ kho thực địa.
- `service.WmsTaskService`: Điều phối sinh task tự động (Put-away/Picking) và thực thi.
- `service.inbound.PutAwayTaskProcessSaveHandler`: Xử lý cất hàng rải tồn vào `item_location`.
- `service.outbound.PickingTaskProcessSaveHandler`: Xử lý lấy hàng trừ tồn khỏi `item_location`.
- `repository.WmsTaskRepo` & `WmsTaskLineRepo`: Thao tác dữ liệu bảng task.

### C. Sub-system Core Inventory (`com.xdp.inv.*`)
- `controller.InvHeaderController`: Endpoint REST API cho chứng từ kho lõi.
- `service.InvHeaderService`: Quản lý tạo, cập nhật và duyệt chứng từ kho lõi.
- `handler.sync_calculation.*`:
  - `GRCalculationHandler`: Bộ tính toán Nhập kho (Tăng tồn, tạo Lô, tính Giá trung bình di động).
  - `GICalculationHandler`: Bộ tính toán Xuất kho (Giảm tồn, trừ Lô, xả Giữ hàng).
  - `TransferCalculationHandler`: Bộ tính toán Điều chuyển (Khấu trừ nguồn, tăng nhận đích, tính lại giá vốn nếu khác Site).
  - `AdjustCalculationHandler`: Bộ tính toán Kiểm kê & Điều chỉnh tăng/giảm.

---

## 3. QUY TẮC ĐỊNH DANH VÀ THAM CHIẾU (SYSTEM CONVENTIONS)

1. **Identifier Migration (String Code vs Long ID)**:
   - Toàn bộ truy vấn JOIN và lọc trong hệ thống sử dụng kiểu `String` Code (`itemCode`, `warehouseCode`, `siteCode`, `locationCode`).
   - Thực thể Lô chỉ lưu `lotId` trong DB; DTO truyền/nhận `lotCode`.
2. **Bộ Ba Tham Chiếu N:N ở WMS Line**:
   - Các dòng WMS Line liên kết sang chứng từ nguồn qua 3 trường kĩ thuật: `refType` (loại chứng từ), `refHeaderCode` (mã header), `refId` (ID dòng).
