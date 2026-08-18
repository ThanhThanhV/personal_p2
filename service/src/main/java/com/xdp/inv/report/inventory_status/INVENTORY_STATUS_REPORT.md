# Inventory status report V2

## API

```http
POST /report-v2/inventory-status?page=0&size=50
cid: 8399534749773824
uid: system
Content-Type: application/json
```

Payload dùng chung bộ lọc với `/report-v2/inventory`. Endpoint luôn ép `scope=WAREHOUSE`.

## Nguồn và công thức

Báo cáo là projection số lượng của engine inventory V2, dùng cùng SQL:

```text
resources/report/inventory/sql/inventory_balance_report.sql
```

```text
endingInventory = openingStock + inboundDuringPeriod - outboundDuringPeriod
```

Không sử dụng các query phân mảnh của `WarehouseInventoryService` cũ. Số lượng được làm tròn
`HALF_UP` theo `config(type=scale).ex` sau khi toàn bộ phép tính hoàn tất.

