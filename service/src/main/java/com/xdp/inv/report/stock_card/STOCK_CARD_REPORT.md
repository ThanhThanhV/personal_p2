# Thẻ kho / Sổ chi tiết vật tư

> **Endpoint:** `POST /report-v2/stock-card`

---

## ⚠️ Tình huống tiềm ẩn cần lưu ý

### 1. SPLIT / MERGE lô — runningQty / runningAmount bị sai

SPLIT và MERGE ghi vào cả `item_warehouse_history` lẫn `lot_history` **cả 2 chiều** (DECREASE + INCREASE). Nếu cùng `(item, site)`, mỗi chiều xuất hiện là 1 dòng giao dịch riêng trong thẻ kho → `slPsNhap` và `slPsXuat` bị phồng, dù hàng không thực sự nhập/xuất khỏi site.

`slTonCuoi` và `gtTonCuoi` vẫn đúng vì net = 0.

> **Nếu muốn loại trừ:** thêm `AND action NOT IN ('SPLIT','MERGE')` vào CTE `tx_qty` và `tx_amt`.

---

### 2. TRN cùng site (điều chuyển inter-warehouse same site)

Khi điều chuyển hàng giữa 2 kho trong cùng 1 site:
```
item_warehouse_history: KhoA DECREASE + KhoB INCREASE (cùng siteId)
lot_history:            siteId=Site1 DECREASE + siteId=Site1 INCREASE
```
Báo cáo group by `(itemId, siteId)` sẽ thấy cả 2 dòng → `slPsNhap` và `slPsXuat` bị phồng.

- `slTonCuoi` / `gtTonCuoi` → **đúng** (net = 0)
- `slPsNhap` / `slPsXuat` → **bị phồng** so với nghiệp vụ thực

> **Chưa xác nhận:** hệ thống có dùng TRN cùng site không — cần xác nhận với team.

---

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

### 4. Gap GT query phụ thuộc `inv_header`

Query `findNetAmountBySiteInRange` JOIN `inv_header` để lọc `trans_date`. Nếu có giao dịch trong `lot_history` không có `inv_header_id` hợp lệ → bị bỏ qua → gap GT có thể thiếu.

---

## Request

```json
{
  "fromDate":  "2026-07-15T00:00:00+07:00",
  "toDate":    "2026-08-01T00:00:00+07:00",
  "itemCodes": ["BEV00032", "BEV00599"],
  "siteCodes": ["NM01", "NM02"]
}
```

**Quy tắc filter:**
- `fromDate`, `toDate`, `itemCodes` là **bắt buộc** (validate trong service)
- `siteCodes` rỗng / không truyền → lấy tất cả site của công ty
- Không có filter kho — báo cáo gom tất cả kho trong site lại, group by `(itemId, siteId)`

---

## Response

```json
[
  {
    "itemCode":  "BEV00032",
    "itemName":  "Bia lon 330ml",
    "unitName":  "Thùng",
    "siteCode":  "NM01",
    "siteName":  "Nhà máy 01",
    "slTonDau":  90,
    "gtTonDau":  968000,
    "slPsNhap":  50,
    "gtPsNhap":  650000,
    "slPsXuat":  30,
    "gtPsXuat":  338010,
    "slTonCuoi": 110,
    "gtTonCuoi": 1279990,
    "rows": [
      { "transactionType": "OPENING", "runningQty": 90, "runningAmount": 968000 },
      { "transDate": "2026-07-20T...", "invHeaderCode": "GR-000123",
        "transactionType": "GR", "inboundQty": 50, "inboundAmount": 650000,
        "runningQty": 140, "runningAmount": 1618000 },
      { "transDate": "2026-07-25T...", "invHeaderCode": "GI-000456",
        "transactionType": "GI", "outboundQty": 30, "outboundAmount": 338010,
        "runningQty": 110, "runningAmount": 1279990 }
    ]
  }
]
```

**Cấu trúc response:**
- Mỗi phần tử = 1 cặp `(item, site)`
- `rows[0]` luôn là dòng `OPENING` (không có invHeader, là điểm mốc tồn đầu kỳ)
- `rows[1..n]` là các giao dịch thực tế trong kỳ, sắp xếp theo `trans_date ASC`
- Kết quả sort theo `itemCode ASC`, `siteCode ASC`

