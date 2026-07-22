# Kiến trúc Phân lớp và Cấu hình Đa nhiệm của Hệ thống Kho (WMS Architecture)

Tài liệu này phân tích chi tiết nghiệp vụ, mối quan hệ và kiến trúc kỹ thuật của hệ thống quản lý kho WMS phân chia thành **3 Layer nghiệp vụ**. Hệ thống hỗ trợ cấu hình động (Dynamic Feature Flags) cho phép mỗi Công ty (Tenant) tùy biến sử dụng các tầng chức năng khác nhau phù hợp với quy mô vận hành.

---

## 1. Chi tiết 3 Lớp Nghiệp vụ (The 3 Layers)

```mermaid
graph TD
    subgraph Layer3["Layer 3: Yêu cầu & Kế hoạch (Planning & Request)"]
        PO["Yêu cầu nhập (Purchase Order / ASN)"]
        SO["Yêu cầu xuất (Sales Order / Delivery Request)"]
    end

    subgraph Layer2["Layer 2: Vận hành & Định vị (Operations & Logistics)"]
        Alloc["Giữ hàng (Allocation / Reservation)"]
        Pick["Lấy hàng (Picking List)"]
        Put["Cất hàng (Put-away List)"]
    end

    subgraph Layer1["Layer 1: Hạch toán & Tính giá vốn (Core Transactions)"]
        GR["Nhập kho thực tế (Goods Receipt)"]
        GI["Xuất kho thực tế (Goods Issue)"]
        TRN["Điều chuyển (Transfer)"]
        ADJ["Kiểm kê / Điều chỉnh (Adjustment)"]
    end

    PO -->|Đồng bộ yêu cầu| Layer3
    SO -->|Yêu cầu giữ hàng| Alloc
    Alloc -->|Xác nhận vị trí| Pick
    Pick -->|Xác nhận xuất| GI
    GR -->|Đưa vào ô kệ| Put
    Put -->|Hoàn tất cất hàng| Layer1
```

### Layer 1: Hạch toán & Tính giá vốn (Core Transactions)
Tầng thực thi cuối cùng và là bắt buộc đối với mọi mô hình kho.
*   **Nhiệm vụ**: Ghi nhận biến động vật lý thực tế của hàng hóa trong kho (`onHand`) và tính toán lại giá vốn (Moving Average, FIFO, LIFO, FEFO, LOT...).
*   **Chứng từ**: Phiếu nhập kho (`GR`), Phiếu xuất kho (`GI`), Phiếu điều chuyển (`TRN`), Phiếu điều chỉnh (`ADJ`).
*   **Ảnh hưởng dữ liệu**: Thay đổi `onHand` trong `ItemWarehouse`, tạo `item_warehouse_history` và `lot_history`.

### Layer 2: Vận hành & Vị trí ô kệ (Operations & WMS Logistics)
Tầng quản lý hoạt động nội bộ trong kho bãi nhằm tối ưu hóa đường đi và kiểm soát chính xác vị trí hàng.
*   **Giữ hàng (Allocation/Reservation)**: Giữ trước hàng tồn kho cho một đơn hàng (SO) để tránh tình trạng bán trùng (Double Selling). Chỉ thay đổi `allocated` và `available = onHand - allocated`, không thay đổi `onHand` vật lý.
*   **Lấy hàng (Picking)**: Tạo chỉ dẫn nhân viên kho di chuyển qua các ô kệ (`WarehouseLocation`) để lấy hàng phục vụ phiếu xuất `GI`. Quy trình lấy hàng phải dựa trên các thuật toán chọn lô (FIFO/FEFO/LIFO) từ các ô kệ là nút lá (`isLeaf = true`) và có loại vị trí không vượt quá `maxLocationType` cấu hình tại `Warehouse`.
*   **Cất hàng (Put-away)**: Chỉ dẫn nhân viên di chuyển hàng mới nhập từ khu vực đệm (Staging Zone) vào các ô kệ lưu trữ cố định (Storage Location). Quy trình hoàn tất khi cập nhật vị trí thực tế của hàng từ Staging sang ô kệ lá đích.

### Layer 3: Yêu cầu & Kế hoạch (Planning & Request)
Tầng tiếp nhận thông tin từ các phòng ban bên ngoài hoặc các Microservices khác (PO, SO, Production).
*   **Nhiệm vụ**: Tiếp nhận yêu cầu nhập/xuất, đối chiếu chênh lệch số lượng kế hoạch so với thực tế thực hiện.
*   **Chứng từ**: Yêu cầu nhập kho (`REQ-GR` - ánh xạ từ `PO`/`ASN`), Yêu cầu xuất kho (`REQ-GI` - ánh xạ từ `SO`/`Shipment Request`).

