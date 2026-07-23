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
> * Entity và database chỉ lưu khóa `lotId` / `lot_id`; không sử dụng `lotMasterId` / `lot_master_id`.
> * DTO vẫn nhận/trả `lotCode`; backend luôn resolve code sang ID trước, chỉ dùng ID đầu vào khi code không được truyền.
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
*   **`ItemSerial` & `ItemSerialHistory`**: Quản lý, theo dõi số Serial (Serial Number Tracking) bao gồm trạng thái hiện tại (`site_code`, `warehouse_code`, `location_code`, `lot_code`, `serial_status`) và lịch sử biến động (`trans_type`, `command`, `trans_date`).
*   **`ItemExchange`**: Lưu thông tin quy đổi đơn vị tính (UOM) giữa các đơn vị đo lường khác nhau của vật tư.
*   **`ItemPackaging`**: Lưu thông tin đặc tả quy cách đóng gói (Packaging Specification) phục vụ WMS độc lập cho từng mã đơn vị tính (UOM) của vật tư:
    *   `barcode`: Mã vạch của quy cách (ITF-14, SSCC...).
    *   `length`, `width`, `height`: Kích thước vật lý của thùng/pallet.
    *   `grossWeight`: Trọng lượng cả bì của thùng/pallet.
*   **`HandlingUnit` & `HandlingUnitItem`**: Quản lý đơn vị trung chuyển bốc xếp vật lý (Handling Unit - Pallet/Thùng trung chuyển) trong WMS:
    *   `HandlingUnit`: Định nghĩa mã pallet (`code`), cấu trúc xếp chồng (`parentCode`), vị trí vật lý (`warehouseCode`, `locationCode`) và trạng thái (`status`).
    *   `HandlingUnitItem`: Khai báo chi tiết hàng hóa chứa bên trong HU (gồm mã vật tư, số lô, số lượng quy đổi và liên kết mã số Serial cụ thể của sản phẩm).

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
*   **Cơ chế hoạt động**: Giao dịch điều chuyển thực chất là một cặp biến động giảm tại kho nguồn (Source) và tăng tại kho đích (Target).
*   **Hỗ trợ số lượng tùy ý (Một phần hoặc Toàn bộ)**:
    1.  **Kiểm tra tính khả dụng**: Hệ thống kiểm tra lượng cần chuyển `transferQty` với lượng sẵn có của lô hàng tại kho nguồn (`sourceDTO.available`). Nếu không đủ, hệ thống sẽ báo lỗi `lot_transaction_validate_insufficient_availability`.
    2.  **Khấu trừ nguồn**: Giảm đúng `transferQty` khỏi `available` và `quantity` của lô hàng tại kho nguồn (`sourceDTO`), tự động chuyển trạng thái lô nguồn thành `INACTIVE` nếu lượng khả dụng bằng 0. Giảm lượng tương ứng tại kho nguồn (`ItemWarehouse` nguồn).
    3.  **Tăng nhận tại đích**: Cộng thêm đúng `transferQty` vào `available` và `quantity` của lô hàng tại kho đích (`targetDTO`). Nếu lô hàng chưa từng tồn tại ở kho đích, hệ thống sẽ tự động nhân bản thông tin lô và sinh mã ID mới. Tăng lượng tương ứng tại kho đích (`ItemWarehouse` đích).
    4.  **Tính toán lại Giá trung bình & Lịch sử**:
        *   Nếu điều chuyển khác Nhà máy (`Site` nguồn khác `Site` đích), hệ thống gọi `processItemSiteWithCostRecalculation` để cập nhật số lượng khả dụng của `item_site` đích và tính toán lại Đơn giá trung bình di động (`averageCost`) của vật tư tại nhà máy đích dựa trên giá trị chuyển đến từ nhà máy nguồn (lấy theo giá trung bình của nhà máy nguồn, hoặc fallback sang đơn giá giao dịch) sử dụng phép chia độ chính xác cao `MathContext.DECIMAL128`.
        *   Nếu cùng nhà máy (`Site`), hệ thống chỉ thực hiện cộng/trừ số lượng khả dụng ở `item_site` mà không làm thay đổi giá trị trung bình.
        *   Tạo đầy đủ 2 dòng lịch sử biến động cho mỗi bảng (`lot_history`, `item_warehouse_history`, `item_site_history`): 1 dòng giảm (Command `DECREASE`) ở nguồn và 1 dòng tăng (Command `INCREASE`) ở đích.
