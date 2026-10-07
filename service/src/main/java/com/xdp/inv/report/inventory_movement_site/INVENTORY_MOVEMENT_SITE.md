# Báo cáo Xuất Nhập Tồn theo Site

> **Endpoints:**
> - `POST /report-v2/inventory-movement-site` — Báo cáo xuất nhập tồn theo site
> - `POST /report-v2/inventory-movement-summary` — Tổng hợp xuất nhập tồn, gộp tất cả site, group theo item

---

## Nguồn dữ liệu SL/GT trong kỳ

Báo cáo **không dùng** `item_warehouse_history` / `lot_history` cho SL/GT trong kỳ, thay vào đó dùng:

| Loại chứng từ | Nguồn dữ liệu |
|--------------|--------------|
| Non-TRANSFER (GR, GI, SR, SI, ADJ, v.v.) | `inv_transaction` |
| TRANSFER khác site (điều chuyển 2 site khác nhau) | `lot_transaction` với `ref_type = 'source'` / `'target'` |
| TRANSFER cùng site (điều chuyển inter-warehouse) | Bỏ qua — net SL/GT = 0 theo nghiệp vụ |
| SPLIT / MERGE lô | Bỏ qua — không tạo `inv_transaction` |
| Chứng từ đã hủy | Bỏ qua — loại cả chứng từ gốc (`canceled=TRUE`) lẫn phiếu hủy (`ref_type='DOCUMENT-CANCEL'`) |

> **Giới hạn:** `inv_transaction` chỉ được tạo khi `isSourceOther=true` (luồng đồng bộ từ service ngoài qua `calculateSync`). Phiếu tạo thủ công trực tiếp trên UI INV **không có** `inv_transaction` → sẽ bị bỏ sót trong báo cáo này.

---

## ⚠️ Tình huống tiềm ẩn cần lưu ý

### 1. Phiếu INV tạo thủ công (không qua sync)

Chỉ có phiếu qua luồng `calculateSync` (isSourceOther=true) mới tạo `inv_transaction`. Phiếu nhập thủ công trên UI INV không có bản ghi `inv_transaction` → báo cáo sẽ thiếu SL/GT cho các phiếu này.

### 2. ADJ (điều chỉnh giá)

ADJ tạo phiếu `ADJ_IN` / `ADJ_OUT` và cập nhật `lot_master.unitCost` trực tiếp. Sau điều chỉnh, các phiếu GI tiếp theo sẽ dùng giá đã điều chỉnh (không phải giá gốc GR). `inv_transaction` ghi nhận đúng số lượng/giá trị tại thời điểm tạo phiếu ADJ.

### 3. `closingAmount` trong `warehouse_monthly_summary`

Báo cáo dùng thẳng `closingAmount` từ summary cho `openingGT`. Độ chính xác phụ thuộc vào quá trình chốt tháng:

| Phương pháp | Khả năng `closingAmount` đúng |
|---|---|
| AVERAGE | ✅ Thường được tính `closingQty × WAC` |
| FIFO | ⚠️ Cần xác nhận |
| NO_COST | ✅ Nên = 0 |
| PERIODIC_AVERAGE | ⚠️ Chỉ tính cuối kỳ, mid-month có thể = 0 |
| LOT / LIFO / FEFO | ⚠️ Chưa xác nhận |

---

## Request

```json
{
  "fromDate": "2026-07-15T00:00:00+07:00",
  "toDate":   "2026-07-31T23:59:59+07:00",
  "siteCodes":  ["NM01", "NM02"],
  "itemCodes":  ["SP001", "SP002"]
}
```

**Quy tắc filter:**
- `siteCodes` và `itemCodes` đều rỗng → **return `[]` ngay**
- Chỉ cần 1 trong 2 có giá trị → tiến hành query
- Không có filter kho — báo cáo gom tất cả kho trong site lại

---

## Ví dụ dữ liệu dùng chung

**Item SP001** — pricingMethod = `AVERAGE` (WAC)  
**Item SP002** — pricingMethod = `FIFO`  
Site: **NM01**, filter: `fromDate = 15/07/2026`, `toDate = 31/07/2026`

### Lịch sử giao dịch SP001 (AVERAGE)