---

## 2. Quy trình Vận hành Chi tiết (Detailed Workflows)

### A. Quy trình Nhập kho & Cất hàng (Goods Receipt & Put-away)
Khi kích hoạt cả Layer 1, Layer 2 và Layer 3:
1.  **Bước 1 (Layer 3)**: Microservice PO gửi sự kiện qua Kafka $\rightarrow$ Inventory Service tạo `inv_request_header` (loại `REQ-GR`) ở trạng thái `NEW`.
2.  **Bước 2 (Layer 1)**: Khi hàng về đến kho, nhân viên tạo Phiếu nhập kho `GR` tham chiếu đến `REQ-GR`. Lúc này hàng được nhập vào **Staging Zone** (Vị trí đệm tạm thời). Hệ thống tăng `onHand` tại Staging Zone và tính toán lại giá vốn (`averageCost` tại `ItemSite`). Trạng thái của `REQ-GR` chuyển thành `PARTIALLY_EXECUTED` hoặc `COMPLETED`.
3.  **Bước 3 (Layer 2)**: Hệ thống tự động tạo Lệnh cất hàng `Put-away List` (loại `PUTAWAY`) chỉ định chuyển hàng từ Staging Zone sang các ô kệ lưu trữ vật lý phù hợp (dựa trên cấu hình mặt hàng, nhóm hàng).
4.  **Bước 4 (Layer 2 - Thực thi)**: Nhân viên kho quét mã vạch ô kệ đích để xác nhận cất hàng $\rightarrow$ Hệ thống thực hiện giao dịch chuyển kho nội bộ (`TRN-IN`) tự động để trừ `onHand` ở Staging và cộng `onHand` ở ô kệ đích.

### B. Quy trình Giữ hàng, Lấy hàng & Xuất kho (Allocation, Picking & Goods Issue)
Khi kích hoạt toàn bộ 3 Layer:
1.  **Bước 1 (Layer 3 & Layer 2)**: Đơn hàng `SO` được duyệt ở SO Service $\rightarrow$ Đẩy qua Kafka tạo `inv_request_header` (loại `REQ-GI`) $\rightarrow$ Đồng thời tự động kích hoạt bộ giữ hàng `Allocation` để khóa số lượng `available` tại các ô kệ cụ thể (tạo `item_warehouse_allocation` và tăng `allocated` trong `ItemWarehouse`).
2.  **Bước 2 (Layer 2)**: Hệ thống tạo Lệnh lấy hàng `Picking List` gom các yêu cầu giữ hàng cùng khu vực để tối ưu hóa quãng đường di chuyển của nhân viên.
3.  **Bước 3 (Layer 2 - Thực thi)**: Nhân viên đi gom hàng theo Picking List, quét mã xác nhận số lượng thực tế lấy được $\rightarrow$ Trạng thái Picking chuyển thành `COMPLETED`.
4.  **Bước 4 (Layer 1)**: Hệ thống sinh Phiếu xuất kho `GI` thực tế dựa trên kết quả Picking $\rightarrow$ Trừ trực tiếp `onHand` và giải phóng lượng đã giữ chỗ (`allocated`) trong `ItemWarehouse`, cập nhật lượng thực xuất (`executed_quantity`) trên `inv_request_line`.

---

## 3. Các Kịch bản Cấu hình Linh động (Dynamic Tenant Workflows)

Hệ thống cho phép cấu hình theo từng Company/Warehouse thông qua các Feature Flags:
*   `enableRequestPlanning` (Layer 3)
*   `enableAllocation` (Layer 2 - Giữ hàng)
*   `enableWarehouseLogistics` (Layer 2 - Vận hành ô kệ Picking/Put-away)

```
┌────────────────────────────────────────────────────────────────────────┐
│                        Kịch bản cấu hình WMS                           │
├───────────────────────┬───────────────────┬────────────────────────────┤
│     Feature Flag      │   Mô hình áp dụng │          Luồng đi          │
├───────────────────────┼───────────────────┼────────────────────────────┤
│ 1. Chỉ Layer 1        │ Cửa hàng nhỏ,     │ Tạo trực tiếp GR/GI        │
│    (Tất cả = false)   │ Retail đơn giản   │ -> Cập nhật onHand         │
├───────────────────────┼───────────────────┼────────────────────────────┤
│ 2. Layer 1 + 3        │ Thương mại, phân  │ Nhận SO/PO qua Request     │
│    (Planning = true)  │ phối phẳng        │ -> Tạo GI/GR đối chiếu     │
├───────────────────────┼───────────────────┼────────────────────────────┤
│ 3. Layer 1 + 2        │ Kho phân phối lớn,│ Giữ hàng (Allocation)      │
│    (Alloc/Log = true) │ bán tại quầy      │ -> Picking -> Xuất kho GI  │
├───────────────────────┼───────────────────┼────────────────────────────┤
│ 4. Đầy đủ 1 + 2 + 3   │ Nhà máy sản xuất, │ Request -> Allocation      │
│    (Tất cả = true)    │ Trung tâm Logistics│ -> Picking/Putaway -> GI/GR│
└───────────────────────┴───────────────────┴────────────────────────────┘
```

