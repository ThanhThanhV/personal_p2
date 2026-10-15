# WAC Migration

> Cập nhật 2026-10-15: các bảng làm việc của package migrate dùng hậu tố
> `_migrate`. Sáu bảng chuẩn vẫn là `item_site`, `item_site_history`,
> `item_warehouse`, `item_warehouse_history`, `lot_master`, `lot_history`.
> Flyway `V20261015_01__rename_inventory_work_tables_to_migrate.sql` đổi tên
> bảng `_v2` đã có và giữ dữ liệu; nếu cả hai tên cùng tồn tại thì chặn để đối soát.
> URL `/wac/merge-v2`, tên class/DTO và key JSON có V2 được giữ tương thích;
> các SQL chỉ dùng bảng `_migrate`. `targetTable` là nhãn cũ không chọn bảng;
> chỉ `useProd=true` mới chọn bảng gốc trong WAC, merge mặc định `check=true`.

Tài liệu này mô tả luồng tính lại giá vốn bình quân di động (Weighted Average Cost - WAC)
trong `WacMigrationService`.

## 1. Phạm vi dữ liệu

Luồng xử lý dữ liệu theo `company_id`, `item_id` và phạm vi `site_id` do cấu hình quyết định:

- `inv_header`, `inv_transaction`: nguồn chứng từ nhập/xuất.
- `item_exchange`: hệ số quy đổi đơn vị.
- `item_site`, `item_site_history`: tồn và lịch sử WAC tại site.
- `lot_transaction`: giá xuất theo lô; chỉ cập nhật dòng có `status = 5`.

Mặc định API làm việc với `item_site_migrate` và `item_site_history_migrate`. Chỉ sử dụng
`useProd = true` sau khi đã chạy và đối soát thành công trên migrate.

## 2. Phạm vi tính giá theo cấu hình

Trước khi quét chứng từ, service đọc bản ghi active mới nhất trong bảng `config` theo:

- `company_id` của request.
- `type = 'item_site'`.
- Giá trị JSON tại `config.type`.

Quy tắc áp dụng:

- `{"type":"SITE"}`: tính WAC riêng từng site và lưu `item_site.site_id` thực tế.
- `{"type":"COMPANY"}`: gộp giao dịch của tất cả site theo item và lưu tại
  `item_site.site_id = 0`.
- Nếu thiếu cấu hình hoặc giá trị không phải `SITE`, mặc định sử dụng `COMPANY`,
  đồng nhất với `ConfigService` hiện hữu.

Ở chế độ `COMPANY`, bộ lọc `siteIds` không được dùng để tính giá một phần vì điều đó
sẽ tạo giá công ty không đầy đủ. Mọi GR/GI của item thuộc company đều tham gia replay.

## 3. Quy đổi số lượng

Không sử dụng `inv_transaction.base_quantity` vì dữ liệu cũ có thể không được ghi nhận.
Số lượng chuẩn được tính từ `inv_transaction.quantity`:

1. Nếu `inv_transaction.unit` bằng `item_site.unit`, giữ nguyên `quantity`.
2. Nếu có chiều quy đổi trực tiếp trong `item_exchange`:

   `convertedQuantity = quantity * directRate`

3. Nếu chỉ có chiều quy đổi ngược:

   `convertedQuantity = quantity / reverseRate`

4. Nếu khác đơn vị nhưng không có hệ số hợp lệ, dừng và rollback toàn bộ transaction.

Khi có nhiều cấu hình trùng nhau, sử dụng bản active (`status = 1`) có
`modified_date` mới nhất, sau đó ưu tiên `id` lớn nhất.

## 4. Khóa tính toán

Giá nhập và số lượng được tổng hợp bằng khóa:

`(inv_header_id, item_site_id)`

