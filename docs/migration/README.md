# 📚 TÀI LIỆU KỸ THUẬT & KIỂM THỬ THUỘC GÓI MIGRATION (`com.xdp.inv.migrate`)

> Cập nhật 2026-10-15: các bảng làm việc của package migrate dùng hậu tố
> `_migrate`. Sáu bảng chuẩn vẫn là `item_site`, `item_site_history`,
> `item_warehouse`, `item_warehouse_history`, `lot_master`, `lot_history`.
> Flyway `V20261015_01__rename_inventory_work_tables_to_migrate.sql` đổi tên
> bảng `_v2` đã có và giữ dữ liệu; nếu cả hai tên cùng tồn tại thì chặn để đối soát.
> URL `/wac/merge-v2`, tên class/DTO và key JSON có V2 được giữ tương thích;
> các SQL chỉ dùng bảng `_migrate`. `targetTable` là nhãn cũ không chọn bảng;
> chỉ `useProd=true` mới chọn bảng gốc trong WAC, merge mặc định `check=true`.
> **Dành cho Developer & Tester | Dịch vụ `scm-inv-service` (ERP SCM)**

> Quy chuẩn package, DTO và tên method được mô tả tại
> [`NAMING_CONVENTION.md`](./NAMING_CONVENTION.md).

## TRẠNG THÁI CHỐT VÀ PHẠM VI PHÁT TRIỂN TIẾP (2026-08-29)

Bộ migration hiện tại được chốt để vận hành các chức năng đã công bố trong tài
liệu này:

- `GR`: điều chỉnh và rollback GR nội bộ; facade route đúng nghiệp vụ GR-PO.
- `GR-PO`: check, sync từ PO, resync, adjust và rollback; có đối chiếu nguồn PO,
  `ref_usage`, tồn kho, lịch sử, WAC và cặp `inv_accounting` Nợ/Có.
- `GI`: rollback, delete, adjust và regenerate; xử lý allocation, phân bổ nhiều
  lô, giá xuất theo pricing method, tồn kho, lịch sử và `inv_accounting`.
- `TRANSFER V2`: rollback an toàn theo hai chế độ `keepDocument` và sync lại
  phiếu `status=5/2` bằng engine migration độc lập; hoàn nguyên hoặc tái dựng đủ
  nguồn/đích, master, history, WAC và hạch toán.
- `WAC` và Inventory V2: kiểm tra, replay giá/tồn và merge snapshot theo các API
  đã mô tả.

Các phần **chủ động để phase sau**, không được hiểu là hành vi hiện đã có:

1. Migration riêng cho giao dịch điều chỉnh kho `ADJ-IN`/`ADJ-OUT` (điều chỉnh
   tăng/giảm): để phase sau. Các migration GR/GI/TRANSFER hiện tại vẫn chặn an
   toàn nếu có chứng từ điều chỉnh phát sinh phía sau chạm vào cùng tồn/lô.
2. Lifecycle ERP-GL cho migration: dữ liệu `inv_accounting`, COA/SOB và cặp Nợ/Có
   đã được chuẩn bị để luồng tích hợp GL sử dụng, nhưng migration không trực tiếp
   publish create/cancel. Phase GL sau phải điều phối theo thứ tự commit INV → tạo
   GL; khi adjust/resync/rollback/delete thì hủy GL cũ thành công trước, xử lý INV,
   rồi tạo lại GL nếu chứng từ được duyệt lại. Phải có idempotency, retry và đối
   soát trạng thái để tránh GL mồ côi hoặc đẩy trùng.

Cho đến khi phase GL được triển khai, không dùng migration để sửa/xóa một chứng từ
đã được đẩy GL thật nếu chưa có quy trình hủy GL tương ứng bên ngoài.

`TRANSFER V2` không có migration điều chỉnh từng dòng. `rollback` là điểm phục
hồi: `keepDocument=true` hoàn tồn/history, giữ chứng từ và đưa phiếu về nháp;
`keepDocument=false` xóa hoàn toàn. Phiếu giữ lại được chạy lại bằng
`POST /migrate-data/transfer/sync`; endpoint này chỉ nhận `status=5/2` và tự dựng
lại toàn bộ tồn/lô/history/WAC bằng code migration riêng, không gọi calculation
handler của runtime.