---

## Ví dụ dữ liệu dùng chung

**Item BEV00032** — pricingMethod = `AVERAGE` (WAC)  
**Item BEV00599** — pricingMethod = `FIFO`  
Site: **NM01**, filter: `fromDate = 15/07/2026`, `toDate = 01/08/2026`

| Ngày | Loại | Item | SL | total_amount |
|------|------|------|----|-------------|
| 30/06 | *(chốt kỳ T6)* | BEV00032 | tồn=80 | closingAmount=832,000đ |
| 30/06 | *(chốt kỳ T6)* | BEV00599 | tồn=60 | closingAmount=540,000đ |
| 05/07 | GR | BEV00032 | +20 | 240,000đ |
| 08/07 | GR | BEV00599 | +40 | 600,000đ |
| 10/07 | GI | BEV00032 | -10 | 104,000đ |
| 20/07 | GR | BEV00032 | +50 | 650,000đ |
| 22/07 | GI | BEV00599 | -20 | 300,000đ |
| 25/07 | GI | BEV00032 | -30 | 338,010đ |
| 28/07 | GR | BEV00599 | +30 | 540,000đ |

---

## Luồng tính toán

### Bước 1 — Resolve filter

```
itemCodes = ["BEV00032","BEV00599"] → itemIds = [101, 102]
siteCodes = ["NM01"]               → siteIds = [1]
siteCodes rỗng → lấy tất cả site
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
→ Group by (itemId, siteId) — gom tất cả kho trong site

summaryQtyMap:
  (BEV00032, NM01) → closingQty    = 80 thùng
  (BEV00599, NM01) → closingQty    = 60 thùng

summaryAmtMap:
  (BEV00032, NM01) → closingAmount = 832,000đ
  (BEV00599, NM01) → closingAmount = 540,000đ

gapStart = 2026-07-01 00:00 VN
```

### Bước 4 — Gap [đầu tháng, fromDate): SL từ `item_warehouse_history`, GT từ `lot_history`

```
SL gap (item_warehouse_history, group by itemId+siteId):
  WHERE trans_date >= 2026-07-01 AND trans_date < 2026-07-15
  BEV00032: +20 (05/07) - 10 (10/07) = +10
  BEV00599: +40 (08/07)              = +40

GT gap (lot_history JOIN inv_header, group by itemId+siteId):
  WHERE ih.trans_date >= 2026-07-01 AND ih.trans_date < 2026-07-15
  BEV00032: +240,000 - 104,000 = +136,000đ
  BEV00599: +600,000đ

openingSL:
  BEV00032: 80 + 10  = 90 thùng
  BEV00599: 60 + 40  = 100 thùng

openingGT:
  BEV00032: 832,000 + 136,000 = 968,000đ
  BEV00599: 540,000 + 600,000 = 1,140,000đ
```

### Bước 5 — Period transactions: CTE query lấy SL + GT trong kỳ

```sql
-- Filter date đẩy TRONG CTE qua JOIN inv_header để DB dùng index trước
WITH tx_qty AS (
    SELECT iwh.inv_header_id, iwh.item_id, iwh.site_id,
           iwh.action, iwh.command, SUM(iwh.quantity) AS qty,
           ih.code, ih.description, ih.trans_date
    FROM item_warehouse_history iwh
    JOIN inv_header ih ON ih.id = iwh.inv_header_id
        AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
    WHERE ...
    GROUP BY ...
),
tx_amt AS (
    SELECT lh.inv_header_id, lh.item_id, lh.site_id,
           lh.command, SUM(COALESCE(lh.total_amount, 0)) AS amount
    FROM lot_history lh
    JOIN inv_header ih ON ih.id = lh.inv_header_id
        AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
    WHERE ...
    GROUP BY ...
)
SELECT q.*, COALESCE(a.amount, 0)
FROM tx_qty q LEFT JOIN tx_amt a ON ...
ORDER BY item_id, site_id, trans_date, inv_header_id
```

