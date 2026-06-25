# Kế hoạch & Thiết kế Phát triển Hệ thống Kho Đa Phân Lớp (WMS Expansion Plan)

Tài liệu này đề xuất phương án thiết kế cơ sở dữ liệu (tận dụng bảng cũ + tạo bảng mới) và kiến trúc mã nguồn tối ưu để phát triển hệ thống kho WMS 3 lớp có khả năng cấu hình động.

---

## 1. Thiết kế Cơ sở dữ liệu (Database Schema Design)

Để đảm bảo hệ thống kho độc lập và có tính mở rộng cao nhất, chúng ta áp dụng nguyên tắc **Decoupling (Khử liên kết)**. Inventory Service không import trực tiếp thực thể của `PO`/`SO` mà giao tiếp qua một tầng yêu cầu chung.

```
       [Tầng Kế hoạch (Layer 3)]
                 │
                 ▼
     ┌───────────────────────┐
     │  inv_request_header   │  <── Lưu yêu cầu Nhập/Xuất chung (REQ-GR, REQ-GI)
     │  inv_request_line     │
     └───────────┬───────────┘
                 │
                 ▼
       [Tầng Vận hành (Layer 2)]
     ┌───────────────────────┐
     │  inv_operation_header │  <── Quản lý Lấy hàng (Picking) & Cất hàng (Put-away)
     │  inv_operation_line   │
     └───────────┬───────────┘
                 │
                 ▼
       [Tầng Hạch toán (Layer 1)]
     ┌───────────────────────┐
     │  inv_header           │  <── Phiếu kho thực tế (GR, GI, TRN, ADJ)
     │  inv_transaction      │
     └───────────────────────┘
```

### A. Tận dụng các bảng đã có (Layer 1 & Layer 2 cơ bản)
*   `item_warehouse`: Quản lý tồn kho vật lý (`on_hand`) và tồn kho giữ chỗ (`allocated`).
*   `item_warehouse_allocation`: Ghi nhận chi tiết giữ hàng cho từng dòng SO/GI.
*   `inv_header` & `inv_transaction`: Ghi nhận phiếu kho thực tế để hạch toán số lượng và tính giá vốn.

### B. Tạo mới bảng cho Tầng Kế hoạch (Layer 3 - Planning Requests)
Nhằm tách biệt Inventory Service với database của PO/SO microservices, ta thiết kế các bảng yêu cầu kho chung:

#### 1. Bảng `inv_request_header` (Yêu cầu Nhập/Xuất kho)
| Tên cột | Kiểu dữ liệu | Ràng buộc | Mô tả |
| :--- | :--- | :--- | :--- |
| `id` | BIGINT | PRIMARY KEY | Snowflake ID |
| `company_id` | BIGINT | NOT NULL | Phân tách Tenant |
| `code` | VARCHAR(50) | UNIQUE, NOT NULL | Mã yêu cầu (ví dụ: `REQ-GR-202606001`) |
| `type` | VARCHAR(20) | NOT NULL | Loại yêu cầu: `REQ-GR` (Nhập), `REQ-GI` (Xuất) |
| `ref_type` | VARCHAR(20) | NOT NULL | Nguồn yêu cầu: `SO`, `PO`, `TRANSFER_REQ` |
| `ref_code` | VARCHAR(50) | NOT NULL | Mã đơn gốc (ví dụ: SO Code) |
| `status` | INTEGER | NOT NULL | Trạng thái: `STATUS_NEW` (5), `STATUS_PARTIALLY_EXECUTED` (15), `STATUS_COMPLETED` (1)... |
| `create_by` | VARCHAR(50) | NOT NULL | Người tạo |
| `update_by` | VARCHAR(50) | NOT NULL | Người cập nhật |
| `create_date` | TIMESTAMP | NOT NULL | Ngày tạo |
| `modified_date` | TIMESTAMP | NOT NULL | Ngày sửa |