| Ngày | Loại | SL | Đơn giá | WAC sau GD |
|------|------|----|---------|-----------|
| 30/06 | *(chốt kỳ T6)* | — | — | tồn = 80 cái, closingAmount = 832,000đ |
| 05/07 | Nhập (GR) | 20 | 12,000đ | WAC = 10,400đ |
| 10/07 | Xuất (GI) | 10 | WAC=10,400đ | — |
| 20/07 | Nhập (GR) | 50 | 13,000đ | WAC = 11,267đ |
| 25/07 | Xuất (GI) | 30 | WAC=11,267đ | — |

### Lịch sử giao dịch SP002 (FIFO)

| Ngày | Loại | Lô | SL | Đơn giá | total_amount |
|------|------|----|----|---------|-------------|
| 30/06 | *(chốt kỳ T6)* | — | — | — | tồn = 60 cái, closingAmount = 540,000đ |
| 08/07 | Nhập (GR) | LôC | 40 | 15,000đ | 600,000đ |
| 22/07 | Xuất (GI) | LôC | 20 | 15,000đ | 300,000đ |
| 28/07 | Nhập (GR) | LôD | 30 | 18,000đ | 540,000đ |

---

## Luồng tính toán

### Bước 1 — Resolve filter

```
siteCodes = ["NM01"] → siteIds = [1]
itemCodes = ["SP001","SP002"] → itemIds = [101, 102]
Cả 2 đều có → tiếp tục
```

### Bước 2 — Tìm đúng tháng liền trước fromDate

```
fromLocalDate       = 2026-07-15
firstDayOfFromMonth = 2026-07-01
previousMonth       = 2026-06-01

lastClosedMonth = findLatestClosedMonthBefore(companyId, 2026-07-01)
               = 2026-06

Kiểm tra: lastClosedMonth == previousMonth? ✅ → dùng
          Nếu trả về 2026-03 (T4,T5,T6 chưa chốt) → null → opening = 0
```

### Bước 3 — Opening SL + GT từ `closingQty` / `closingAmount`

```
Query warehouse_monthly_summary WHERE month = 2026-06
→ Group by (itemId, siteId)

summaryQtyMap:
  (SP001, NM01) → closingQty    = 80 cái
  (SP002, NM01) → closingQty    = 60 cái

summaryAmtMap:
  (SP001, NM01) → closingAmount = 832,000đ
  (SP002, NM01) → closingAmount = 540,000đ

gapStart = 2026-07-01 00:00 VN  (luôn = đầu tháng fromDate)
```

### Bước 4 — Gap [đầu tháng, fromDate): SL + GT từ `inv_transaction`

```
Nguồn: inv_transaction JOIN inv_header
Điều kiện:
  - ih.trans_date IN [2026-07-01, 2026-07-15)
  - ih.transaction NOT IN (TRANSFER_TYPES)     ← loại TRANSFER
  - ih.canceled IS NULL OR canceled = FALSE    ← loại chứng từ gốc bị hủy
  - ih.ref_type IS NULL OR ref_type != 'DOCUMENT-CANCEL'  ← loại phiếu hủy

SP001 gap:
  nhập GR (05/07): qty=20, amount=240,000đ
  xuất GI (10/07): qty=10, amount=104,000đ
  net: qty=+10, amount=+136,000đ

SP002 gap:
  nhập GR (08/07): qty=40, amount=600,000đ
  net: qty=+40, amount=+600,000đ

Gap TRANSFER khác site (lot_transaction, ref_type SOURCE/TARGET):
  (nếu có TRANSFER khác site trong [01/07, 15/07))

openingSL:
  SP001: 80 + 10  = 90 cái
  SP002: 60 + 40  = 100 cái

openingGT:
  SP001: 832,000 + 136,000 = 968,000đ
  SP002: 540,000 + 600,000 = 1,140,000đ
```

### Bước 5 + 6 — Period [fromDate, toDate): SL + GT từ `inv_transaction`