*   **Hỗ trợ điều chuyển vòng**: Nhờ cơ chế trừ/cộng lượng thực tế và ghi nhận lịch sử đầy đủ theo dòng thời gian, hệ thống hỗ trợ tốt các nghiệp vụ điều chuyển đi điều chuyển lại giữa các kho/nhà máy mà không bao giờ bị lệch lũy kế hoặc báo cáo.
*   **Tự động ánh xạ và bù đắp chéo ID và Code (Cả Luồng Lưu và Import)**:
    *   Hỗ trợ tiền xử lý tự động giải quyết (pre-resolve) mã vật tư, vị trí kho và số lô từ ID nếu Client/Frontend chỉ truyền ID mà không truyền Code hoặc ngược lại, đảm bảo hệ thống luôn có đủ cả Code và ID.
    *   Khắc phục lỗi ghi thiếu các trường ID (`siteId`, `warehouseId`, `locationId`) ở các dòng giao dịch đích và giao dịch lô đích (`targetTransaction`, `targetLotTx`), đảm bảo lưu trữ chính xác vào cơ sở dữ liệu.
*   **Import dữ liệu điều chuyển (`TransferImportHandler`)**:
    *   Hỗ trợ import dữ liệu chuyển kho hàng loạt thông qua API `/import-data` (TransactionType = `TRN`).
    *   Tự động phân tích và tải trước (resolve) thông tin của cả vị trí nguồn (`locationCode`) và vị trí đích (`toLocationCode` lấy từ trường `data` hoặc `lotTransactionTransferDTO`).
    *   Tự động nhân bản và sinh ra cặp giao dịch tương ứng: giao dịch nguồn (`srcTransaction` với `refType = SOURCE`) và giao dịch đích (`targetTransaction` với `refType = TARGET`) liên kết qua một `transferCode` (refCode) duy nhất.
    *   Xác thực số lượng lớn hơn 0 và kiểm tra số lô ở vị trí nguồn phải đủ lượng khả dụng trước khi tạo phiếu.
    *   **Quy tắc xử lý nguồn (Source Resolution)**: Ưu tiên xử lý từ `lotCode`/`lotId` trước (từ `LotMaster` suy ra đủ `item`, `site`, `warehouse`, `location`). Trường hợp không truyền `lot`, hệ thống sẽ tự động tìm kiếm lô phù hợp dựa trên bộ tham số `item`, `site`, `warehouse`, `location`.
    *   **Hạch toán Kế toán (Transfer Accounting)**: Tạo 2 dòng `inv_accounting` tương ứng: dòng Nợ (DEBIT - Nhập kho) mang `lot_transaction_id` của lô giao dịch Đích (`targetRow`), và dòng Có (CREDIT - Xuất kho) mang `lot_transaction_id` của lô giao dịch Nguồn (`sourceRow`).

### D. Kiểm kê & Điều chỉnh (Adjustment - `AdjustCalculationHandler`)
*   Xử lý chênh lệch kiểm kê:
    *   `ADJ-IN` (Điều chỉnh tăng): Ghi nhận tăng tồn kho và cập nhật lại đơn giá trung bình.
    *   `ADJ-OUT` (Điều chỉnh giảm): Khấu trừ số lượng tồn kho theo đơn giá bình quân hiện tại.