#### 2. Bảng `inv_request_line` (Chi tiết yêu cầu)
| Tên cột | Kiểu dữ liệu | Ràng buộc | Mô tả |
| :--- | :--- | :--- | :--- |
| `id` | BIGINT | PRIMARY KEY | Snowflake ID |
| `company_id` | BIGINT | NOT NULL | Phân tách Tenant |
| `request_code` | VARCHAR(50) | NOT NULL | Liên kết với header qua requestCode |
| `item_code` | VARCHAR(50) | NOT NULL | Mã vật tư |
| `req_quantity` | DECIMAL(18,4)| NOT NULL | Số lượng yêu cầu ban đầu |
| `executed_quantity` | DECIMAL(18,4)| NOT NULL DEFAULT 0 | Số lượng đã thực xuất/nhập thực tế |
| `unit` | VARCHAR(20) | NOT NULL | Đơn vị tính |
| `warehouse_code` | VARCHAR(100)| NULL | Kho yêu cầu (nếu có) |
| `location_code` | VARCHAR(100)| NULL | Vị trí yêu cầu (nếu có) |
| `lot_code` | VARCHAR(100)| NULL | Lô yêu cầu chỉ định (nếu có) |

---

### C. Tạo mới bảng cho Tầng Vận hành thực tế (Layer 2 - Logistics Operations)
Để quản lý quy trình cất hàng (Put-away) và lấy hàng (Picking) nội bộ:

#### 1. Bảng `inv_operation_header` (Lệnh vận hành kho)
| Tên cột | Kiểu dữ liệu | Ràng buộc | Mô tả |
| :--- | :--- | :--- | :--- |
| `id` | BIGINT | PRIMARY KEY | Snowflake ID |
| `company_id` | BIGINT | NOT NULL | Phân tách Tenant |
| `code` | VARCHAR(50) | UNIQUE, NOT NULL | Mã lệnh (ví dụ: `PICK-202606001` hoặc `PUT-202606001`) |
| `type` | VARCHAR(20) | NOT NULL | Loại: `PICKING` (Lấy hàng), `PUTAWAY` (Cất hàng) |
| `status` | INTEGER | NOT NULL | Trạng thái: `STATUS_NEW` (5), `STATUS_COMPLETED` (1)... |
| `ref_request_code` | VARCHAR(50) | NULL | Tham chiếu tới `inv_request_header.code` |
| `ref_voucher_code` | VARCHAR(50) | NULL | Tham chiếu tới `inv_header.code` (ví dụ: GR Code đối với Put-away) |
| `operator_by` | VARCHAR(50) | NULL | Nhân viên kho thực hiện quét mã |
| `create_by` | VARCHAR(50) | NOT NULL | Người tạo |
| `update_by` | VARCHAR(50) | NOT NULL | Người cập nhật |
| `create_date` | TIMESTAMP | NOT NULL | Ngày tạo |
| `modified_date` | TIMESTAMP | NOT NULL | Ngày sửa |

#### 2. Bảng `inv_operation_line` (Chi tiết lệnh vận hành)
| Tên cột | Kiểu dữ liệu | Ràng buộc | Mô tả |
| :--- | :--- | :--- | :--- |
| `id` | BIGINT | PRIMARY KEY | Snowflake ID |
| `company_id` | BIGINT | NOT NULL | Phân tách Tenant |
| `operation_code` | VARCHAR(50) | NOT NULL | Liên kết với header qua operationCode |
| `item_code` | VARCHAR(50) | NOT NULL | Mã vật tư |
| `from_location_code` | VARCHAR(100)| NULL | Vị trí ô kệ lấy hàng (đối với Picking) |
| `to_location_code` | VARCHAR(100)| NULL | Vị trí ô kệ cất vào (đối với Put-away) |
| `target_quantity` | DECIMAL(18,4)| NOT NULL | Số lượng cần vận hành |
| `actual_quantity` | DECIMAL(18,4)| NOT NULL DEFAULT 0 | Số lượng thực tế nhân viên đã quét thành công |
| `lot_code` | VARCHAR(100)| NULL | Mã lô hàng vận hành |

