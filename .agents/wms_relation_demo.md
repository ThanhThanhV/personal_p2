# Demo Dữ Liệu & Mối Quan Hệ Giữa Các Lớp Kho (WMS Relation & Data Demo)

Tài liệu này mô tả chi tiết dòng dữ liệu, quan hệ bảng và trạng thái tồn kho qua 3 tầng (Planning, Operations, Core) khi thực hiện các hoạt động: **Cất hàng (Put-away)**, **Giữ hàng (Reservation/Allocation)**, **Lấy hàng (Picking)** và sự liên đới trực tiếp của chúng đến **GR, GI, ADJ, TRN**.

---

## 1. Bản Đồ Liên Kết Giữa Các Lớp Nghiệp Vụ (Layer Relationships Map)

Mỗi tầng nghiệp vụ quản lý một trạng thái dữ liệu và trạng thái tồn kho khác nhau:

| Tầng nghiệp vụ | Bảng Dữ Liệu | Vai Trò | Trạng Thái Kho Ảnh Hưởng |
| :--- | :--- | :--- | :--- |
| **Layer 3: Kế Hoạch** | `wms_request_header`<br>`wms_request_line` | Tiếp nhận yêu cầu Nhập/Xuất từ PO/SO/Manual | Không ảnh hưởng số lượng tồn |
| **Layer 2: Vận Hành** | `item_warehouse_allocation`<br>`wms_task`<br>`wms_task_detail` | **Giữ hàng (Reservation)** cho SO.<br>**Lấy hàng (Picking)** từ ô kệ.<br>**Cất hàng (Put-away)** vào ô kệ. | Tăng/giảm `allocated` (Giữ chỗ) và `available` (Khả dụng). Không đổi `onHand` (Vật lý). |
| **Layer 1: Hạch Toán & Vị Trí** | `inv_header`<br>`inv_transaction`<br>`item_location`<br>`item_location_history` | **Hạch toán thực tế (GR, GI, TRN, ADJ)**, trừ kho vật lý, tính giá vốn. Phân bổ rải tồn vị trí `item_location` & `item_location_history` ở bước duyệt Cất hàng. | Tăng/giảm `on_hand` (Vật lý) trong `item_warehouse`, ghi lịch sử lô và số dư vị trí `item_location`. |

---

## 2. Kịch Bản Demo: Nhập Kho (PO) & Cất Hàng (Put-away)

Giả sử chúng ta nhập **100 sản phẩm iPad Pro (mã `ITEM-IPAD-01`)** từ Đơn mua hàng PO (`PO-2026-001`) vào Nhà máy `SITE-HN-01`, Kho `WH-HN-01`.

### Bước 1 (Layer 3): Tiếp nhận Yêu Cầu Nhập (ASN / PO Sync)
Khi PO được duyệt, PO Service bắn Kafka event qua `scm-inv-service-sync-po`. Hệ thống tự động tạo yêu cầu nhập:

#### [inv_request_header]
```json
{
  "id": 98765432101,
  "company_id": 1,
  "code": "REQ-PO-2026-001",
  "type": "REQ-GR",
  "ref_type": "PO",
  "ref_code": "PO-2026-001",
  "status": 5 // STATUS_NEW
}
```
#### [inv_request_line]
```json
{
  "id": 98765432102,
  "company_id": 1,
  "request_code": "REQ-PO-2026-001",
  "item_code": "ITEM-IPAD-01",
  "req_quantity": 100.00,
  "executed_quantity": 0.00, // Chưa thực hiện
  "unit": "PCS",
  "warehouse_code": "WH-HN-01"
}
```

---

### Bước 2 (Layer 1): Hàng về đến kho - Nhập vào Staging (Goods Receipt)
Hàng thực tế về đến kho. Nhân viên tạo Phiếu nhập kho thực tế **GR** để hạch toán số lượng và tính giá vốn. Lúc này, hàng được đưa vào **Vị trí đệm (Staging Location - `LOC-STAGE-01`)**.

#### [inv_header]
```json
{
  "id": 11111111101,
  "company_id": 1,
  "code": "GR-2026-001",
  "trans_type": "GR_PO",
  "ref_code": "PO-2026-001",
  "status": 1 // STATUS_APPROVED (Đã duyệt)
}
```
#### [inv_transaction] (Nhập vào ô kệ đệm `LOC-STAGE-01`)
```json
{
  "id": 11111111102,
  "inv_header_id": 11111111101,
  "item_code": "ITEM-IPAD-01",
  "warehouse_code": "WH-HN-01",
  "location_code": "LOC-STAGE-01", // Nhập tạm vào cổng đệm
  "lot_code": "LOT-IPAD-26A",
  "quantity": 100.00,
  "unit_cost": 15000000.00, // 15 triệu VND
  "total_amount": 1500000000.00
}
```

