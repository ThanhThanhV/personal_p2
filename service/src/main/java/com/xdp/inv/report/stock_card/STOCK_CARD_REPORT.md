# Thẻ kho / Sổ chi tiết vật tư — `POST /report-v2/stock-card`

## Mục đích

Trả về thẻ kho (tồn đầu / phát sinh nhập / phát sinh xuất / tồn cuối) kèm **chi tiết từng giao dịch có số dư lũy kế** theo khoảng ngày bất kỳ, **group theo cặp (item, site)**.  
Dùng `WarehouseMonthlySummary` làm điểm xuất phát, kết hợp CTE query để lấy SL + GT trong một lần — tránh scan toàn bộ lịch sử, tối ưu index trên `trans_date`.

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
- `fromDate`, `toDate`, `itemCodes` là **bắt buộc** (`@NotNull`)
- `siteCodes` rỗng / không truyền → lấy tất cả site của công ty
- Không có filter kho — báo cáo gom tất cả kho trong site lại

---

## Response

```json
[
  {
    "itemCode":  "BEV00032",
    "itemName":  "Bia lon 330ml",
    "unitName":  "Thùng",
    "itemGroup": "Đồ uống",
    "itemType":  "Hàng hóa",
    "siteCode":  "NM01",
    "siteName":  "Nhà máy 01",
    "slTonDau":  90,
    "gtTonDau":  936000,
    "slPsNhap":  50,
    "gtPsNhap":  650000,
    "slPsXuat":  30,
    "gtPsXuat":  338010,
    "slTonCuoi": 110,
    "gtTonCuoi": 1247990,
    "rows": [
      { "transactionType": "OPENING", "runningQty": 90, "runningAmount": 936000 },
      { "transDate": "2026-07-20T...", "invHeaderCode": "GR-000123", "description": "Nhập kho T7",
        "transactionType": "GR", "inboundQty": 50, "inboundAmount": 650000,
        "runningQty": 140, "runningAmount": 1586000 },
      { "transDate": "2026-07-25T...", "invHeaderCode": "GI-000456", "description": "Xuất kho T7",
        "transactionType": "GI", "outboundQty": 30, "outboundAmount": 338010,
        "runningQty": 110, "runningAmount": 1247990 }
    ]
  }
]
```

**Cấu trúc response:**
- Mỗi phần tử = 1 cặp `(item, site)`
- `rows[0]` luôn là dòng `OPENING` (không qua invHeader, là điểm mốc tồn đầu kỳ)
- `rows[1..n]` là các giao dịch thực tế trong kỳ, sắp xếp theo `trans_date ASC`
- `inboundQty`/`inboundAmount` null nếu là giao dịch xuất; `outboundQty`/`outboundAmount` null nếu là giao dịch nhập
- Kết quả sort theo `itemCode ASC`, `siteCode ASC`

---

## Ví dụ dữ liệu

**Item BEV00032** — pricingMethod = `AVERAGE` (WAC)  
**Item BEV00599** — pricingMethod = `FIFO`  
Site: **NM01**, filter: `fromDate = 15/07/2026`, `toDate = 01/08/2026`

### Lịch sử giao dịch BEV00032 (AVERAGE)

| Ngày | Loại | SL | Đơn giá | WAC sau GD |
|------|------|----|---------|-----------|
| 30/06 | *(chốt kỳ T6)* | — | — | tồn = 80 thùng |
| 05/07 | Nhập (GR) | 20 | 12,000đ | WAC = 10,400đ |
| 10/07 | Xuất (GI) | 10 | WAC=10,400đ | — |
| 20/07 | Nhập (GR) | 50 | 13,000đ | WAC = 11,267đ |
| 25/07 | Xuất (GI) | 30 | WAC=11,267đ | — |

### Lịch sử giao dịch BEV00599 (FIFO)

| Ngày | Loại | Lô | SL | Đơn giá | total_amount |
|------|------|----|----|---------|-------------|
| 30/06 | *(chốt kỳ T6)* | — | — | — | tồn = 60 thùng |
| 08/07 | Nhập (GR) | LôC | 40 | 15,000đ | 600,000đ |
| 22/07 | Xuất (GI) | LôC | 20 | 15,000đ | 300,000đ |
| 28/07 | Nhập (GR) | LôD | 30 | 18,000đ | 540,000đ |

