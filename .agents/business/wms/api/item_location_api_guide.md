# Hướng dẫn API tồn kho và lịch sử theo vị trí

> Cập nhật: 2026-07-27  
> Phạm vi: `item_location`, `item_location_history` và các API read-only dưới `/item-location`.  
> Đối tượng đọc: BA, FE, BE, QA và nhân viên vận hành kho.

## 1. Mục đích

Nhóm API `item-location` trả lời hai câu hỏi vận hành:

1. **Hàng hiện đang nằm ở đâu?**  
   Dữ liệu lấy từ `item_location`, biểu diễn số dư hiện tại theo site, kho, vị trí, vật tư và lô.
2. **Vì sao số dư tại vị trí trở thành như hiện tại?**  
   Dữ liệu lấy từ `item_location_history`, biểu diễn từng lần tăng/giảm cùng số dư sau biến động.

Đây là API báo cáo và truy vết. Client không được tạo, sửa hoặc xóa trực tiếp hai loại dữ liệu này.
Số liệu phải được sinh bởi các nghiệp vụ nhập kho, cất hàng, giữ hàng, lấy hàng, xuất kho, hủy và điều chuyển.

## 2. Nguồn dữ liệu và nguyên tắc join

API sử dụng projection và join trực tiếp trong database, không gọi cache để resolve code và không chạy vòng
lặp gọi dịch vụ theo từng dòng.

| Dữ liệu | Bảng nguồn | Thông tin được trả thêm |
|---|---|---|
| Tồn hiện tại | `item_location` | Site, kho, vị trí, vật tư, lô |
| Lịch sử biến động | `item_location_history` | Site, kho, vị trí, vật tư, lô, đầu phiếu, dòng giao dịch và giao dịch lô |
| Site | `site` | `siteCode`, `siteName` |
| Kho | `warehouse` | `warehouseCode`, `warehouseName`, `warehouseType` |
| Vị trí | `warehouse_location` | Code, name, type, path và policy |
| Vật tư | `item` | `itemCode`, `itemSku`, `itemName` |
| Lô | `lot_master` | `lotCode`, ngày nhận và ngày hết hạn |
| Đầu phiếu kho | `inv_header` | Mã phiếu, số chứng từ, nghiệp vụ, tham chiếu và trạng thái |
| Dòng giao dịch | `inv_transaction` | Mã dòng và thông tin tham chiếu |
| Giao dịch lô | `lot_transaction` | Tham chiếu, loại tham chiếu và action |

Mọi query đều lọc theo `cid`. Các điều kiện join cũng ràng buộc cùng `companyId` để tránh đọc chéo tenant.

## 3. Thiết kế màn hình

FE nên triển khai **hai màn hình chính** và dùng drawer/modal cho chi tiết.

```text
Quản lý kho
└── Tồn theo vị trí
    ├── Tab 1: Tồn hiện tại
    └── Tab 2: Sổ biến động
```

Có thể tách thành hai menu độc lập nếu số lượng dữ liệu lớn hoặc quyền truy cập giữa hai báo cáo khác nhau.

### 3.1. Màn hình Tồn hiện tại

Mục đích: xem số lượng thực tế, đang giữ và khả dụng tại từng vị trí.

Các cột khuyến nghị:

| Nhóm | Cột hiển thị |
|---|---|
| Phạm vi | Site, kho |
| Vị trí | Mã vị trí, tên vị trí, đường dẫn, loại vị trí |
| Hàng hóa | Mã vật tư, tên vật tư, SKU, mã lô, hạn sử dụng |
| Số lượng | Đơn vị, on hand, allocated, allocated SO, allocated GI, available |
| Theo dõi | Trạng thái, thời điểm cập nhật cuối |

Không cộng các dòng khác đơn vị tính vào cùng một tổng. Nếu cần footer, FE phải nhóm theo `unit`.

Action của một dòng:

- **Xem chi tiết**: mở drawer bằng `GET /item-location/{id}`.
- **Xem lịch sử**: mở tab/drawer lịch sử bằng `GET /item-location/{id}/histories`.

