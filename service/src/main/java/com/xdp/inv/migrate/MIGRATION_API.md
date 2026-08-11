# Migration API Guide

Tài liệu sử dụng các API trong `MigrateDataController`.

## Quy ước chung

- Base path: `/migrate-data`
- Method: tất cả API hiện tại dùng `POST`.
- Header bắt buộc theo tenant:

```http
Content-Type: application/json
cid: <company_id>
uid: <user_id>
```

- Các API thay đổi dữ liệu yêu cầu `key`. Có thể truyền trong JSON hoặc query string `?key=vip.hieuboy`.
- Không chạy đồng thời các API sync, resync, rollback hoặc WAC trên cùng company.
- Luôn chạy chế độ kiểm tra trước nếu API hỗ trợ `check`.

---

## 1. GR-PO migration

### 1.1 Kiểm tra dữ liệu trước khi sync

```http
POST /migrate-data/gr-po/check
```

Kiểm tra phiếu GR bên Mua hàng trước khi chuyển sang Kho. API không ghi dữ liệu.

Kiểm tra một số phiếu:

```json
{
  "codes": [
    "GR_20260714_00002",
    "GR_20260721_00072"
  ],
  "showUsed": true,
  "ignoreCodes": []
}
```

Kiểm tra toàn bộ phiếu chưa sync:

```json
{
  "showUsed": false,
  "ignoreCodes": ["GR_IGNORE_01"]
}
```

`showUsed=true` trả thêm thông tin lot/giao dịch đang sử dụng đối với phiếu đã tồn tại trong Kho.

### 1.2 Sync GR-PO lần đầu

```http
POST /migrate-data/gr-po/sync
```

Chuyển các phiếu chưa sync từ Mua hàng sang Kho.

Sync một số phiếu:

```json
{
  "key": "vip.hieuboy",
  "codes": [
    "GR_20260714_00002",
    "GR_20260721_00072"
  ],
  "ignoreCodes": [],
  "async": false
}
```

Sync toàn bộ phiếu chưa sync:

```json
{
  "key": "vip.hieuboy",
  "ignoreCodes": [],
  "async": false
}
```

Chạy nền:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "async": true
}
```

API tạo/cập nhật `inv_header`, `inv_transaction`, kế toán, lot, warehouse, item/site, history, `ref_usage` và đồng bộ `PoReceivingBalance` sau commit.

Quy tắc giá:

```text
final_unit_cost nếu có, ngược lại unit_cost
unit cost × quantity = gr_transaction.total_amount
```

`total_amount_after_tax` không được sử dụng.

### 1.3 Kiểm tra và resync GR-PO đã chuyển sang Kho

```http
POST /migrate-data/gr-po/resync
```

Đối chiếu bằng:

```text
inv_transaction.ref_id = gr_transaction.id
inv_transaction.ref_header_code = gr_header.code
```

Dry-run một số phiếu:

```json
{
  "key": "vip.hieuboy",
  "check": true,
  "codes": [
    "GR_20260714_00002",
    "GR_20260721_00072"
  ]
}
```

Dry-run toàn bộ phiếu đã sync:

```json
{
  "key": "vip.hieuboy",
  "check": true
}
```

Ghi resync:

```json
{
  "key": "vip.hieuboy",
  "check": false,
  "codes": ["GR_20260714_00002"]
}
```

API kiểm tra quantity, giá, tổng dòng, tổng đầu phiếu và mô phỏng toàn bộ lịch sử lot. Nếu lượng mới làm âm tồn tại bất kỳ thời điểm nào, resync bị chặn. Khi ghi thật, hệ thống replay `lot_history`, `item_warehouse_history`, `item_site_history` và cập nhật toàn bộ master tương ứng.

Không tự động xử lý các thay đổi cấu trúc:

- Thêm hoặc xóa `gr_transaction` sau khi đã sync.
- Đổi item, site hoặc warehouse.

Chi tiết: [`GR_PO_RESYNC.md`](./GR_PO_RESYNC.md).

### 1.4 Rollback GR-PO migration

```http
POST /migrate-data/gr-po/rollback
```

Kiểm tra khả năng rollback:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "check": true
}
```

