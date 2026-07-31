# Hướng dẫn & Demo Tính toán Số lượng và Giá trị Tồn kho cuối kỳ (SCM Inventory Service)

Tài liệu này mô phỏng cụ thể cách hệ thống xử lý số lượng và giá trị tồn kho cho một mặt hàng theo từng bước giao dịch trong tháng, đồng thời đối chiếu cách các câu truy vấn của Repository và Service tính toán số dư cuối kỳ.

---

## 1. Dữ liệu Giả lập Ban đầu
*   **Vật tư**: `Bột giặt Omo 1kg` (Item ID: `10`)
*   **Địa điểm**:
    *   **Kho nguồn A** (`Warehouse A`, `Location A1`) thuộc **Nhà máy 1** (`Site 1`).
    *   **Kho đích B** (`Warehouse B`, `Location B1`) thuộc **Nhà máy 1** (`Site 1`).
*   **Phương pháp tính giá vốn**: **Bình quan gia quyền di động** (`AVERAGE`).

### Số dư đầu kỳ (Tháng 6/2026)
*   **Tại Kho A**: Tồn kho `10 túi`, giá trị `150,000 VND` (Đơn giá: `15,000 VND / túi`).
*   **Tại Kho B**: Tồn kho `0 túi`, giá trị `0 VND`.

---

## 2. Các Giao dịch Phát sinh trong Tháng 6/2026

### Giao dịch 1: Nhập kho mua hàng (Goods Receipt - `GR`) vào Kho A
*   **Ngày**: 05/06/2026 (Voucher `GR-001`)
*   **Chi tiết**: Nhập mua thêm `20 túi` vào Kho A với đơn giá nhập mua `18,000 VND / túi`.
*   **Ghi nhận Database**:
    *   `item_warehouse_history`: Thêm dòng với `command = 'INCREASE'`, `quantity = 20` cho **Kho A**.
    *   `lot_history`: Thêm dòng `action = 'GR'`, `command = 'INCREASE'`, `total_amount = 360,000 VND` cho **Kho A**.

### Giao dịch 2: Điều chuyển nội bộ (Transfer - `TRN`) từ Kho A sang Kho B
*   **Ngày**: 12/06/2026 (Voucher `TRN-001`)
*   **Chi tiết**: Điều chuyển `5 túi` từ **Kho A** sang **Kho B**.
*   **Giá vốn tại thời điểm điều chuyển (Kho A)**:
    $$\text{Giá vốn trung bình tại Kho A} = \frac{150,000 + 360,000}{10 + 20} = 17,000 \text{ VND / túi}$$
    *   **Giá trị điều chuyển**: $5 \text{ túi} \times 17,000 \text{ VND} = 85,000 \text{ VND}$.
*   **Ghi nhận Database (Phép điều chuyển tạo ra 2 vế phát sinh)**:
    1.  **Vế xuất ở Kho nguồn A**:
        *   `item_warehouse_history`: Ghi nhận `command = 'DECREASE'`, `quantity = 5`.
        *   `lot_transaction`: Ghi nhận `ref_type = 'source'`, `quantity = 5`, `unit_cost = 17,000` $\rightarrow$ giá trị giảm `-85,000 VND`.
    2.  **Vế nhập ở Kho đích B**:
        *   `item_warehouse_history`: Ghi nhận `command = 'INCREASE'`, `quantity = 5`.
        *   `lot_transaction`: Ghi nhận `ref_type = 'target'`, `quantity = 5`, `unit_cost = 17,000` $\rightarrow$ giá trị tăng `+85,000 VND`.

### Giao dịch 3: Xuất kho bán hàng (Goods Issue - `GI`) từ Kho B
*   **Ngày**: 20/06/2026 (Voucher `GI-001`)
*   **Chi tiết**: Xuất bán `5 túi` từ **Kho B**.
    *   **Giá trị xuất kho**: $5 \text{ túi} \times 17,000 \text{ VND} = 85,000 \text{ VND}$.
*   **Ghi nhận Database**:
    *   `item_warehouse_history`: Ghi nhận `command = 'DECREASE'`, `quantity = 5` cho **Kho B**.
    *   `lot_history`: Ghi nhận `action = 'GI'`, `command = 'DECREASE'`, `total_amount = 85,000 VND` cho **Kho B**.

---

## 3. Quy trình Tổng hợp (Rebuild/Calculate) Cuối Tháng

Hệ thống sẽ chạy các truy vấn tổng hợp độc lập cho từng kho:

### A. Tổng hợp Số lượng phát sinh trong tháng (`sumQtyByMonth`)

| Vị trí Kho | Giao dịch phát sinh | Tổng Nhập (`importQty`) | Tổng Xuất (`exportQty`) |
| :--- | :--- | :---: | :---: |
| **Kho A** | Nhập mua (`GR`): `+20` <br> Xuất chuyển đi (`TRN`): `-5` | **20** | **5** |
| **Kho B** | Nhận chuyển đến (`TRN`): `+5` <br> Xuất bán (`GI`): `-5` | **5** | **5** |

### B. Tổng hợp Giá trị phát sinh trong tháng (`sumAmountByMonth`)

*   **Tại Kho A**:
    *   Nhập mua (`GR`): `+360,000 VND`
    *   Xuất chuyển đi (nhánh `TRN` vế `source`): `-85,000 VND` (được tính là `exportAmount = 85,000`)
*   **Tại Kho B**:
    *   Nhận chuyển đến (nhánh `TRN` vế `target`): `+85,000 VND` (được tính là `importAmount = 85,000`)
    *   Xuất bán (`GI`): `-85,000 VND` (được tính là `exportAmount = 85,000`)

---

### C. Công thức tính Số dư cuối kỳ (Java Service)

Dịch vụ `WarehouseMonthlySummaryService` tổng hợp số dư cuối kỳ độc lập cho mỗi kho:

#### 1. Tổng hợp tại Kho nguồn A:
*   **Tồn đầu kỳ (Qty / Amount)**: `10 túi` / `150,000 VND`
*   **Tổng Nhập (Qty / Amount)**: `20 túi` / `360,000 VND`
*   **Tổng Xuất (Qty / Amount)**: `5 túi` / `85,000 VND`
*   **Tồn cuối kỳ (Qty)**: $10 + 20 - 5 = \mathbf{25 \text{ túi}}$
*   **Giá trị cuối kỳ (Amount)**: $150,000 + 360,000 - 85,000 = \mathbf{425,000 \text{ VND}}$
*   **Đơn giá trung bình cuối kỳ**: $425,000 / 25 = \mathbf{17,000 \text{ VND / túi}}$

#### 2. Tổng hợp tại Kho đích B:
*   **Tồn đầu kỳ (Qty / Amount)**: `0 túi` / `0 VND`
*   **Tổng Nhập (Qty / Amount)**: `5 túi` / `85,000 VND` (Nhận từ điều chuyển)
*   **Tổng Xuất (Qty / Amount)**: `5 túi` / `85,000 VND` (Xuất bán)
*   **Tồn cuối kỳ (Qty)**: $0 + 5 - 5 = \mathbf{0 \text{ túi}}$
*   **Giá trị cuối kỳ (Amount)**: $0 + 85,000 - 85,000 = \mathbf{0 \text{ VND}}$ (Được làm sạch tự động nhờ logic mới)
