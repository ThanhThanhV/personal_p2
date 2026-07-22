# Khái Niệm Phân Lớp Kho WMS (Layer 3 - Layer 2 - Layer 1 Concepts)

Tài liệu này giải thích chi tiết kiến trúc kho phân lớp (3 Layers) trong hệ thống ERP/WMS, làm rõ sự khác biệt giữa **Layer 3 (Yêu cầu/Kế hoạch)** và **Layer 1 (Hạch toán thực tế)**, vai trò của **Layer 2 (Vận hành/Ô kệ)**, và cơ chế cấu hình linh động (Feature Flags) theo từng công ty.

---

## 1. So Sánh Layer 3 (Yêu Cầu) vs Layer 1 (Hạch Toán Thực Tế)

Điểm mấu chốt khiến anh chưa rõ sự khác nhau giữa **Layer 3** (Yêu cầu) và **Layer 1** (Phiếu kho hạch toán - Kho kế toán) nằm ở vai trò: **Kế hoạch/Hạn ngạch** vs **Thực thi vật lý/Kế toán**.

### Bảng so sánh tổng quan
| Tiêu chí so sánh | Layer 3: Yêu Cầu / Kế Hoạch (Planning & Request) | Layer 1: Hạch Toán / Thực Tế (Core Transactions) & Vị trí |
| :--- | :--- | :--- |
| **Bảng dữ liệu** | `wms_request_header` & `wms_request_line` | `inv_header`, `inv_transaction`, `item_location`, `item_location_history` |
| **Thời điểm phát sinh** | Khi phòng Kế hoạch/Mua hàng/Bán hàng đề xuất (Ví dụ: PO được duyệt, SO được duyệt). | Khi thủ kho thực sự nhận hàng vào cửa hoặc xuất hàng ra khỏi kho / cất hàng vào kệ. |
| **Ảnh hưởng Tồn kho** | **KHÔNG** làm thay đổi tồn kho vật lý (`onHand`). | **CÓ** làm thay đổi tăng/giảm tồn kho vật lý (`onHand`) và số dư vị trí (`ItemLocation`). |
| **Ảnh hưởng Tài chính** | **KHÔNG** hạch toán kế toán sổ cái (GL), **KHÔNG** tính lại giá vốn (`averageCost`). | **CÓ** hạch toán tự động kế toán (GL) và **tính toán lại giá vốn** sản phẩm. |
| **Tính chất số lượng** | Lưu số lượng kế hoạch tối đa được phép (`req_quantity`). | Lưu số lượng thực nhập/xuất (`quantity`) và cộng dồn ngược lại yêu cầu (`executed_quantity`). |

---

### Phân tích chi tiết theo từng loại nghiệp vụ

#### A. Nhập Kho
* **Layer 3 (Yêu cầu nhập - `REQ-GR`)**: Là văn bản ghi nhận kế hoạch nhập hàng. Ví dụ, phòng mua hàng gửi yêu cầu nhập 100 cái iPad theo đơn PO-001. Lúc này kho chưa có hàng, kế toán chưa ghi nhận nợ NCC.
* **Layer 1 (Phiếu nhập kho - `GR`)**: Khi xe chở hàng đến cổng kho, thủ kho đếm được 40 cái và làm phiếu nhập kho `GR-001` cho 40 cái.
  * Tồn kho vật lý tăng thêm 40 cái.
  * Tính lại giá trung bình cho 40 cái này.
  * Layer 3 cập nhật: Đã thực hiện 40, còn nợ 60 cái. Kế hoạch nhập vẫn mở.

#### B. Xuất Kho
* **Layer 3 (Yêu cầu xuất - `REQ-GI`)**: Đơn SO-002 bán 50 cái iPad được duyệt, sinh yêu cầu xuất kho. Hàng vẫn nằm trên kệ kho, chưa ra khỏi công ty.
* **Layer 1 (Phiếu xuất kho - `GI`)**: Nhân viên bốc 50 cái iPad lên xe tải đi giao, thủ kho duyệt phiếu xuất `GI-002`.
  * Tồn kho vật lý giảm đi 50 cái.
  * Ghi nhận giá vốn xuất kho và doanh thu tương ứng.
  * Layer 3 cập nhật: Đã thực hiện 50, đóng yêu cầu xuất.

#### C. Điều Chuyển Kho
* **Layer 3 (Yêu cầu chuyển kho - `REQ-TRN`)**: Yêu cầu vận chuyển 30 cái iPad từ **Kho A** sang **Kho B** phục vụ sản xuất tuần tới. Hàng vẫn nằm nguyên ở Kho A.
* **Layer 1 (Phiếu chuyển kho - `TRN`)**: Khi xe vận chuyển thực sự bốc hàng đi và giao đến Kho B.
  * Trừ tồn kho vật lý ở Kho A và cộng tồn kho vật lý ở Kho B.