Không sử dụng riêng `site_id` vì một chứng từ tại cùng site có thể chứa nhiều item.
Với cấu hình `COMPANY`, `item_site_id` trong khóa luôn trỏ đến bản ghi item-site có
`site_id = 0`, vì vậy giao dịch từ nhiều site được replay chung theo item.

## 5. Replay lịch sử WAC

Các dòng `item_site_history` được nhóm theo `item_site_id` và chạy theo:

`COALESCE(item_site_history.create_date, inv_header.create_date) ASC, history.id ASC`

Trạng thái ban đầu của mỗi item-site:

- `available = 0`
- `runningTotalAmount = 0`
- `averageCost = 0`

### 5.1. Nhập kho - INCREASE

Với số lượng chuẩn `q` và đơn giá nhập `c`:

- `availableNew = availableOld + q`
- `runningAmountNew = runningAmountOld + q * c`
- `averageCostNew = runningAmountNew / availableNew`

`last_cost` và `standard_cost` nhận đơn giá nhập gần nhất lớn hơn 0.

### 5.2. Xuất kho - DECREASE

Phiếu GI sử dụng WAC tại đúng thời điểm phát sinh:

- `c = averageCostOld`
- `availableNew = availableOld - q`
- `runningAmountNew = runningAmountOld - q * c`

Giá GI đã duyệt được đồng bộ từ dòng history tương ứng, không sử dụng
`item_site.average_cost` cuối kỳ. GI chờ duyệt (`status = 2`) có thể sử dụng WAC hiện tại.

Nếu replay làm `available < 0`, hệ thống dừng và rollback để không ghi dữ liệu WAC sai.

### 5.3. Điều chuyển TRANSFER

Migration chỉ nhận nghiệp vụ `TRANSFER`. Khi
`rebuildFromHeader = true`, movement điều chuyển được dựng từ
`lot_transaction`, không dựng từ riêng `inv_transaction`, vì chỉ các cặp lot mới
có đủ site SOURCE/TARGET và vẫn đúng khi một transaction phân bổ qua nhiều lô.

- SOURCE là movement xuất: giảm số lượng và giá trị theo WAC đang chạy; không
  tính lại `average_cost` nguồn, kể cả khi chuyển hết tồn.
- TARGET là movement nhập: mỗi `inv_transaction` tổng hợp
  `quantity * COALESCE(unit_cost_at_time, unit_cost)` của toàn bộ TARGET lot,
  sau đó tính lại WAC đích. Snapshot `unit_cost_at_time` được ưu tiên vì đây là
  giá vốn bất biến tại thời điểm phê duyệt.
- Một transaction qua 3, 20 hoặc 100 lô vẫn chỉ đóng góp đúng tổng quantity và
  amount của các cặp TARGET; không nhân quantity theo số history hoặc số lot.
- Phiếu có nhiều transaction cùng item/site vẫn replay từng transaction theo
  đúng giá riêng và đúng thứ tự history; giá bình quân header/item-site chỉ là
  fallback cho history legacy không còn transaction ID.
- Nếu SOURCE và TARGET cùng pricing bucket (cùng site theo scope SITE, hoặc mọi
  điều chuyển theo scope COMPANY), hai movement phải cân nhau và dùng WAC hiện
  tại để giữ nguyên số lượng, giá trị và WAC của bucket. Chỉ tồn kho/vị trí/lô
  thay đổi, không tạo một lần nhập WAC giả.
- History rebuild giữ hai chiều `DECREASE`/`INCREASE` và `transaction_ids` lấy
  từ `lot_transaction.inv_transaction_id`.
- Thiếu snapshot lẫn `unit_cost`, giá âm hoặc tổng lượng TARGET không dương sẽ
  dừng toàn bộ migration; không mặc định giá TRANSFER về 0.

### 5.4. Ma trận chiều và giá trị WAC