#### ⚙️ Thay đổi số dư tồn kho (Item Warehouse State):
Hệ thống hạch toán tăng `onHand` tại vị trí đệm `LOC-STAGE-01`.
*   **`item_warehouse`**: `LOC-STAGE-01` $\rightarrow$ `onHand = 100`, `allocated = 0`, `available = 100`.
*   **`inv_request_line`**: Cập nhật `executed_quantity` từ `0` thành `100`. Trạng thái `inv_request_header` chuyển thành `COMPLETED` (1).

---

### Bước 3 (Layer 2): Tạo Lệnh Vận Hành Cất Hàng (Put-away List)
Ngay sau khi GR thành công, hệ thống tự động sinh lệnh vận hành cất hàng để chỉ dẫn nhân viên chuyển hàng từ Staging Zone vào ô kệ lưu trữ cố định (ví dụ: kệ hàng `LOC-RACK-A5`).

#### [inv_operation_header]
```json
{
  "id": 22222222201,
  "company_id": 1,
  "code": "PUT-2026-001",
  "type": "PUTAWAY",
  "status": 5, // PENDING (Chờ quét)
  "ref_request_code": "REQ-PO-2026-001",
  "ref_voucher_code": "GR-2026-001"
}
```
#### [inv_operation_line]
```json
{
  "id": 22222222202,
  "operation_code": "PUT-2026-001",
  "item_code": "ITEM-IPAD-01",
  "from_location_code": "LOC-STAGE-01", // Nguồn: cổng đệm
  "to_location_code": "LOC-RACK-A5",    // Đích: ô kệ lá thật sự trong kho
  "target_quantity": 100.00,
  "actual_quantity": 0.00, // Nhân viên kho chưa đi quét
  "lot_code": "LOT-IPAD-26A"
}
```

---

### Bước 4 (Layer 1 - Tự động): Hoàn tất cất hàng
Thủ kho di chuyển hàng đến ô kệ `LOC-RACK-A5` và quét mã vạch xác nhận hoàn tất cất hàng (Put-away).
1.  Hệ thống cập nhật `actual_quantity = 100` trong `inv_operation_line`. Trạng thái `inv_operation_header` chuyển sang `COMPLETED`.
2.  Hệ thống tự động thực hiện **Lệnh chuyển kho nội bộ (TRN)** để dịch chuyển tồn kho từ vị trí đệm vào ô kệ thật:

#### ⚙️ Thay đổi số dư tồn kho (Item Warehouse State):
*   **Trừ kho vị trí đệm (`LOC-STAGE-01`)**: `onHand = 0`, `available = 0`.
*   **Cộng kho vị trí lưu trữ (`LOC-RACK-A5`)**: `onHand = 100`, `available = 100`.

---

## 3. Kịch Bản Demo: Giữ Hàng (Reservation) & Lấy Hàng (Picking) & Xuất Kho (GI)

Chúng ta xuất **30 sản phẩm iPad Pro (`ITEM-IPAD-01`)** để giao cho đơn hàng bán **SO** (`SO-2026-999`).

### Bước 1 (Layer 3 & Layer 2): Nhận đơn hàng & Tự động giữ hàng (Allocation)
Khi đơn hàng SO được duyệt, hệ thống tạo Yêu cầu xuất (`REQ-GI`) và **giữ hàng trước** tại ô kệ `LOC-RACK-A5` để các đơn hàng khác không thể lấy mất (đảm bảo không bị bán trùng).

#### [inv_request_header]
```json
{
  "id": 98765432201,
  "company_id": 1,
  "code": "REQ-SO-2026-999",
  "type": "REQ-GI",
  "ref_type": "SO",
  "ref_code": "SO-2026-999",
  "status": 5 // NEW
}
```

#### [item_warehouse_allocation] (Tạo bản ghi giữ hàng)
```json
{
  "id": 33333333301,
  "company_id": 1,
  "ref_type": "SO",
  "ref_code": "SO-2026-999",
  "item_code": "ITEM-IPAD-01",
  "warehouse_code": "WH-HN-01",
  "location_code": "LOC-RACK-A5",
  "lot_code": "LOT-IPAD-26A",
  "allocated_quantity": 30.00,
  "remaining_quantity": 30.00,
  "state": "ALLOCATED"
}
```

#### ⚙️ Thay đổi số dư tồn kho (Item Warehouse State):
Hàng chưa bị trừ vật lý (`onHand`), nhưng lượng giữ chỗ (`allocated`) tăng lên để khóa lượng khả dụng (`available` giảm):
*   **`item_warehouse` (`LOC-RACK-A5`)**:
    *   `onHand = 100` (Vẫn nguyên 100 cái trên kệ)
    *   `allocated = 30` (Đã giữ chỗ 30 cái cho SO này)
    *   `available = 70` (Chỉ còn 70 cái khả dụng cho đơn hàng khác)

