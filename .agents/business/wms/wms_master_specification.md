# TÀI LIỆU CHUẨN HÓA YÊU CẦU & KIẾN TRÚC WMS 3 LAYER (scm-inv-service)

> **Ngày cập nhật:** 24/07/2026
> **Phiên bản:** 3.2 (Master Unified Specification)
> **Dịch vụ:** SCM Inventory Service (`scm-inv-service`) - ERP SICIX v3  

Tài liệu triển khai theo màn hình/API:

- Inbound: `wms_inbound_api_guide.md`.
- Outbound Phase 1–4: `wms_outbound_api_guide.md`.
- Checklist đóng gói: `wms_phase1_4_handover.md`.

> Lưu ý phạm vi hiện tại: Phase 1–4 chỉ hoàn thiện outbound REQ-GI, reservation,
> GI, picking và ngoại lệ. Yêu cầu kiểm kê/điều chuyển là phạm vi tương lai.

---

## 1. Tổng Quan Kiến Trúc 3 Layer & Nguyên Tắc Cấu Hình Doanh Nghiệp

Hệ thống WMS (Warehouse Management System) trong `scm-inv-service` được thiết kế theo kiến trúc **3 Tầng (3 Layer)** linh hoạt, hỗ trợ bật/tắt từng tầng tùy thuộc cấu hình doanh nghiệp (`TenantWmsConfig`):

```
┌─────────────────────────────────────────────────────────────────────────────┐
│ LAYER 3: KẾ HOẠCH & YÊU CẦU (Request Planning Layer)                       │
│ - Thực thể chính: WmsRequestHeader, WmsRequestLine                          │
│ - Nghiệp vụ: REQ-GR (Yêu cầu Nhập), REQ-GI (Yêu cầu Xuất),                  │
│               REQ-TRN (Yêu cầu Điều chuyển), REQ-ADJ (Yêu cầu Kiểm kê)      │
│ - Nhiệm vụ: Lập kế hoạch nhu cầu, quản lý hạn mức và giữ hàng (Allocation)  │
└─────────────────────────────────────────────────────────────────────────────┘
                                   │
                                   ▼
┌─────────────────────────────────────────────────────────────────────────────┐
│ LAYER 1: HẠCH TOÁN LÕI & TỒN KHO TỔNG (Core Inventory & Accounting Layer)   │
│ - Thực thể chính: InvHeader, InvTransaction, ItemWarehouse, ItemSite        │
│ - Nghiệp vụ: GR (Nhập kho), GI (Xuất kho), TRN (Điều chuyển), ADJ (Kiểm kê)  │
│ - Nhiệm vụ: Tăng/giảm tồn kho tổng cấp Kho (ItemWarehouse.onHand),           │
│               tính toán đơn giá di động (ItemSite.averageCost) & hạch toán  │
└─────────────────────────────────────────────────────────────────────────────┘
                                   │
                                   ▼ (Khi enableWarehouseLogistics = true)
┌─────────────────────────────────────────────────────────────────────────────┐
│ LAYER 2: VẬN HÀNH KHO & VỊ TRÍ CHI TIẾT (Logistics & Location Layer)        │
│ - Thực thể chính: WmsTask, WmsTaskLine, ItemLocation, ItemLocationHistory   │
│ - Nghiệp vụ: PUT_AWAY (Cất hàng), PICKING (Lấy hàng),                       │
│               TRANSFER (Chuyển ô/kệ nội bộ), AUDIT (Kiểm kê ô/kệ)           │
│ - Nhiệm vụ: Quản lý tồn kho thực tế chi tiết theo Ô/Kệ/Vị trí (ItemLocation)│
└─────────────────────────────────────────────────────────────────────────────┘
```

### 1.1 Ma Trận Cấu Hình Tenant (`TenantWmsConfig`)