| Nhóm | Giá trị nhận diện ở `transaction` hoặc `trans_type` | Command | Cách xử lý giá trị tồn |
|---|---|---|---|
| Nhập | `GR`, `GR-*`, `INV-GR`, `SR` | `INCREASE` | Cộng `total_amount`, tính lại WAC |
| Xuất | `GI`, `GI-*`, `INV-GI`, `SI` | `DECREASE` | Trừ theo WAC tại thời điểm xuất, giữ WAC nếu còn tồn |
| Điều chỉnh tăng | `ADJ-IN` | `INCREASE` | Cộng đúng giá trị điều chỉnh, tính lại WAC |
| Điều chỉnh giảm | `ADJ-OUT` | `DECREASE` | Trừ đúng giá trị điều chỉnh, tính lại WAC phần còn lại |
| Trả nhà cung cấp | `GI-RET` | `DECREASE` | Trừ giá gốc lô trả và tính lại WAC phần còn lại |
| Điều chuyển | `TRANSFER` | Theo `lot_transaction.ref_type` | SOURCE trừ theo WAC; TARGET cộng giá trị mang sang |

`DOCUMENT-CANCEL` đảo chiều command của chứng từ gốc. Riêng `GI-RET` được giữ
theo hành vi nghiệp vụ/runtime hiện tại là xuất trả nhà cung cấp, dù danh sách
constant legacy từng xếp loại này vào inbound.

`GI-RET` và `ADJ-OUT` theo `MANUAL_SPECIFIC_COST` lấy giá trị giảm tồn từ
`SUM(lot_transaction.quantity * COALESCE(unit_cost_at_time, unit_cost))`. Migration
dừng và rollback nếu thiếu cặp lot hoặc thiếu snapshot giá, vì dùng
`inv_transaction.total_amount` trong hai trường hợp này có thể làm sai giá trị tồn.

Kết quả dry-run trả thêm `inventoryAmountAfterReplay` để đối chiếu đồng thời ba
bất biến: số lượng cuối kỳ, giá trị tồn cuối kỳ và `average_cost`. Phép chia WAC
dùng `DECIMAL128`; khi đối chiếu tiền/WAC phải dùng `differenceTolerance` thay vì
so chuỗi thập phân tuyệt đối.

## 6. Phiếu hủy

- Chỉ header đã duyệt `status = 1` được replay. Header `status = 4` là phiếu nháp
  bị hủy, chưa tác động tồn kho và phải bị loại.
- Phiếu hủy nghiệp vụ là một header đã duyệt `status = 1`, có
  `ref_type = DOCUMENT-CANCEL` và `ref_code` trỏ tới mã phiếu gốc.
- Phiếu gốc được nhận diện thêm bằng `canceled = true`; vẫn thuộc timeline nếu
  header của nó là `status = 1`.
- Trạng thái dòng `inv_transaction`, `lot_transaction`, `inv_accounting` chưa
  đồng nhất; migration chỉ loại dòng `status = 0` và để header quyết định phiếu
  có được đưa vào nghiệp vụ hay không.
- GR hủy tạo chiều `DECREASE`.
- GI hủy tạo chiều `INCREASE`.
- Chỉ ghép cặp khi `ref_code` khớp chính xác với `code` của phiếu gốc.
- Đơn giá hoàn lấy từ phiếu gốc.

## 7. Audit và version

Đối với `item_site_history` production, audit nghiệp vụ lấy theo `inv_header`:

- `create_by = inv_header.create_by`
- `create_date = inv_header.create_date`
- `update_by = inv_header.update_by`

Nếu header thiếu dữ liệu mới fallback về history/transaction cũ.

Riêng `item_site_history_migrate`, dữ liệu rebuild/migration luôn ghi `create_by = 'system'` và
`update_by = 'system'` để phân biệt rõ dữ liệu kiểm thử được hệ thống tái tạo.

Mọi bảng được migration cập nhật đều sử dụng:

- `modified_date = NOW()`
- `version = COALESCE(version, 0) + 1`

Nhờ đó có thể xác định chính xác bản ghi vừa được cập nhật bởi lần migration gần nhất.