Quy ước màu gợi ý:

- `available < 0`: đỏ, cần đối soát;
- `available = 0`: xám hoặc cam;
- lô sắp hết hạn: cam;
- lô đã hết hạn: đỏ;
- dòng có số lượng khả dụng dương: màu mặc định.

### 3.2. Màn hình Sổ biến động

Mục đích: truy vết từng nghiệp vụ làm thay đổi tồn hoặc số lượng giữ tại vị trí.

Các cột mặc định:

| Nhóm | Cột hiển thị |
|---|---|
| Thời gian | `transDate` |
| Chứng từ | Mã phiếu kho, loại phiếu, số chứng từ |
| Nghiệp vụ | `action`, `command` |
| Hàng hóa | Kho, vị trí, vật tư, lô, đơn vị |
| Phát sinh | `signedQuantity` |
| Số dư sau biến động | `onHand`, `allocated`, `available` |
| Trạng thái | `cancelled`, `status` |

Các ID và mã tham chiếu kỹ thuật nên đặt trong drawer chi tiết, không đưa tất cả lên bảng chính.

`signedQuantity` là trường phục vụ hiển thị:

- `command = INCREASE`: số dương;
- `command = DECREASE`: số âm.

Một lần điều chuyển có thể tạo hai dòng lịch sử:

1. `DECREASE` tại vị trí nguồn;
2. `INCREASE` tại vị trí đích.

FE có thể nhóm hai dòng theo mã phiếu hoặc mã tham chiếu khi cần trình bày thành một nghiệp vụ điều chuyển.

## 4. Danh mục API

| Method | Endpoint | Mục đích |
|---|---|---|
| `POST` | `/item-location/search` | Tìm tồn hiện tại theo vị trí |
| `GET` | `/item-location/{id}` | Xem chi tiết một dòng tồn hiện tại |
| `POST` | `/item-location/history/search` | Tìm sổ biến động vị trí |
| `GET` | `/item-location/history/{historyId}` | Xem chi tiết một dòng lịch sử |
| `GET` | `/item-location/{id}/histories` | Drill-down lịch sử từ một dòng tồn hiện tại |

Header dùng chung:

| Header | Bắt buộc | Ý nghĩa |
|---|---|---|
| `cid` | Có | ID công ty/tenant |
| `uid` | Có | Người thực hiện truy vấn; mặc định kỹ thuật là `system` |

Tất cả endpoint dùng quyền `VIEW`.

## 5. API tìm tồn hiện tại

### 5.1. Request

```http
POST /item-location/search?page=0&size=20
Content-Type: application/json
cid: 100
uid: user01
```

Payload đầy đủ:

```json
{
  "keyword": "BIN-A01",
  "ids": [10001],
  "siteIds": [10],
  "warehouseIds": [20],
  "locationIds": [30],
  "itemIds": [40],
  "lotIds": [50],
  "siteCodes": ["HN"],
  "warehouseCodes": ["WH01"],
  "locationCodes": ["BIN-A01"],
  "itemCodes": ["ITEM-001"],
  "lotCodes": ["LOT-2026-001"],
  "locationTypes": ["BIN"],
  "units": ["EA"],
  "statuses": [1],
  "includeWithoutLot": true,
  "includeZero": false
}
```

Quy tắc:

- Collection `null` hoặc rỗng nghĩa là không lọc theo trường đó.
- `keyword` tìm gần đúng trên code/name của site, kho, vị trí, vật tư, SKU và mã lô.
- `locationCodes` chấp nhận cả mã vị trí và đường dẫn mã vị trí.
- `includeWithoutLot=true` cho phép trả dòng có `lotId=null`.
- `includeZero=false` loại dòng mà `onHand`, `allocated` và `available` đều bằng 0.
- Mặc định dữ liệu mới cập nhật được trả trước.

Payload tối thiểu để tải màn hình:

```json
{
  "includeWithoutLot": true,
  "includeZero": false
}
```