### E. Quản lý Serial (Serial Number Tracking)
*   **Vật tư quản lý theo Serial (`is_serial = true`):**
    1.  **Nhập kho (`GR`) & Điều chỉnh tăng (`ADJ-IN`):** 
        *   Nếu danh sách `serialNumbers` truyền vào trống (do hệ thống tích hợp khác đẩy ngầm hoặc nhà cung cấp không có sẵn Serial), hệ thống sẽ tự động sinh Serial với định dạng `SN-[yyyyMMdd]-[SnowflakeId]` để dán nhãn nội bộ và không làm gián đoạn luồng.
        *   Kiểm tra trùng lặp serial `IN_STOCK`. Thêm mới bản ghi Serial ở trạng thái `IN_STOCK`, ghi lịch sử `INCREASE`.
    2.  **Xuất kho (`GI`) & Điều chỉnh giảm (`ADJ-OUT`):** 
        *   Nếu danh sách `serialNumbers` truyền vào trống, hệ thống sẽ tự động bốc các Serial cũ nhất đang ở trạng thái `IN_STOCK` tại vị trí xuất theo cơ chế FIFO (First-In, First-Out) để tự động xuất và ghi lịch sử `DECREASE`.
        *   Nếu có truyền danh sách cụ thể, hệ thống sẽ kiểm tra hợp lệ của Serial (phải tồn tại, đang `IN_STOCK` tại đúng vị trí xuất).
    3.  **Điều chuyển (`TRN`):** 
        *   Nếu danh sách `serialNumbers` trống, hệ thống tự động bốc các Serial cũ nhất đang `IN_STOCK` tại vị trí nguồn theo cơ chế FIFO để dịch chuyển sang vị trí đích.
        *   Nếu có truyền danh sách cụ thể, hệ thống kiểm tra và cập nhật trực tiếp địa chỉ vật lý của Serial sang kho đích. Ghi nhận song song 2 dòng lịch sử (`DECREASE` ở nguồn và `INCREASE` ở đích).
    4.  **Hủy/Đảo chứng từ (Cancellation/Reversal):**
        *   **Hủy Nhập kho (Cancel GR):** Xóa các bản ghi Serial được tạo từ phiếu nhập gốc khỏi bảng `item_serial` để cho phép tái sử dụng. Ghi lịch sử `DECREASE` (loại `GR_CANCEL`).
        *   **Hủy Xuất kho (Cancel GI):** Khôi phục trạng thái Serial bị xuất từ `OUT_OF_STOCK` về `IN_STOCK` tại vị trí ban đầu. Ghi lịch sử `INCREASE` (loại `GI_CANCEL`).

### F. Xóa và Điều chỉnh phiếu xuất kho (GI Migration & Adjustments)
Hệ thống cung cấp cơ chế di chuyển/sửa lỗi dữ liệu cho các phiếu xuất kho (GI) ở mọi trạng thái:
1.  **Xóa phiếu xuất kho GI (`/migrate-data/gi/delete`)**:
    *   Cho phép xóa các phiếu ở trạng thái nháp (5), chờ duyệt (2), từ chối (3), hủy (4).
    *   Nghiêm cấm xóa phiếu đã phê duyệt (1).
    *   Với phiếu chờ duyệt (2), hệ thống thực hiện hoàn lại lượng hàng giữ chỗ (allocated) trong `ItemWarehouse` trước khi xóa toàn bộ cấu trúc phiếu trong DB (gồm `inv_header`, `inv_transaction`, `lot_transaction`, `inv_accounting`, `item_warehouse_allocation`).
2.  **Điều chỉnh giao dịch xuất kho GI (`/migrate-data/gi/adjust`)**:
    *   Hỗ trợ sửa số lượng (`newQuantity`), đơn giá (`newUnitCost`), đổi lô hàng (`newLotId`), hoặc xóa dòng chi tiết (`delete = true`).
    *   Với phiếu chờ duyệt (2): Tự động tính chênh lệch để cập nhật lại số lượng giữ chỗ và số lượng khả dụng trong `ItemWarehouse`, đồng thời sửa đổi `item_warehouse_allocation`.
    *   Với phiếu đã duyệt (1): Cập nhật trực tiếp các dòng lịch sử (`lot_history`, `item_warehouse_history`, `item_site_history`), sau đó chạy lại **tuần tự lũy kế (Sequential Recalculation)** cho các master và lịch sử phía sau để đảm bảo tính đồng nhất số dư.
    *   Đồng bộ ngược lại `ref_usage` ở phân hệ PO và gọi đồng bộ số dư PO qua `syncFromGrHeaderCodes`.

### G. Kiến trúc WMS 3 Layer động theo Cấu hình Doanh nghiệp (TenantWmsConfig)
Hệ thống cho phép bật/tắt các tầng xử lý kho một cách linh hoạt theo từng doanh nghiệp/tenant (`TenantWmsConfig`):
1. **Layer 3 - Yêu cầu (Request Planning Layer)**:
   - Quản lý các phiếu yêu cầu: `REQ-GR` (Yêu cầu Nhập kho), `REQ-GI` (Yêu cầu Xuất kho), `REQ-TRN` (Yêu cầu Điều chuyển), `REQ-ADJ` (Yêu cầu Kiểm kê).
   - Kiểm tra hạn mức yêu cầu (`ValidateRequestStep`) và tự động cập nhật số lượng đã thực hiện (`UpdatePlanningStep`).
