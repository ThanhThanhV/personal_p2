# Thẻ kho / Sổ chi tiết vật tư

> **Endpoint:** `POST /report-v2/stock-card`

---

## Nguồn dữ liệu

| Phần | Nguồn |
|------|-------|
| Opening (tồn đầu) | `warehouse_monthly_summary` — tháng chốt liền trước |
| Gap SL + GT [đầu tháng, fromDate) | `inv_transaction` (non-TRANSFER) + `lot_transaction` SOURCE/TARGET (TRANSFER khác site) |
| Period detail rows [fromDate, toDate) | `inv_transaction` rows + `lot_transaction` rows (TRANSFER khác site) |
| Cancel document | Loại cả phiếu gốc (`canceled=TRUE`) lẫn phiếu hủy (`ref_type='DOCUMENT-CANCEL'`) |
| SPLIT / MERGE | Bỏ qua — không tạo `inv_transaction` |
| TRANSFER cùng site | Bỏ qua — net = 0, không rời site |

> **Giới hạn:** `inv_transaction` chỉ có cho phiếu qua luồng `calculateSync` (isSourceOther=true). Phiếu tạo thủ công trực tiếp trên UI INV sẽ không xuất hiện trong thẻ kho.

---

## ⚠️ Điểm cần lưu ý

### 1. Phiếu thủ công INV không xuất hiện

Chỉ phiếu có `inv_transaction` (từ service ngoài: scm-po, scm-so...) mới có trong thẻ kho. Phiếu GR/GI tạo thủ công trên UI INV không có `inv_transaction` → không xuất hiện.

### 2. Chứng từ hủy — lọc đúng 2 chiều

- `canceled=TRUE` → bỏ phiếu gốc bị hủy
- `ref_type='DOCUMENT-CANCEL'` → bỏ phiếu hủy

Cả hai đều bị loại, tránh trừ double.

### 3. TRANSFER khác site — lấy từ `lot_transaction`

TRANSFER khác site được detect bằng CTE `COUNT(DISTINCT site_id) > 1` trên `lot_transaction`, rồi lấy theo `ref_type`:
- `ref_type='target'` → INCREASE (nhập vào site đích)
- `ref_type='source'` → DECREASE (xuất khỏi site nguồn)

Amount = `unit_cost × quantity`. Nếu `unit_cost` null → amount = 0.

### 4. TRANSFER cùng site — bỏ qua hoàn toàn

`COUNT(DISTINCT site_id) = 1` → không lọt vào CTE → bỏ qua.

### 5. SPLIT / MERGE — bỏ qua hoàn toàn

Không tạo `inv_transaction` → tự nhiên bị loại.

### 6. `closingAmount` trong `warehouse_monthly_summary`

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
  "fromDate":  "2026-07-15T00:00:00+07:00",
  "toDate":    "2026-08-01T00:00:00+07:00",
  "itemCodes": ["BEV00032", "BEV00599"],
  "siteCodes": ["NM01", "NM02"]
}
```

**Quy tắc filter:**
- `fromDate`, `toDate`, `itemCodes` là **bắt buộc**
- `siteCodes` rỗng → `siteIdsEmpty=true` → query không filter site (lấy tất cả site)
- Không có filter kho — group by `(itemId, siteId)`

---

## Ví dụ dữ liệu

**Item BEV00032** — AVERAGE (WAC) | **Item BEV00599** — FIFO
Site: **NM01**, `fromDate = 15/07/2026`, `toDate = 01/08/2026`

| Ngày | Loại | Item | SL | total_amount |
|------|------|------|----|-------------|
| 30/06 | *(chốt T6)* | BEV00032 | tồn=80 | closingAmount=832,000đ |
| 30/06 | *(chốt T6)* | BEV00599 | tồn=60 | closingAmount=540,000đ |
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
siteCodes rỗng                     → siteIdsEmpty=true
```

### Bước 2 — Tìm tháng chốt liền trước

```
fromLocalDate       = 2026-07-15
firstDayOfFromMonth = 2026-07-01
previousMonth       = 2026-06-01

lastClosedMonth = 2026-06 ✅ → dùng
gapStart        = 2026-07-01 00:00 VN
```

### Bước 3 — Opening từ `warehouse_monthly_summary`

```
Query WHERE month = 2026-06, warehouseIdsEmpty=true
Filter siteId trong Java (nếu siteIds không rỗng)
Sum closingQty + closingAmount theo (itemId, siteId)

(BEV00032, NM01) → closingQty=80,  closingAmount=832,000đ
(BEV00599, NM01) → closingQty=60,  closingAmount=540,000đ
```

### Bước 4 — Gap [gapStart, fromDate): net SL + GT

**`inv_transaction` (non-TRANSFER, non-canceled) — `findGapAndPeriodBySiteInRange` với toDate=fromDate:**
```
→ col[2]=gap_net_qty, col[3]=gap_net_amt

BEV00032: +20(05/07) - 10(10/07) → net_qty=+10, net_amt=+136,000đ
BEV00599: +40(08/07)             → net_qty=+40, net_amt=+600,000đ
```

**`lot_transaction` TRANSFER khác site — `findTransferDiffSiteGapAndPeriod` với toDate=fromDate:**
```
→ col[2]-col[4]=gap_net_qty, col[3]-col[5]=gap_net_amt
(Cộng thêm nếu có TRANSFER điều chuyển giữa các site trong khoảng gap)
```