---

## 2. Thiết kế Mã nguồn linh hoạt (Modular Code Architecture)

Để lập trình phần cấu hình linh hoạt (kịch bản chỉ dùng Layer 1, dùng 1+3, hoặc dùng 1+2+3), chúng ta sử dụng thiết kế **Strategy Pattern** và **Workflow Pipeline**.

### A. Thiết kế Class Cấu hình (TenantWmsConfig)
Cấu hình này được phân giải dựa trên ID của Company hoặc Warehouse đang giao dịch, có thể cache trên Redis để tối ưu hiệu năng:
```java
public class TenantWmsConfig {
    private Long companyId;
    private boolean enableRequestPlanning;    // Layer 3 (PO/SO Request Integration)
    private boolean enableAllocation;         // Layer 2 (Giữ hàng - Inventory Reservation)
    private boolean enableWarehouseLogistics; // Layer 2 (Vận hành ô kệ - Picking/Put-away)
}
```

### B. Thiết kế Pipeline xử lý Xuất kho (GI Pipeline)
Chúng ta định nghĩa một chuỗi xử lý (Pipeline) cho luồng xuất kho. Mỗi bước trong pipeline là một component độc lập và tự động quyết định có thực thi hay không dựa vào cấu hình `TenantWmsConfig`.

```java
public interface GIPipelineStep {
    void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config);
}

// Bước 1: Kiểm tra và trừ hạn mức Yêu cầu (Layer 3)
@Component
@Order(1)
public class ValidateRequestStep implements GIPipelineStep {
    @Autowired
    private InvRequestLineRepository requestLineRepo;

    @Override
    public void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config) {
        if (!config.isEnableRequestPlanning()) return; // Bỏ qua nếu không dùng Layer 3
        
        // Code kiểm tra chênh lệch số lượng so với đơn SO gốc trong bảng inv_request_line
        // Đảm bảo executed_quantity + current_quantity <= req_quantity
    }
}

// Bước 2: Khấu trừ lượng hàng đã giữ chỗ (Layer 2)
@Component
@Order(2)
public class ConsumeAllocationStep implements GIPipelineStep {
    @Autowired
    private ItemWarehouseAllocationService allocationService;

    @Override
    public void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config) {
        if (!config.isEnableAllocation()) return; // Bỏ qua nếu không dùng Layer 2
        
        // Thực thi giải phóng hàng trong bảng item_warehouse_allocation
        // Trừ allocated và cập nhật available trong ItemWarehouse
    }
}

// Bước 3: Hạch toán trừ kho vật lý & Tính giá vốn (Layer 1 - Luôn chạy)
@Component
@Order(3)
public class PhysicalStockIssueStep implements GIPipelineStep {
    @Autowired
    private GICalculationHandler giCalculationHandler;

    @Override
    public void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config) {
        // Trừ trực tiếp onHand trong ItemWarehouse
        // Ghi item_warehouse_history và lot_history
        // Chạy bộ tính toán giá vốn trung bình hoặc FIFO/LOT
    }
}
```

---

## 3. Lộ trình triển khai Từng bước (Step-by-Step Implementation Roadmap)

Dưới đây là các bước cụ thể cần triển khai tiếp theo để đưa hệ thống vào hoạt động:

### ☑ Bước 1: Tạo Script Database Migration (SQL)
*   [x] Viết file migration SQL lưu tại `.agents/migration_wms_layers.sql`.
*   [x] Tạo các bảng `inv_request_header`, `inv_request_line`, `inv_operation_header`, `inv_operation_line`.
*   [x] Tạo chỉ mục (indexes) trên các cột thường xuyên tìm kiếm: `company_id`, `ref_code`, `ref_id`, `status`.

### ☑ Bước 2: Tạo Entity & Repository trong Module `service`
*   [x] Tạo các Java class Entity tương ứng với các bảng trên trong package `com.xdp.inv.model`:
    *   `InvRequestHeader`, `InvRequestLine`
    *   `InvOperationHeader`, `InvOperationLine`
