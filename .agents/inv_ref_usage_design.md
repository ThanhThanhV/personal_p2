# Thiết Kế Hệ Thống Nhật Ký Tham Chiếu Chứng Từ (Document Reference Ledger)

Tài liệu này đề xuất phương án thiết kế **`InvRefUsage` (Nhật ký tham chiếu và liên kết chứng từ)** dành riêng cho phân hệ Kho (`scm-inv-service`), lấy cảm hứng từ mô hình `RefUsage` của phân hệ Mua hàng (`scm-po-service`).

---

## 1. Vấn Đề Cần Giải Quyết (Problem Statement)
Trong nghiệp vụ kho bãi phức tạp, một dòng yêu cầu kế hoạch có thể được thực hiện bởi nhiều phiếu kho vật lý thực tế (và ngược lại). Ví dụ:
*   Một dòng Yêu cầu xuất kho `REQ-GI` (100 cái) được chia thành 3 lần lấy hàng (Picking): Lần 1 lấy 30 cái, Lần 2 lấy 50 cái, Lần 3 lấy 20 cái.
*   Chúng ta cần biết chính xác: Phiếu xuất kho `GI_01` (dòng số 3) đang tiêu thụ số lượng của Yêu cầu kế hoạch `REQ-GI-001` (dòng số mấy) và số lượng bao nhiêu.

Nếu chỉ ghi nhận đè trường `executedQuantity` trên dòng yêu cầu, hệ thống sẽ **mất dấu vết lịch sử cụ thể**: *Không biết số lượng đã thực hiện đó được tạo ra bởi những phiếu nào, vào thời điểm nào.*

---

## 2. Thiết Kế Thực Thể `InvRefUsage` (Proposed Data Model)

Chúng ta thiết kế bảng ghi nhận nhật ký tham chiếu đa năng **`inv_ref_usage`**:

```mermaid
classDiagram
    class InvRefUsage {
        +Long id
        +Long companyId
        +String sourceType
        +String sourceHeaderCode
        +Long sourceLineId
        +String targetType
        +String targetHeaderCode
        +Long targetLineId
        +String itemCode
        +BigDecimal quantity
        +String state
        +Instant createDate
    }
```

### Chi tiết các trường dữ liệu:
| Tên trường | Kiểu dữ liệu | Ý nghĩa | Ví dụ |
| :--- | :--- | :--- | :--- |
| `id` | `Long` | Khóa chính | `1234567890` |
| `companyId` | `Long` | Định danh Tenant | `1` |
| `source_type` | `String` | Loại chứng từ nguồn (Kế hoạch) | `'REQ-GR'`, `'REQ-GI'` |
| `source_header_code`| `String` | Mã Header nguồn | `'REQ-GR-001'` |
| `source_line_id` | `Long` | ID dòng chi tiết nguồn | `1001` (ID dòng của `InvRequestLine`) |
| `target_type` | `String` | Loại chứng từ đích (Thực tế/Vận hành)| `'GR'`, `'GI'`, `'PUTAWAY'`, `'PICKING'` |
| `target_header_code`| `String` | Mã Header đích | `'GR-000023'` |
| `target_line_id` | `Long` | ID dòng chi tiết đích | `2002` (ID dòng của `InvTransaction`) |
| `item_code` | `String` | Mã hàng hóa | `'ITEM-PLASTIC-PP'` |
| `quantity` | `BigDecimal` | Số lượng liên kết/tham chiếu | `30.00` |
| `state` | `String` | Trạng thái liên kết | `'HOLD'` (Đang giữ/Kế hoạch), `'EXECUTED'` (Đã thực hiện), `'RELEASED'` (Đã giải phóng/Hủy) |

---

## 3. Cách Vận Hành Trong Luồng Nghiệp Vụ (Workflow Integration)

### Kịch bản Nhập kho từng phần:
1.  **Khi Duyệt Yêu cầu Nhập kho (Layer 3 - APPROVED)**:
    *   Tạo bản ghi trong `inv_ref_usage`:
        *   `source_line_id = 1001`, `target_type = 'GR'`, `state = 'HOLD'`, `quantity = 100.00`.
2.  **Khi Duyệt Phiếu Nhập kho thực tế lần 1 (Layer 1 - Duyệt phiếu `GR_01` nhận 40 cái)**:
    *   Cập nhật trạng thái bản ghi gốc từ `HOLD` thành `EXECUTED` với số lượng thực nhận:
        *   Tạo bản ghi mới ghi nhận thực tế: `source_line_id = 1001`, `target_line_id = 2001` (`GR_01` line), `state = 'EXECUTED'`, `quantity = 40.00`.
        *   Bản ghi `HOLD` còn lại được điều chỉnh giảm số lượng xuống `60.00` để chờ đợt sau.
3.  **Đối soát dữ liệu (Data Integrity Audit)**:
    *   Công thức đối soát tự động:
        $$\text{executedQuantity (trên InvRequestLine)} = \sum \text{quantity (trong inv\_ref\_usage nơi state = 'EXECUTED')}$$
    *   Điều này giúp phát hiện lập tức bất kỳ lỗi tính toán chênh lệch tồn kho nào giữa kế hoạch và thực tế.

---

## 4. Đánh Giá Từ Claude & ChatGPT 5.4 (Architectural Review)

*   **Tính Độc lập (Decoupling)**: Tách nhật ký tham chiếu thành một bảng riêng biệt giúp giữ cho các bảng chính (`inv_request_line`, `inv_transaction`) rất sạch sẽ, không bị phình to bởi các trường tham chiếu tạm thời.
*   **Tính Truy vết (Auditability)**: Hỗ trợ truy vết 2 chiều:
    *   *Truy vết xuôi (Forward)*: Từ 1 Yêu cầu kế hoạch, truy vấn ra toàn bộ các phiếu nhập/xuất kho thực tế đã tạo cho nó.
    *   *Truy vết ngược (Backward)*: Từ 1 phiếu nhập kho thực tế, truy vấn ngược lại xem nó thuộc kế hoạch/đơn hàng nào.