## 8. Dry run và rebuild V2

Hai chiến lược replay được tách biệt:

- `rebuildFromHeader = true`: dựng lại movement từ các phiếu hợp lệ (`inv_header`,
  `inv_transaction`, `lot_transaction`), dùng `inv_header.trans_date` làm trục thời gian.
- `rebuildFromHeader = false`: giữ nguyên quantity, command và audit time của history;
  replay theo `history.trans_date`, fallback `history.create_date`.
- Cả hai chế độ đều tính lại từ đầu timeline liên quan, kiểm tra âm trước khi cập nhật
  history và master. Khi truyền `months`, các tháng trước vẫn được đọc làm nền số dư,
  nhưng chỉ history từ tháng nhỏ nhất được yêu cầu trở đi mới được cập nhật.

- `check = true`: chỉ đọc và tính toán, không seed, delete, rebuild hoặc update dữ liệu.
- `rebuildFromHeader = true`: xóa và dựng lại dữ liệu V2 của đúng `company_id` hiện tại.
- Khi `rebuildFromHeader = true`, ITEM_SITE luôn được dựng trực tiếp từ `inv_header` và
  `inv_transaction`; không copy `item_site_history` production sang V2. `available` của history
  và master V2 được ghi từ số dư replay.
- Khi `rebuildFromHeader = false`, replay giữ nguyên `available` đã lưu, ngoại trừ history GR
  `DOCUMENT-CANCEL` có `DECREASE` và `available < 0`: V2 được sửa về số dư replay không âm.
  Việc ghép phiếu dùng `ref_code`, không phụ thuộc phiếu gốc có ghi được `canceled = true` hay không.
- Không tác động dữ liệu V2 của tenant khác.
- Lỗi seed/rebuild không bị bỏ qua; transaction sẽ rollback.

## 9. Trình tự chạy đề nghị

1. Chạy `check = true`, `useProd = false`.
2. Sửa toàn bộ lỗi thiếu cấu hình `item_exchange` hoặc âm tồn.
3. Chạy `check = false`, `useProd = false`, có thể kết hợp `rebuildFromHeader = true`.
4. Đối soát tối thiểu các chuỗi:
   - GR → GI.
   - GR → GI → GR → GI.
   - GR → cancel GR.
   - GI → cancel GI.
   - Giao dịch có đơn vị khác base unit.
5. So sánh `item_site`, `item_site_history`, `inv_transaction`, `lot_transaction`
   và `inv_header.total_amount`.
6. Chỉ sau khi kết quả V2 đúng mới chạy `useProd = true`.

## 10. Hai bước cập nhật WAC và ảnh hưởng tới báo cáo

Việc sửa lịch sử WAC và việc sửa giá vốn trên chứng từ GI là hai bước độc lập.
Chạy riêng bước 1 chưa đủ để thay đổi số tiền nhập/xuất mà báo cáo đang đọc.

| Bước | API | Dữ liệu được cập nhật | Ảnh hưởng tới báo cáo |
| --- | --- | --- | --- |
| 1 | `POST /migrate-data/wac/recalculate-history` | `item_site[_migrate]`, `item_site_history[_migrate]` | Sửa lịch sử tồn và WAC; chưa sửa số tiền trên chứng từ GI |
| 2 | `POST /migrate-data/gi/recalculate-cost` | Giá vốn GI, `lot_transaction`, `inv_transaction`, accounting liên quan và tổng `inv_header.total_amount` theo phạm vi API | Báo cáo nhận giá trị xuất mới sau khi dữ liệu nguồn đã được đồng bộ |

`inventory-report-by-site` tính số tiền nhập/xuất từ dữ liệu chứng từ. Vì vậy, sau khi
đối soát bước 1 thành công, phải chạy bước 2 rồi mới kiểm tra lại báo cáo. Riêng trường
hợp số lượng tồn cuối kỳ bằng `0`, lớp báo cáo chuẩn hóa giá trị tồn cuối kỳ về `0` để
không hiển thị sai số làm tròn `-1` hoặc `+1`.