Rollback thật:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "check": false
}
```

Rollback bị chặn nếu lot của phiếu đã được chứng từ khác sử dụng. Với phiếu đã có diễn biến phía sau, ưu tiên `/gr-po/resync` thay vì xóa và sync lại.

---

## 2. GR inventory maintenance

### 2.1 Quét chứng từ đang sử dụng lot

```http
POST /migrate-data/gr/scan-used-lots
```

Theo lot:

```json
{
  "lotCode": "LOT-TPS10045-03032026-00001"
}
```

Theo item hoặc phiếu nguồn:

```json
{
  "itemCode": "TPS10045",
  "headerCode": "GR_20260714_00002"
}
```

API chỉ đọc và trả các phiếu GI/TRN/ADJ đang tham chiếu lot.

### 2.2 Điều chỉnh phiếu GR

```http
POST /migrate-data/gr/adjust
```

Điều chỉnh quantity/giá:

```json
{
  "key": "vip.hieuboy",
  "code": "GR_20260714_00002",
  "items": [
    {
      "transactionId": 666451480816909,
      "newQuantity": 12.5,
      "newUnitCost": 9500000,
      "delete": false
    }
  ]
}
```

Xóa dòng:

```json
{
  "key": "vip.hieuboy",
  "code": "GR_20260714_00002",
  "items": [
    {
      "transactionId": 666451480816909,
      "delete": true
    }
  ]
}
```

Có thể xác định dòng bằng `itemId + warehouseId` khi không có `transactionId`. API này có thể tác động ngược dữ liệu GR bên PO; với nhu cầu PO là nguồn chuẩn, nên sử dụng `/gr-po/resync`.

### 2.3 Rollback phiếu GR trong Kho

```http
POST /migrate-data/gr/rollback
```

Kiểm tra:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "keepHeader": true,
  "check": true
}
```

Rollback và giữ đầu phiếu ở trạng thái nháp:

```json
{
  "key": "vip.hieuboy",
  "codes": ["GR_20260714_00002"],
  "keepHeader": true,
  "check": false
}
```

Đặt `keepHeader=false` để xóa dữ liệu phiếu nếu nghiệp vụ cho phép.

---

## 3. WAC migration

DTO chung cho nhóm WAC:

```json
{
  "key": "vip.hieuboy",
  "siteIds": [656148975712000],
  "itemIds": [661607243031041],
  "targets": [
    {
      "itemId": 661607243031041,
      "siteId": 656148975712000
    }
  ],
  "check": true,
  "useProd": false,
  "targetTable": "v2",
  "rebuildFromHeader": false,
  "differenceTolerance": 0.000001,
  "maxDifferenceDetails": 100
}
```

Nếu có `targets`, hệ thống ưu tiên các cặp item/site chính xác và bỏ qua `itemIds/siteIds`.

### 3.1 Tính giá nhập trung bình GR

```http
POST /migrate-data/gr/calculate-avg-cost
```

```json
{
  "key": "vip.hieuboy",
  "siteIds": [656148975712000],
  "itemIds": [661607243031041]
}
```

API tính toán dữ liệu GR/hủy GR và không ghi đè DB.

### 3.2 Tính lại WAC history

```http
POST /migrate-data/wac/recalculate-history
```

Alias cũ:

```http
POST /migrate-data/gr/recalculate-wac
```

