# Báo cáo Xuất Nhập Tồn theo Site — `POST /report-v2/inventory-movement-site`

## Mục đích

Trả về xuất nhập tồn kho (tồn đầu / nhập / xuất / tồn cuối) theo khoảng ngày bất kỳ, **group theo cấp site** (không tách theo kho).  
Dùng `WarehouseMonthlySummary` làm điểm xuất phát để tránh scan toàn bộ lịch sử, kết hợp `lot_history` để lấy giá trị tiền — nhanh hơn approach cũ (~50–80%) nhờ tránh LATERAL join và giảm từ 8 query xuống còn 2–3 query.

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

## Ví dụ dữ liệu

**Item SP001** — pricingMethod = `AVERAGE` (WAC)  
**Item SP002** — pricingMethod = `FIFO`  
Site: **NM01**, filter: `fromDate = 15/07/2026`, `toDate = 31/07/2026`

### Lịch sử giao dịch SP001 (AVERAGE)

| Ngày | Loại | SL | Đơn giá | WAC sau GD |
|------|------|----|---------|-----------|
| 30/06 | *(chốt kỳ T6)* | — | — | tồn = 80 cái |
| 05/07 | Nhập (GR) | 20 | 12,000đ | WAC = 10,400đ |
| 10/07 | Xuất (GI) | 10 | WAC=10,400đ | — |
| 20/07 | Nhập (GR) | 50 | 13,000đ | WAC = 11,267đ |
| 25/07 | Xuất (GI) | 30 | WAC=11,267đ | — |

### Lịch sử giao dịch SP002 (FIFO)

| Ngày | Loại | Lô | SL | Đơn giá | total_amount |
|------|------|----|----|---------|-------------|
| 30/06 | *(chốt kỳ T6)* | — | — | — | tồn = 60 cái |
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

---

### Bước 2 — Tìm kỳ chốt gần nhất trước tháng 7

```
fromLocalDate       = 2026-07-15
firstDayOfFromMonth = 2026-07-01

lastClosedMonth = MAX closed month WHERE monthDate < 2026-07-01
                = 2026-06  ← tháng 6 đã chốt
```

**Tại sao cần bước này?**  
Thay vì scan `item_warehouse_history` từ đầu lịch sử (tốn kém), dùng tồn chốt tháng 6 làm điểm xuất phát — chỉ cần scan thêm từ 01/07 trở đi.

---

### Bước 3 — Opening base từ `WarehouseMonthlySummary`

```
Query warehouse_monthly_summary WHERE month = 2026-06
→ Group by (itemId, siteId) — gom tất cả kho trong NM01 lại

summaryMap:
  (SP001, NM01) → 80 cái
  (SP002, NM01) → 60 cái

gapStart = 2026-07-01 00:00 VN
```

---

### Bước 4 — Gap: biến động SL từ `gapStart` đến `fromDate` (exclusive)

```
Query item_warehouse_history
  WHERE trans_date >= 2026-07-01 AND trans_date < 2026-07-15
  GROUP BY (item_id, site_id)  ← không group theo warehouse
  SUM(INCREASE - DECREASE)

SP001: nhập 20 (05/07) - xuất 10 (10/07) = +10
SP002: nhập 40 (08/07) - xuất 0          = +40

gapMap:
  (SP001, NM01) → +10
  (SP002, NM01) → +40
```

**Tại sao cần gap?**  
Kỳ chốt là cuối tháng 6, nhưng `fromDate = 15/07`. Từ 01/07 đến 14/07 có giao dịch thay đổi tồn → phải cộng vào để tồn đầu kỳ tại 15/07 chính xác.

```
openingSL:
  SP001: 80 + 10 = 90 cái
  SP002: 60 + 40 = 100 cái
```

---

### Bước 5 — Period SL: nhập/xuất trong kỳ [fromDate, toDate]

```
Query item_warehouse_history
  WHERE trans_date >= 2026-07-15 AND trans_date < 2026-07-31T23:59:59
  GROUP BY (item_id, site_id)
  SUM INCREASE → inboundSL
  SUM DECREASE → outboundSL

SP001: nhập 50 (20/07), xuất 30 (25/07)
  inboundSL  = 50
  outboundSL = 30

SP002: xuất 20 (22/07), nhập 30 (28/07)
  inboundSL  = 30
  outboundSL = 20
```

```
closingSL:
  SP001: 90 + 50 - 30 = 110 cái
  SP002: 100 + 30 - 20 = 110 cái
```

---

### Bước 6 — Period GT: nhập/xuất giá trị từ `lot_history`

```
Query lot_history JOIN inv_header
  WHERE trans_date >= 2026-07-15 AND trans_date < 2026-07-31T23:59:59
  GROUP BY (item_id, site_id)
  SUM INCREASE total_amount → inboundGT
  SUM DECREASE total_amount → outboundGT
```

**Tại sao dùng `lot_history.total_amount` thay vì 8 query riêng?**  
`lot_history` ghi nhận mọi loại giao dịch (GR, GI, ADJ-IN/OUT, TRN, SPLIT, MERGE) với `total_amount` được lưu tại thời điểm tạo phiếu — không cần tính lại. 1 query thay vì 8 query với LATERAL join phức tạp.