| Cấu Hình Công Ty | Hành Vi Hệ Thống |
| :--- | :--- |
| **Chỉ Layer 1** | Sử dụng duy nhất các phiếu kho lõi (`GR`/`GI`/`TRN`/`ADJ`). Không phát sinh phiếu yêu cầu hay tác vụ vận hành vị trí. |
| **Layer 1 + Layer 2** | Duyệt phiếu kho lõi xong sẽ tự động/thủ công kích hoạt các tác vụ vận hành kho (`PUT_AWAY`/`PICKING`) để quản lý tồn kho vị trí chi tiết. |
| **Layer 1 + Layer 3** | Quản lý lập kế hoạch yêu cầu trước (`REQ-GR`/`REQ-GI`), sau đó lập phiếu kho lõi (`GR`/`GI`) đối chiếu hạn mức yêu cầu. |
| **Layer 1 + 2 + 3 (Full WMS)** | Đầy đủ quy trình: Lập yêu cầu $\rightarrow$ Duyệt phiếu kho lõi $\rightarrow$ Vận hành vị trí ô kệ chi tiết qua PDA. |

---

## 2. Quy Tắc Mô Hình Dữ Liệu & Nguyên Tắc Vàng (Core Principles)

### 2.1 Cặp Thực Thể Header - Line
- **Header (`WmsRequestHeader`, `WmsTask`)**: Chỉ chứa các thông tin chung của chứng từ (`companyId`, `code`, `status`, `state`, `taskType`, `requestType`, `createdDate`...). Bắt buộc **KHÔNG** chứa thông tin mặt hàng, nhà máy, kho bãi hay chứng từ tham chiếu.
- **Line (`WmsRequestLine`, `WmsTaskLine`)**: Lưu trữ toàn bộ thông tin chi tiết (`siteId`, `warehouseId`, `locationId`, `itemId`, `lotId`, `quantity`, `executedQuantity`...) và các thông tin tham chiếu chứng từ nguồn (`refType`, `refHeaderCode`, `refId`).

### 2.2 Quy Tắc Tham Chiếu Đa Chứng Từ N:N (Line-Level References)
- Một chứng từ WMS Header có thể gom nhiều dòng chi tiết từ nhiều chứng từ nguồn khác nhau.
- **Bộ 3 trường tham chiếu chuẩn trên Line**:
  - `refType`: Loại chứng từ nguồn (`PO`, `SO`, `REQ-GR`, `GR`...).
  - `refHeaderCode`: Mã chứng từ Header nguồn (dùng tra cứu/hiển thị).
  - `refId`: ID của dòng chứng từ chi tiết nguồn (**Khóa tham chiếu kỹ thuật chuẩn bắt buộc**).
- **Tuyệt đối loại bỏ**: Không sử dụng `refLineId` hay `refCode` trong các DTO/Model của phân hệ WMS.

### 2.3 Hai Nguyên Tắc Vàng Bảo Đảm Dữ Liệu Cân Bằng 100%
1. **Nguyên tắc Bảo toàn Tồn kho**:
   $$\sum \text{ItemLocation.onHand (Tất cả vị trí ô/kệ)} = \text{ItemWarehouse.onHand (Tồn kho tổng cấp Kho)}$$
2. **Nguyên tắc Tách biệt Độc lập giữa Kho tổng & Vị trí**:
   - Giao dịch Layer 1 (`GR`/`GI`) **chỉ tác động lên Kho tổng (`ItemWarehouse`)**.
   - Giao dịch Layer 2 (`PUT_AWAY`/`PICKING`) **chỉ tác động lên Vị trí kệ (`ItemLocation`)**.
   - Tác vụ Layer 2 **tuyệt đối KHÔNG cộng/trừ lại `ItemWarehouse` hay `ItemSite`**, tránh gây tính trùng lặp số dư.

---

## 3. Quy Trình Nghiệp Vụ Chi Tiết

### 3.1 Luồng Nhập Hàng (Inbound) & Cất Hàng (Put-Away)