### 5.2. Dữ liệu trả về

Một phần tử trong `content`:

```json
{
  "id": 10001,
  "siteId": 10,
  "siteCode": "HN",
  "siteName": "Chi nhánh Hà Nội",
  "warehouseId": 20,
  "warehouseCode": "WH01",
  "warehouseName": "Kho thành phẩm",
  "warehouseType": "NORMAL",
  "locationId": 30,
  "locationCode": "BIN-A01",
  "locationName": "Kệ A - ô 01",
  "locationType": "BIN",
  "locationPathCode": "WH01/A/BIN-A01",
  "locationPathName": "Kho thành phẩm/Kệ A/Ô 01",
  "locationPolicy": "import_export",
  "itemId": 40,
  "itemCode": "ITEM-001",
  "itemSku": "SKU-001",
  "itemName": "Sản phẩm 001",
  "lotId": 50,
  "lotCode": "LOT-2026-001",
  "lotReceiverDate": "2026-07-01T08:00:00Z",
  "lotExpiredDate": "2027-07-01T08:00:00Z",
  "unit": "EA",
  "onHand": 100,
  "allocated": 30,
  "available": 70,
  "allocatedSo": 10,
  "allocatedGi": 20,
  "status": 1,
  "createDate": "2026-07-01T08:00:00Z",
  "modifiedDate": "2026-07-27T08:30:00Z"
}
```

Ý nghĩa số lượng:

```text
available = onHand - allocated
allocated = allocatedSo + allocatedGi + các loại giữ khác nếu nghiệp vụ có hỗ trợ
```

FE không nên tự tính lại để thay thế số backend trả về. Công thức trên chỉ dùng để giải thích và cảnh báo
khi dữ liệu cần đối soát.

## 6. API chi tiết tồn hiện tại

```http
GET /item-location/10001
cid: 100
uid: user01
```

Kết quả là một `ItemLocationViewDTO`, cùng cấu trúc phần tử của API search.

Nếu ID không tồn tại trong tenant hiện tại, API trả lỗi not found theo chuẩn chung của service.

## 7. API tìm lịch sử biến động

### 7.1. Request

```http
POST /item-location/history/search?page=0&size=20
Content-Type: application/json
cid: 100
uid: user01
```

Payload đầy đủ:

```json
{
  "keyword": "GI-2026",
  "ids": [90001],
  "itemLocationIds": [10001],
  "siteIds": [10],
  "warehouseIds": [20],
  "locationIds": [30],
  "itemIds": [40],
  "lotIds": [50],
  "invHeaderIds": [60],
  "invTransactionIds": [70],
  "siteCodes": ["HN"],
  "warehouseCodes": ["WH01"],
  "locationCodes": ["BIN-A01"],
  "itemCodes": ["ITEM-001"],
  "lotCodes": ["LOT-2026-001"],
  "transTypes": ["GR", "GI", "TRN"],
  "commands": ["INCREASE", "DECREASE"],
  "actions": ["PUT_AWAY", "PICKING", "TRANSFER"],
  "transDateFrom": "2026-01-01T00:00:00Z",
  "transDateTo": "2026-12-31T23:59:59Z",
  "cancelled": null,
  "statuses": [1]
}
```

Quy tắc:

- Collection `null` hoặc rỗng nghĩa là không lọc.
- `cancelled=null` lấy cả bản ghi thường và bản ghi đã đánh dấu hủy.
- `cancelled=false` chỉ lấy biến động chưa hủy.
- `cancelled=true` chỉ lấy biến động đã đánh dấu hủy.
- `transDateFrom` và `transDateTo` đều là điều kiện bao gồm giá trị biên.
- Mặc định sắp xếp `transDate` giảm dần, sau đó `id` giảm dần.
- `keyword` tìm trên master code/name, mã lô, mã phiếu, số chứng từ và mã tham chiếu.

### 7.2. Dữ liệu trả về

Một phần tử rút gọn trong `content`:

```json
{
  "id": 90001,
  "itemLocationId": 10001,
  "siteCode": "HN",
  "warehouseCode": "WH01",
  "locationCode": "BIN-A01",
  "itemCode": "ITEM-001",
  "itemName": "Sản phẩm 001",
  "lotCode": "LOT-2026-001",
  "invHeaderId": 60,
  "invHeaderCode": "GI-2026-00001",
  "documentNo": "PXK-00001",
  "headerTransaction": "GI",
  "headerTransCode": "GI-STANDARD",
  "headerRefType": "WMS_REQUEST",
  "headerRefCode": "REQ-GI-00001",
  "headerStatus": 3,
  "invTransactionId": 70,
  "invTransactionCode": "GI-LINE-001",
  "lotTransactionId": 80,
  "transType": "GI",
  "unit": "EA",
  "transDate": "2026-07-27T08:30:00Z",
  "quantity": 5,
  "signedQuantity": -5,
  "onHand": 95,
  "allocated": 25,
  "available": 70,
  "command": "DECREASE",
  "action": "PICKING",
  "refHeaderCode": "PICK-00001",
  "refId": 70001,
  "cancelled": false,
  "status": 1
}
```

Phân biệt các trường:

| Trường | Ý nghĩa |
|---|---|
| `quantity` | Trị tuyệt đối của lượng biến động |
| `signedQuantity` | Lượng có dấu để hiển thị và xuất báo cáo |
| `onHand` | Tồn vật lý sau biến động |
| `allocated` | Lượng giữ sau biến động |
| `available` | Lượng khả dụng sau biến động |
| `command` | Chiều tăng hoặc giảm |
| `action` | Nghiệp vụ gây biến động |
| `cancelled` | Bản ghi thuộc giao dịch đã bị đánh dấu hủy hay không |

## 8. API chi tiết lịch sử

```http
GET /item-location/history/90001
cid: 100
uid: user01
```

API trả đầy đủ:

- thông tin site, kho, vị trí;
- vật tư và lô;
- đầu phiếu kho;
- dòng `inv_transaction`;
- dòng `lot_transaction`;
- số lượng phát sinh và số dư;
- tham chiếu nghiệp vụ;
- trạng thái hủy và audit time.

Drawer chi tiết nên chia thành các section tương ứng thay vì hiển thị một danh sách field liên tục.

## 9. API drill-down từ tồn hiện tại

```http
GET /item-location/10001/histories?page=0&size=20
cid: 100
uid: user01
```

Luồng FE:

1. Người dùng mở màn Tồn hiện tại.
2. Chọn một dòng.
3. Bấm **Xem lịch sử**.
4. FE gọi endpoint trên với `id` của `item_location`.
5. Drawer/tab lịch sử hiển thị các biến động mới nhất trước.

Backend kiểm tra dòng tồn thuộc đúng tenant trước khi đọc lịch sử.

## 10. Quan hệ với luồng WMS

```mermaid
flowchart LR
    GR["Nhập kho GR"] --> PA["Cất hàng PUT_AWAY"]
    PA --> ILP["Tăng hoặc chuyển item_location"]
    ILP --> ILH1["Ghi item_location_history"]

    RGI["Giữ hàng"] --> ALLOC["Thay đổi allocated/available"]
    ALLOC --> ILH2["Ghi lịch sử nếu processor vị trí xử lý"]

    PICK["Lấy hàng PICKING"] --> ILM["Giảm/chuyển tồn tại vị trí"]
    ILM --> ILH3["Ghi item_location_history"]

    ILP --> CURRENT["Màn Tồn hiện tại"]
    ILM --> CURRENT
    ILH1 --> LEDGER["Màn Sổ biến động"]
    ILH2 --> LEDGER
    ILH3 --> LEDGER
```

Nguyên tắc đọc số liệu:

- `item_warehouse` là tồn chính thức cấp kho của Inventory Core.
- `item_location` là tồn vận hành vật lý theo vị trí.
- Sau put-away, vị trí trong `item_location` là vị trí thực tế có thẩm quyền để picking tìm hàng.
- `item_location_history` là ledger truy vết; không dùng để thay thế trực tiếp số dư hiện tại.
- Khi cần đối soát, tổng `item_location` theo kho/vật tư/lô cần được so với tồn chính thức phù hợp của
  `item_warehouse` và `lot_master`, có xét trạng thái nghiệp vụ đang dở dang.

## 11. Trạng thái loading, empty và lỗi cho FE

### Loading

- Giữ nguyên bộ lọc hiện tại.
- Hiển thị skeleton trong bảng.
- Không xóa dữ liệu cũ trước khi request mới hoàn tất nếu FE hỗ trợ giữ trang.

### Empty

- Tồn hiện tại: “Không có tồn theo điều kiện đã chọn”.
- Sổ biến động: “Không có biến động trong khoảng thời gian đã chọn”.
- Cho phép người dùng xóa nhanh toàn bộ bộ lọc.

### Lỗi

- Không tự retry liên tục với lỗi nghiệp vụ hoặc lỗi quyền.
- Với detail not found, đóng drawer và tải lại danh sách nếu bản ghi có thể đã thay đổi.
- Hiển thị message chuẩn do backend trả về.

## 12. Checklist tích hợp FE

- [ ] Luôn gửi đúng `cid` và `uid`.
- [ ] Dùng phân trang server-side.
- [ ] Không tải toàn bộ lịch sử để phân trang phía client.
- [ ] Không gọi API master/cache riêng cho từng dòng để lấy code/name.
- [ ] Dùng `signedQuantity` để hiển thị phát sinh có dấu.
- [ ] Không cộng số lượng khác `unit`.
- [ ] Phân biệt `onHand`, `allocated` và `available`.
- [ ] Hiển thị `cancelled` rõ ràng trong lịch sử.
- [ ] Không cung cấp nút sửa/xóa trực tiếp tồn hoặc lịch sử.
- [ ] Điều chuyển được hiểu là cặp giảm nguồn/tăng đích.
- [ ] Drawer chi tiết chia section, không dàn tất cả field thành một cột dài.

## 13. Checklist kiểm thử

### Tồn hiện tại

- [ ] Tìm theo site, kho, vị trí, vật tư và lô.
- [ ] Tìm theo code và ID cho cùng kết quả.
- [ ] `includeZero=false` không trả dòng số dư bằng 0 hoàn toàn.
- [ ] `includeWithoutLot=false` không trả dòng `lotId=null`.
- [ ] Không đọc được bản ghi của tenant khác.
- [ ] Code/name trả đúng từ master DB.

### Lịch sử

- [ ] `INCREASE` trả `signedQuantity` dương.
- [ ] `DECREASE` trả `signedQuantity` âm.
- [ ] Lọc đúng khoảng thời gian bao gồm hai đầu biên.
- [ ] Lọc `cancelled=true/false/null` đúng.
- [ ] Drill-down chỉ trả lịch sử của `itemLocationId` đã chọn.
- [ ] Chứng từ, dòng giao dịch và giao dịch lô được join đúng.
- [ ] Một điều chuyển có thể truy ra cả dòng nguồn và dòng đích.

## 14. Giới hạn hiện tại

- API hiện tại là read-only, chưa có endpoint export file.
- Chưa có API tổng hợp riêng theo kho, vị trí hoặc đơn vị; FE không được suy ra tổng toàn bộ từ một trang.
- Số liệu lịch sử phản ánh những nghiệp vụ đã ghi vào `item_location_history`; dữ liệu cũ trước thời điểm triển
  khai history có thể không có đủ ledger để truy ngược.
- Việc hiển thị tên trạng thái từ mã số dùng dictionary trạng thái chung của hệ thống.

Khi bổ sung export hoặc dashboard tổng hợp, backend phải aggregate trên toàn bộ tập dữ liệu theo bộ lọc,
không cộng riêng `content` của trang hiện tại.
