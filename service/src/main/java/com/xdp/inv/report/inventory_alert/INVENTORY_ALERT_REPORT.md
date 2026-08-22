# Báo cáo cảnh báo số lượng tồn kho V2

## API

```http
POST /report-v2/inventory-alert?page=0&size=50
cid: 8399534749773824
uid: system
Content-Type: application/json
```

```json
{
  "toDate": "2026-08-20",
  "itemIds": [1001],
  "goodsGroupIds": [10],
  "units": ["KG"]
}
```

Endpoint xuất toàn bộ dữ liệu: `POST /report-v2/inventory-alert/export`.

## Quy tắc

- Nếu `toDate` là ngày cuối tháng đã chốt, báo cáo đọc từ `warehouse_monthly_summary` để tối ưu tốc độ.
- Với tháng chưa chốt hoặc ngày giữa tháng, báo cáo đọc snapshot động từ `item_warehouse`, `item_warehouse_history` và `lot_history`; không gọi Engine nhập-xuất-tồn V2.
- Tồn và giá trị là tồn cuối `toDate`; mọi giao dịch trong `toDate` đều được tính.
- Dữ liệu được gom theo vật tư và đơn vị tính trên tất cả kho.
- Chỉ hiển thị khi `quantity < minimumQuantity` hoặc `quantity > maximumQuantity`.
- Vật tư không cấu hình cả mức tối thiểu lẫn tối đa không tạo cảnh báo.
- Đây là báo cáo snapshot tại `toDate`, không phải báo cáo biến động theo khoảng ngày.
- Số lượng và giá trị chỉ được làm tròn ở response theo cấu hình scale của công ty.
