# SCM Inventory Service (scm-inv-service) - Hướng dẫn cho AI Agents

> [!NOTE]
> **NHẬT KÝ THẢO LUẬN:** Ngoài tài liệu nghiệp vụ tĩnh này, hãy đọc các file nhật ký hội thoại hàng ngày trong thư mục [.agents/chats/](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/.agents/chats) để cập nhật nhật ký hội thoại hàng ngày, tiến trình thực hiện công việc và các quyết định nghiệp vụ mới nhất từ User.

---

## 1. Tổng quan hệ thống & Công nghệ (Tech Stack)

**scm-inv-service** (Supply Chain Management - Inventory Service) là dịch vụ quản lý kho bãi, lô hàng, tính toán giá vốn và đồng bộ dữ liệu giao dịch trong hệ thống ERP.

*   **Ngôn ngữ & Framework**: Java 21, Spring Boot (hỗ trợ cả Webflux và JPA).
*   **Quản lý mã nguồn**: Gradle (Dự án Multi-module).
*   **Cơ sở dữ liệu**: PostgreSQL (Schema: `scm_inv_service`).
*   **Messaging & Integration**: Kafka (dùng để đồng bộ dữ liệu sự kiện giữa các microservices PO, SO, GL, Invoice).
*   **Caching & Locking**: Redis (lưu cấu hình cache và thực hiện distributed lock cho background jobs).
*   **NoSQL**: CouchDB (lưu trữ tài liệu/dữ liệu dạng document).
*   **Build & Deployment**: Hỗ trợ GraalVM Native Image (được cấu hình sẵn qua `bootBuildImage` và `BaseRuntimeHintRegister`), đóng gói bằng Docker và deploy qua Helm Chart lên Kubernetes.
*   **Observability**: Cấu hình sẵn OpenTelemetry Collector, Prometheus, Grafana, Loki và Tempo cho việc giám sát hiệu năng và log tập trung.

---

## 2. Cấu trúc thư mục dự án (Project Modules)

Dự án được tổ chức thành 2 module Gradle chính:

1.  **`sdk`** (`com.xdp.scm_inv.sdk`):
    *   Chứa các API, HTTP Client, DTO dùng chung, cấu trúc tìm kiếm (`search`), cùng các định nghĩa hằng số hệ thống (`ApplicationConstants`).
    *   Được build và publish thành thư viện `scm-inv-sdk` để các microservices khác (`scm-po-service`, `scm-so-service`...) import và sử dụng.
2.  **`service`** (`com.xdp.inv`):
    *   Chứa mã nguồn triển khai nghiệp vụ chi tiết của Inventory Service.
    *   Cấu trúc các package bên trong `service/src/main/java/com/xdp/inv`:
        *   `controller`: Cung cấp các REST API endpoint.
        *   `model`: Các thực thể JPA chính đại diện cho các bảng dữ liệu kho.
        *   `repository`: Chứa Spring Data JPA Repositories và thư mục `custom` xử lý ghi batch hiệu năng cao qua JDBC Connection thuần.
        *   `service`: Lớp xử lý nghiệp vụ trung gian.
        *   `event` & `sync`: Nơi chứa các Listener lắng nghe các Kafka topics và các Handler xử lý đồng bộ chứng từ từ PO, SO, GL.
        *   `handler/sync_calculation`: Bộ xử lý tính toán kho chính khi duyệt chứng từ nhập/xuất/điều chuyển/kiểm kê.
        *   `job`: Các tác vụ chạy ngầm định kỳ (Tự động tạo phân vùng bảng database, dọn dẹp log, tổng hợp dữ liệu kho hàng tháng).

---

## 3. Thực thể dữ liệu chính (Core Data Models)

> [!IMPORTANT]
> **Identifier Migration (Chuyển đổi từ ID sang Code)**: Toàn bộ hệ thống đã chuyển đổi các khóa ngoại định danh thực thể từ kiểu `Long` (ID) sang `String` (Code).
> * `itemId` / `itemIds` $\rightarrow$ `itemCode` / `itemCodes`
> * `siteId` / `siteIds` $\rightarrow$ `siteCode` / `siteCodes`
> * `warehouseId` / `warehouseIds` $\rightarrow$ `warehouseCode` / `warehouseCodes`
> * `locationId` / `locationIds` $\rightarrow$ `locationCode` / `locationCodes`
> * `lotId` / `lotIds` / `lotMasterId` $\rightarrow$ `lotCode` / `lotCodes`
>
> Các truy vấn JPA/JPQL và custom repositories đã được cập nhật để thực hiện JOIN và lọc theo trường `Code` (String) thay vì ID.

