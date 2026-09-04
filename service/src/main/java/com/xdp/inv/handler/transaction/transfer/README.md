# Điều chuyển kho

Từ ngày 2026-08-28, runtime chỉ hỗ trợ luồng điều chuyển V2 với
`inv_header.transaction = TRANSFER`.

- Lưu chi tiết: `TransferV2TransactionHandler` và `InvTransactionDTO`.
- Import: `TransferV2ImportHandler`, payload `type = TRANSFER`.
- Phê duyệt/tính tồn: `TransferV2CalculationHandler`.
- Export: `TransferV2ExportHandler`.
- Mỗi `inv_transaction` sinh một hoặc nhiều cặp `lot_transaction` SOURCE/TARGET
  để ghi nhận đầy đủ nguồn/đích.
- Cùng nhà máy (khác kho hoặc khác vị trí): không sinh `inv_accounting`, không
  post GL; tồn, lô, giá và lịch sử vẫn được xử lý đầy đủ.
- Khác nhà máy: bắt buộc đúng một cặp `inv_accounting` DEBIT/CREDIT cân nhau và
  chỉ các dòng này được post GL. Một phiếu hỗn hợp chỉ gửi các dòng khác nhà máy.

Luồng V1 dựa trên payload `lotItem` đã bị gỡ khỏi đăng ký runtime, không
được dùng để tạo, import, cập nhật hay phê duyệt phiếu mới. Các query có chứa
Mọi dữ liệu nghiệp vụ điều chuyển mới và dữ liệu được báo cáo đều dùng `TRANSFER`.

Master Data có thể trả `TransactionTypeDTO.type = INV_TRN` hoặc `INV-TRN` cho mã nghiệp
vụ điều chuyển. Đây chỉ là snapshot tương thích; request phải chỉ định
`transaction = TRANSFER`, và dữ liệu lưu phải route theo `TRANSFER`.

## API tồn nguồn cho UI

`POST /inv-header/transfer/source-availability` được gọi sau khi UI chọn hàng
hóa, kho nguồn và vị trí nguồn. Nhà máy được suy ra từ kho. `locationId` bắt
buộc với nhà máy quản lý vị trí và phải để trống với nhà máy quản lý theo kho.

Endpoint này cũng hỗ trợ chọn dần trên cùng URL: nếu payload mới chỉ có
`itemCode/itemId` hoặc thêm `siteCode/siteId`, API trả danh sách các nguồn phù
hợp như `source-options`; khi đã có kho/vị trí, API giữ response object snapshot
chính xác để tương thích caller hiện tại.

Ba API nguồn đều chấp nhận code hoặc ID: `itemCode/itemId`,
`warehouseCode/warehouseId`, `locationCode/locationId`. Code được chuẩn hóa chữ
hoa và ưu tiên resolve; nếu truyền đồng thời code và ID thì hai giá trị phải trỏ
đúng cùng một bản ghi trong tenant. `locationCode/locationId` có thể tự suy ra
kho, nên FE không bắt buộc gửi lại kho khi đã chọn vị trí.

`siteCode/siteId` được dùng làm điều kiện lọc khi UI mới chọn nhà máy. Với API
batch, dòng chỉ có `itemCode + siteCode` được tự động route sang source-options
và bung thành các kho/vị trí phù hợp; không còn bị validation nguồn exact chặn.
API `source-availability` không còn bắt buộc kho/vị trí tại bước mới chọn item;
nó chỉ trả object chính xác khi payload đã xác định được một nguồn.

Màn hình có nhiều dòng dùng `POST /inv-header/transfer/source-availabilities`
với một mảng tối đa 200 phần tử. Kết quả giữ nguyên thứ tự request và mỗi phần
tử vẫn trả đầy đủ trường `lots`. FE nên truyền `checkId` của dòng để ghép kết
quả ổn định khi thêm, xóa hoặc sắp xếp dòng.

```json
[
  {
    "checkId": -1001,
    "invHeaderId": null,
    "itemCode": "IP_ZIMJI_001",
    "warehouseCode": "WH_HP_01",
    "locationId": null,
    "unit": "BAO"
  },
  {
    "checkId": -1002,
    "invHeaderId": null,
    "itemId": 643885243717377,
    "warehouseId": 677102509389056,
    "locationId": null,
    "unit": "THUNG"
  }
]
```

```json
{
  "checkId": -1001,
  "invHeaderId": null,
  "itemCode": "IP_ZIMJI_001",
  "warehouseCode": "WH_HP_01",
  "locationId": null,
  "unit": "BAO"
}
```