```
openingSL: BEV00032=90, BEV00599=100
openingGT: BEV00032=968,000đ, BEV00599=1,140,000đ
```

### Bước 5 — Period detail rows [fromDate, toDate)

**Query 1 — `findDetailRowsByItemSiteInRange` (inv_transaction, non-TRANSFER, non-canceled):**
```
Kết quả: [item_id, site_id, action, command(INCREASE/DECREASE), qty, amount,
          header_id, header_code, description, trans_date]

command = 'INCREASE' nếu transaction IN (INBOUND_TYPES)
command = 'DECREASE' nếu transaction IN (OUTBOUND_TYPES)
```

**Query 2 — `findTransferDiffSiteDetailRows` (lot_transaction, TRANSFER khác site):**
```
CTE: SELECT inv_header_id WHERE COUNT(DISTINCT site_id) > 1
ref_type='target' → command='INCREASE'
ref_type='source' → command='DECREASE'
amount = unit_cost × quantity
```

**Merge + sort theo (item_id, site_id, trans_date ASC):**
```
BEV00032: [GR 20/07 +50/650,000], [GI 25/07 -30/338,010]
BEV00599: [GI 22/07 -20/300,000], [GR 28/07 +30/540,000]
```

### Bước 6 — Build running balance

```
BEV00032:
  OPENING          runningQty=90   runningAmount=968,000
  GR 20/07 +50     runningQty=140  runningAmount=1,618,000
  GI 25/07 -30     runningQty=110  runningAmount=1,279,990

BEV00599:
  OPENING          runningQty=100  runningAmount=1,140,000
  GI 22/07 -20     runningQty=80   runningAmount=840,000
  GR 28/07 +30     runningQty=110  runningAmount=1,380,000
```

---

## Tóm tắt công thức

```
openingSL  = summaryQtyMap[item,site] + gapQtyMap[item,site]
openingGT  = summaryAmtMap[item,site] + gapAmtMap[item,site]

slPsNhap   = SUM INCREASE qty  (inv_transaction INBOUND + TRANSFER target)
gtPsNhap   = SUM INCREASE amount
slPsXuat   = SUM DECREASE qty  (inv_transaction OUTBOUND + TRANSFER source)
gtPsXuat   = SUM DECREASE amount

slTonCuoi  = runningQty sau giao dịch cuối
gtTonCuoi  = runningAmount sau giao dịch cuối
```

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

- `rows[0]` luôn là dòng `OPENING`
- `rows[1..n]` là giao dịch thực tế, sort `trans_date ASC`
- Kết quả sort theo `itemCode ASC`, `siteCode ASC`

---

## Kết quả ví dụ

| Item | Site | slTonDau | gtTonDau | slPsNhap | gtPsNhap | slPsXuat | gtPsXuat | slTonCuoi | gtTonCuoi |
|------|------|----------|----------|----------|----------|----------|----------|-----------|-----------|
| BEV00032 | NM01 | 90 | 968,000 | 50 | 650,000 | 30 | 338,010 | 110 | 1,279,990 |
| BEV00599 | NM01 | 100 | 1,140,000 | 30 | 540,000 | 20 | 300,000 | 110 | 1,380,000 |

---

## Các bảng liên quan

| Bảng | Dùng để |
|------|---------|
| `warehouse_monthly_summary` | `closingQty` + `closingAmount` tháng liền trước |
| `inv_transaction` | Gap net SL+GT + period detail rows (non-TRANSFER) |
| `inv_header` | Filter trans_date, transaction type, canceled, ref_type; lấy code |
| `lot_transaction` | Gap + period detail rows cho TRANSFER khác site (SOURCE/TARGET) |
| `item`, `site` | Master data |

---

## So sánh với `inventory-movement-site`

| | `inventory-movement-site` | `stock-card` |
|---|---|---|
| **Granularity** | 1 row per (item, site) — aggregate | 1 row per giao dịch — có running balance |
| **Mục đích** | Tổng hợp xuất nhập tồn | Thẻ kho chi tiết từng phiếu |
| **Nguồn period** | `inv_transaction` aggregate | `inv_transaction` individual rows |
| **TRANSFER khác site** | `lot_transaction` aggregate | `lot_transaction` individual rows |
| **Filter bắt buộc** | itemCodes hoặc siteCodes | itemCodes (bắt buộc) |
| **rows chi tiết** | Không | Có (`List<StockCardRow>`) |

---

## Edge cases

| Tình huống | Hành vi |
|-----------|---------|
| Không có kỳ chốt nào | opening = 0 |
| Tháng chốt xa hơn tháng liền trước | Bỏ qua → opening = 0 |
| `fromDate` = đầu tháng | Không có gap |
| Item có opening nhưng không có GD trong kỳ | Xuất hiện, `rows` chỉ có `OPENING` |
| SPLIT / MERGE | Bỏ qua — không tạo `inv_transaction` |
| TRANSFER cùng site | Bỏ qua — net = 0 |
| TRANSFER khác site | Dùng `lot_transaction` SOURCE/TARGET |
| `unit_cost` null trong `lot_transaction` | amount = 0 |
| Chứng từ hủy | Loại cả phiếu gốc (`canceled=TRUE`) và phiếu hủy (`ref_type='DOCUMENT-CANCEL'`) |
| Phiếu thủ công INV | Không có `inv_transaction` → không xuất hiện trong thẻ kho |
| `siteCodes` rỗng | `siteIdsEmpty=true` → lấy tất cả site |