*   **`InvHeader`**: Đại diện cho phần thông tin chung (Header) của phiếu kho (Mã giao dịch `code`, loại giao dịch `transType`, ngày chứng từ `documentDate`, tổng tiền `totalAmount`, trạng thái `status`...). *Chú ý: Các trường `siteId` và `toSiteId` đã bị loại bỏ khỏi thực thể `InvHeader` và DTO.*
*   **`InvTransaction`**: Đại diện cho các dòng chi tiết (Detail Lines) của phiếu kho (Số lượng `quantity`, đơn giá `unitCost`, tổng tiền `totalAmount`, tham chiếu lô `lotId`...).
*   **`Item`**: Master data của hàng hóa/vật tư.
*   **`Warehouse` & `Site`**: Master data của kho bãi và nhà máy (Phân cấp kho: `WAREHOUSE` -> `ZONE` -> `RACK` -> `ROW`).
*   **`ItemWarehouse`**: Lưu số lượng tồn kho vật tư thực tế tại từng vị trí kho (`onHand`, số lượng đang giữ `allocated`, số lượng khả dụng `available = onHand - allocated`).
*   **`ItemSite`**: Lưu thông tin giá vốn (giá trung bình `averageCost`, giá tiêu chuẩn `standardCost`, giá mua gần nhất `lastCost`) của vật tư tại cấp độ nhà máy (`Site`).
*   **`LotMaster` & `LotHistory`**: Quản lý thông tin số lô, hạn sử dụng, số lượng khả dụng của từng lô hàng cụ thể.
*   **`ItemWarehouseAllocation`**: Ghi nhận lượng hàng tồn kho được giữ trước (reservation) cho các đơn hàng SO, DO hoặc phiếu xuất GI.
*   **`PricingConfig` & `PricingConfigMethod`**: Thiết lập và quản lý phương pháp tính giá vật tư theo kỳ (`period`) và phạm vi áp dụng (`COMPANY`/`SITE`). *Đã được tích hợp bộ API REST hoàn chỉnh tại `/pricing-config` (CRUD và Search).*
*   **`PricingPeriodBalance`**: Bảng số dư và cân đối tính toán giá vốn của vật tư theo từng kỳ kế toán.

---

## 4. Quy trình nghiệp vụ & Tính toán tồn kho (Core Inventory Logic)

Mọi biến động kho đều được tính toán lại khi chứng từ được phê duyệt (`STATUS_APPROVED`). Lớp xử lý trung tâm là bộ các Handlers trong gói `com.xdp.inv.handler.sync_calculation`:

### A. Nhập kho (Goods Receipt - `GRCalculationHandler`)
*   **Loại giao dịch**: Nhập mua hàng (`GR-PO`), nhập sản xuất (`GR-PROD`), khách trả hàng (`GR-RETURN`), nhập gia công (`GR-SUB`), nhập nội bộ (`GR-ICR`), nhập trực tiếp (`GR-DIRECT`).
*   **Xử lý tồn kho**:
    1.  Tự động sinh mã lô hàng hoặc map lô từ thông tin đầu vào. Tạo thực thể `LotMaster` và `LotHistory` ghi nhận tăng số lượng khả dụng.
    2.  Cập nhật tăng `onHand` và `available` trong `ItemWarehouse`.
*   **Tính giá vốn (Moving Average)**:
    *   Hệ thống hỗ trợ các phương pháp: Bình quan gia quyền di động (`AVERAGE`), Giá tiêu chuẩn (`SC`), Đích danh (`LOT`), FIFO, LIFO, FEFO, NO_COST.
    *   Với phương pháp `AVERAGE`, giá trung bình tại `ItemSite` được tính toán lại theo công thức:
        $$\text{averageCost} = \frac{\text{Giá trị tồn cũ} + \text{Giá trị nhập mới}}{\text{Số lượng tồn cũ} + \text{Số lượng nhập mới}}$$
*   **Đồng bộ PO**: Cập nhật lượng đã nhận thực tế về Đơn mua hàng (PO) qua `RefUsagePoProcessor`.

### B. Xuất kho (Goods Issue - `GICalculationHandler`)
*   **Loại giao dịch**: Xuất bán hàng (`GI-SO`), xuất sản xuất (`GI-PROD`), xuất gia công (`GI-SUB`), trả NCC (`GI-RETURN`), tiêu dùng nội bộ (`GI-COST`), xuất sửa chữa tài sản (`GI-FA`), v.v.
*   **Xử lý tồn kho**:
    1.  Tìm kiếm các lô hàng hợp lệ dựa trên phương pháp tính giá (FIFO, LIFO, FEFO hoặc đích danh LOT). Khấu trừ số lượng khả dụng của lô trong `LotMaster`.
    2.  Tiêu thụ và giải phóng số lượng đã giữ chỗ (`ItemWarehouseAllocation` của SO/DO/GI).
    3.  Cập nhật giảm `onHand` và `available` trong `ItemWarehouse`.
*   **Tính giá vốn xuất kho**:
    *   Lấy giá vốn hiện tại từ bảng `ItemSite` làm đơn giá xuất kho (`unitCost` trên dòng `InvTransaction`).
*   **Đồng bộ SO**: Cập nhật số lượng đã xuất kho thực tế về đơn bán hàng (SO) qua `RefUsageSoProcessor`.

### C. Điều chuyển (Transfer - `TransferCalculationHandler`)
*   Điều chuyển nội bộ (`TRN-IN`) thực chất là một cặp giao dịch ghi nhận giảm số lượng ở kho nguồn (Source) và tăng số lượng ở kho đích (Target).