- `invHeaderId` chỉ truyền khi sửa phiếu để không trừ lượng pending của chính
  phiếu đang mở.
- Mọi nguồn hợp lệ đều trả đủ `itemId/code/name`, `siteId/code/name`,
  `warehouseId/code/name` và `locationId/code/name`. Ba trường location cùng
  `null` khi nhà máy quản lý tồn theo kho.
- `lotAvailableBeforePendingBase` là tồn vật lý trên các lô.
- `pendingTransferBase` là lượng SOURCE của phiếu trạng thái chờ xử lý.
- `lotAvailableBase = max(lot.available - pending, 0)` cộng theo các lô.
- `warehouseOnHandBase` là tồn vật lý của `item_warehouse`.
- `warehouseAllocatedBase` là tổng giữ chỗ; `warehouseAllocatedSoBase` và
  `warehouseAllocatedGiBase` cho biết phần giữ theo SO/GI.
- `warehouseAvailableBase` là tồn kho có thể sử dụng sau giữ chỗ, theo invariant
  `available = onHand - allocated`.
- `warehouseHeldBase = max(onHand - available, 0)` được trả riêng để UI phát
  hiện dữ liệu giữ thực tế lệch với cột `allocated`.
- Tồn cấp kho và tồn cấp vị trí là hai bucket độc lập. Khi `locationId` rỗng,
  API chỉ đọc bản ghi `location_id IS NULL/0`; khi có `locationId`, API chỉ đọc
  đúng vị trí đó và không cộng dồn các vị trí lên kho cha.
- `warehouseAvailableAfterPendingBase = max(warehouseAvailableBase - pendingTransferBase, 0)`.
- `transferableAvailableBase = min(lotAvailableBase, warehouseAvailableAfterPendingBase)`.
- Các trường `*ByUnit` được quy đổi bằng cùng đồ thị đơn vị với bước lưu
  TRANSFER; `transferableAvailable` là số tối đa theo `selectedUnit` để UI kiểm
  tra ô số lượng.
- `lotSelectionRequired=true` khi item quản lý lô và phương pháp giá là `LOT`
  hoặc `MANUAL_SPECIFIC_COST`. Các trường hợp khác backend tự phân bổ theo thứ
  tự FIFO/LIFO/FEFO đã cấu hình.

API này chỉ là snapshot hỗ trợ nhập liệu. Khi gửi duyệt và phê duyệt, backend
vẫn khóa Redis và kiểm tra lại tồn kho/tồn lô để chống hai người xử lý đồng thời.

## Phân bổ và phê duyệt một dòng qua nhiều lô

Với item quản lý lô và pricing method `LOT` hoặc `MANUAL_SPECIFIC_COST`, người
dùng chọn đích danh một lô nguồn. Ví dụ chọn LOT-1, điều chuyển 12 đơn vị với
đơn giá lô 125: `inv_transaction.lotId = LOT-1`, `unitCost = 125`,
`totalAmount = 1.500`; hệ thống sinh đúng một cặp SOURCE/TARGET có lượng 12.
TARGET giữ `lotId = 0` trước duyệt và nhận ID lô đích sau duyệt. Toàn bộ bước
tính tồn và history bên dưới vẫn dùng chung, chỉ khác số phần phân bổ là một.

Một `inv_transaction` không chỉ định lô có thể được tự động phân bổ qua nhiều
lô nguồn theo pricing method. Mỗi phần phân bổ sinh đúng một cặp
`lot_transaction` SOURCE/TARGET có cùng `refCode`; TARGET giữ `lotId = 0` trước
khi duyệt và được cập nhật bằng ID lô đích thực tế trong lúc phê duyệt.
Số cặp phụ thuộc số lớp lô thực tế, không bị giới hạn ở ba cặp: 20 lớp tạo 40
dòng, 100 lớp tạo 200 dòng. Invariant trước persistence yêu cầu mỗi `refCode`
có đúng một SOURCE và một TARGET cùng số lượng; thiếu hoặc lệch một vế thì toàn
bộ thao tác bị từ chối, không lưu dở dang.

Ví dụ điều chuyển 50 đơn vị theo FIFO:

| Lớp lô nguồn | Số lượng lấy | Đơn giá lô | Giá trị |
|---|---:|---:|---:|
| LOT-1 | 10 | 100 | 1.000 |
| LOT-2 | 15 | 200 | 3.000 |
| LOT-3 | 25 | 300 | 7.500 |
| Tổng | 50 | 230 (bình quân gia quyền) | 11.500 |

Kết quả lưu là một `inv_transaction` và ba cặp, tức sáu
`lot_transaction`. Khi duyệt:

- Mỗi lô nguồn giảm đúng phần đã phân bổ; mỗi lớp tạo/cộng đúng lô đích và sinh
  một `lot_history` nguồn cùng một `lot_history` đích.
- `item_warehouse` được cập nhật theo từng lớp để giữ trace lot; tương ứng có
  ba history nguồn và ba history đích trong ví dụ.
- `item_site` được gom theo `source item_site + target item_site +
  inv_transaction`, sau đó mới cập nhật một lần mỗi vế cho tổng 50. Nguồn chỉ
  giảm số lượng và giữ nguyên average cost; đích tính lại WAC bằng
  `(giá trị tồn đích cũ + 11.500) / (số lượng đích cũ + 50)`.
- `inv_transaction.totalAmount = 11.500` và `unitCost = 11.500 / 50 = 230`,
  khớp với giá trị dùng để tính WAC đích. Các cặp lot vẫn giữ đơn giá từng lớp
  để truy vết.

Việc gom `item_site` là bắt buộc: không được cập nhật riêng ba lần theo từng
lô, vì cách đó vừa sinh history lặp vừa có thể làm WAC đích phụ thuộc thứ tự
xử lý. Nếu nguồn và đích cùng pricing bucket, hai vế giảm/tăng cân nhau và
không làm thay đổi số lượng hay giá bình quân của bucket đó.

### Chọn nguồn từng bước

`POST /inv-header/transfer/source-options` phục vụ lúc UI chưa chọn đủ nguồn và
trả tối đa `limit` tổ hợp chính xác:

- Chỉ `itemId`: trả hàng đó theo các kho/vị trí đang có dữ liệu tồn.
- Chỉ `warehouseId`: trả các hàng hóa theo vị trí trong kho.
- `itemId + warehouseId` chưa có vị trí: nếu nhà máy quản lý vị trí thì bung
  theo từng vị trí; nếu quản lý theo kho thì trả một dòng cấp kho.
- Chỉ `locationId`: tự suy ra kho và trả các hàng tại vị trí đó.
- Khi có `unit`, bắt buộc có `itemId`; nếu chưa chọn item, mỗi kết quả dùng đơn
  vị gốc riêng của hàng hóa.

```json
{
  "checkId": -1001,
  "invHeaderId": null,
  "itemCode": "IP_ZIMJI_001",
  "warehouseCode": null,
  "locationCode": null,
  "unit": "BAO",
  "limit": 100
}
```

Danh sách ứng viên được hợp nhất từ `item_warehouse` và `lot_master`. Vì vậy
nguồn vẫn xuất hiện khi chỉ một trong hai bảng còn tồn, giúp UI hiển thị và đối
chiếu trường hợp tồn kho với tồn lô không khớp. Mỗi phần tử kết quả có cùng
contract với API availability, bao gồm chi tiết `lots` và cấu phần giữ chỗ kho.

### Bulk summary cho phiếu lớn

`POST /inv-header/transfer/source-availabilities/bulk` nhận tối đa 10.000 dòng
nguồn chính xác. Endpoint này dành cho trường hợp màn hình đang giữ toàn bộ danh
sách giao dịch nhưng cần cập nhật snapshot tồn một lần:

```json
{
  "invHeaderId": 69285,
  "rows": [
    {
      "checkId": -1001,
      "itemCode": "IP_ZIMJI_001",
      "warehouseCode": "WH_HP_01",
      "unit": "BAO"
    }
  ]
}
```

- Mỗi dòng phải có item và kho hoặc vị trí. Luồng chọn dần vẫn dùng
  `source-options`.
- Code/ID được resolve theo batch và kiểm tra cùng tenant như API chi tiết.
- Các dòng trùng `item + site + warehouse + location` chỉ đọc tồn/lô một lần.
- Nguồn duy nhất được chia chunk 500; tham chiếu và lot ID chia chunk 1.000.
- Response giữ đúng thứ tự bằng `rowIndex` và `checkId`.
- Dòng sai trả `valid=false` cùng `infoMessages`; các dòng hợp lệ khác vẫn có
  kết quả.
- Response chỉ chứa summary theo đơn vị gốc và `selectedUnit`, không lặp danh
  sách `lots`. Khi cần xem lô, gọi API availability chi tiết cho riêng dòng.
- `uniqueSourceCount` cho biết số nguồn thực tế sau khi gom trùng, dùng để theo
  dõi tải của request.

Bulk API là snapshot read-only và không khóa Redis. Gửi duyệt/phê duyệt vẫn đọc
lại giao dịch từ database, gom nhu cầu và khóa Redis trước khi kiểm tra tồn.
