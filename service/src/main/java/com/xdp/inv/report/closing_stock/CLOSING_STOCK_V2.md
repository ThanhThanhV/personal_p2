# Báo cáo Tồn Cuối Kỳ V2

> **Endpoint:** `POST /report-v2/closing-stock`

---

## ⚠️ Tình huống tiềm ẩn cần lưu ý

### 1. SPLIT / MERGE lô — không ảnh hưởng tồn cuối

Báo cáo này chỉ tính tồn cuối kỳ (không phân tách nhập/xuất), nên SPLIT/MERGE không làm phồng số liệu. Net SL và net GT đều = 0 sau SPLIT/MERGE.

> Nếu sau này cần báo cáo nhập/xuất chi tiết hơn, mới cần lọc `action NOT IN ('SPLIT','MERGE')`.

---

### 2. TRN cùng site — không ảnh hưởng tồn cuối

Điều chuyển giữa 2 kho trong cùng site → DECREASE kho A + INCREASE kho B, net = 0.  
Key của báo cáo là `(itemId, siteId, warehouseId)` nên hai kho tách riêng — **không bị phồng**.

---

### 3. `closingAmount` trong `warehouse_monthly_summary`

Báo cáo dùng thẳng `closingAmount` từ summary cho `openingGT`. Độ chính xác phụ thuộc vào quá trình chốt tháng có populate đúng `closingAmount` không:

| Phương pháp | Khả năng `closingAmount` đúng |
|---|---|
| AVERAGE | ✅ Thường được tính `closingQty × WAC` |
| FIFO | ⚠️ Cần xác nhận |
| NO_COST | ✅ Nên = 0 |
| PERIODIC_AVERAGE | ⚠️ Chỉ tính cuối kỳ, mid-month có thể = 0 |
| LOT / LIFO / FEFO | ⚠️ Chưa xác nhận |

---

### 4. Gap GT query phụ thuộc `inv_header`

Query `findNetAmountInRange` JOIN `inv_header` để lọc `trans_date`. Nếu có giao dịch trong `lot_history` không có `inv_header_id` hợp lệ → bị bỏ qua → gap GT có thể thiếu.

---

## Request

```json
{
  "fromDate":       "2026-07-15T00:00:00+07:00",
  "toDate":         "2026-07-31T23:59:59+07:00",
  "siteIds":        [1],
  "siteCodes":      ["NM01"],
  "warehouseIds":   [10],
  "warehouseCodes": ["KHO-A"],
  "itemIds":        [100],
  "itemCodes":      ["SP001"]
}
```

**Ưu tiên filter kho:**
- Nếu có `warehouseIds` hoặc `warehouseCodes` → dùng chúng, **bỏ qua** `siteIds`/`siteCodes`
- Nếu chỉ có `siteIds`/`siteCodes`, không có warehouse → lấy **tất cả kho** thuộc các site đó
- Nếu cả site lẫn item đều không truyền → **return `[]` ngay**

---

## Ví dụ dữ liệu dùng chung

**Item SP001** — pricingMethod = `AVERAGE` (WAC)  
**Item SP002** — pricingMethod = `FIFO`  
Site: **NM01**, Kho: **KHO-A**, filter: `fromDate = 15/07/2026`, `toDate = 31/07/2026`

| Ngày | Loại | Item | SL | total_amount |
|------|------|------|----|-------------|
| 30/06 | *(chốt kỳ T6)* | SP001 | tồn=80 | closingAmount=832,000đ |
| 30/06 | *(chốt kỳ T6)* | SP002 | tồn=60 | closingAmount=540,000đ |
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
siteIds      = siteIds + lookup từ siteCodes
itemIds      = itemIds + lookup từ itemCodes
Nếu siteIds rỗng VÀ itemIds rỗng → return []

warehouseIds = warehouseIds + lookup từ warehouseCodes
Nếu warehouseIds rỗng nhưng siteIds có → lấy tất cả warehouse thuộc siteIds (status=1)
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
→ Group by (itemId, siteId, warehouseId)