```
Nguồn: inv_transaction JOIN inv_header
Điều kiện:
  - ih.trans_date IN [2026-07-15, 2026-07-31)
  - ih.transaction NOT IN (TRANSFER_TYPES)
  - ih.canceled IS NULL OR canceled = FALSE
  - ih.ref_type IS NULL OR ref_type != 'DOCUMENT-CANCEL'

Phân loại:
  - transaction IN (INBOUND_TYPES)  → cộng vào inboundSL, inboundGT
  - transaction IN (OUTBOUND_TYPES) → cộng vào outboundSL, outboundGT

SP001:
  inboundSL=50 (20/07, GR), inboundGT=650,000đ
  outboundSL=30 (25/07, GI), outboundGT=338,010đ

SP002:
  inboundSL=30 (28/07, GR), inboundGT=540,000đ
  outboundSL=20 (22/07, GI), outboundGT=300,000đ

Period TRANSFER khác site (lot_transaction, ref_type SOURCE/TARGET):
  Bước 1: findTransferDiffSiteHeaderIds → lấy inv_header_id có COUNT(DISTINCT site_id) > 1
  Bước 2: findTransferDiffSiteInboundOutbound → ref_type='target' → inbound, 'source' → outbound
  GT TRANSFER = lot_transaction.unit_cost × lot_transaction.quantity
```

### Bước 7 — Build result

```
closingSL = openingSL + inboundSL - outboundSL
closingGT = openingGT + inboundGT - outboundGT

SP001: closingSL=110, closingGT=968,000+650,000-338,010=1,279,990đ
SP002: closingSL=110, closingGT=1,140,000+540,000-300,000=1,380,000đ
```

## Tóm tắt công thức

```
openingSL  = summaryQtyMap[item,site] + gapQtyMap[item,site]
openingGT  = summaryAmtMap[item,site] + gapAmtMap[item,site]

slNhapTk   = SUM inv_transaction.quantity  (INBOUND_TYPES) + TRANSFER target qty
gtNhapTk   = SUM inv_transaction.total_amount (INBOUND_TYPES) + TRANSFER target (unit_cost×qty)
slXuatTk   = SUM inv_transaction.quantity  (OUTBOUND_TYPES) + TRANSFER source qty
gtXuatTk   = SUM inv_transaction.total_amount (OUTBOUND_TYPES) + TRANSFER source (unit_cost×qty)

closingSL  = openingSL + slNhapTk - slXuatTk
closingGT  = openingGT + gtNhapTk - gtXuatTk
```

## Kết quả ví dụ

| Item | Site | slTonDau | gtTonDau | slNhapTk | gtNhapTk | slXuatTk | gtXuatTk | slTonCuoi | gtTonCuoi |
|------|------|----------|----------|----------|----------|----------|----------|-----------|-----------|
| SP001 | NM01 | 90 | 968,000 | 50 | 650,000 | 30 | 338,010 | 110 | 1,279,990 |
| SP002 | NM01 | 100 | 1,140,000 | 30 | 540,000 | 20 | 300,000 | 110 | 1,380,000 |

## Các bảng liên quan

| Bảng | Dùng để |
|------|---------|
| `warehouse_monthly_summary` | `closingQty` + `closingAmount` tháng liền trước |
| `inv_transaction` | SL + GT gap/period cho non-TRANSFER |
| `inv_header` | Filter trans_date, transaction type, canceled, ref_type |
| `lot_transaction` | SL + GT cho TRANSFER khác site (ref_type SOURCE/TARGET) |
| `item`, `site` | Master data |

---

## Edge cases

| Tình huống | Hành vi |
|-----------|---------|
| Không có kỳ chốt nào | opening = 0, không scan toàn bộ history |
| Tháng chốt xa hơn tháng liền trước | Bỏ qua → opening = 0 |
| `fromDate` = đầu tháng | Không có gap |
| Item chưa chốt kỳ nào | Chỉ có trong periodMap |
| SPLIT/MERGE trong kỳ | Bỏ qua — không tạo `inv_transaction` |
| TRANSFER cùng site | Bỏ qua — net = 0 theo nghiệp vụ |
| TRANSFER khác site | Dùng `lot_transaction` SOURCE/TARGET |
| Chứng từ hủy | Loại cả 2: gốc (`canceled=TRUE`) + phiếu hủy (`ref_type='DOCUMENT-CANCEL'`) |
| Phiếu INV tạo thủ công | Không có `inv_transaction` → bị bỏ sót |
| `inv_transaction.total_amount` null | `COALESCE(0)` |
| `closingAmount` = 0 trong summary | openingGT = gap GT only |