```
SP001 (AVERAGE):
  inboundGT  = 50 × 13,000 = 650,000đ  ← lot_history INCREASE total_amount ngày 20/07
  outboundGT = 30 × 11,267 = 338,010đ  ← lot_history DECREASE total_amount ngày 25/07
               (WAC tại thời điểm xuất, đã lưu sẵn trong lot_history)

SP002 (FIFO):
  inboundGT  = 30 × 18,000 = 540,000đ  ← LôD nhập 28/07
  outboundGT = 20 × 15,000 = 300,000đ  ← LôC xuất 22/07 (FIFO: lô cũ trước)
```

---

### Bước 7 — Opening GT & Closing GT theo pricingMethod

#### AVERAGE (SP001)

```
WAC tại fromDate (15/07) = lấy từ item_site_history, bản ghi gần nhất trước 15/07
                         = 10,400đ  (sau khi nhập GR ngày 05/07)

gtTonDau  = openingSL × WAC_tại_fromDate = 90 × 10,400  = 936,000đ
gtNhapTk  = 650,000đ  (từ bước 6)
gtXuatTk  = 338,010đ  (từ bước 6)

WAC tại toDate (31/07) = 11,267đ  (sau khi nhập GR ngày 20/07)
gtTonCuoi = closingSL × WAC_tại_toDate  = 110 × 11,267 = 1,239,370đ
```

**Tại sao lấy WAC tại fromDate/toDate chứ không phải WAC hiện tại?**  
Nếu search kỳ tháng 7 nhưng WAC tháng 8 đã đổi → dùng WAC hiện tại sẽ sai. `item_site_history` lưu WAC snapshot sau mỗi giao dịch → lấy đúng WAC tại thời điểm cần.

#### FIFO (SP002)

```
openingGT = net amount từ lot_history đến fromDate (15/07)
          = SUM(INCREASE) - SUM(DECREASE) trước 15/07
          = (600,000) - (0) = 600,000đ   ← lôC nhập 08/07, chưa xuất trước 15/07

gtTonDau  = 600,000đ
gtNhapTk  = 540,000đ  (từ bước 6)
gtXuatTk  = 300,000đ  (từ bước 6)
gtTonCuoi = 600,000 + 540,000 - 300,000 = 840,000đ
```

---

### Bước 8 — Build response & sort

Gom tất cả keys, build response, sort theo `itemCode` tăng dần.

---

## Kết quả ví dụ

| Item | Site | slTonDau | gtTonDau | slNhapTk | gtNhapTk | slXuatTk | gtXuatTk | slTonCuoi | gtTonCuoi |
|------|------|----------|----------|----------|----------|----------|----------|-----------|-----------|
| SP001 | NM01 | 90 | 936,000 | 50 | 650,000 | 30 | 338,010 | 110 | 1,239,370 |
| SP002 | NM01 | 100 | 600,000 | 30 | 540,000 | 20 | 300,000 | 110 | 840,000 |

---

## Tóm tắt công thức

```
openingSL  = summaryMap + gapMap
closingSL  = openingSL + inboundSL - outboundSL

AVERAGE:
  gtTonDau   = openingSL  × WAC_tại_fromDate  (item_site_history)
  gtNhapTk   = SUM INCREASE lot_history.total_amount trong kỳ
  gtXuatTk   = SUM DECREASE lot_history.total_amount trong kỳ
  gtTonCuoi  = closingSL  × WAC_tại_toDate    (item_site_history)

FIFO:
  gtTonDau   = net amount từ lot_history đến fromDate
  gtNhapTk   = SUM INCREASE lot_history.total_amount trong kỳ
  gtXuatTk   = SUM DECREASE lot_history.total_amount trong kỳ
  gtTonCuoi  = gtTonDau + gtNhapTk - gtXuatTk
```

---

## Các bảng liên quan

| Bảng | Dùng để |
|------|---------|
| `warehouse_monthly_summary` | Tồn chốt tháng — base điểm xuất phát |
| `item_warehouse_history` | SL biến động gap + period, group by (item, site) |
| `lot_history` | GT nhập/xuất trong kỳ (total_amount), GT opening FIFO |
| `item_site_history` | WAC tại fromDate/toDate cho AVERAGE items |
| `item`, `site` | Master data (code, name, group, type) |

---

## So sánh với `inventory-report-by-site`

| | `inventory-report-by-site` | `inventory-movement-site` |
|---|---|---|
| **Số DB query** | 8 query riêng biệt | 2–3 query |
| **JOIN phức tạp** | LATERAL join per row (N subquery) | Simple JOIN |
| **Xử lý Java** | dedup + aggregate | Chỉ đọc kết quả |
| **Tốc độ ước tính** | baseline | Nhanh hơn **50–80%** |
| **Nguồn GT xuất** | `lot_transaction.qty × WAC/unit_cost` (tính lại) | `lot_history.total_amount` (đã lưu sẵn) |
| **Điều kiện đúng** | Luôn đúng | Đúng nếu `lot_history.total_amount` không null |

---

## Edge cases

| Tình huống | Xử lý |
|-----------|-------|
| Không có kỳ chốt nào | `gapStart = EPOCH`, scan toàn bộ history từ đầu |
| `fromDate` = đầu tháng | Không có gap (gapStart = fromDate), bỏ qua bước 4 |
| Item chưa chốt kỳ nào | Chỉ có trong gapMap/periodMap, vẫn trả về |
| FIFO item, closingSL = 0 | `gtTonCuoi = gtTonDau + gtNhap - gtXuat` (không chia) |
| `lot_history.total_amount` null | `COALESCE(lh.total_amount, 0)` — tính 0, cần xác nhận DB không có case này |