### D. Kiểm kê & Điều chỉnh (Adjustment - `AdjustCalculationHandler`)
*   Xử lý chênh lệch kiểm kê:
    *   `ADJ-IN` (Điều chỉnh tăng): Ghi nhận tăng tồn kho và cập nhật lại đơn giá trung bình.
    *   `ADJ-OUT` (Điều chỉnh giảm): Khấu trừ số lượng tồn kho theo đơn giá bình quân hiện tại.

---

## 5. Đồng bộ dữ liệu & Tích hợp (Kafka Integration)

Hệ thống liên kết chặt chẽ với các dịch vụ khác thông qua cơ chế Event-Driven sử dụng Kafka:
*   **Đầu vào (Consumers)**: Lắng nghe các topics đồng bộ từ PO, SO, Invoice, GL (ví dụ topic: `scm-inv-service-sync-po-test`, `scm-inv-service-sync-so-test`...).
    *   Khi có sự kiện đồng bộ chứng từ kho mới, `SyncTransactionService` sẽ tìm `SyncHandler` tương ứng (như `GrSyncHandler`, `GiSyncHandler`) để lưu trữ phiếu kho tạm thời và thực hiện tự động duyệt/tính toán kho nếu cấu hình `syncAuto = true`.
*   **Đầu ra (Publishers)**: Sau khi phiếu kho hạch toán thành công, hệ thống đẩy thông tin hoạch toán kế toán (`InvAccounting`) và đối tượng chiều phân tích (`CoElement`) sang General Ledger (GL - Sổ cái) thông qua Kafka để ghi nhận bút toán tự động.

---

## 6. Thiết kế tối ưu hóa & Tác vụ ngầm (Optimization & Jobs)

### Ghi Batch hiệu năng cao (`XDPBaseBatchSaver`)
*   Để xử lý hàng ngàn giao dịch kho cùng lúc mà không bị nghẽn do JPA/Hibernate, hệ thống triển khai `XDPBaseBatchSaver`.
*   Sử dụng kết nối JDBC (`Connection`) trực tiếp và cơ chế `addBatch()` / `executeBatch()` của `PreparedStatement` nhằm phân tách dữ liệu cần `INSERT` và `UPDATE` để ghi trực tiếp xuống database theo từng lô (`batchSize`).

### Quản lý phân vùng bảng (Table Partitioning)
*   Để tối ưu hóa truy vấn đối với các bảng lịch sử có dung lượng cực lớn, hệ thống thực hiện phân vùng bảng theo tháng (Monthly Partition) đối với các bảng:
    *   `item_warehouse_history` (phân vùng theo `trans_date`)
    *   `lot_history` (phân vùng theo `trans_date`)
    *   `warehouse_monthly_summary` (phân vùng theo `month_date`)
    *   `item_site_history` (phân vùng theo `create_date`)
*   `PartitionMaintenanceJob` chạy ngầm định kỳ (cấu hình cron `0 5 0 1 * *` - mùng 1 hàng tháng) tự động gọi SQL để tạo trước các phân vùng bảng PostgreSQL cho tháng hiện tại và tháng tiếp theo.

### Distributed Lock bằng Redis
*   Các background jobs (`WarehouseMonthlySummaryJob`, `PartitionMaintenanceJob`...) sử dụng `JobLockService` thông qua Redisson để đảm bảo tại một thời điểm chỉ có duy nhất một instance của service thực thi tác vụ chạy ngầm, tránh xung đột dữ liệu.

---

## 7. Lệnh nhanh cho AI (AI Shortcuts)

*   **Lệnh `!sync-git`**: Khi User nhập `!sync-git`, AI bắt buộc phải thực hiện quy trình sau:
    1.  Chạy lệnh Git (`git log -n 5 --oneline` và `git diff HEAD~5 HEAD` hoặc tương đương) để phân tích tối đa 5 commits mới nhất của các thành viên khác trong nhóm.
    2.  Xác định các thay đổi quan trọng về nghiệp vụ, API, cấu trúc bảng dữ liệu hoặc logic tính toán.
    3.  Cập nhật trực tiếp các thông tin nghiệp vụ mới này vào các mục tương ứng trong file `.agents/AGENTS.md`.
    4.  Tự động tạo hoặc ghi nhận nhật ký ngày hôm nay vào thư mục `.agents/chats/` để lưu vết lịch sử đồng bộ.

---

## 8. Quy tắc tổ chức tài liệu (Document Organization Rules)

*   **Tổ chức tập trung**: Tất cả các tài liệu bổ sung liên quan đến tác vụ (bao gồm `skills` tùy chỉnh, `learning`, tài liệu phân tích nghiệp vụ mới dạng `.md`) được tạo ra trong quá trình phát triển bắt buộc phải lưu trữ tập trung tại thư mục `.agents/` (ví dụ: `.agents/learning.md`, `.agents/skills/`, v.v.). Không tạo các tệp tài liệu này ở thư mục gốc hoặc các thư mục mã nguồn khác trừ khi có yêu cầu cụ thể từ User.

