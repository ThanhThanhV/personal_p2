# Báo cáo Tồn Cuối Kỳ V2

> **Endpoint chính:** `POST /report-v2/closing-stock`
> **Endpoint test (logic cũ):** `POST /report-v2/closing-stock-test`

---

## So sánh 2 endpoint

| | `/closing-stock` (mới) | `/closing-stock-test` (cũ) |
|---|---|---|
| **SL nguồn** | `inv_transaction` + `lot_transaction` (TRANSFER khác site) | `item_warehouse_history` |
| **Granularity key** | `(itemId, siteId)` — không có warehouse | `(itemId, siteId, warehouseId)` |
| **avgCost** | `pricing_period_balance` level=`SITE` | `closingGT / closingSL` |
| **gtTonCuoi** | `closingSL × avgCost` | `closingGT` cộng dồn từ history |
| **Filter warehouse** | Bỏ qua — inv_transaction không có warehouse | Hỗ trợ warehouseIds/warehouseCodes |
| **Phiếu thủ công INV** | ❌ Không xuất hiện | ✅ Có (qua item_warehouse_history) |

---

## Nguồn dữ liệu (`/closing-stock` — logic mới)

| Phần | Nguồn |
|------|-------|
| Opening SL | `warehouse_monthly_summary` — tháng chốt liền trước, sum theo `(itemId, siteId)` |
| Gap SL [đầu tháng, fromDate) | `inv_transaction` net qty + `lot_transaction` TRANSFER khác site net qty |
| Period SL [fromDate, toDate) | `inv_transaction` net qty + `lot_transaction` TRANSFER khác site net qty |
| avgCost | `pricing_period_balance` — level=`SITE`, tháng của `toDate` |
| gtTonCuoi | `closingSL × avgCost` |

> **Giới hạn:** `inv_transaction` chỉ có cho phiếu qua luồng `calculateSync` (isSourceOther=true). Phiếu tạo thủ công trực tiếp trên UI INV sẽ không xuất hiện.

---

## ⚠️ Điểm cần lưu ý

### 1. Phiếu thủ công INV không xuất hiện

`inv_transaction` chỉ sinh ra qua `calculateSync`. Phiếu GR/GI tạo thẳng trên INV UI sẽ không có `inv_transaction` → **không tính vào SL**. Dùng `/closing-stock-test` nếu cần bao gồm cả phiếu thủ công.

### 2. Chứng từ hủy — đã lọc đúng

- `canceled=TRUE` → bỏ phiếu gốc
- `ref_type='DOCUMENT-CANCEL'` → bỏ phiếu hủy

Cả hai đều bị loại, tránh trừ double.

### 3. TRANSFER cùng site — bỏ qua hoàn toàn

Điều chuyển trong cùng site không tạo `inv_transaction` net khác 0 → không ảnh hưởng tồn. TRANSFER khác site xử lý qua `lot_transaction` SOURCE/TARGET.

### 4. SPLIT / MERGE — bỏ qua hoàn toàn

Không tạo `inv_transaction` → tự nhiên bị loại.

### 5. `avgCost` = 0 nếu chưa chạy tính giá

Nếu chưa chạy `PeriodicPricingService.calculate()` cho tháng `toDate` → `pricing_period_balance` không có bản ghi → `avgCost = 0` → `gtTonCuoi = 0`. SL vẫn đúng.

### 6. Opening SL sum theo site — bỏ qua warehouse

`warehouse_monthly_summary` query với `warehouseIdsEmpty=true`, group by `(itemId, siteId)` — tổng hợp closingQty của tất cả kho trong site. Filter warehouse trong request bị bỏ qua ở endpoint này.

### 7. `fromDate` = đầu tháng — không có gap

`gapStart = firstDayOfFromMonth`. Nếu `fromDate` đúng ngày 1 thì không có dữ liệu gap (query range rỗng).

---

## Request

```json
{
  "fromDate":  "2026-07-15T00:00:00+07:00",
  "toDate":    "2026-07-31T23:59:59+07:00",
  "siteIds":   [1],
  "siteCodes": ["NM01"],
  "itemIds":   [100],
  "itemCodes": ["SP001"]
}
```

**Quy tắc filter:**
- `siteCodes`/`siteIds` và `itemCodes`/`itemIds` đều optional
- Nếu cả site lẫn item đều không truyền → **return `[]` ngay**
- `warehouseIds`/`warehouseCodes` → **bị bỏ qua** (endpoint này không có granularity warehouse)

---

## Ví dụ dữ liệu

**Item SP001** | Site: **NM01** | `fromDate = 15/07/2026`, `toDate = 31/07/2026`

| Ngày | Loại | Item | SL | total_amount |
|------|------|------|----|-------------|
| 30/06 | *(chốt T6)* | SP001 | tồn=80 | closingQty=80 |
| 30/06 | *(chốt T6)* | SP002 | tồn=60 | closingQty=60 |
| 05/07 | GR | SP001 | +20 | 240,000đ |
| 08/07 | GR | SP002 | +40 | 600,000đ |
| 10/07 | GI | SP001 | -10 | 104,000đ |
| 20/07 | GR | SP001 | +50 | 650,000đ |
| 22/07 | GI | SP002 | -20 | 300,000đ |
| 25/07 | GI | SP001 | -30 | 338,010đ |
| 28/07 | GR | SP002 | +30 | 540,000đ |

---

## Luồng tính toán

### Bước 1 — Resolve filter