---

## 4. Mô hình Kho - Vị trí độc lập (Decoupled Warehouse-Location Model)

Hệ thống tách biệt hoàn toàn thực thể kho `Warehouse` (phẳng) và vị trí kho `WarehouseLocation` (cây phân cấp):

*   **`Warehouse` (Flat)**:
    *   Lưu thông tin cấp độ nhà máy/phân xưởng, đóng vai trò thực thể cha.
    *   Chứa thuộc tính cấu hình `maxLocationType` (ví dụ: `ZONE`, `RACK`, `ROW`, `BIN`). Không còn sử dụng trường `useLocation` vì sự hiện diện của `maxLocationType` là đủ để xác định kho có quản lý vị trí chi tiết.
*   **`WarehouseLocation` (Tree Hierarchy)**:
    *   Tổ chức theo cấu trúc cây phân cấp (Zone $\rightarrow$ Area $\rightarrow$ Rack $\rightarrow$ Row $\rightarrow$ Bin).
    *   Lưu trữ các trường phục vụ duyệt cây: `parentId`, `pathCode`, `pathName`, `level`, và `isLeaf`.
*   **Quy tắc Validate Vị trí**:
    *   Mọi giao dịch nhập/xuất kho vật lý (Layer 1) và vận hành kho (Layer 2) chỉ được thực hiện trên vị trí là nút lá (`isLeaf = true`).
    *   Kiểu của vị trí (`type`) phải nhỏ hơn hoặc bằng cấp độ giới hạn `maxLocationType` được cấu hình trên `Warehouse` tương ứng.

---

## 5. Truy vết nguồn gốc Lô hàng (Lot Traceability & Lineage Tracking)

Để đáp ứng yêu cầu kiểm soát chất lượng và truy vết vòng đời sản phẩm, hệ thống lưu trữ và truy vết lô hàng chặt chẽ qua 3 lớp:

1.  **Ghi nhận biến động (Layer 1)**:
    *   `LotMaster`: Lưu trữ thông tin định danh lô, hạn sử dụng (`expiryDate`), ngày sản xuất (`productionDate`), trạng thái chất lượng (`status`).
    *   `LotHistory`: Ghi nhận mọi giao dịch làm biến động số lượng của lô hàng cụ thể, phân vùng theo tháng (`trans_date`) để tối ưu hóa hiệu năng.
2.  **API Truy vết gia phả (Lot Lineage API)**:
    *   API `GET /lot-transaction/trace-lineage/{lotMasterId}` cung cấp cây phả hệ đầy đủ của lô hàng.
    *   Sử dụng truy vấn Native SQL với Common Table Expressions (CTE) đệ quy trên bảng `lot_history` thông qua liên kết `refCode` và `lotId`.
    *   **Ngăn ngừa vòng lặp vô hạn (Circular Transfers)**: Khi hàng hóa được điều chuyển vòng tròn giữa các kho (`Kho A` $\rightarrow$ `Kho B` $\rightarrow$ `Kho C` $\rightarrow$ `Kho A`), truy vấn CTE sử dụng mảng định danh tích lũy (`ARRAY[id]`) để phát hiện và ngắt đệ quy ngay khi phát hiện trùng lặp, đảm bảo API không bị treo hoặc tràn bộ nhớ.

---

## 6. Sơ đồ Quan hệ Đối tượng dữ liệu (Data Relationship Diagram)