---

## 📑 MỤC LỤC TÀI LIỆU
1. [Tổng Quan Kiến Trúc & Vai Trò Gói Migrate](#1-tổng-quan-kiến-trúc--vai-trò-gói-migrate)
2. [Cơ Chế Bảo Mật & Lớp Chốt Chặn Phân Quyền](#2-cơ-chế-bảo-mật--lớp-chốt-chặn-phân-quyền)
3. [Sơ Đồ Luồng Dữ Liệu (Mermaid Workflows & Diagrams)](#3-sơ-đồ-luồng-dữ-liệu-mermaid-workflows--diagrams)
4. [Bảng đặc tả REST API migration](#4-bảng-đặc-tả-rest-api-migration)
5. [Đặc Tả Quy Tắc Nghiệp Vụ & Thuật Toán Cốt Lõi](#5-đặc-tả-quy-tắc-nghiệp-vụ--thuật-toán-cốt-lõi)
   * 5.1. Quy tắc xử lý `keepDocument` (Bộ ba chứng từ gốc vs Xóa sạch)
   * 5.2. Thuật toán tính lại tuần tự Master Kho (`item_warehouse`), Master Lô (`lot_master`), Master Site (`item_site`)
   * 5.3. Quy tắc tính Đơn giá bình quân di động (WAC) & Chuẩn hóa đơn vị quy đổi (Base Quantity)
   * 5.4. Lớp chốt chặn Tồn kho âm (Negative Stock Guard) & Lot Usage Check
6. [Ma Trận Kịch Bản Kiểm Thử Dành Cho Tester (Test Cases Matrix)](#6-ma-trận-kịch-bản-kiểm-thử-dành-cho-tester-test-cases-matrix)
7. [Hướng Dẫn Đọc Mã Nguồn Dành Cho Developer (Code Walkthrough)](#7-hướng-dẫn-đọc-mã-nguồn-dành-cho-developer-code-walkthrough)

---

## 1. TỔNG QUAN KIẾN TRÚC & VAI TRÒ GÓI MIGRATE

Gói `com.xdp.inv.migrate` đóng vai trò là **bộ công cụ điều phối, đồng bộ dữ liệu và sửa chữa dữ liệu lịch sử tồn kho/giá vốn** cho phân hệ Quản lý kho (`scm-inv-service`).

```
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                                   CLIENT / FRONTEND                                    │
└───────────────────────────────────────────────────┬────────────────────────────────────┘
                                                    │ HTTP POST /migrate-data/...
                                                    ▼
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                      Migration Controllers (GR/GR-PO/GI/TRANSFER/WAC/V2)                │
│            (Authentication, Secret Key Verification, Multi-threading Sync)             │
└──────────────┬────────────────────────────────────┬────────────────────────────────────┘
               │                                    │
               ▼                                    ▼
┌──────────────────────────────┐   ┌──────────────────────────────┐   ┌──────────────────────────────┐
│      GrMigrationService      │   │     GR source adapters       │   │      GiMigrationService      │
│  - Common GR facade          │──▶│  GrPoMigrationService        │   │  - GI Rollback (Restores)    │
│  - Check/Sync/Resync         │   │  - PO queries/ref_usage      │   │  - GI Regenerate (Lot/Acc)   │
│  - Adjust/Rollback           │   │  - GR-PO validation/locking  │   │  - GI Delete (Draft/Pending) │
│  - Lot/WAC replay            │   │  - PO receiving balance      │   │  - GI Adjust Qty/Cost        │
└──────────────┬───────────────┘   └──────────────┬───────────────┘   └──────────────┬───────────────┘
               │                                  │                                  │
               └──────────────────────────────────┼──────────────────────────────────┘
                                                  ▼
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                               DATABASE (PostgreSQL / JDBC)                             │
│  inv_header | inv_transaction | lot_transaction | inv_accounting | item_warehouse_history │
│               lot_history | item_site_history | item_warehouse | item_site               │
└────────────────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. CƠ CHẾ BẢO MẬT & LỚP CHỐT CHẶN PHÂN QUYỀN

Mọi request gửi tới gói Migrate bắt buộc phải vượt qua **2 lớp chốt chặn an toàn**:

1. **Phân quyền hệ thống (`@ActionMapping`)**:
   - Yêu cầu quyền `ApplicationPermission.CREATE`.
   - Headers bắt buộc: `cid` (Company ID) và `uid` (User ID).

2. **Khóa bảo mật Secret Key (`PERMITTED_KEYS`)**:
   - Các API tác động ghi/xóa dữ liệu (`/sync`, `/rollback`, `/adjust`, `/delete`) yêu cầu tham số `key` qua Request Body hoặc Query Parameter.
   - Danh sách khóa hợp lệ duy nhất: `"hieuboy"`, `"vip.hieuboy"`, `"zimji"`.
   - Tất cả controller/service migration dùng chung `MigrationKeyPolicy`; không
     được khai báo thêm whitelist riêng trong từng luồng.
   - Nếu `key` bị thiếu hoặc sai, hệ thống ngắt lệnh ngay lập tức với lỗi `400 Bad Request`: `"Unauthorized: Invalid or missing secret key"`.

---

## 3. SƠ ĐỒ LUỒNG DỮ LIỆU (MERMAID WORKFLOWS & DIAGRAMS)

### 3.1. Luồng Kiểm Tra Ràng Buộc & Rollback Phiếu Nhập Kho GR (`POST /migrate-data/gr/rollback`)

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant Controller as GrMigrationController
    participant GrService as GrMigrationService
    participant DB as PostgreSQL DB

    Client->>Controller: POST /migrate-data/gr/rollback (codes, key, keepDocument, check)
    Controller->>Controller: 1. Kiểm tra Secret Key & Context (cid, uid)
    Controller->>GrService: rollbackInternalGr(context, request)
    
    GrService->>DB: 2. Kiểm tra Header: application == 'scm-inv-service', trans != 'GR-PO', canceled == false
    GrService->>DB: 3. Kiểm tra Tham chiếu: ref_code / ref_header_code
    GrService->>DB: 4. Kiểm tra Lot Usage: Lô đã bị tiêu thụ ở GI, TRANSFER, ADJ chưa?
    
    alt Vi phạm 1 trong các ràng buộc trên
        GrService-->>Client: Throw Exception (Ngắt Transaction, hủy thao tác)
    else Hợp lệ
        alt check == true (Dry Run)
            GrService-->>Client: Trả về kết quả kiểm tra thành công (Không sửa DB)
        else check == false (Thực thi)
            GrService->>DB: 5. Xóa dữ liệu lịch sử cũ (iw_history, lot_history, site_history, lot_tx)
            
            alt keepDocument == true (Mặc định)
                GrService->>DB: GIỮ LẠI bộ ba inv_header, inv_transaction, inv_accounting -> Chuyển status = 5 (DRAFT)
            else keepDocument == false
                GrService->>DB: XÓA SẠCH inv_accounting, inv_transaction, inv_header
            end

            GrService->>DB: 6. Quét tuần tự & cập nhật Master Kho (item_warehouse) + Check âm kho
            GrService->>DB: 7. Quét tuần tự & cập nhật Master Lô (lot_master)
            GrService->>DB: 8. Quét tuần tự & cập nhật WAC giá trung bình cho Master Site (item_site)
            GrService-->>Client: Trả về kết quả Rollback thành công
        end
    end
```

---

## 4. BẢNG ĐẶC TẢ REST API MIGRATION

| # | HTTP Method | Endpoint | Tên Chức Năng | Mục Đích Sử Dụng | Yêu Cầu Key |
| :---: | :---: | :--- | :--- | :--- | :---: |
| 1 | `POST` | `/migrate-data/gr-po/check` | Dry Run Check GR-PO | Kiểm tra hợp lệ dữ liệu GR PO trước khi đồng bộ | ❌ |
| 2 | `POST` | `/migrate-data/gr-po/sync` | Đồng bộ GR-PO | Đồng bộ chứng từ nhập kho từ PO sang Kho (Hỗ trợ Async) | ✅ |
| 3 | `POST` | `/migrate-data/gr-po/rollback` | Rollback GR-PO | Thu hồi chứng từ GR-PO đã đồng bộ | ✅ |
| 4 | `POST` | `/migrate-data/gr-po/adjust` | Điều chỉnh GR-PO | PO phải sửa trước; đối chiếu toàn bộ row, hoàn tồn và reconcile phiếu INV nháp/cặp Nợ-Có để phê duyệt lại, không sửa PO/đẩy GL | ✅ |
| 4 | `POST` | `/migrate-data/gr/scan-used-lots` | Quét lô hàng đã dùng | Kiểm tra các phiếu GI/TRANSFER/ADJ đã tiêu thụ lô hàng | ❌ |
| 5 | `POST` | `/migrate-data/gr/adjust` | Điều chỉnh phiếu GR | Điều chỉnh số lượng, đơn giá, hoặc xóa dòng GR đã duyệt | ✅ |
| 6 | `POST` | `/migrate-data/gr/rollback` | Rollback phiếu GR | Rollback phiếu GR nội tại kho & quét tính lại lịch sử | ✅ |
| 7 | `POST` | `/migrate-data/wac/check-differences` | Quét chênh lệch WAC | Replay read-only và trả item/site, giá cũ/mới, history, phiếu và transaction gây lệch | ✅ |
| 8 | `POST` | `/migrate-data/wac/recalculate-history` (hoặc `/gr/recalculate-wac`) | Tính lại giá WAC lịch sử GR & GI | Quét lũy kế thời gian cho toàn bộ phiếu Nhập GR & Xuất GI để tính lại WAC & tồn kho khả dụng cho `item_site` & `item_site_history` (xử lý cả phiếu hủy & kế thừa audit) | ✅ |
| 9 | `POST` | `/migrate-data/gi/recalculate-cost` | Đồng bộ giá vốn GI | Lấy WAC đúng thời điểm để cập nhật `lot_transaction`, `inv_transaction`, `inv_accounting` và tổng `inv_header.total_amount` | ✅ |
| 10 | `POST` | `/migrate-data/wac/recalculate-all` | Chạy trọn luồng WAC | Chạy tuần tự tính lại history và đồng bộ giá vốn GI | ✅ |
| 11 | `POST` | `/migrate-data/gi/rollback` | Rollback phiếu GI | Thu hồi lịch sử kho phiếu xuất GI & hoàn tồn kho | ✅ |
| 12 | `POST` | `/migrate-data/gi/regenerate` | Sinh lại lô/bút toán GI | Sinh mới `lot_transaction` và `inv_accounting` cho GI nháp | ✅ |
| 13 | `POST` | `/migrate-data/gi/delete` | Xóa phiếu GI | Xóa phiếu GI nháp/chờ duyệt/hủy & giải phóng allocated | ✅ |
| 14 | `POST` | `/migrate-data/gi/adjust` | Điều chỉnh phiếu GI | Sửa lượng/giá/lô hoặc xóa dòng phiếu xuất GI | ✅ |
| 15 | `POST` | `/migrate-data/wac/merge-v2` | Merge snapshot tồn kho migrate | Upsert V2 sang bảng gốc và xóa dữ liệu V1 không còn trong V2 theo các cặp được chọn | ✅ |

> Chi tiết thứ tự chạy V2 → đồng bộ GI → kiểm tra báo cáo, payload nhiều cặp
> item/site, checklist đối soát và lưu ý UTF-8 được mô tả tại
> [`WAC_MIGRATION.md`](./WAC_MIGRATION.md).

---

### 4.1. Chi Tiết API: `POST /migrate-data/gr/rollback`

- **Headers**:
  - `cid`: `10` (Company ID)
  - `uid`: `"admin"` (User ID)
- **Request Body (`RollbackGrRequest`)**:
```json
{
  "codes": ["GR-2026-0001", "GR-2026-0002"],
  "key": "vip.hieuboy",
  "keepDocument": true,
  "check": false
}
```

> [!NOTE]
> **Ý NGHĨA CÁC TRƯỜNG DTO**:
> - **`codes` (`List<String>`)**: Danh sách mã phiếu GR cần rollback (truyền 1 hoặc nhiều mã phiếu).
> - **`keepDocument` (`Boolean`)**:
>   - `true` (Mặc định): **Giữ lại bộ ba chứng từ gốc** (`inv_header`, `inv_transaction`, `inv_accounting`) và chuyển trạng thái `inv_header.status = 5` (**Nháp / DRAFT**).
>   - `false`: **Xóa sạch hoàn toàn** chứng từ gốc và bút toán kế toán khỏi CSDL.
> - **`check` (`Boolean`)**: `true` = Chỉ kiểm tra không sửa DB (Dry Run); `false` = Thực thi rollback thực tế.

---

## 5. ĐẶC TẢ QUY TẮC NGHIỆP VỤ & THUẬT TOÁN CỐT LÕI

### 5.1. Quy Tắc Xử Lý `keepDocument` (Bộ Ba Chứng Từ Gốc vs Xóa Sạch)

```
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                                   ROLLBACK GR DATA                                     │
└───────────────────────────────────────────┬────────────────────────────────────────────┘
                                            │
                                            ▼ Xóa dòng history của phiếu
                                  (iw_history, lot_history,
                                   site_history, lot_transaction)
                                            │
                    ┌───────────────────────┴───────────────────────┐
                    │                                               │
                    ▼ keepDocument = true                           ▼ keepDocument = false
┌───────────────────────────────────────┐       ┌───────────────────────────────────────┐
│     GIỮ LẠI BỘ BA CHỨNG TỪ GỐC        │       │         XÓA SẠCH HOÀN TOÀN            │
│  - inv_header (status = 5 DRAFT)      │       │  - DELETE FROM inv_accounting         │
│  - inv_transaction (Giữ nguyên)       │       │  - DELETE FROM inv_transaction        │
│  - inv_accounting (Giữ nguyên)        │       │  - DELETE FROM inv_header             │
└───────────────────┬───────────────────┘       └───────────────────┬───────────────────┘
                    │                                               │
                    └───────────────────────┬───────────────────────┘
                                            │
                                            ▼ 
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                QUÉT TÍNH TUẦN TỰ & CẬP NHẬT MASTER KHO, LÔ, SITE                       │
│  - item_warehouse: recalculate onHand & available                                     │
│  - lot_master: recalculate qty & available (xóa lot nếu rỗng)                          │
│  - item_site: recalculate WAC average_cost & available                                 │
└────────────────────────────────────────────────────────────────────────────────────────┘
```

---

### 5.2. Quy Tắc Tính Giá Bình Quân Di Động (WAC) & Quy Đổi Đơn Vị (Base Quantity)

> [!TIP]
> **Chuẩn Hóa Đơn Vị Quy Đổi (UOM Conversion)**:
> Giá trung bình `averageCost` tại `item_site` luôn tính theo **Đơn vị chuẩn (Base Unit)**.
> Đơn giá quy đổi nhập kho: $\text{unitCost} = \frac{\text{total\_amount}}{\text{base\_quantity}}$.

Khi quét tuần tự `item_site_history` (`ORDER BY item_site_id, id ASC`):

1. **Khi gặp giao dịch Tăng tồn kho (Command = `INCREASE`)**:
   - Áp dụng cho: `GR`, `ADJ-IN`, và Nhận điều chuyển liên Site (`TRANSFER` tại site đích / `ref_type = 'TARGET'`).
   - Đơn giá nhập quy đổi: $c = \frac{\text{total\_amount}}{\text{total\_base\_qty}}$.
   - Số tiền tồn cũ: $\text{oldAmount} = \text{availableOld} \times \text{averageCostOld}$.
   - Tồn khả dụng mới: $\text{availableNew} = \text{availableOld} + \text{baseQty}$.
   - **Tính đơn giá trung bình di động mới**:
     $$\text{averageCostNew} = \begin{cases} \frac{\text{oldAmount} + (\text{baseQty} \times c)}{\text{availableNew}} & \text{nếu } \text{availableNew} > 0 \\ c & \text{nếu } \text{availableNew} \le 0 \end{cases}$$
   - Cập nhật `lastCost = c`, `standardCost = c`.

2. **Khi gặp giao dịch Giảm tồn kho (Command = `DECREASE`)**:
   - Áp dụng cho: `GI`, `ADJ-OUT`, và Xuất điều chuyển (`TRANSFER` tại site nguồn / `ref_type = 'SOURCE'`).
   - Tồn khả dụng mới: $\text{availableNew} = \text{availableOld} - \text{baseQty}$.
   - **GIỮ NGUYÊN ĐƠN GIÁ TRUNG BÌNH**: $\text{averageCostNew} = \text{averageCostOld}$.

---

### 5.3. Lớp Chốt Chặn Tồn Kho Âm (Negative Stock Guard)

Trong quá trình tính toán lại tuần tự cho `item_warehouse_history`:

```java
if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
    runningAvailable = runningAvailable.add(q);
    runningOnHand = runningOnHand.add(q);
} else {
    runningAvailable = runningAvailable.subtract(q);
    runningOnHand = runningOnHand.subtract(q);
}

// Chốt chặn kiểm tra âm tồn kho
if (runningAvailable.compareTo(BigDecimal.ZERO) < 0 || runningOnHand.compareTo(BigDecimal.ZERO) < 0) {
    throw new IllegalArgumentException(String.format(
        "Không thể thu hồi phiếu nhập GR %s do tồn kho tại vị trí (item_warehouse_id: %s) bị âm sau khi thu hồi (OnHand: %s, Available: %s). Đã phát sinh các chứng từ xuất/điều chuyển phía sau.",
        foundCodes, iwId, runningOnHand, runningAvailable
    ));
}
```

---

## 6. MA TRẬN KỊCH BẢN KIỂM THỬ DÀNH CHO TESTER (TEST CASES MATRIX)

| Mã Test | Tên Kịch Bản Test | Các Bước Thực Hiện | Kết Quả Kỳ Vọng |
| :---: | :--- | :--- | :--- |
| **TC-01** | Rollback sai Key bảo mật | Gọi `POST /migrate-data/gr/rollback` với `key = "sai_key"` | Trả về lỗi `400 Bad Request`: *"Unauthorized: Invalid or missing secret key"*. |
| **TC-02** | Rollback phiếu ứng dụng ngoài | Gọi rollback phiếu GR có `application = "scm-po-service"` | Trả về lỗi `400 Bad Request`: *"không thuộc quản lý nội tại của hệ thống kho"*. |
| **TC-03** | Rollback phiếu loại GR-PO | Gọi rollback phiếu nhập kho có `transaction = "GR-PO"` | Trả về lỗi `400 Bad Request`: *"không được phép rollback qua API kho nội tại"*. |
| **TC-04** | Rollback phiếu đã bị hủy | Gọi rollback phiếu có `canceled = true` hoặc `status = 4` | Trả về lỗi `400 Bad Request`: *"đã ở trạng thái hủy (canceled = true)"*. |
| **TC-05** | Rollback phiếu bị tham chiếu | Nhập GR phiếu A $\rightarrow$ Tham chiếu phiếu A ở `ref_code` phiếu B $\rightarrow$ Rollback A | Trả về lỗi `400 Bad Request`: *"đang bị tham chiếu bởi các chứng từ khác"*. |
| **TC-06** | Rollback phiếu đã xuất Lô | Nhập GR phiếu A (Lô L1) $\rightarrow$ Xuất GI phiếu B (Lô L1) $\rightarrow$ Gọi Rollback A | Trả về lỗi `400 Bad Request` liệt kê chi tiết phiếu GI đã xuất Lô L1. |
| **TC-07** | Rollback phiếu làm âm kho | Nhập GR phiếu A (10 cái) $\rightarrow$ Xuất GI phiếu B (8 cái) $\rightarrow$ Gọi Rollback A | Trả về lỗi `400 Bad Request` do tồn kho sau khi rollback bị âm (-8 cái). |
| **TC-08** | Rollback `keepDocument = true` | Rollback phiếu GR với `keepDocument = true` | Giữ nguyên `inv_header`, `inv_transaction`, `inv_accounting`. `inv_header.status` về 5 (Nháp). Recalculate lại kho/lô/site master. |
| **TC-09** | Rollback `keepDocument = false` | Rollback phiếu GR với `keepDocument = false` | Xóa sạch `inv_header`, `inv_transaction`, `inv_accounting`. Recalculate lại kho/lô/site master. |
| **TC-10** | Dry Run Check (`check = true`) | Gọi `/gr/rollback` với `check = true` | Trả về danh sách phiếu hợp lệ mà không thực hiện thay đổi dữ liệu trong DB. |

---

## 7. HƯỚNG DẪN ĐỌC MÃ NGUỒN DÀNH CHO DEVELOPER (CODE WALKTHROUGH)

> Luồng WAC, quy đổi đơn vị, audit, xử lý phiếu hủy và checklist chạy production
> được mô tả riêng tại [`WAC_MIGRATION.md`](./WAC_MIGRATION.md).

> Danh sách toàn bộ API migration, payload mẫu và quy trình chạy được tổng hợp tại
> [`MIGRATION_API.md`](./MIGRATION_API.md).

### 7.1. Danh Sách Lớp Trong Gói `com.xdp.inv.migrate`

1. Package `controller` gồm `GrPoMigrationController`, `GrMigrationController`,
   `GiMigrationController`, `TransferMigrationController`, `WacMigrationController`
   và `InventoryV2MigrationController`:
   - Chứa 13 REST Endpoints. Hỗ trợ chạy riêng lẻ Nhập GR (`POST /gr/recalculate-wac`), Xuất GI (`POST /gi/recalculate-cost`), hoặc Tổng hợp All-in-One (`POST /wac/recalculate-all`). Kiểm tra Secret Key và điều phối Async Executor.
2. `WacMigrationService.java`:
   - Dịch vụ độc lập hỗ trợ 3 phương thức chạy riêng biệt:
     + `recalculateGr(...)`: Quét & tính toán lại giá vốn WAC cho tất cả loại phiếu Nhập GR (kể cả chứng từ hủy `DOCUMENT-CANCEL`), reset giá về 0 khi hết tồn kho, dọn dẹp lịch sử rác. Mặc định chạy vào bảng `item_site_migrate` & `item_site_history_migrate`. Truyền `"useProd": true` để ghi vào bảng gốc.
     + `recalculateGiCost(...)`: Đồng bộ đơn giá xuất vốn WAC mới nhất cho tất cả loại phiếu Xuất GI đã duyệt (`status = 1`) và chờ duyệt (`status = 2`), cập nhật `lot_transaction.unit_cost`, nhân ra `total_amount` trên `inv_transaction`, và tổng hợp lên `inv_header.total_amount`.
     + `recalculateAll(...)`: Chạy tổng hợp tuần tự cả 2 bước Nhập GR và Xuất GI.
   - **Tự động kiểm tra bảng *_migrate**: Kiểm tra sự tồn tại của bảng trước khi thực thi. Nếu chưa tạo bảng `v2`, API trả về mã lỗi `TABLE_NOT_FOUND` kèm câu lệnh SQL khởi tạo bảng.
   - Cập nhật tồn khả dụng lũy kế, `old_data` (trạng thái trước) và `transaction_ids` (mảng ID giao dịch) cho bản ghi lịch sử `item_site_history`, bảo tồn 100% thuộc tính audit.
3. `GrMigrationService.java`:
   - Facade chung của toàn bộ GR, bao gồm GR nội bộ và GR-PO: `check`, `sync`,
     `resync`, `adjust`, `rollback`, `scanUsedLots`, `adjustInternalGr`, `rollbackInternalGr`.
   - Controller luôn gọi qua facade này; adapter nguồn chỉ là chi tiết triển khai.
   - Chứa thuật toán quét tính lại lịch sử tuần tự lũy kế và ghi JDBC batch `safeBatchUpdate`.
   - GR nội bộ không truy cập PO; adjust/rollback chỉ chạy khi chưa có movement phía sau cùng
     item/site và cặp Nợ/Có còn cân bằng với thành tiền giao dịch.
4. `GrPoMigrationService.java`:
   - Adapter chuyên biệt được `GrMigrationService` điều phối để đồng bộ GR-PO từ PO sang Kho.
   - Hỗ trợ quét/resync phiếu đã đồng bộ bằng `POST /gr-po/resync`; hướng dẫn chi tiết tại [`GR_PO_RESYNC.md`](./GR_PO_RESYNC.md).
   - `sync` chỉ tạo phiếu chưa có; phiếu đã tồn tại được bỏ qua để bảo đảm idempotent.
   - Adjust bắt buộc PO sửa trước và phải có chênh lệch thật; đối chiếu toàn bộ `ref_id`, row
     thêm/sửa/xóa, quantity, unit cost, line total và header total rồi đưa INV về nháp để duyệt lại.
   - Adjust/resync/rollback đều chặn khi có bất kỳ movement tăng/giảm phía sau cùng item/site.
   - Rollback luôn xóa `ref_usage` của lần duyệt cũ và đặt PO `gr_header.is_synced=false`, kể cả
     chế độ giữ chứng từ INV nháp; `sync` vẫn bỏ qua mã đã có `inv_header` nên không tạo trùng.
   - Chỉ ghi tồn cấp kho, dùng Redis lock tenant, định khoản Nợ/Có fail-closed theo tài khoản lá
     và không trực tiếp đẩy GL. DDL triển khai tại `db/manual/V20260829__secure_gr_po_migration.sql`.
5. `GiMigrationService.java`:
   - Xử lý các tác vụ cho phiếu xuất kho GI: `rollback`, `regenerate`, `delete`, `adjust`.
6. `TransferMigrationService.java`:
   - Rollback riêng cho `TRANSFER` V2 đã duyệt với hai chế độ giữ chứng từ để
     duyệt lại hoặc xóa sạch chứng từ.
   - Phục hồi snapshot item-site, item-warehouse, lot (kể cả lot đang inactive),
     xóa master đích do phiếu tạo và chặn fail-closed nếu có movement phía sau.
   - Dùng Redis lock phiếu/tồn chung namespace với save/approve TRANSFER và giữ
     khóa đến khi transaction kết thúc; không dùng repository lock.
7. `các request DTO theo domain`:
   - Khai báo toàn bộ DTO Request cho phân hệ Migration (bổ sung `useProd` & `targetTable`).

---

### 7.2. Hướng Dẫn Khởi Tạo Bảng V2 Thử Nghiệm Trên PostgreSQL

Để chạy thử nghiệm các API tính lại WAC mà không ảnh hưởng tới bảng sản xuất gốc, thực thi các câu lệnh DDL sau:

```sql
-- 1. Tạo bảng *_migrate không có dữ liệu (Bao gồm chỉ mục & ràng buộc)
CREATE TABLE scm_inv_service.item_site_migrate (LIKE scm_inv_service.item_site INCLUDING ALL);
CREATE TABLE scm_inv_service.item_site_history_migrate (LIKE scm_inv_service.item_site_history INCLUDING ALL);

-- 2. (Tùy chọn) Copy dữ liệu hiện tại sang bảng *_migrate để bắt đầu chạy kiểm tra
INSERT INTO scm_inv_service.item_site_migrate SELECT * FROM scm_inv_service.item_site;
INSERT INTO scm_inv_service.item_site_history_migrate SELECT * FROM scm_inv_service.item_site_history;
```

---
*Tài liệu được chuẩn hóa tự động & đồng bộ 100% với mã nguồn `scm-inv-service`.*

## Migrate dữ liệu Item/lô/HSD

Đã có API `POST /migrate-data/item-expiry/sync` trong package migrate, mặc định
`check=true`, chạy theo batch/checkpoint. Hướng dẫn đầy đủ, payload và demo nằm
trong [ITEM_EXPIRY_MIGRATION.md](./ITEM_EXPIRY_MIGRATION.md). Không chạy SQL backfill
thủ công; DDL và đổi tên bảng `_v2` → `_migrate` vẫn giữ tại Flyway SQL.

Schema HSD: `POST /migrate-data/item-expiry/schema`, mặc định chỉ check.
Có thể bổ sung schema thiếu theo allowlist; `/sync` kiểm tra schema trước dữ liệu.
Payload, khóa/rollback và demo các bảng: [ITEM_EXPIRY_MIGRATION.md](./ITEM_EXPIRY_MIGRATION.md).