2. **Layer 2 - Vận hành & Giữ hàng (Logistics & Allocation Layer)**:
   - **Giữ hàng (Allocation)**: Giữ trước số lượng tồn kho khả dụng (`item_warehouse_allocation`) cho đơn hàng/yêu cầu xuất hoặc điều chuyển.
   - **Tác vụ vận hành (WmsTask)**: Sinh các lệnh vận hành cho thủ kho/PDA: Cất hàng `PUT_AWAY` (`TSK-PUT`), Lấy hàng `PICKING` (`TSK-PICK`), Điều chuyển nội bộ `TRANSFER` (`TSK-TRN`), Kiểm kê `AUDIT` (`TSK-ADJ`).
   - **Kiểm soát vị trí kho**: Khi hoàn thành tác vụ, hệ thống bắt buộc kiểm tra vị trí quét phải là vị trí lá (`isLeaf = true`) và loại vị trí (`locationType`) không vượt quá cấp độ cấu hình tối đa của kho (`maxLocationType`).
3. **Layer 1 - Hạch toán Lõi (Physical Stock & Accounting Layer)**:
   - Thực thi tính toán biến động tồn kho thực tế, số lô, giá vốn và bút toán kế toán via các Calculation Handlers (`GRCalculationHandler`, `GICalculationHandler`, `TransferCalculationHandler`, `AdjustCalculationHandler`).
4. **Cơ chế Pipeline Framework & Design Patterns trong Package `com.xdp.inv.wms`**:
   - Toàn bộ phân hệ WMS được quy hoạch gọn gàng trong package `com.xdp.inv.wms` (`wms.request`, `wms.operation`, `wms.pipeline`, `wms.config`).
   - Phân hệ Nhập kho (`REQ-GR` & `GR`) được điều phối tinh gọn qua `GRPipelineExecutor` tại `com.xdp.inv.wms.pipeline` (gồm `ValidateRequestStep` kiểm tra hạn mức Layer 3 và `UpdatePlanningStep` cập nhật lũy kế thực tế).
   - **Tích hợp các Design Pattern chính để đảm bảo khả năng mở rộng:**
     - **Pipeline Pattern / Chain of Responsibility**: `GRPipelineExecutor` & `GRPipelineStep` điều phối dynamic execution (Layer 3 -> Layer 1).
     - **Strategy Pattern**: `WmsRequestProcessSaveHandler` & `WmsTaskProcessSaveHandler` tự động chọn chiến lược gom/validate/lưu theo từng loại phiếu.
     - **Factory Method Pattern**: `WmsTaskFactory` khởi tạo chuẩn hóa các Tác vụ vận hành kho (`PUT_AWAY`, `PICKING`, `TRANSFER`, `AUDIT`).
     - **Facade Pattern**: `WmsRequestService` & `WmsTaskService` là cổng API duy nhất điều phối nghiệp vụ giữa các tầng.
5. **Quy tắc Lưu trữ & Đặt tên Thực thể WMS (Bảng `wms_request_header`, `wms_request_line`, `wms_task`, `wms_task_detail`)**:
   - **Tên Thực thể & Bảng cơ sở dữ liệu**:
     - Layer 3 Request Header: `WmsRequestHeader` (Entity) $\rightarrow$ Bảng DB: `wms_request_header`.
     - Layer 3 Request Line: `WmsRequestLine` (Entity) $\rightarrow$ Bảng DB: `wms_request_line`.
     - Layer 2 Task Header: `WmsTask` (Entity) $\rightarrow$ Bảng DB: `wms_task`.
     - Layer 2 Task Line Detail: `WmsTaskDetail` (Entity) $\rightarrow$ Bảng DB: `wms_task_detail`.
   - **Cơ chế Tham chiếu Đa chứng từ N:N (Line-Level References)**:
     - Header `WmsTask` không bắt buộc duy nhất 1 chứng từ tham chiếu (`refType`, `refCode` ở Header có thể null/blank).
     - Dòng chi tiết `WmsTaskDetail` trực tiếp lưu trữ các trường tham chiếu dòng chi tiết: **`refHeaderCode`** (Mã phiếu tham chiếu gốc) và **`refLineId`** (ID dòng của chứng từ gốc).
     - Cho phép 1 phiếu Cất hàng tổng hợp nhiều dòng vật tư từ nhiều phiếu `REQ-GR` hoặc `GR` khác nhau.
   - Các DTO trong `sdk` vẫn duy trì các trường string code để phục vụ serialize REST API JSON payload. `WmsEnrichmentService` và `WmsRequestService`/`WmsTaskService` đảm nhiệm resolve ID $\leftrightarrow$ Code 2 chiều khi build DTO và ghi DB.