summaryQtyMap:
  (SP001, NM01, KHO-A) → closingQty    = 80 cái
  (SP002, NM01, KHO-A) → closingQty    = 60 cái

summaryAmtMap:
  (SP001, NM01, KHO-A) → closingAmount = 832,000đ
  (SP002, NM01, KHO-A) → closingAmount = 540,000đ

gapStart = 2026-07-01 00:00 VN  (luôn = đầu tháng fromDate)
```

### Bước 4 — Gap [đầu tháng, fromDate): SL từ `item_warehouse_history`, GT từ `lot_history`

```
SL gap (item_warehouse_history):
  WHERE trans_date >= 2026-07-01 AND trans_date < 2026-07-15
  SP001: +20 (05/07) - 10 (10/07) = +10
  SP002: +40 (08/07)              = +40

GT gap (lot_history JOIN inv_header):
  WHERE ih.trans_date >= 2026-07-01 AND ih.trans_date < 2026-07-15
  SP001: +240,000 - 104,000 = +136,000đ
  SP002: +600,000đ

openingSL:
  SP001: 80 + 10  = 90 cái
  SP002: 60 + 40  = 100 cái

openingGT:
  SP001: 832,000 + 136,000 = 968,000đ
  SP002: 540,000 + 600,000 = 1,140,000đ
```

**Trường hợp `fromDate` = đầu tháng (01/07):**
`gapStart == fromDate` → không có gap → bỏ qua bước này.

### Bước 5 — Period SL + GT [fromDate, toDate]

```
SL period (item_warehouse_history):
  SP001: net = +50 - 30 = +20
  SP002: net = +30 - 20 = +10

GT period (lot_history JOIN inv_header):
  SP001: net = +650,000 - 338,010 = +311,990đ
  SP002: net = +540,000 - 300,000 = +240,000đ
```

### Bước 6 — Build result

```
closingSL = openingSL + periodNetSL
closingGT = openingGT + periodNetGT
avgCost   = closingGT / closingSL

SP001: closingSL=110, closingGT=968,000+311,990=1,279,990đ, avgCost=11,636đ
SP002: closingSL=110, closingGT=1,140,000+240,000=1,380,000đ, avgCost=12,545đ
```

## Tóm tắt công thức

```
openingSL  = summaryQtyMap[item,site,wh] + gapQtyMap[item,site,wh]
openingGT  = summaryAmtMap[item,site,wh] + gapAmtMap[item,site,wh]

closingSL  = openingSL + periodNetSL
closingGT  = openingGT + periodNetGT
avgCost    = closingGT / closingSL  (0 nếu closingSL = 0)
```

## Kết quả ví dụ

| Item | Site | Kho | slTonCuoi | gtTonCuoi | avgCost |
|------|------|-----|-----------|-----------|---------|
| SP001 | NM01 | KHO-A | 110 | 1,279,990 | 11,636 |
| SP002 | NM01 | KHO-A | 110 | 1,380,000 | 12,545 |

## Các bảng liên quan

| Bảng | Dùng để |
|------|---------|
| `warehouse_monthly_summary` | `closingQty` + `closingAmount` tháng liền trước |
| `item_warehouse_history` | SL gap + SL period net |
| `lot_history` | GT gap + GT period net |
| `item`, `site`, `warehouse` | Master data |

---

## Edge cases

| Tình huống | Hành vi |
|-----------|---------|
| Không có kỳ chốt nào | opening = 0, không scan toàn bộ history |
| Tháng chốt xa hơn tháng liền trước | Bỏ qua → opening = 0 |
| `fromDate` = đầu tháng | Không có gap |
| Item chưa chốt kỳ nào | Chỉ có trong periodMap |
| `closingAmount` = 0 trong summary | openingGT = gap GT only |
| `lot_history.total_amount` null | `COALESCE(0)` |
| Tồn cuối = 0 | Vẫn trả về nếu key xuất hiện trong bất kỳ map |
| closingSL = 0 | `avgCost = 0` (tránh chia 0) |