---

### Bước 2 (Layer 2): Tạo Lệnh Lấy Hàng (Picking List)
Hệ thống tạo Lệnh lấy hàng chỉ thị nhân viên kho đến ô kệ `LOC-RACK-A5` lấy ra 30 sản phẩm.

#### [inv_operation_header]
```json
{
  "id": 44444444401,
  "company_id": 1,
  "code": "PICK-2026-999",
  "type": "PICKING",
  "status": 5, // PENDING
  "ref_request_code": "REQ-SO-2026-999"
}
```
#### [inv_operation_line]
```json
{
  "id": 44444444402,
  "operation_code": "PICK-2026-999",
  "item_code": "ITEM-IPAD-01",
  "from_location_code": "LOC-RACK-A5", // Đi lấy từ kệ A5
  "to_location_code": "LOC-STAGE-OUT", // Chuyển ra khu vực đóng gói/giao hàng
  "target_quantity": 30.00,
  "actual_quantity": 0.00,
  "lot_code": "LOT-IPAD-26A"
}
```

---

### Bước 3 (Layer 1): Thực tế lấy hàng & Xuất kho (Goods Issue)
Nhân viên quét lấy 30 sản phẩm thành công mang ra khu đóng gói. Hệ thống sinh phiếu xuất kho thực tế **GI** để trừ kho vật lý và giải phóng lượng giữ chỗ.

#### [inv_header]
```json
{
  "id": 55555555501,
  "company_id": 1,
  "code": "GI-2026-999",
  "trans_type": "GI_SO",
  "ref_code": "SO-2026-999",
  "status": 1 // STATUS_APPROVED
}
```
#### [inv_transaction]
```json
{
  "id": 55555555502,
  "inv_header_id": 55555555501,
  "item_code": "ITEM-IPAD-01",
  "warehouse_code": "WH-HN-01",
  "location_code": "LOC-RACK-A5",
  "lot_code": "LOT-IPAD-26A",
  "quantity": 30.00,
  "unit_cost": 15000000.00,
  "total_amount": 450000000.00
}
```

#### ⚙️ Thay đổi số dư tồn kho (Item Warehouse State):
*   **Giải phóng allocated (giữ chỗ)**: `allocated` giảm 30.
*   **Trừ kho vật lý**: `onHand` giảm 30.
*   **`item_warehouse` (`LOC-RACK-A5`)**:
    *   `onHand = 70` (Trừ 30 cái vật lý đã giao hàng)
    *   `allocated = 0` (Giải phóng lượng giữ chỗ)
    *   `available = 70` (`70 - 0 = 70` khả dụng)
*   **`item_warehouse_allocation`**: `remaining_quantity = 0.00`, chuyển trạng thái `COMPLETED`.
*   **`inv_request_line`**: Cập nhật `executed_quantity = 30.00`.

---

## 4. Mối Liên Quan Đến ADJ (Điều Chỉnh) & TRN (Điều Chuyển)

### A. Phiếu Điều Chuyển Kho (TRN - Transfer)
*   **Vị trí**: Nằm tại Layer 1 (Hạch toán vật lý).
*   **Mối liên quan**: 
    1.  Chuyển kho khác Site: Trừ `onHand` của `location_code` nguồn ở Site cũ, cộng `onHand` của `location_code` đích ở Site mới, đồng thời tự động **tính toán lại giá vốn** (`averageCost`) của Site đích.
    2.  Chuyển kho nội bộ (Cùng Site): Chỉ luân chuyển `onHand` vật lý giữa các vị trí kệ, không hạch toán lại giá vốn.
    3.  Chuyển kho được sinh tự động sau khi hoàn tất lệnh **Put-away** (Cất hàng) hoặc **Picking** (Lấy hàng).

### B. Phiếu Điều Chỉnh Kho (ADJ - Adjustment)
*   **Vị trí**: Nằm tại Layer 1 (Hạch toán vật lý).
*   **Mối liên quan**:
    1.  **ADJ-IN (Điều chỉnh tăng)**: Dùng khi kiểm kê phát hiện thừa hàng trên kệ. Hệ thống hạch toán tăng `onHand` và tính toán lại đơn giá trung bình Moving Average tại `ItemSite`.
    2.  **ADJ-OUT (Điều chỉnh giảm)**: Dùng khi kiểm kê phát hiện hao hụt, mất mát hàng trên kệ. Hệ thống giảm `onHand` theo đơn giá bình quân hiện tại của hàng hóa.
    3.  Phiếu ADJ không liên quan trực tiếp đến Layer 3 (PO/SO) mà là kết quả của việc kiểm tra vận hành thực tế tại Layer 2.