#### D. Điều Chỉnh Kho (Kiểm kê)
* **Layer 3 (Yêu cầu điều chỉnh - `REQ-ADJ`)**: Ghi nhận biên bản đề xuất xử lý chênh lệch sau khi kiểm kê. Ví dụ: Đề xuất hủy 5 sản phẩm hỏng do ngập nước, chờ ban giám đốc phê duyệt. Tồn kho hệ thống vẫn chưa bị trừ.
* **Layer 1 (Phiếu điều chỉnh - `ADJ`)**: Sau khi giám đốc phê duyệt biên bản, kế toán duyệt phiếu điều chỉnh giảm `ADJ-OUT`. Tồn kho vật lý chính thức bị trừ 5 cái, ghi nhận chi phí hao hụt vào tài khoản kế toán.

---

## 2. Layer 2: Vận Hành Chi Tiết Ô Kệ (Put-away & Picking)

Nếu **Layer 1** chỉ quan tâm đến việc kho có bao nhiêu hàng chung chung, thì **Layer 2** giải quyết câu hỏi: **Hàng nằm ở ô kệ cụ thể nào trong kho (Zone, Rack, Row, Bin) và làm sao để lấy/cất tối ưu nhất?**

```
 ┌────────────────────────┐
 │ Layer 3: YÊU CẦU       │ ◄── Đề xuất kế hoạch Nhập/Xuất (req_quantity)
 └───────────┬────────────┘
             ▼
 ┌────────────────────────┐
 │ Layer 2: VẬN HÀNH      │ ◄── Giữ hàng (Allocation) / Chỉ hướng đi lấy (Picking) / Cất hàng (Put-away)
 └───────────┬────────────┘
             ▼
 ┌────────────────────────┐
 │ Layer 1: HẠCH TOÁN     │ ◄── Trừ kho vật lý (onHand), hạch toán kế toán, tính giá vốn
 └────────────────────────┘
```

### Các nghiệp vụ chính của Layer 2:
1. **Giữ hàng (Allocation / Reservation)**:
   * Khi Layer 3 có yêu cầu xuất kho 30 cái iPad, hệ thống tự động tìm kiếm các lô hàng phù hợp theo thuật toán (FEFO -> FIFO) ở các ô kệ và **khóa** 30 cái đó lại.
   * Lượng `allocated` trong `item_warehouse` tăng lên 30, lượng `available` (sẵn sàng bán) giảm đi 30. Nhưng tồn kho vật lý `onHand` vẫn nguyên 100 cái (vì hàng chưa xuất ra khỏi cửa).
   * Điều này ngăn chặn việc đơn hàng khác đến sau lấy mất hàng đã hứa bán.
2. **Lấy hàng (Picking List)**:
   * Tạo ra một bản chỉ dẫn (Picking List) cho nhân viên kho cầm máy quét PDA đi gom hàng. Bản chỉ dẫn sẽ nói: *"Đến Kệ A, Hàng 3, Ô 2 lấy 10 cái; Đến Kệ B lấy 20 cái"*.
   * Khi nhân viên quét đủ mã vạch ô kệ và gom đủ hàng $\rightarrow$ Kích hoạt Layer 1 để tạo phiếu xuất `GI` thực tế xuất hàng đi.
3. **Cất hàng (Put-away List)**:
   * Khi Layer 1 nhập kho `GR`, hàng thường được đổ ở khu vực đệm (Staging Zone).
   * Lệnh `Put-away` chỉ định nhân viên kho: *"Bốc 100 cái iPad ở khu đệm cất vào Kệ A5"*.
   * Nhân viên đẩy xe đến Kệ A5, quét mã kệ xác nhận $\rightarrow$ Hệ thống tự động dịch chuyển tồn kho từ Staging Zone vào Kệ A5.

---

## 3. Cơ Chế Cấu Hình Linh Động Theo Từng Công Ty (Feature Flags)

Vì mỗi doanh nghiệp có quy mô và cách vận hành kho khác nhau, hệ thống hỗ trợ 3 Feature Flags cấu hình tại [TenantWmsConfig](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/sdk/src/main/java/com/xdp/scm_inv/sdk/dto/TenantWmsConfig.java) để bật/tắt linh hoạt các Layer:

* `enableRequestPlanning` (Bật/tắt Layer 3 - Kế hoạch)
* `enableAllocation` (Bật/tắt Layer 2 - Giữ hàng)
* `enableWarehouseLogistics` (Bật/tắt Layer 2 - Lệnh Cất/Lấy hàng)

### 4 Kịch bản cấu hình phổ biến:

#### Kịch bản A: Chỉ chạy Layer 1 (Tất cả = `false`)
* **Áp dụng**: Cửa hàng bán lẻ nhỏ, kho phẳng đơn giản không chia ô kệ, không có bộ phận kế hoạch.
* **Luồng chạy**: Thủ kho tạo trực tiếp phiếu nhập `GR` / xuất `GI` trên màn hình. Tồn kho vật lý `onHand` thay đổi ngay lập tức. Không có yêu cầu, không có ô kệ, không giữ hàng.

#### Kịch bản B: Chạy Layer 1 + Layer 3 (Planning = `true`, Logistics = `false`)
* **Áp dụng**: Doanh nghiệp thương mại quy mô vừa, kho phẳng nhưng cần đối chiếu chênh lệch kế hoạch vs thực tế.
* **Luồng chạy**: PO/SO đồng bộ qua Kafka tạo `InvRequestHeader` (Layer 3). Khi thực hiện nhập/xuất, thủ kho tạo phiếu `GR`/`GI` tham chiếu đến mã yêu cầu đó. Hệ thống cập nhật số lượng lũy kế đã thực hiện (`executed_quantity`).

#### Kịch bản C: Chạy Layer 1 + Layer 2 (Allocation/Logistics = `true`, Planning = `false`)
* **Áp dụng**: Kho phân phối logistics lớn, không nhận dữ liệu PO/SO kế hoạch nhưng cần quản lý vị trí ô kệ chi tiết và giữ hàng tránh bán trùng.
* **Luồng chạy**: Tạo trực tiếp phiếu kho thực tế $\rightarrow$ Hệ thống tự động chạy luồng phân bổ ô kệ, xuất lệnh Picking/Put-away đi quét mã vạch trước khi hạch toán vật lý.

#### Kịch bản D: Đầy đủ 3 Layer (Tất cả = `true`)
* **Áp dụng**: Các nhà máy sản xuất lớn, trung tâm logistics thông minh (Smart Warehouse).
* **Luồng chạy đầy đủ**:
  $$\text{Kafka (PO/SO)} \xrightarrow{\text{Layer 3}} \text{InvRequest} \xrightarrow{\text{Layer 2}} \text{Allocation/Operations} \xrightarrow{\text{Layer 1}} \text{GR/GI (Trừ kho, tính giá vốn)}$$

---

### 3.1. Thiết Kế Mã Nguồn Linh Hoạt (How Code Achieves Flexibility)

Để mã nguồn có thể tự động thích ứng với cả 4 kịch bản cấu hình trên mà không cần viết lại logic hay tách thành các API riêng biệt, hệ thống áp dụng 2 Design Pattern chính: **Workflow Pipeline Pattern** và **Strategy/Interceptor Pattern**.

#### A. Mô hình Pipeline Steps (Chuỗi xử lý có điều kiện)
Mọi luồng giao dịch kho (GR/GI) được xử lý thông qua một lớp trung tâm điều phối gọi là **Pipeline Executor** (ví dụ: [GIPipelineExecutor](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/handler/sync_calculation/GIPipelineExecutor.java) cho Xuất kho). 
Các nghiệp vụ độc lập được chia thành các **Pipeline Steps** nhỏ gọn:

1.  **Bước 1 (Layer 3 - Kế hoạch)**: `ValidateRequestStep`
    *   *Kiểm tra cấu hình*: `if (!config.isEnableRequestPlanning()) return;`
    *   *Nghiệp vụ*: Kiểm tra số lượng xuất so với yêu cầu ban đầu trong `inv_request_line` để tránh xuất vượt hạn mức.
2.  **Bước 2 (Layer 2 - Vận hành)**: `ConsumeAllocationStep`
    *   *Kiểm tra cấu hình*: `if (!config.isEnableAllocation()) return;`
    *   *Nghiệp vụ*: Khấu trừ và giải phóng lượng hàng đã giữ chỗ trong `item_warehouse_allocation` (giảm `allocated`, tăng `available`).
3.  **Bước 3 (Layer 1 - Hạch toán)**: `PhysicalStockIssueStep`
    *   *Chạy vô điều kiện* (bắt buộc đối với mọi kịch bản).
    *   *Nghiệp vụ*: Trừ trực tiếp `onHand` trong `item_warehouse`, tính giá vốn và ghi lịch sử giao dịch.