```
[Layer 3: Yêu cầu]
  └─► wms_request_header (status: NEW -> PARTIALLY_EXECUTED -> COMPLETED)
        └─► wms_request_line (req_quantity, executed_quantity)
              │
              ▼ (Ánh xạ tham chiếu N:N qua refHeaderCode & refLineId)
[Layer 2: Vận hành]
  ├─► item_warehouse_allocation (Giữ hàng: site, warehouse, location, lot)
  │     └─► Tăng allocated, Giảm available trong item_warehouse
  │
  └─► wms_task (PUT_AWAY / PICKING / TRANSFER / AUDIT)
        └─► wms_task_detail (from_location_id, to_location_id, executed_quantity, ref_header_code, ref_line_id)
              │
              ▼ (Hoàn tất cất hàng / Put Away execution)
[Layer 1: Hạch toán Lõi & Số dư Vị trí]
  └─► inv_header (GR / GI / TRN / ADJ)
        └─► inv_transaction (Thay đổi onHand, tính đơn giá unitCost)
              ├─► Cập nhật onHand trong item_warehouse & averageCost/standardCost trong item_site
              ├─► Ghi nhận lịch sử kho vào item_warehouse_history & lot_history
              └─► Rải & phân bổ số lượng vào item_location & ghi lịch sử item_location_history (ở bước duyệt Cất hàng)
```

---

## 7. Chi tiết Triển khai Mã nguồn (Java Implementation Details)

Kiến trúc 3 lớp linh hoạt được hiện thực hóa thông qua mô hình **Pipeline Pattern** phối hợp với cơ chế **ThreadLocal Interceptor** để tích hợp mượt mà vào luồng tính toán cốt lõi.

### A. Mô hình Pipeline Steps & Định tự tự động
Mỗi giao dịch kho được điều phối qua một Executor trung tâm (`GIPipelineExecutor` cho Xuất và `GRPipelineExecutor` cho Nhập). Các bước nghiệp vụ được tổ chức thành các lớp Spring Component độc lập, đánh dấu bằng `@Order` để chỉ định thứ tự thực thi:

*   **Bước 1 (Layer 3 - Validate)**: `ValidateRequestStep` / `GrValidateRequestStep` kiểm tra số lượng giao dịch so với yêu cầu kế hoạch ban đầu, chặn ngay nếu vượt quá hạn mức.
*   **Bước 2 (Layer 2 - Allocation)**: `ConsumeAllocationStep` đối chiếu và chuẩn bị lượng hàng giữ chỗ.
*   **Bước 3 (Layer 1 - Core)**: `PhysicalStockIssueStep` / `GrPhysicalStockReceiptStep` gọi bộ tính toán cơ bản để cập nhật số lượng vật lý và cập nhật giá vốn.
*   **Bước 4 (Layer 3 - Lũy kế)**: `UpdatePlanningStep` / `GrUpdatePlanningStep` cập nhật cột lũy kế `executedQuantity` trên `InvRequestLine` khi giao dịch kết thúc thành công.

### B. Ngăn ngừa Race Condition với Distributed Multi-Lock
Trong `GIPipelineExecutor` và `GRPipelineExecutor`, để đảm bảo tính nhất quán dữ liệu khi có nhiều yêu cầu xử lý đồng thời, hệ thống tạo khóa động bằng Redis cho tất cả các bản ghi tồn kho liên quan đến danh sách giao dịch trước khi chạy các bước trong pipeline:
```java
List<String> lockKeys = voContext.getTransactions().stream()
    .map(tx -> RedisLockService.LockKeyBuilder.itemWarehouse(
        context.getCompanyId(), tx.getItemId(), tx.getSiteId(), tx.getWarehouseId()
    ))
    .distinct()
    .collect(Collectors.toList());
```

### C. Cơ chế ThreadLocal Interceptor tránh Vòng lặp Vô hạn (Infinite Loops)
Do bước hạch toán vật lý (Layer 1 Step) cần gọi lại phương thức `calculate()` của `GICalculationHandler` / `GRCalculationHandler`, chúng ta sử dụng cơ chế chặn `ThreadLocal` để phân tách hai chế độ gọi:
1.  **Gọi từ ngoài (Client/UI)**: `pipelineActive` là `false` $\rightarrow$ Chuyển hướng thực thi sang Pipeline Executor để chạy đầy đủ các lớp Layer 3, 2, 1.
2.  **Gọi từ bên trong Pipeline (Layer 1 Step)**: `pipelineActive` là `true` $\rightarrow$ Bỏ qua pipeline, thực thi trực tiếp logic tính toán lõi và ghi cơ sở dữ liệu.

```java
private static final ThreadLocal<Boolean> pipelineActive = ThreadLocal.withInitial(() -> false);

@Override
@Transactional
public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
    if (pipelineActive.get()) {
        return executeCoreCalculate(context, prevStatus, header, isThrow);
    }
    try {
        pipelineActive.set(true);
        // ... Chuẩn bị context và gọi Executor ...
        giPipelineExecutor.execute(context, voContext);
        return Map.of("status", "success");
    } finally {
        pipelineActive.remove();
    }
}
```