#### A. Yêu Cầu Nhập Kho (`REQ-GR` - Layer 3)
- Quản lý hạn mức số lượng được phép nhập (`reqQuantity`).
- Hệ thống quản lý tiến độ nghiệp vụ bằng thuộc tính `state` (`NEW`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`) độc lập với `status` workflow chuẩn (1..5).
- Mỗi dòng `REQ-GR` có thể tham chiếu đến từng dòng Đơn mua hàng PO (`refType = PO`, `refHeaderCode = PO.code`, `refId = PoLine.id`).

#### B. Phiếu Nhập Kho Lõi (`GR` - Layer 1)
- Phân loại nguồn nhập qua `InvHeader.requestSourceType`:
  - `DIRECT`: Nhập kho trực tiếp, độc lập với Layer 3.
  - `WMS_REQUEST`: Bắt buộc mọi dòng `InvTransaction` phải tham chiếu dòng `REQ-GR` hợp lệ (`refType = REQ-GR`, `refHeaderCode = WmsRequestHeader.code`, `refId = WmsRequestLine.id`).
- **Validation & Lock khi duyệt GR theo `WMS_REQUEST`**:
  - Đối chiếu đúng: `refId`, `itemId`, `siteId`, `warehouseId`, `locationId`/`lotId` (nếu có hoạch định) và đơn vị tính `unit`.
  - Kiểm tra `incomingQuantity <= reqQuantity - executedQuantity`.
  - Khóa dòng `WmsRequestLine` dưới DB lock để cập nhật `executedQuantity` lũy kế. Chuyển `state = COMPLETED` khi mọi dòng đã hoàn thành.

#### C. Lệnh Cất Hàng (`PUT_AWAY` Task - Layer 2)
- Tham chiếu trực tiếp dòng phiếu nhập `InvTransaction` đã duyệt (`refType = GR`, `refHeaderCode = GR.code`, `refId = InvTransaction.id`).
- Cho phép gom nhiều dòng GR từ các phiếu khác nhau vào 1 Task Cất hàng.
- **Thực thi Cất hàng (`executeTask`)**:
  - Thủ kho quét barcode vị trí thực tế (`actualLocationCode`) và nhập số lượng cất (`actualQuantity`).
  - Hỗ trợ thực hiện từng phần (Partial Execution): dồn `executedQuantity`, dòng/task chỉ chuyển `COMPLETED` khi cất đủ.
  - `ItemLocationCalculationProcessor.processTaskLocationStock`:
    - Giảm `ItemLocation.onHand` tại vị trí nhận hàng tạm (`fromLocationId`).
    - Tăng `ItemLocation.onHand` tại vị trí kệ cất hàng (`toLocationId` / `actualLocationCode`).
    - Ghi nhận 2 dòng `ItemLocationHistory`: `DECREASE` nguồn và `INCREASE` đích.
    - Giữ nguyên `ItemWarehouse.onHand` cấp kho tổng.

---

### 3.2 Luồng Xuất Hàng (Outbound), Giữ Hàng & Lấy Hàng (Picking)

> **Đặc tả triển khai authoritative:** [wms_outbound_full_specification.md](./wms_outbound_full_specification.md). Mọi chi tiết schema, state machine, API, locking, partial, lot, picking, cancel và reversal của outbound phải tuân theo tài liệu này.

#### A. Yêu Cầu Xuất Kho (`REQ-GI` - Layer 3) & Giữ Hàng (Allocation)
- Bắt buộc kiểm tra tồn kho khả dụng: $\text{reqQuantity} \le \text{ItemWarehouse.available}$.
- Ngay khi `REQ-GI` **gửi duyệt**, hệ thống giữ hàng bằng allocation loại `REQ_GI`:
  $$\text{ItemWarehouse.allocated} = \text{allocated cũ} + \text{reqQuantity}$$
  $$\text{ItemWarehouse.available} = \text{ItemWarehouse.onHand} - \text{ItemWarehouse.allocated}$$
- Khi approve `REQ-GI` chỉ đổi `status/state`; không giữ lần hai và không trừ `onHand`.
- Request mặc định giữ số tổng cấp item/site/warehouse; lot/location cụ thể được GI/Picking xác định nếu request không hoạch định cứng.

#### B. Phiếu Xuất Kho Lõi (`GI` - Layer 1)
- `InvHeader.requestSourceType = DIRECT`: giữ nguyên luồng hiện tại, GI giữ tồn khi `startRequest`.
- `InvHeader.requestSourceType = WMS_REQUEST`: GI claim/chuyển quyền giữ từ allocation `REQ_GI`, không tăng `allocatedGi` lần hai.
- Lưu GI vẫn chạy pipeline `com.xdp.inv.handler.transaction.gi` để sinh `InvTransaction` và `LotTransaction`, kể cả khi request chỉ nhập số tổng.
- Phê duyệt phiếu GI giảm `LotMaster`, `ItemWarehouse.onHand`, consume allocation, giảm `allocatedGi` và cập nhật `WmsRequestLine.executedQuantity` trong cùng transaction.
- Tính đơn giá xuất kho từ `ItemSite.averageCost` và đồng bộ lũy kế xuất về SO/REQ-GI.

#### C. Lệnh Lấy Hàng (`PICKING` Task - Layer 2)
- Thuật toán tự động gợi ý vị trí xuất (`fromLocationId`) ưu tiên FEFO (hạn dùng gần nhất) hoặc FIFO (nhập trước xuất trước).
- Picking xác nhận lot/location/số lượng thực lấy trước khi GI post và không giảm `ItemWarehouse.onHand`.
- Với staging, picking di chuyển `ItemLocation` hai vế storage → staging; GI post/dispatch mới giảm staging và kho tổng đồng thời để giữ bất biến vị trí-kho tổng.
- Với confirm-only, picking chưa giảm vị trí; GI post gọi Layer-2 processor giảm đúng source location cùng lúc giảm kho tổng.

---

## 4. Quy Tắc Hiệu Năng & Đồng Thời (Performance & Concurrency)

### 4.1 Quy Tắc Bắt Buộc Tránh N+1 Query
- **CẤM** gọi Repository, Service, Cache hoặc External API bên trong vòng lặp (`for`, `while`) hoặc stream callback (`stream().map(...)`, `forEach`).
- **Quy trình chuẩn**:
  1. Thu thập toàn bộ danh sách IDs/Codes cần thiết trong bộ nhớ.
  2. Thực hiện 1 câu lệnh Query Batch/Map để nạp dữ liệu một lần duy nhất.
  3. Chuyển đổi dữ liệu nạp thành `Map<ID, Entity>` bằng Stream `collect(Collectors.toMap(...))`.
  4. Vòng lặp tính toán hoàn toàn trong bộ nhớ (In-Memory).
  5. Kết thúc bằng `saveAll()` hoặc `XDPBaseBatchSaver` (JDBC Batch).

### 4.2 Cấu Trúc Khóa Phân Tán (Redis Multi-Lock)
- Sử dụng `RedisLockService` để chống Race Condition khi thực thi đồng thời:
  - Khóa Task: `wms:lock:task:{taskId}`
  - Khóa Dòng Nguồn (Source Line): `wms:lock:source:{refType}:{refId}`
  - Khóa Tồn Vị Trí: `wms:lock:location:{siteId}:{warehouseId}:{locationId}:{itemId}:{lotId}`
- **Quy tắc Lock Safety**: Khóa Redis bắt buộc được giữ đến sau khi `TransactionTemplate` commit thành công xuống PostgreSQL (`TransactionSynchronizationManager`).

### 4.3 Pattern Handler Mở Rộng & Fallback Workflow
- Sử dụng Pattern **Chain of Responsibility / Strategy** cho Workflow Handlers:
  - `BaseWmsRequestWorkflowHandler` và `BaseWmsTaskWorkflowHandler` đóng vai trò Fallback Concrete Spring Components với `@Order(Ordered.LOWEST_PRECEDENCE)`.
  - Các Handler nghiệp vụ đặc thù (`InboundRequestWorkflowHandler`, `PutAwayTaskWorkflowHandler`) sử dụng `@Order(100)` để ưu tiên xử lý trước.

---

## 5. Ma Trận Bảng Dữ Liệu & Các SQL Migration

### 5.1 Ma Trận Bảng Dữ Liệu Hệ Thống

| Tên Bảng DB | Tầng Kiến Trúc | Khóa Chính / Phân Vùng | Trách Nhiệm Dữ Liệu |
| :--- | :--- | :--- | :--- |
| **`wms_request_header`** | Layer 3 | `id` (Snowflake) | Header phiếu yêu cầu (`code`, `request_type`, `status`, `state`). |
| **`wms_request_line`** | Layer 3 | `id` (Snowflake) | Chi tiết yêu cầu (`item_id`, `req_quantity`, `executed_quantity`, `ref_type`, `ref_header_code`, `ref_id`). |
| **`wms_task`** | Layer 2 | `id` (Snowflake) | Header tác vụ vận hành (`code`, `task_type`, `status`, `operator_id`). |
| **`wms_task_line`** | Layer 2 | `id` (Snowflake) | Chi tiết tác vụ vận hành (thực thể Java: `WmsTaskLine`) (`quantity`, `executed_quantity`, `from_location_id`, `to_location_id`, `ref_type`, `ref_header_code`, `ref_id`). |
| **`wms_request_fulfillment`** | Layer 3/2/1 | `id` (Snowflake) | Liên kết request allocation với GI/Picking; theo dõi claimed/picked/issued/variance và lifecycle. |
| **`item_location`** | Layer 2 | `id` (Snowflake) | Tồn kho chi tiết thực tế tại từng Vị trí ô/kệ (`on_hand`, `allocated`, `available`). |
| **`item_location_history`** | Layer 2 | `id` (Snowflake) | Lịch sử biến động tồn vị trí (`command = INCREASE/DECREASE`). |
| **`item_warehouse_allocation`**| Layer 3 / 2 | `id` (Snowflake) | Lưu trữ số lượng giữ hàng trước (`allocated`) tại cấp Kho tổng. |
| **`inv_header`** | Layer 1 | `id` (Snowflake) | Header phiếu kho lõi (`request_source_type = DIRECT / WMS_REQUEST`). |
| **`inv_transaction`** | Layer 1 | `id` (Snowflake) | Dòng chi tiết phiếu kho lõi. |
| **`item_warehouse`** | Layer 1 | `id` (Snowflake) | Tồn kho cấp Kho tổng (`on_hand`, `allocated`, `available`). |
| **`item_site`** | Layer 1 | `id` (Snowflake) | Giá vốn bình quân di động (`average_cost`) cấp Nhà máy. |

### 5.2 Danh Sách Script Migration Đã Tạo
1. `.agents/migration_add_item_location_unique.sql` / `V20260723_01__add_item_location_unique_index.sql`: Thêm Unique Index chống trùng lặp `ItemLocation` với `COALESCE(lot_id, 0)`.
2. `.agents/migration_add_wms_request_state.sql` / `V20260723_02__add_wms_request_state.sql`: Thêm cột `state` cho `WmsRequestHeader` (`NEW`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`).
3. `V20260723_03__add_inv_header_request_source_type.sql`: Thêm cột `request_source_type` cho `InvHeader` (`DIRECT`, `WMS_REQUEST`).