*   [x] Thiết lập quan hệ `@ManyToOne` giữa Line và Header.
*   [x] Tạo các Spring Data JPA Interface Repository tương ứng trong package `com.xdp.inv.repository`.

### ☑ Bước 3: Định nghĩa DTO & Constants trong Module `sdk`
*   [x] Tạo các DTO phục vụ API và đồng bộ qua Kafka:
    *   `InvRequestHeaderDTO`, `InvRequestLineDTO`
    *   `InvOperationHeaderDTO`, `InvOperationLineDTO`
*   [x] Định nghĩa các hằng số trạng thái (`STATUS_NEW`, `STATUS_PARTIALLY_EXECUTED`, `STATUS_COMPLETED`...) trong `ApplicationConstants`.

### ☑ Bước 4: Xây dựng Bộ Cấu hình WMS (TenantWmsConfig Resolution)
*   [x] Thêm cấu hình Flags (`enableRequestPlanning`, `enableAllocation`, `enableWarehouseLogistics`) vào schema cấu hình Company hoặc Warehouse.
*   [x] Viết `WmsConfigService` để phân giải cấu hình:
    *   Tự động đọc cấu hình theo `companyId` / `warehouseId`.
    *   Sử dụng Redis cache để tăng tốc độ phân giải, tránh truy cập DB liên tục cho mỗi giao dịch kho.

### ☑ Bước 5: Triển khai Tầng Tích hợp Kafka (Layer 3 Integration)
*   [x] Bổ sung Listener trong package `com.xdp.inv.event` lắng nghe Kafka event từ PO Service và SO Service.
*   [x] Viết `WmsRequestService` để nhận DTO PO/SO, chuyển đổi và lưu vào `inv_request_header`/`inv_request_line`.
*   [x] Đảm bảo cơ chế lặp (idempotency) tránh ghi đè dữ liệu khi nhận trùng tin nhắn Kafka.

### ☑ Bước 6: Xây dựng Engine Pipeline cho Nhập/Xuất kho (Layer 1 + Layer 2 + Layer 3 Flow)
*   [x] Viết Class quản lý Pipeline: `GIPipelineExecutor` và `GRPipelineExecutor` để quét qua danh sách các `GIPipelineStep` / `GRPipelineStep` theo thứ tự `@Order`.
*   [x] Chuyển đổi logic xử lý trong `GICalculationHandler` và `GRCalculationHandler` hiện tại thành các Pipeline Step.
*   [x] Thực hiện cập nhật số lượng đã thực hiện (`executed_quantity`) ngược lại bảng `inv_request_line` khi phiếu kho thực tế được phê duyệt thành công.

### ☐ Bước 7: Xây dựng API và Logic cho Vận hành kho (Layer 2 Logistics)
*   [ ] Viết API cho phép tạo `PickingList` dựa trên `item_warehouse_allocation` và tạo `PutawayList` dựa trên `InvHeader` (GR - Staging).
*   [ ] Viết logic validate vị trí khi cất hàng/lấy hàng:
    *   Kiểm tra vị trí đích phải là nút lá (`isLeaf = true`).
    *   Kiểm tra loại vị trí (`type`) phải nhỏ hơn hoặc bằng `maxLocationType` của `Warehouse`.
*   [ ] Khi hoàn tất quét Picking/Putaway, tự động kích hoạt tạo/phê duyệt phiếu kho thực tế `GI` / `TRN`.

### ☐ Bước 8: Viết Unit Test & Integration Test
*   [ ] Tạo các kịch bản kiểm thử giả lập cho 4 cấu hình Tenant Workflows khác nhau (Scenarios A, B, C, D) để kiểm nghiệm tính linh hoạt của Pipeline.
*   [ ] Viết Integration Test kiểm tra đồng bộ qua Kafka.
*   [ ] Viết Unit Test kiểm tra lỗi vòng lặp đệ quy của API truy vết Lô (`trace-lineage`) khi xảy ra điều chuyển kho vòng tròn.