```
BEV00032 / NM01:
  [GR 20/07] INCREASE qty=50  amount=650,000đ  header=GR-000123
  [GI 25/07] DECREASE qty=30  amount=338,010đ  header=GI-000456

BEV00599 / NM01:
  [GI 22/07] DECREASE qty=20  amount=300,000đ  header=GI-000789
  [GR 28/07] INCREASE qty=30  amount=540,000đ  header=GR-000999
```

### Bước 6 — Build response: running balance per (item, site)

```
BEV00032 / NM01:
  row[0] OPENING        runningQty=90   runningAmount=968,000
  row[1] GR 20/07 +50  runningQty=140  runningAmount=1,618,000
  row[2] GI 25/07 -30  runningQty=110  runningAmount=1,279,990

  slPsNhap=50  gtPsNhap=650,000
  slPsXuat=30  gtPsXuat=338,010
  slTonCuoi=110  gtTonCuoi=1,279,990

BEV00599 / NM01:
  row[0] OPENING        runningQty=100  runningAmount=1,140,000
  row[1] GI 22/07 -20  runningQty=80   runningAmount=840,000
  row[2] GR 28/07 +30  runningQty=110  runningAmount=1,380,000

  slPsNhap=30  gtPsNhap=540,000
  slPsXuat=20  gtPsXuat=300,000
  slTonCuoi=110  gtTonCuoi=1,380,000
```

## Tóm tắt công thức

```
openingSL  = summaryQtyMap[item,site] + gapQtyMap[item,site]
openingGT  = summaryAmtMap[item,site] + gapAmtMap[item,site]

gtTonDau   = openingGT
slPsNhap   = SUM INCREASE qty trong kỳ
gtPsNhap   = SUM INCREASE amount trong kỳ
slPsXuat   = SUM DECREASE qty trong kỳ
gtPsXuat   = SUM DECREASE amount trong kỳ

slTonCuoi  = runningQty sau giao dịch cuối cùng
gtTonCuoi  = runningAmount sau giao dịch cuối cùng
```

## Kết quả ví dụ

| Item | Site | slTonDau | gtTonDau | slPsNhap | gtPsNhap | slPsXuat | gtPsXuat | slTonCuoi | gtTonCuoi |
|------|------|----------|----------|----------|----------|----------|----------|-----------|-----------|
| BEV00032 | NM01 | 90 | 968,000 | 50 | 650,000 | 30 | 338,010 | 110 | 1,279,990 |
| BEV00599 | NM01 | 100 | 1,140,000 | 30 | 540,000 | 20 | 300,000 | 110 | 1,380,000 |

## Các bảng liên quan

| Bảng | Dùng để |
|------|---------|
| `warehouse_monthly_summary` | `closingQty` + `closingAmount` tháng liền trước |
| `item_warehouse_history` | SL gap [gapStart, fromDate) + SL trong kỳ (CTE tx_qty) |
| `lot_history` | GT gap [gapStart, fromDate) + GT trong kỳ (CTE tx_amt) |
| `inv_header` | Nối để filter `trans_date`, lấy `code`, `description` |
| `item`, `site` | Master data (code, name, group, type) |

---

## Edge cases

| Tình huống | Hành vi |
|-----------|---------|
| Không có kỳ chốt nào | opening = 0, không scan toàn bộ history |
| Tháng chốt xa hơn tháng liền trước | Bỏ qua → opening = 0 |
| `fromDate` = đầu tháng | Không có gap |
| Item/site có opening nhưng không có GD trong kỳ | Vẫn xuất hiện, `rows` chỉ có `OPENING` |
| `lot_history.total_amount` null | `COALESCE(0)` |
| `closingAmount` = 0 trong summary | openingGT = gap GT only |
| `siteCodes` rỗng | Lấy tất cả site |

## So sánh với `inventory-movement-site`

| | `inventory-movement-site` | `stock-card` |
|---|---|---|
| **Granularity** | 1 row per (item, site) | 1 row per giao dịch, có running balance |
| **Mục đích** | Tổng hợp xuất nhập tồn | Thẻ kho chi tiết từng phiếu |
| **Số DB query** | 2–3 query | 3–4 query (thêm CTE giao dịch) |
| **Filter bắt buộc** | itemCodes hoặc siteCodes | itemCodes (bắt buộc) |
| **rows chi tiết** | Không | Có (`List<StockCardRow>`) |