---

## 6. Trạng Thái Hiện Tại & Kế Hoạch Phát Triển (Roadmap)

### 6.1 Các Hạng Mục Đã Hoàn Thành (Verified)
- [x] **Bộ API Chuẩn Chuẩn Hóa Cho `WmsRequestHeader`**:
  - `POST /wms/request/search`: Tìm kiếm phân trang (hỗ trợ `statusWork` lọc workflow).
  - `POST /wms/request/export`: Xuất dữ liệu danh sách phiếu yêu cầu (Excel).
  - `GET /wms/request/count-task`: Đếm số lượng công việc Workflow (`TaskCountResponse`).
- [x] **Bộ API Chuẩn Chuẩn Hóa Cho `WmsTask`**:
  - `POST /wms/task/search`: Tìm kiếm task có phân trang (hỗ trợ `statusWork` lọc workflow).
  - `POST /wms/task/export`: Xuất dữ liệu danh sách task (Excel).
  - `GET /wms/task/count-task`: Đếm số lượng công việc Workflow (`TaskCountResponse`).
- [x] **Loại Bỏ Các API & Interface Thừa**:
  - Đã loại bỏ `searchRequestsWithTasks` và `searchTasksWithDetails`.
  - Đã loại bỏ `WmsRequestTaskCountResponse` và các API `count-tasks` dư thừa.