6. **Kiến trúc Tồn kho Vị trí Chi tiết (`ItemLocation` & `ItemLocationHistory`)**:
   - **Tách biệt Tồn kho Kho tổng (`item_warehouse`) & Tồn kho Vị trí (`item_location`)**:
     - Khi phê duyệt phiếu Nhập kho (`GR`), hệ thống hạch toán tồn kho tổng cấp Kho (`ItemWarehouse`) & Đơn giá di động (`ItemSite`). CHƯA sinh tồn kho vị trí ở bước này.
     - Khi bật WMS Logistics (`enableWarehouseLogistics = true`), hệ thống tự động sinh Tác vụ Cất hàng `WmsTask` (`TSK-PUT-[Mã GR]`).
     - Khi thủ kho/PDA thực hiện xong Tác vụ Cất hàng (`PUT_AWAY`) và xác nhận vị trí thực tế (`toLocationId` / `actualLocationCode`), bộ xử lý `PutAwayTaskProcessSaveHandler` mới tiến hành rải và phân bổ số lượng tồn kho khả dụng/thực tế vào `ItemLocation` và ghi nhận lịch sử biến động vị trí trên `ItemLocationHistory` (`command = INCREASE`).

---

## 5. Đồng bộ dữ liệu & Tích hợp (Kafka Integration)

Hệ thống liên kết chặt chẽ với các dịch vụ khác thông qua cơ chế Event-Driven sử dụng Kafka:
*   **Đầu vào (Consumers)**: Lắng nghe các topics đồng bộ từ PO, SO, Invoice, GL (ví dụ topic: `scm-inv-service-sync-po-test`, `scm-inv-service-sync-so-test`...).
    *   Khi có sự kiện đồng bộ chứng từ kho mới, `SyncTransactionService` sẽ tìm `SyncHandler` tương ứng (như `GrSyncHandler`, `GiSyncHandler`) để lưu trữ phiếu kho tạm thời và thực hiện tự động duyệt/tính toán kho nếu cấu hình `syncAuto = true`.
*   **Đầu ra (Publishers - IntegrationService)**: Sau khi phiếu kho hạch toán thành công, hệ thống đẩy thông tin hạch toán kế toán (`InvAccounting`) và đối tượng chiều phân tích (`CoElement`) sang General Ledger (GL - Sổ cái) thông qua Kafka để ghi nhận bút toán tự động.
    *   *Ràng buộc Quản lý Giá (PRICE Site)*: Chỉ đẩy các bản ghi hạch toán thuộc các Nhà máy (Site) có cấu hình loại quản lý giá (`PRICE`). Đối với giao dịch Điều chuyển (`TRN`), hệ thống kiểm tra bắt buộc **CẢ 2 SITE (Site Nguồn & Site Đích)** của cặp giao dịch phải đều là loại quản lý giá thì mới đẩy cả cặp bút toán Nợ/Có sang GL; nếu 1 trong 2 site không quản lý giá thì toàn bộ cặp bút toán đó sẽ không được đẩy sang GL.
*   **Vòng lặp quét mã vạch và xử lý sự kiện (Real-time Barcode Scan Event Loop)**:
    *   Sử dụng API `/scan-event` và WebSocket (`/topic/scan-events/*`) để tiếp nhận và phát trực tiếp các sự kiện quét mã vạch (như quét thêm dòng hàng hóa `ADD_ROW_ITEM`) từ máy quét PDA cầm tay của thủ kho.
    *   Tích hợp bộ nhớ đệm phân tán Redis (`RedissonClient`) để lưu tạm các sự kiện quét đang chờ xử lý (`NEW`) với TTL 30 phút, tối ưu hóa tốc độ phản hồi và giảm tải cho PostgreSQL.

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