```
siteIds  = siteIds + lookup từ siteCodes  (rỗng → siteIdsEmpty=true)
itemIds  = itemIds + lookup từ itemCodes  (rỗng → itemIdsEmpty=true)
Nếu cả hai đều rỗng → return []
```

### Bước 2 — Tìm tháng chốt liền trước fromDate

```
fromLocalDate       = 2026-07-15
firstDayOfFromMonth = 2026-07-01
previousMonth       = 2026-06-01

lastClosedMonth = findLatestClosedMonthBefore(companyId, 2026-07-01)
               = 2026-06

Kiểm tra: lastClosedMonth == previousMonth? ✅ → dùng
          Nếu trả về 2026-03 (T4/T5/T6 chưa chốt) → null → openingSL = 0

gapStart = 2026-07-01 00:00 VN
```

### Bước 3 — Opening SL từ `warehouse_monthly_summary`

```
Query WHERE month = 2026-06, warehouseIdsEmpty=true
Filter siteId trong Java nếu siteIds không rỗng
Sum closingQty theo (itemId, siteId)

summaryQtyMap:
  (SP001, NM01) → 80
  (SP002, NM01) → 60
```

### Bước 4 — Gap + Period SL (1 query mỗi nguồn)

**`inv_transaction` — `findGapAndPeriodBySiteInRange`:**
```
Params: gapStart=07-01, fromDate=07-15, toDate=07-31
→ [item_id(0), site_id(1), gap_net_qty(2), gap_net_amt(3),
   period_in_qty(4), period_in_amt(5), period_out_qty(6), period_out_amt(7)]

SP001: gap_net=+10, period_net=+50-30=+20
SP002: gap_net=+40, period_net=+30-20=+10
```

**`lot_transaction` TRANSFER khác site — `findTransferDiffSiteGapAndPeriod`:**
```
→ [item_id(0), site_id(1), gap_in(2), gap_in_amt(3), gap_out(4), gap_out_amt(5),
   period_in(6), period_in_amt(7), period_out(8), period_out_amt(9)]

gap_net_TRANSFER    = col[2] - col[4]
period_net_TRANSFER = col[6] - col[8]
(Cộng thêm nếu có TRANSFER điều chuyển giữa các site)
```

### Bước 5 — Tổng hợp SL

```
openingSL = summaryQtyMap + gapQtyMap
closingSL = openingSL + periodQtyMap

SP001: (80 + 10) + 20 = 110
SP002: (60 + 40) + 10 = 110
```

### Bước 6 — avgCost từ `pricing_period_balance`

```
toPeriod = "2026-07"  (từ toDate)
Query WHERE period='2026-07' AND companyId=? AND level='SITE'

avgCostMap: (itemId → siteId → averageCost)
  SP001, NM01 → 11,636đ
  SP002, NM01 → 12,545đ
```

### Bước 7 — Build result

```
gtTonCuoi = closingSL × avgCost

SP001: 110 × 11,636 = 1,279,960đ
SP002: 110 × 12,545 = 1,379,950đ
```

---

## Tóm tắt công thức

```
openingSL  = summaryQtyMap[item,site] + gapQtyMap[item,site]
closingSL  = openingSL + periodNetQty[item,site]

avgCost    = pricing_period_balance[item,site, period=yyyy-MM(toDate), level='SITE'].averageCost
gtTonCuoi  = closingSL × avgCost
```

---

## Kết quả ví dụ

| Item | Site | slTonCuoi | avgCost | gtTonCuoi |
|------|------|-----------|---------|-----------|
| SP001 | NM01 | 110 | 11,636 | 1,279,960 |
| SP002 | NM01 | 110 | 12,545 | 1,379,950 |

---

## Các bảng liên quan

| Bảng | Dùng để |
|------|---------|
| `warehouse_monthly_summary` | `closingQty` tháng liền trước, sum theo site |
| `inv_transaction` | Gap + period net SL (non-TRANSFER, non-canceled) |
| `inv_header` | Filter trans_date, transaction type, canceled, ref_type |
| `lot_transaction` | Gap + period net SL cho TRANSFER khác site |
| `pricing_period_balance` | `averageCost` theo (item, site, tháng, level=SITE) |
| `item`, `site` | Master data |

---

## Edge cases

| Tình huống | Hành vi |
|-----------|---------|
| Không có kỳ chốt nào | openingSL = 0 |
| Tháng chốt xa hơn tháng liền trước | Bỏ qua → openingSL = 0 |
| `fromDate` = đầu tháng | Không có gap |
| Phiếu thủ công INV | Không xuất hiện — không có `inv_transaction` |
| SPLIT / MERGE | Bỏ qua — không tạo `inv_transaction` |
| TRANSFER cùng site | Bỏ qua — net = 0 |
| TRANSFER khác site | Dùng `lot_transaction` SOURCE/TARGET |
| Chứng từ hủy | Loại cả phiếu gốc (`canceled=TRUE`) và phiếu hủy (`ref_type='DOCUMENT-CANCEL'`) |
| Chưa chạy tính giá tháng toDate | `avgCost = 0` → `gtTonCuoi = 0`, SL vẫn đúng |
| `closingSL = 0` | `gtTonCuoi = 0` |
| `siteCodes` rỗng | `siteIdsEmpty=true` → lấy tất cả site |
| Cả site lẫn item đều không truyền | return `[]` ngay |
| `warehouseIds`/`warehouseCodes` trong request | Bị bỏ qua — endpoint không hỗ trợ granularity warehouse |