- [x] **Bộ Lọc Mode Đa Chọn (Multi-Select Filter)**:
  - Hỗ trợ truyền mảng `modes`: `["DIRECT", "PO"]` hoặc dạng số `[1, 2]`. Không truyền thì tự động lấy tất cả các mode.
- [x] **Loại Bỏ Hoàn Toàn Tham Số Boolean Trong Query (Chuẩn Hóa Theo InvHeaderService)**:
  - Loại bỏ hoàn toàn các cờ cờ boolean (`hasIds`, `hasModes`...) trong tham số phương thức Repository và JPQL/Native query.
  - Áp dụng sentinel values chuẩn hệ thống:
    - ID: `-1L` (`-1L IN :ids OR entity.id IN :ids`)
    - String / Mode / Type / State / Keyword: `'#'` (`'#' IN :modes OR entity.mode IN :modes`, `:keyword = '#' OR ...`)
    - Integer Status: `-1` (`:status = -1 OR entity.status = :status`)
- [x] **Chuẩn Hóa Projection & Truy Vấn Workflow Giống Hệt InvHeaderService**:
  - Khai báo 2 Interface Projection: `WmsRequestHeaderProjection` và `WmsTaskProjection` (chứa phương thức default `toDTO()` tự động gọi `dto.buildConfigWorkflow()`).
  - Triển khai đủ 5 phương thức query chuẩn trong Repositories (`WmsRequestHeaderRepo` & `WmsTaskRepo`):
    - `Page<Projection> searchAll(...)`: Lấy danh sách phiếu khi `statusWork == -1`.
    - `Page<Projection> searchWithTask(...)`: Lấy danh sách phiếu có tham gia Workflow (`{h-schema}workflow_task`, `{h-schema}workflow_task_involve`, `{h-schema}workflow_group`) theo `statusWork` (`0`: Phiếu tôi tạo, `1`: Việc cần tôi duyệt, `2`: Việc tôi đã duyệt).
    - `List<Projection> searchAll(...)`: Xuất dữ liệu Excel khi `statusWork == -1`.
    - `List<Projection> searchWithTask(...)`: Xuất dữ liệu Excel khi `statusWork != -1`.
    - `TaskCountResponse countTaskSummary(...)`: Đếm tổng quan số lượng công việc Workflow (`countAll`, `countPending`, `countApproved`, `countRequest`).