---

## Luồng tính toán

### Bước 1 — Resolve filter

```
itemCodes = ["BEV00032","BEV00599"] → itemIds = [101, 102]
siteCodes = ["NM01"]               → siteIds = [1]

itemInfoMap chỉ build từ neededItems (không load toàn bộ item của công ty)
```

---

### Bước 2 — Tìm kỳ chốt gần nhất trước tháng fromDate

```
fromLocalDate       = 2026-07-15
firstDayOfFromMonth = 2026-07-01

lastClosedMonth = MAX closed month WHERE monthDate < 2026-07-01
                = 2026-06  ← tháng 6 đã chốt
```

**Tại sao cần bước này?**  
Thay vì scan `item_warehouse_history` từ đầu lịch sử, dùng tồn chốt tháng 6 làm điểm xuất phát — chỉ cần scan thêm từ 01/07 trở đi.

---

### Bước 3 — Opening base từ `WarehouseMonthlySummary`

```
Query warehouse_monthly_summary WHERE month = 2026-06
→ Group by (itemId, siteId) — gom tất cả kho trong NM01

summaryMap:
  (BEV00032, NM01) → 80 thùng
  (BEV00599, NM01) → 60 thùng

gapStart = 2026-07-01 00:00 VN
```

---

### Bước 4 — Gap: biến động SL từ `gapStart` đến `fromDate` (exclusive)

```
Query item_warehouse_history
  WHERE trans_date >= 2026-07-01 AND trans_date < 2026-07-15
  GROUP BY (item_id, site_id)
  SUM(INCREASE - DECREASE)

BEV00032: nhập 20 (05/07) - xuất 10 (10/07) = +10
BEV00599: nhập 40 (08/07)                   = +40

gapMap:
  (BEV00032, NM01) → +10
  (BEV00599, NM01) → +40

openingSL:
  BEV00032: 80 + 10 = 90 thùng
  BEV00599: 60 + 40 = 100 thùng
```

**Tại sao cần gap?**  
Kỳ chốt là cuối T6, nhưng `fromDate = 15/07`. Từ 01/07–14/07 có giao dịch thay đổi tồn → phải cộng vào để tồn đầu kỳ tại 15/07 chính xác.

---

### Bước 5 — Opening GT theo pricingMethod

#### AVERAGE (BEV00032)

```
WAC tại fromDate (15/07) = lấy từ item_site_history
                         = bản ghi gần nhất TRƯỚC 15/07
                         = 10,400đ  (sau GR ngày 05/07)

gtTonDau = openingSL × WAC_tại_fromDate
         = 90 × 10,400 = 936,000đ
```

#### FIFO (BEV00599)

```
openingGT = net amount từ lot_history đến fromDate (15/07)
          = SUM(INCREASE.total_amount) - SUM(DECREASE.total_amount) trước 15/07
          = 600,000đ - 0 = 600,000đ   ← LôC nhập 08/07, chưa xuất trước 15/07

gtTonDau  = 600,000đ
```

---

### Bước 6 — Period transactions: CTE query lấy SL + GT trong kỳ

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

**Kết quả cho ví dụ:**

```
BEV00032 / NM01:
  [GR 20/07] INCREASE qty=50  amount=650,000đ  header=GR-000123
  [GI 25/07] DECREASE qty=30  amount=338,010đ  header=GI-000456

BEV00599 / NM01:
  [GI 22/07] DECREASE qty=20  amount=300,000đ  header=GI-000789
  [GR 28/07] INCREASE qty=30  amount=540,000đ  header=GR-000999
```

---

### Bước 7 — Build response: running balance per (item, site)

Xử lý Java, duyệt từng giao dịch trong kỳ:

```
BEV00032 / NM01:
  row[0] OPENING        runningQty=90   runningAmount=936,000
  row[1] GR 20/07 +50  runningQty=140  runningAmount=1,586,000
  row[2] GI 25/07 -30  runningQty=110  runningAmount=1,247,990

  slPsNhap=50  gtPsNhap=650,000
  slPsXuat=30  gtPsXuat=338,010
  slTonCuoi=110  gtTonCuoi=1,247,990

BEV00599 / NM01:
  row[0] OPENING        runningQty=100  runningAmount=600,000
  row[1] GI 22/07 -20  runningQty=80   runningAmount=300,000
  row[2] GR 28/07 +30  runningQty=110  runningAmount=840,000

  slPsNhap=30  gtPsNhap=540,000
  slPsXuat=20  gtPsXuat=300,000
  slTonCuoi=110  gtTonCuoi=840,000
```

---

## Kết quả ví dụ

| Item | Site | slTonDau | gtTonDau | slPsNhap | gtPsNhap | slPsXuat | gtPsXuat | slTonCuoi | gtTonCuoi |
|------|------|----------|----------|----------|----------|----------|----------|-----------|-----------|
| BEV00032 | NM01 | 90 | 936,000 | 50 | 650,000 | 30 | 338,010 | 110 | 1,247,990 |
| BEV00599 | NM01 | 100 | 600,000 | 30 | 540,000 | 20 | 300,000 | 110 | 840,000 |

---

## Tóm tắt công thức

```
openingSL  = summaryMap[item,site] + gapMap[item,site]
closingSL  = openingSL + slPsNhap - slPsXuat

AVERAGE:
  gtTonDau   = openingSL × WAC_tại_fromDate  (item_site_history)
  gtPsNhap   = SUM INCREASE lot_history.total_amount trong kỳ
  gtPsXuat   = SUM DECREASE lot_history.total_amount trong kỳ
  gtTonCuoi  = runningAmount sau giao dịch cuối cùng

FIFO:
  gtTonDau   = net amount từ lot_history đến fromDate (exclusive)
  gtPsNhap   = SUM INCREASE lot_history.total_amount trong kỳ
  gtPsXuat   = SUM DECREASE lot_history.total_amount trong kỳ
  gtTonCuoi  = gtTonDau + gtPsNhap - gtPsXuat
```

---

## Các bảng liên quan

| Bảng | Dùng để |
|------|---------|
| `warehouse_monthly_summary` | Tồn chốt tháng — điểm xuất phát opening balance |
| `item_warehouse_history` | SL gap [gapStart, fromDate) + SL trong kỳ (CTE tx_qty) |
| `lot_history` | GT trong kỳ (CTE tx_amt) + GT opening FIFO |
| `item_site_history` | WAC tại fromDate cho AVERAGE items |
| `inv_header` | Nối để filter `trans_date`, lấy `code`, `description` |
| `item`, `site` | Master data (code, name, group, type) |

---

## Edge cases

| Tình huống | Xử lý |
|-----------|-------|
| Không có kỳ chốt nào | `gapStart = EPOCH`, scan toàn bộ history từ đầu |
| `fromDate` = đầu tháng | Không có gap (gapStart = fromDate), bỏ qua bước 4 |
| Item/site có opening nhưng không có giao dịch trong kỳ | Vẫn xuất hiện trong kết quả, `rows` chỉ có dòng `OPENING` |
| `lot_history.total_amount` null | `COALESCE(..., 0)` — tính 0 |
| FIFO item, closingSL = 0 | `gtTonCuoi = gtTonDau + gtPsNhap - gtPsXuat` (không chia, không WAC) |
| `siteCodes` rỗng | Lấy tất cả site, `siteIdsEmpty = true`, query không filter site |

---

## So sánh với `inventory-movement-site`

| | `inventory-movement-site` | `stock-card` |
|---|---|---|
| **Granularity** | 1 row per (item, site) | 1 row per giao dịch, có running balance |
| **Mục đích** | Tổng hợp xuất nhập tồn | Thẻ kho chi tiết từng phiếu |
| **Số DB query** | 2–3 query | 3–4 query (thêm CTE giao dịch) |
| **Filter bắt buộc** | itemCodes hoặc siteCodes | itemCodes (bắt buộc) |
| **rows chi tiết** | Không | Có (`List<StockCardRow>`) |