4.  **Bước 4 (Layer 3 - Lũy kế)**: `UpdatePlanningStep`
    *   *Kiểm tra cấu hình*: `if (!config.isEnableRequestPlanning()) return;`
    *   *Nghiệp vụ*: Cập nhật số lượng lũy kế thực xuất (`executed_quantity`) ngược lại bảng `inv_request_line`.

#### B. Cách thiết kế các chức năng còn thiếu để đảm bảo linh hoạt

1.  **Chức năng Cất hàng (Put-away) & Lấy hàng (Picking)**:
    *   *Nếu `enableWarehouseLogistics = true`*: Phiếu `GR` sẽ nhận hàng vào **Staging Zone** $\rightarrow$ Hệ thống tạo Lệnh cất hàng `PUTAWAY` ở trạng thái `NEW`. Thủ kho quét cất hàng xong mới tự động chuyển hàng từ Staging vào ô kệ lá bằng phiếu chuyển kho `TRN`.
    *   *Nếu `enableWarehouseLogistics = false`*: Khi tạo phiếu `GR`, hệ thống cho phép chỉ định trực tiếp ô kệ lá đích trên dòng sản phẩm. Duyệt `GR` một cái là tồn kho vật lý nhảy thẳng vào ô kệ lá luôn. Lệnh cất hàng `PUTAWAY` không bao giờ được sinh ra.
2.  **In Tem nhãn & QRCode định danh**:
    *   *Nếu `enableWarehouseLogistics = true`*: QRCode sẽ chứa đầy đủ thông tin: vị trí kệ lá đích, số phiếu nhập WMSx, số serial, số lô, mã quy cách.
    *   *Nếu `enableWarehouseLogistics = false`*: QRCode bỏ qua trường thông tin vị trí ô kệ và các thông số vận hành chi tiết khác, chỉ lưu các thông tin cơ bản phục vụ kế toán.
3.  **Yêu cầu Chuyển kho (REQ-TRN) & Lệnh chuyển kho (TRN)**:
    *   *Nếu `enableRequestPlanning = true`*: Người dùng tạo phiếu Yêu cầu chuyển kho `REQ-TRN` (Layer 3) $\rightarrow$ Duyệt yêu cầu $\rightarrow$ Sinh Lệnh chuyển kho thực tế `TRN` (Layer 1) để dịch chuyển hàng.
    *   *Nếu `enableRequestPlanning = false`*: Người dùng vào thẳng màn hình Phiếu chuyển kho `TRN` (Layer 1) chọn kho nguồn/đích và duyệt chuyển hàng luôn.

---

## 4. Dòng Chảy Dữ Liệu Thực Tế Khi Chạy Full 3 Layer

### Luồng Nhập kho & Cất hàng (Inbound Flow):
```mermaid
sequenceDiagram
    autonumber
    participant PO as PO Service (Kafka)
    participant L3 as Layer 3 (InvRequest)
    participant L1 as Layer 1 (InvHeader - GR)
    participant L2 as Layer 2 (InvOperation - Putaway)
    participant DB as Tồn Kho (ItemWarehouse)

    PO->>L3: Đồng bộ đơn PO -> Tạo REQ-GR (Trạng thái: NEW)
    Note over L1: Hàng về đến kho thực tế
    L1->>L1: Tạo phiếu nhập kho GR (Nhập vào vị trí đệm STAGING)
    L1->>DB: Tăng onHand tại vị trí STAGING & Tính giá vốn
    L1->>L3: Cập nhật executed_quantity trên REQ-GR -> Chuyển COMPLETED
    L1->>L2: Tự động sinh lệnh Cất hàng (PUTAWAY) (Trạng thái: NEW)
    Note over L2: Nhân viên quét mã ô kệ lá trên PDA
    L2->>L2: Xác nhận cất hàng thành công (PUTAWAY -> COMPLETED)
    L2->>L1: Tự động tạo & duyệt phiếu chuyển kho nội bộ (TRN)
    L1->>DB: Trừ onHand tại STAGING, Cộng onHand tại ô kệ LÁ thật sự
```