- [x] **Tích Hợp `workflowConfig` Tự Động**:
  - Bổ sung `workflowConfig` trong `WmsRequestHeaderDTO` (`refEntity = "wms_request_header"`) và `WmsTaskDTO` (`refEntity = "wms_task"` với `EntityType.wms_task` trong `ApplicationConstants`).
  - Tự động gọi `buildConfigWorkflow()` trước khi trả response trên tất cả các API get detail/header/search.
- [x] Đã hoàn thiện cấu trúc DTO, Entity, Repository cho `WmsRequestHeader`, `WmsRequestLine`, `WmsTask`, `WmsTaskLine`, `ItemLocation`, `ItemLocationHistory`.
- [x] Đã tích hợp `InvHeader.requestSourceType` cho phép phân biệt phiếu GR trực tiếp vs phiếu GR theo `REQ-GR`.
- [x] Đã chuẩn hóa luồng GR Pipeline (`ValidateRequestStep` & `UpdatePlanningStep`).
- [x] Đã xử lý `ItemLocationCalculationProcessor` dồn/xả tồn vị trí hai vế (`fromLocationId` $\rightarrow$ `toLocationId`) và ghi lịch sử `DECREASE`/`INCREASE` đầy đủ.
- [x] Đã xóa bỏ triệt để các truy vấn N+1 trong WMS search request/task.
- [x] Đã biên dịch `:sdk:compileJava :service:compileJava` thành công 100% (`BUILD SUCCESSFUL`).

