# Báo cáo hàng hóa, vật tư chậm luân chuyển

## Phạm vi

Báo cáo ở cấp hàng hóa/vật tư (`item + unit`), không phải báo cáo chậm luân chuyển theo kho hoặc vị trí. Chỉ hiển thị mặt hàng còn tồn dương tại ngày báo cáo và:

- chưa từng phát sinh xuất kho (`NEVER_ISSUED`), hoặc
- số ngày từ lần xuất kho gần nhất lớn hơn hoặc bằng ngưỡng `days` (`SLOW_MOVING`).

## API

### Tìm kiếm, có phân trang

```http
POST /report-v2/slow-moving-items?page=0&size=50
```

Headers:

| Tên | Bắt buộc | Mô tả |
|---|---:|---|
| `cid` | Có | ID công ty |
| `uid` | Không | Người thực hiện, mặc định `system` |

Request body:

```json
{
  "toDate": "2026-08-20",
  "days": 90,
  "itemIds": [612305908026624],
  "units": ["KG"]
}
```

| Trường | Bắt buộc | Mô tả |
|---|---:|---|
| `toDate` | Có | Ngày chốt báo cáo, bao gồm toàn bộ giao dịch trong ngày |
| `days` | Không | Số ngày tối thiểu không xuất kho, mặc định `90`, không âm |
| `itemIds` | Không | Danh sách ID hàng hóa/vật tư |
| `units` | Không | Danh sách đơn vị tính; bỏ trống là tất cả |

### Export toàn bộ

```http
POST /report-v2/slow-moving-items/export
```

Headers và request body giống API tìm kiếm. API export trả toàn bộ dòng phù hợp, không phân trang.

## Response

API tìm kiếm trả object phân trang:

```json
{
  "content": [
    {
      "no": 1,
      "itemId": 612305908026624,
      "itemCode": "DVMN004",
      "itemName": "Nước uống nhân viên",
      "lastOutboundDate": "2025-11-10",
      "slowDays": 283,
      "unit": "BINH",
      "quantity": 140.0,
      "amount": 4891580,
      "status": "SLOW_MOVING"
    }
  ],
  "totalElements": 1,
  "page": 0,
  "size": 50,
  "totalPages": 1
}
```

`lastOutboundDate` và `slowDays` là `null` khi `status = NEVER_ISSUED`. Do cấu hình JSON chung loại bỏ giá trị null, hai key này có thể không xuất hiện trên wire ở trường hợp đó.

## Nguồn và cách tính

1. Lấy checkpoint `warehouse_monthly_summary` gần nhất đã `closed` trước tháng chứa `toDate`.
2. Quét giao dịch đã duyệt từ đầu tháng sau checkpoint đến hết `toDate`.
3. Quy đổi số lượng về đơn vị cơ sở qua `item_exchange`.
4. Áp dụng nhập, xuất, điều chỉnh và đảo chiều chứng từ hủy.
5. `GI-RET` được tính là nhập lại; chuyển kho được bỏ qua ở cấp tổng hợp item.
6. Lấy ngày xuất gần nhất từ `GI`/`GI-SO`, loại trừ trả hàng và chứng từ hủy.
7. Áp dụng scale số lượng/giá trị theo cấu hình công ty.

## Trạng thái

| Trạng thái | Ý nghĩa |
|---|---|
| `NEVER_ISSUED` | Còn tồn nhưng chưa từng xuất kho |
| `SLOW_MOVING` | Đã từng xuất, nhưng số ngày không xuất đạt ngưỡng `days` |

## Giới hạn hiện tại

Báo cáo chưa tách theo `warehouseId` hoặc `locationId`. Nếu cần báo cáo chậm luân chuyển theo từng kho/vị trí, cần mở rộng request, checkpoint, movement và khóa tổng hợp tương ứng.