### Luồng Giữ hàng, Lấy hàng & Xuất kho (Outbound Flow):
```mermaid
sequenceDiagram
    autonumber
    participant SO as SO Service (Kafka)
    participant L3 as Layer 3 (InvRequest)
    participant L2_Alloc as Layer 2 (Allocation)
    participant L2_Op as Layer 2 (Picking List)
    participant L1 as Layer 1 (InvHeader - GI)
    participant DB as Tồn Kho (ItemWarehouse)

    SO->>L3: Đồng bộ đơn SO -> Tạo REQ-GI (Trạng thái: NEW)
    L3->>L2_Alloc: Kích hoạt giữ hàng tự động (Allocation)
    L2_Alloc->>DB: Tăng allocated, Giảm available tại ô kệ LÁ (onHand không đổi)
    Note over L2_Op: Tạo lệnh lấy hàng đi gom hàng
    L2_Op->>L2_Op: Tạo PICKING List chỉ vị trí kệ cần lấy
    Note over L2_Op: Nhân viên quét mã ô kệ lấy hàng trên PDA
    L2_Op->>L2_Op: Hoàn thành gom hàng (PICKING -> COMPLETED)
    L2_Op->>L1: Kích hoạt tạo & duyệt phiếu xuất kho thực tế GI
    L1->>DB: Trừ onHand vật lý, giải phóng allocated (allocated giảm, available = onHand)
    L1->>L3: Cập nhật executed_quantity trên REQ-GI -> Chuyển COMPLETED
```

---

## 5. Giải Đáp Thắc Mắc Thường Gặp (FAQ & Workflow Questions)

### Q1: Khi có Layer 3, PO Service đẩy thông tin đi đâu? Người dùng có được tạo tay không?
*   **Đồng bộ từ PO**: Khi đơn PO được duyệt ở PO Service, nó sẽ bắn sự kiện qua Kafka. Inventory Service lắng nghe và **tự động tạo Yêu cầu nhập kho (`REQ-GR` - Layer 3)** ở trạng thái `NEW` hoặc `APPROVED` (không tạo trực tiếp phiếu nhập kho `GR` ở Layer 1 nữa).
*   **Tạo tay (Manual)**: Người dùng vẫn có thể vào chức năng *Yêu cầu nhập kho* trên Web UI để tạo tay các yêu cầu nhập khác (ví dụ: Yêu cầu nhập trả hàng từ khách hàng, Yêu cầu nhập điều chỉnh thừa, nhập tái chế...) không có PO gốc.

### Q2: Các yêu cầu ở Layer 3 có cần phê duyệt không?
*   **Có cần thiết**: 
    *   Đối với các yêu cầu tự động đẩy từ PO/SO: Do đơn gốc (PO/SO) đã được phê duyệt ở microservice tương ứng, hệ thống có thể cấu hình tự động chuyển trạng thái của `REQ-GR`/`REQ-GI` sang `APPROVED` (Đã duyệt) hoặc để ở trạng thái `NEW` để tổ trưởng tổ kho xác nhận lại xem kho có đủ diện tích đón nhận hàng không.
    *   Đối với yêu cầu tạo tay trên Web UI: Bắt buộc phải qua bước phê duyệt (`STATUS_NEW` $\rightarrow$ duyệt thành `STATUS_APPROVED` hoặc từ chối `STATUS_REJECTED`) trước khi thủ kho được phép làm phiếu nhập/xuất thực tế.

### Q3: Khi nào hàng thực sự được hạch toán Nhập kho (Layer 1 GR) và trừ/cộng kho?
Thời điểm hạch toán phụ thuộc vào cấu hình của kho đó có dùng **Layer 2 (Vận hành ô kệ)** hay không:

*   **Trường hợp A: Kho KHÔNG dùng Layer 2 (`enableWarehouseLogistics = false`)**:
    *   Hàng về đến cổng kho, thủ kho mở danh sách Yêu cầu nhập kho `REQ-GR` (Layer 3) đã duyệt $\rightarrow$ Chọn lệnh "Nhập kho" $\rightarrow$ Hệ thống tạo Phiếu nhập kho `GR` (Layer 1) hạch toán cộng tồn kho vật lý và tính giá vốn. Quy trình kết thúc.
*   **Trường hợp B: Kho CÓ dùng Layer 2 (`enableWarehouseLogistics = true`)**:
    *   Hàng về cổng kho, thủ kho tạo Phiếu nhập `GR` (Layer 1) để nhận hàng vào **vị trí đệm (Staging Zone)**. Lúc này, tồn kho vật lý `onHand` của STAGING tăng lên, giá vốn được cập nhật.
    *   Hệ thống ngay lập tức tạo lệnh **Cất hàng - Put-away List (Layer 2)**.
    *   Thủ kho quét mã ô kệ lá để hoàn thành Put-away $\rightarrow$ Hệ thống tự động sinh phiếu điều chuyển `TRN` chuyển hàng từ STAGING vào các ô kệ lá thật sự. Lúc này quy trình mới hoàn tất.