Rebuild toàn bộ V2:

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "targetTable": "v2",
  "check": false,
  "rebuildFromHeader": true
}
```

Dry-run production:

```json
{
  "key": "vip.hieuboy",
  "useProd": true,
  "check": true,
  "rebuildFromHeader": false
}
```

API chỉ ghi `item_site` và `item_site_history` của bảng mục tiêu; không cập nhật giá giao dịch GI.

### 3.3 Kiểm tra chênh lệch WAC

```http
POST /migrate-data/wac/check-differences
```

Kiểm tra toàn bộ production:

```json
{
  "key": "vip.hieuboy",
  "useProd": true,
  "differenceTolerance": 0.000001,
  "maxDifferenceDetails": 100
}
```

Kiểm tra toàn bộ V2:

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "targetTable": "v2",
  "differenceTolerance": 0.000001,
  "maxDifferenceDetails": 100
}
```

API luôn read-only và tự ép `check=true`.

### 3.4 Đồng bộ giá xuất GI

```http
POST /migrate-data/gi/recalculate-cost
```

Dry-run từ V2:

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "targetTable": "v2",
  "check": true
}
```

Ghi theo bảng production:

```json
{
  "key": "vip.hieuboy",
  "useProd": true,
  "check": false
}
```

API cập nhật giá xuất trên `lot_transaction`, `inv_transaction`, `inv_accounting` và tổng `inv_header` GI.

### 3.5 Chạy WAC tất cả các bước

```http
POST /migrate-data/wac/recalculate-all
```

```json
{
  "key": "vip.hieuboy",
  "useProd": false,
  "targetTable": "v2",
  "check": true
}
```

Chạy tuần tự tính history WAC và đồng bộ giá xuất GI. Nên chạy từng bước riêng và kiểm tra kết quả trước khi chạy production với `check=false`.

---

## 4. GI maintenance

### 4.1 Rollback history GI

```http
POST /migrate-data/gi/rollback
```

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001"
}
```

Xóa history kho của phiếu GI và hoàn lại tồn, nhưng giữ đầu phiếu/giao dịch gốc theo nghiệp vụ của service.

### 4.2 Sinh lại dữ liệu GI nháp

```http
POST /migrate-data/gi/regenerate
```

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001"
}
```

Dùng cho phiếu nháp `status=5`; sinh lại phân bổ lot và bút toán kế toán.

### 4.3 Xóa phiếu GI

```http
POST /migrate-data/gi/delete
```

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001"
}
```

Chỉ cho phép các trạng thái `2, 3, 4, 5`; không xóa phiếu đã duyệt `status=1`. Nếu phiếu đang chờ duyệt, hệ thống hoàn lại allocated.

### 4.4 Điều chỉnh GI

```http
POST /migrate-data/gi/adjust
```

Điều chỉnh quantity/giá/lot:

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001",
  "items": [
    {
      "transactionId": 670041256064016,
      "newQuantity": 5,
      "newUnitCost": 125000,
      "newLotId": 661607525347882,
      "delete": false
    }
  ]
}
```

Xóa một dòng:

```json
{
  "key": "vip.hieuboy",
  "code": "GI_20260714_00001",
  "items": [
    {
      "transactionId": 670041256064016,
      "delete": true
    }
  ]
}
```

Nếu phiếu đã duyệt, API cập nhật và replay lot, warehouse, item/site histories. Nếu phiếu chờ duyệt, API điều chỉnh allocated.

---

## 5. Quy trình khuyến nghị

### GR-PO lần đầu

```text
/gr-po/check → /gr-po/sync → /gr-po/check
```

### GR-PO đã sửa dữ liệu nguồn

```text
/gr-po/resync check=true
→ xử lý structuralErrors nếu có
→ /gr-po/resync check=false
→ /gr-po/resync check=true
→ /wac/check-differences nếu cần đối soát toàn cục
```

### Thử nghiệm WAC V2

```text
/wac/recalculate-history (useProd=false, rebuildFromHeader=true)
→ /wac/check-differences (useProd=false)
```

### Production WAC

```text
backup/đối soát
→ /wac/check-differences (useProd=true)
→ /wac/recalculate-history (useProd=true, check=true)
→ duyệt kết quả
→ chạy check=false trong khung bảo trì
→ /wac/check-differences lần cuối
```

