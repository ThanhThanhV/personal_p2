# Báo cáo Tồn Cuối Kỳ V2 — `POST /report-v2/closing-stock-v2`

## Mục đích

Trả về tồn cuối kỳ (số lượng + giá trị) theo khoảng ngày bất kỳ (`fromDate` / `toDate`).  
Khác với `/inventory-closing-stock` (filter theo tháng), báo cáo này cho phép filter ngày bất kỳ trong tháng.

---

## Request

```json
{
  "fromDate": "2026-07-15T00:00:00+07:00",
  "toDate":   "2026-07-31T23:59:59+07:00",
  "siteIds":       [1],
  "siteCodes":     ["NM01"],
  "warehouseIds":  [10],
  "warehouseCodes":["KHO-A"],
  "itemIds":       [100],
  "itemCodes":     ["SP001"]
}
```

**Ưu tiên filter kho:**
- Nếu có `warehouseIds` hoặc `warehouseCodes` → dùng chúng, **bỏ qua** `siteIds`/`siteCodes`
- Nếu chỉ có `siteIds`/`siteCodes`, không có warehouse → lấy **tất cả kho** thuộc các site đó
- Nếu cả site lẫn item đều không truyền → **return `[]` ngay** (tránh query toàn bộ)

---

## Luồng tính toán

### Bước 1 — Resolve filter

```
siteIds  = siteIds + lookup từ siteCodes
itemIds  = itemIds + lookup từ itemCodes

Nếu siteIds rỗng VÀ itemIds rỗng → return []

warehouseIds = warehouseIds + lookup từ warehouseCodes
Nếu warehouseIds rỗng nhưng siteIds có → lấy tất cả warehouse thuộc siteIds (status=1)
```

---

### Bước 2 — Tìm kỳ chốt gần nhất trước `fromDate`

```
fromLocalDate       = fromDate chuyển sang giờ VN (Asia/Ho_Chi_Minh)
firstDayOfFromMonth = ngày 1 của tháng chứa fromDate

lastClosedMonth = MAX(monthDate) trong WarehouseMonthlySummary
                  WHERE closed = true AND monthDate < firstDayOfFromMonth
```

**Tại sao cần bước này?**  
`WarehouseMonthlySummary` lưu tồn chốt theo tháng (đã được xác nhận, không thay đổi).  
Thay vì scan toàn bộ `item_warehouse_history` từ đầu lịch sử, ta dùng tồn chốt tháng gần nhất làm điểm xuất phát — nhanh hơn rất nhiều.

**Ví dụ:** `fromDate = 15/07/2026`
- `firstDayOfFromMonth = 01/07/2026`
- `lastClosedMonth = 2026-06` (tháng 6 đã chốt)

---

### Bước 3 — Lấy tồn chốt từ `WarehouseMonthlySummary`

```
Nếu lastClosedMonth != null:
    summaryMap = closingQty tháng 06 theo (item, site, warehouse)
    gapStart   = 01/07/2026 00:00 VN

Nếu không có kỳ chốt nào:
    summaryMap = {} (rỗng)
    gapStart   = Instant.EPOCH (từ đầu lịch sử)
```

**Ví dụ:**

| item | site | warehouse | closingQty tháng 6 |
|------|------|-----------|-------------------|
| SP001 | NM01 | KHO-A | 80 |

`summaryMap = { (SP001, NM01, KHO-A) → 80 }`  
`gapStart   = 2026-07-01T00:00:00+07:00`

---

### Bước 4 — Gap: lịch sử từ `gapStart` đến `fromDate` (exclusive)

```
gapMap = SUM(quantity) từ item_warehouse_history
         trong khoảng [gapStart, fromDate)
         INCREASE → +qty, DECREASE → -qty
```

**Tại sao cần gap?**  
Kỳ chốt cuối là 30/06, nhưng `fromDate = 15/07`. Từ 01/07 đến 14/07 có thể có giao dịch làm thay đổi tồn — phải cộng thêm để có tồn đầu kỳ chính xác tại ngày 15/07.

**Ví dụ:** Từ 01/07 đến 14/07, SP001/KHO-A nhập thêm 20:

| item | site | warehouse | net_qty gap |
|------|------|-----------|------------|
| SP001 | NM01 | KHO-A | +20 |

`gapMap = { (SP001, NM01, KHO-A) → 20 }`

```
opening = summaryMap + gapMap = 80 + 20 = 100  ← tồn đầu kỳ tại 15/07
```