### 6.2 Kế Hoạch Ưu Tiên Phát Triển Tiếp Theo (Next Development Tasks)

#### Ưu Tiên P0 (Core Stability & Data Safety)
0. **Triển khai WMS Outbound đầy đủ theo đặc tả**:
   - Tài liệu: `.agents/business/wms/wms_outbound_full_specification.md`.
   - Thực hiện tuần tự Phase 1 → Phase 4; không làm thay đổi regression GI `DIRECT`.
1. **Rà soát & Chạy Migration Unique Index `ItemLocation`**:
   - Thực thi script `V20260723_01__add_item_location_unique_index.sql` trên các môi trường test/staging để đảm bảo không bị nhân bản bản ghi `ItemLocation`.
2. **Kiểm Soát Phân Bổ `sourceQuantity`, `allocatedQuantity`, `executedQuantity`, `remainingQuantity`**:
   - Hoàn thiện thuộc tính tính toán `remainingQuantity` và `fullyUsed` trên API response của WMS Task/Request.
   - Chặn không trả về các Task completed cũ khi nguồn vẫn còn số lượng khả dụng chưa cất hết.
3. **Bổ Sung Validation Chuẩn Cho Create/Update WmsTask**:
   - Kiểm tra mã `siteCode`, `warehouseCode`, `locationCode` hợp lệ và đảm bảo vị trí cất hàng không vượt quá cấp độ cấu hình `maxLocationType` của kho.

#### Ưu Tiên P1 (Test Coverage & Optimization)
4. **Xây Dựng Bộ Unit Test / Concurrency Test Suite**:
   - Tạo test case giả lập 2 PDA cùng `executeTask` trên 1 dòng GR nguồn đồng thời.
   - Check tính toàn vẹn dữ liệu khi cất hàng từng phần (Partial Put-Away nhiều lần).
   - Test luồng rollback transaction khi Redis lock bị ngắt đột ngột.
5. **Rà Soát Toàn Bộ Unused Dependency Injection**:
   - Quét dọn các Service/Repository inject thừa trong package `com.xdp.inv.wms`.

---

## 7. Hướng Dẫn Bắt Đầu Phiên Làm Việc (Handover Guide)

Khi bắt đầu phiên làm việc tiếp theo để phát triển WMS:
1. Đọc kĩ tài liệu này (`.agents/business/wms/wms_master_specification.md`).
2. Nếu làm outbound, đọc toàn bộ `.agents/business/wms/wms_outbound_full_specification.md`.
3. Xem nhật ký công việc gần nhất tại `.agents/chats/2026-07-23.md`.
4. Kiểm tra trạng thái mã nguồn qua lệnh `git status --short`.
5. Khởi động biên dịch xác nhận môi trường:
   ```bash
   ./gradlew compileJava
   ```
6. Tiếp tục thực hiện danh sách công việc ưu tiên tại **Mục 6.2**.