Không sửa trực tiếp `+1` hoặc `-1` vào một dòng DB. Sai số này thường xuất hiện do
`quantity * unit_cost` với `unit_cost` đã bị làm tròn. Cần replay lịch sử theo thời gian
và đồng bộ lại toàn bộ chuỗi history → GI → accounting → header.

### 10.1. API quét chênh lệch trước khi sửa

```http
POST /migrate-data/wac/check-differences
cid: 8399534749773824
uid: system
Content-Type: application/json
```

API luôn ép `check = true`, chỉ đọc và không cập nhật DB. Có thể bỏ trống `targets`,
`itemIds` và `siteIds` để quét toàn company theo phạm vi cấu hình WAC.

```json
{
  "key": "vip.hieuboy",
  "targets": [
    { "itemId": 1753518093597543, "siteId": 656148975712000 }
  ],
  "useProd": false,
  "targetTable": "migrate",
  "differenceTolerance": 0.000001,
  "maxDifferenceDetails": 100
}
```

Kết quả chỉ chứa item/site có chênh lệch và cung cấp:

- `averageCostBefore`, `averageCostAfter`, `difference` ở cấp item-site.
- `historyDifferenceCount`, `firstDifference`, `historyDifferences`.
- Mỗi history có giá đang lưu, giá replay, mức lệch, tồn trước/sau, số lượng,
  `historyId`, `invHeaderId`, mã/loại/ngày phiếu và `transactionIds`.
- Nếu một item bị âm tồn khi replay, API đưa lỗi vào `replayErrors` và tiếp tục quét
  các item/site còn lại; `totalReplayErrors` là tổng lỗi của toàn bộ lần quét.
- `maxDifferenceDetails = null` hoặc `<= 0`: trả toàn bộ history lệch; giá trị dương
  dùng để giới hạn dung lượng phản hồi nhưng tổng số lệch vẫn nằm ở
  `historyDifferenceCount` và `historyDifferencesTruncated`.

Nếu chỉ muốn kiểm tra dữ liệu production mà tuyệt đối không ghi, dùng `useProd = true`
với API check này. Không dùng `recalculate-history` với `check = false` cho mục đích quét.

### 10.2. Payload mẫu cho nhiều cặp item/site

Chạy dry-run trên migrate trước:

```http
POST /migrate-data/wac/recalculate-history
cid: 8399534749773824
uid: system
Content-Type: application/json
```

```json
{
  "key": "vip.hieuboy",
  "targets": [
    { "itemId": 1753518093597543, "siteId": 656148975712000 },
    { "itemId": 1753518093597081, "siteId": 656148975712000 },
    { "itemId": 569871455304960, "siteId": 656148975712000 }
  ],
  "check": true,
  "useProd": false,
  "targetTable": "migrate",
  "rebuildFromHeader": false
}
```

Thứ tự thực hiện:

1. Gọi `recalculate-history` với `check = true`.
2. Xử lý lỗi âm tồn, thiếu `item_exchange`, sai đơn vị hoặc lịch sử hủy chưa ghép được.
3. Gọi lại với `check = false` để ghi vào V2.
4. Đối soát `item_site_migrate` và `item_site_history_migrate`.
5. Gọi `/migrate-data/gi/recalculate-cost` với cùng `targets`, `check = false`,
   `useProd = false`, `targetTable = "v2"`.
6. Gọi lại `/report/inventory-report-by-site` để kiểm tra số lượng và giá trị.
7. Chỉ chuyển sang `useProd = true` sau khi V2 đã đúng.

### 10.3. Checklist đối soát dữ liệu

Với từng cặp `(itemId, siteId)`, cần kiểm tra:

- History được sắp theo `create_date`, sau đó `history.id`; mỗi dòng có `old_data`,
  `transaction_ids`, `inv_header_id`, `available` và `average_cost` đúng thời điểm.
- GR `INCREASE`, GI `DECREASE`, GR hủy `DECREASE`, GI hủy `INCREASE` được replay
  đúng chiều và không tạo tồn âm.
- Tổng số lượng cuối của history khớp `item_site`; WAC cuối khớp số tiền tồn đang chạy.
- Giá GI đã duyệt lấy từ history đúng thời điểm, không lấy WAC cuối kỳ hiện tại.
- `inv_transaction.total_amount`, accounting và `inv_header.total_amount` khớp nhau.
- Nếu tổng số lượng tồn cuối bằng `0`, tổng giá trị tồn cuối trên báo cáo phải bằng `0`.

### 10.4. UTF-8

Các file tài liệu và mã nguồn phải lưu bằng UTF-8. Khi đọc bằng PowerShell, dùng:

```powershell
Get-Content docs/migration/WAC_MIGRATION.md -Encoding utf8
```

Kiểm tra PostgreSQL:

```sql
SHOW server_encoding;
SHOW client_encoding;
```

Cả hai nên trả về `UTF8`. Chuỗi hiển thị dạng `Tá»“n` trong terminal thường do client
đọc sai encoding, không nhất thiết dữ liệu trong DB đã bị hỏng.

## 11. Các case cần bổ sung khi có dữ liệu thực tế

Phạm vi replay hiện đã xử lý toàn bộ ma trận GR/SR/GI/SI/ADJ và TRANSFER V2 ở
mức code cùng unit test. Các nghiệp vụ dưới đây vẫn cần thêm dữ liệu thực tế để
đối chiếu toàn bộ quan hệ chứng từ và history:

- `ADJ IN`: điều chỉnh tăng tồn và tính lại WAC.
- `ADJ OUT`: điều chỉnh giảm tồn theo WAC tại đúng thời điểm.
- Hủy ADJ: chưa thuộc phạm vi hiện tại; TRANSFER chưa hỗ trợ nghiệp vụ hủy.
- ADJ có đơn vị giao dịch khác đơn vị cơ sở.
- Nhiều giao dịch có cùng `create_date`, cần khóa sắp xếp ổn định để replay xác định.
- Giao dịch có allocated: `onHand` luôn là tồn thực tế; `available` là tồn khả dụng và
  phải thỏa `available = onHand - allocated`. Không dùng `available` thay `onHand` khi
  tính tồn thực tế.

Khi có dữ liệu mẫu ADJ/TRANSFER, trước khi sửa thuật toán phải tự đọc và đối chiếu tối thiểu:

1. `inv_header` và `inv_transaction` của cả chứng từ nguồn/đích hoặc chứng từ gốc/hủy.
2. `item_site_history`, `item_warehouse_history`, `lot_history` và `lot_transaction`.
3. Các trường liên kết như `ref_type`, `ref_code`, `inv_header_id`, `transaction_ids`,
   source/target site, warehouse, lot và đơn vị quy đổi.
4. `inv_accounting` và tổng `inv_header.total_amount` trước/sau nghiệp vụ.
5. Ảnh hưởng độc lập lên `onHand`, `allocated`, `available`, WAC và giá trị tồn kho.

Không suy diễn cấu trúc ADJ/TRANSFER từ GR/GI và không cập nhật production khi chưa chạy
dry-run, replay V2 và đối soát được chuỗi dữ liệu thực tế. Khi bổ sung xử lý, phải thêm
test riêng cho từng chiều tăng/giảm, source/target, phiếu hủy và quy đổi đơn vị.

## 12. Kiểm thử

Chạy bộ test migration:

```powershell
.\gradlew.bat :service:test --tests "com.xdp.inv.migrate.*"
```

Kiểm tra định dạng diff:

```powershell
git diff --check
```