**Trường hợp `fromDate` = đầu tháng (01/07):**  
`gapStart = firstDayOfFromMonth = 01/07` → `gapStart == fromDate` → không có gap → bỏ qua bước này.

---

### Bước 5 — Period: lịch sử trong kỳ báo cáo

```
periodMap = SUM(quantity) từ item_warehouse_history
            trong khoảng [fromDate, toDate]
            INCREASE → +qty, DECREASE → -qty
```

**Ví dụ:** Từ 15/07 đến 31/07, SP001/KHO-A xuất 30:

`periodMap = { (SP001, NM01, KHO-A) → -30 }`

```
closing = opening + periodMap = 100 + (-30) = 70  ← tồn cuối kỳ
```

---

### Bước 6 — Tính giá trị tồn theo phương pháp tính giá

Sau khi có `slTonCuoi`, tính `gtTonCuoi` khác nhau theo `pricingMethod` của item:

#### AVERAGE (WAC)

```
avgCost   = WAC tại toDate  ← từ item_site_history (DISTINCT ON ORDER BY trans_date DESC)
gtTonCuoi = slTonCuoi × avgCost
```

**Tại sao lấy WAC tại `toDate` chứ không phải WAC hiện tại?**  
Nếu query kỳ tháng 7 nhưng WAC đã thay đổi tháng 8, dùng WAC hiện tại sẽ cho giá trị sai.  
`item_site_history` lưu WAC sau mỗi giao dịch → lấy bản ghi mới nhất trước `toDate`.

**Ví dụ:**
- WAC tháng 7 = 12,500đ, WAC hiện tại tháng 8 = 13,000đ
- `gtTonCuoi = 70 × 12,500 = 875,000đ` ✓ (nếu dùng WAC hiện tại → 910,000đ ✗)

#### FIFO

```
gtTonCuoi = SUM(lot_history.total_amount WHERE command='INCREASE')
           - SUM(lot_history.total_amount WHERE command='DECREASE')
           từ đầu đến toDate
```

**Tại sao không dùng `slTonCuoi × WAC` cho FIFO?**  
FIFO định giá xuất theo lô cũ nhất còn tồn. Giá trị hàng còn lại phụ thuộc vào lô nào còn, không phải WAC rolling.

**Ví dụ FIFO:**
- Nhập lô A: 100 × 10,000đ = 1,000,000đ
- Nhập lô B: 100 × 15,000đ = 1,500,000đ
- Xuất 120 cái (FIFO: lô A hết 100 + lô B thêm 20): xuất = 1,300,000đ
- **Còn lại**: 80 cái lô B → `gtTonCuoi = 1,200,000đ`
- WAC = (2,500,000 - 1,500,000) / 80 = 12,500đ → `80 × 12,500 = 1,000,000đ` ← **sai**

`lot_history` ghi đúng `total_amount` theo từng lô, `command=INCREASE/DECREASE` phản ánh chiều tác động cho mọi loại phiếu (GR, GI, ADJ-IN/OUT, TRN, SPLIT, MERGE) — không cần phân loại theo transaction code.

---

### Bước 7 — Build response & sort

Gom tất cả keys từ 3 map (summaryMap, gapMap, periodMap), build response, sort theo `itemCode` tăng dần.

---

## Tóm tắt công thức

```
opening   = summaryMap[key] + gapMap[key]
closing   = opening + periodMap[key]

AVERAGE:  gtTonCuoi = closing × WAC_tại_toDate
FIFO:     gtTonCuoi = net_amount từ lot_history đến toDate
```

---

## Các bảng liên quan

| Bảng | Dùng để |
|------|---------|
| `warehouse_monthly_summary` | Tồn chốt tháng (base điểm xuất phát) |
| `item_warehouse_history` | SL biến động gap + period (INCREASE/DECREASE) |
| `item_site_history` | WAC tại toDate cho AVERAGE items |
| `lot_history` | Net amount (giá trị tiền) cho FIFO items |
| `item`, `item_site`, `site`, `warehouse` | Master data (code, name, group, type) |

---

## Edge cases

| Tình huống | Xử lý |
|-----------|-------|
| Không có kỳ chốt nào | `gapStart = EPOCH`, scan toàn bộ history |
| `fromDate` = đầu tháng | Không có gap (gapStart = fromDate) |
| Item mới, chưa chốt kỳ | Chỉ có trong periodMap, vẫn trả về |
| Tồn cuối = 0 | Vẫn trả về nếu key xuất hiện trong bất kỳ map nào |
| FIFO item, closing = 0 | `averageCost = 0` (tránh chia cho 0) |
