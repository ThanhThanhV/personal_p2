# Chuyển đổi dữ liệu Item/lô/HSD bằng API

Cập nhật: 2026-10-15. Code: `com.xdp.inv.migrate.service.expiry`.
Toàn bộ bước vận hành nằm trong tài liệu source này. Không cần chạy SQL backfill,
không cần mở scm-docs. SQL vẫn giữ DDL chuẩn và đổi tên bảng. API /schema có thể
kiểm tra/bổ sung schema HSD thiếu theo danh sách cố định; /sync chỉ backfill dữ liệu.

## 1. Chạy theo thứ tự

1. Thử trên bản sao staging. Backup DB; dừng writer Item/GR/import/sync/callback,
   drain consumer trước cutover. API không tự dừng các writer hoặc xóa cache.
2. Deploy schema/code. `V20261014_04` của gói đang chuẩn bị triển khai chỉ giữ DDL,
   không kiểm tra dữ liệu cũ ở startup để API có thể khởi động. DB đã có NOT NULL
   cho flag vẫn giữ. DB cũ còn nullable được chuẩn hóa qua API, runtime vẫn chặn
   cấu hình hiệu lực sai/null. `expiry_policy_version` vẫn được phép NULL, đọc là 1.
3. Chạy `/schema` với `check=true`. Nếu thiếu phần HSD có `repairable=true`, gọi
   `/schema` với `check=false`, `writesPausedConfirmed=true`; chỉ tiếp tục khi
   `ready=true`. Schema dùng chung nên dừng writer của **mọi company** trong bước này.
   Nếu có lỗi không tự sửa được, không DDL gì và cần đối soát trước.
4. Chạy API `/sync` với `check=true` từ hai cursor 0, đến `completed=true`, giữ lại mọi
   `issues`/`actions` của từng batch. Sửa blocker theo dữ liệu có căn cứ.
5. Chạy ghi từ **hai cursor 0**, `check=false`, `writesPausedConfirmed=true`;
   giữ nguyên hai throughId của lượt cutover và tiếp tục bằng cursor từ response.
6. Sau khi ghi hết company, chạy **check lại từ hai cursor 0** đến hết phạm vi.
   `blockedRows=0` chưa đủ: phải không còn action cần ghi
   (`RESTORE_ITEM`, `CREATE_CURRENT_HISTORY`, `LEGACY_SNAPSHOT`, `RESTORE_SNAPSHOT_VERSION`).
7. Hoàn tất mọi company, chạy DDL cuối tại
   `service/src/main/resources/db/manual/item-expiry-finalize-schema.sql`: SELECT
   kiểm tra flag NULL phải rỗng, rồi chạy khối BEGIN...COMMIT để SET NOT NULL flag.
   Đây chỉ là DDL, không backfill; version vẫn nullable. Còn NULL thì DDL từ chối,
   tiếp tục xử lý dữ liệu bằng API. DB đã có NOT NULL chạy lại vẫn hợp lệ.
8. Tổng hợp cảnh báo header để đối soát riêng; làm mới cache/restart các instance,
   smoke phiếu cũ/mới và lô AUTO/MANUAL rồi mở writer. Mỗi company chạy riêng.

**Flyway checksum:** không sửa baseline `V20261012_01` hoặc `V20261014_03`.
Trước rollout đối chiếu `flyway_schema_history`: nếu môi trường đã áp một bản
`V20261014_04` khác, cần kế hoạch xử lý checksum riêng được review; không tự repair
hoặc sửa lịch sử Flyway qua API. Chưa chạy migration lên DB công ty/production.

## 2. API và payload

### Chuẩn bị schema trước dữ liệu

`POST /migrate-data/item-expiry/schema`, dùng cùng authentication, quyền CREATE,
headers cid/uid và migration key như `/sync`.

Kiểm tra (không DDL/DML, không khóa bảng):

```json
{"key":"<migration-key>","check":true}
```

Nếu chỉ thiếu thành phần API bổ sung được, chạy một lần trong maintenance window:

```json
{"key":"<migration-key>","check":false,"writesPausedConfirmed":true}
```

Kết quả có `ready`, `blocked`, `changed`, `actions`, `issues`.
Ví dụ chẩn đoán khi thiếu cột:

```json
{
  "check": true,
  "ready": false,
  "blocked": true,
  "changed": false,
  "actions": [],
  "issues": [{
    "table": "item",
    "object": "expiry_days",
    "action": "MISSING_COLUMN",
    "repairable": true,
    "message": "Bổ sung cột HSD nullable, giữ nguyên dữ liệu cũ."
  }]
}
```

- Schema đủ: `ready=true`, chạy lại `changed=false`, không thực thi DDL.
- Có bất kỳ issue `repairable=false`: không thực thi DDL nào, trả nguyên lỗi.
- Đọc metadata bằng hai query theo tập, vòng lặp chỉ tra map; DDL lấy từ resource
  cố định `service/src/main/resources/db/manual/item-expiry-prepare-schema.sql`.
- Cho phép bổ sung bốn cột HSD Item, NSX/HSD dòng nhập, NSX lot_master và bảng
  lot_master_migrate đã có, NSX/HSD lot_catalog; tất cả cột thêm ban đầu nullable.
  Sau đó đặt DEFAULT false/1 cho lần INSERT sau và giữ policy version nullable.
  Không backfill dữ liệu khi thêm cột, không ngầm tắt HSD của Item cũ.
- Nếu thiếu toàn bộ `item_expiry_policy_history`: tạo bảng history chuẩn **trống**
  và unique(company_id,item_id,policy_version). `/sync` tạo history hiện tại có căn cứ.
- Bổ sung index inv_transaction(company_id,id) nếu thiếu. Index/bảng history là
  object nghiệp vụ dùng lâu dài; không tạo function/procedure/trigger/temp table.
- Không tạo lại bảng gốc item/inv_header/inv_transaction/lot_master/lot_catalog bị
  thiếu, không vá history đã có nhưng thiếu cột/PK/unique, không đổi kiểu cột,
  không bỏ NOT NULL ngày/method/days. Các trường hợp này trả lỗi để đối soát.
- Kiểm tra bảng thực, PK(id), type/độ dài cột HSD, generated column, default,
  nullability, index hợp lệ và trùng tên index. Check này giới hạn schema cần cho
  HSD, không phải công cụ kiểm toán mọi trigger/constraint/schema của ứng dụng.
- DDL một transaction riêng, timeout60s, lock_timeout5s/statement_timeout55s.
  Khóa schema độc quyền chặn DDL chạy cùng batch `/sync` đang giữ khóa chia sẻ;
  hai batch khác company vẫn có thể chạy, cùng company giữ khóa riêng hiện tại.
  Check chỉ đọc không lấy advisory lock. Writer nghiệp vụ không tham gia khóa
  này nên vẫn bắt buộc dừng writer mọi company trước khi chuẩn bị schema.
- DDL lỗi/timeout: rollback toàn bộ bước schema, retry sau khi xử lý nguyên nhân.
  Bước schema commit riêng với backfill; backfill bị chặn không hoàn tác DDL đã commit.
- Không rename `_v2` sang `_migrate` qua API. Rename vẫn chạy bằng Flyway15_01.
  Không tự đánh dấu Flyway đã chạy, repair checksum hoặc chỉnh flyway_schema_history.
  Nếu bật Flyway sau khi bổ sung schema bằng API, phải đối chiếu lịch sử/version DDL
  trước rollout để tránh migration cũ ADD trùng cột. API cần service khởi động được;
  lỗi Flyway/Hibernate chặn startup phải được xử lý bằng DDL/rollout trước.

### Chuyển dữ liệu theo company

`POST /migrate-data/item-expiry/sync`

Giữ authentication và cơ chế quyền CREATE hiện tại. Truyền headers `cid`, `uid`,
`Content-Type: application/json`; truyền migration key hợp lệ trong body hoặc query
`key`. Body key được ưu tiên. Không truyền companyId trong body.

### Lần đầu kiểm tra

```json
{
  "key": "<migration-key>",
  "check": true,
  "itemAfterId": 0,
  "transactionAfterId": 0,
  "batchSize": 1000,
  "issueLimit": 100
}
```

Server chụp `itemThroughId` và `transactionThroughId` bằng MAX(id) theo cid.
Đây là mốc trên của lượt chạy, không phải số lượng bản ghi. Mỗi request đọc tối đa
1000 Item **và** 1000 transaction; quét transaction mọi loại để cursor luôn tiến,
chỉ xử lý GR chờ duyệt/nháp đúng tenant. Không dùng OFFSET hoặc COUNT toàn bảng.

Response nằm trong envelope thành công hiện tại; ví dụ **phần dữ liệu** trả về:

```json
{
  "companyId": 137,
  "check": true,
  "schemaReady": true,
  "schemaIssues": [],
  "blocked": false,
  "completed": false,
  "itemThroughId": 5000,
  "transactionThroughId": 9000,
  "nextItemAfterId": 1000,
  "nextTransactionAfterId": 2000,
  "scannedItems": 1000,
  "scannedTransactions": 1000,
  "updatedItems": 0,
  "insertedHistories": 0,
  "updatedSnapshots": 0,
  "blockedRows": 0,
  "warningRows": 0,
  "actions": {"ITEM:CREATE_CURRENT_HISTORY": 1000, "GR:LEGACY_SNAPSHOT": 1000},
  "issues": [],
  "issuesTruncated": false
}
```

Mọi `/sync` đều kiểm tra schema trước MAX/id/data. Nếu `schemaReady=false`, trả
`blocked=true`, `completed=false`, `schemaIssues`, không quét/ghi dữ liệu, không
tiến cursor. Mốc throughId mới chưa được chụp (giá trị0 nếu request chưa truyền);
chạy `/schema` rồi bắt đầu lại từ cursor0, bỏ throughId giả0 của response bị chặn.

`check=true` chỉ lập kế hoạch: số **thực ghi** luôn 0, action cho biết việc cần làm.
Batch tiếp dùng hai `next...AfterId` và giữ hai `...ThroughId`; `batchSize` nhận
1–5000, `issueLimit` 1–500. Khi đã truyền cursor >0 phải kèm mốc through tương ứng.
`issuesTruncated=true`: tăng issueLimit hoặc giảm batchSize/chạy lại vùng lỗi để xem
đủ ID. Counters vẫn tính đầy đủ, không bị giới hạn theo issues.

### Ghi batch đầu sau khi kiểm tra

```json
{
  "key": "<migration-key>",
  "check": false,
  "writesPausedConfirmed": true,
  "itemAfterId": 0,
  "itemThroughId": 5000,
  "transactionAfterId": 0,
  "transactionThroughId": 9000,
  "batchSize": 1000,
  "issueLimit": 100
}
```

Thay 5000/9000 bằng mốc thực tế của company đã dừng writer. Không lấy cursor cuối
của lượt check làm điểm bắt đầu ghi, vì check chưa ghi gì.

### Ghi batch tiếp

Giữ `check=false`, `writesPausedConfirmed=true` và hai throughId. Thay hai afterId
bằng hai nextAfterId của response ghi **thành công**, lặp đến `completed=true`.

- Một dòng BLOCK: cả batch không ghi, cursor trả lại đầu vào, completed=false.
- Exception/timeout/mất response: retry đúng checkpoint cũ, không tự tiến cursor.
- Các batch đã commit trước đó vẫn giữ. Không có transaction toàn company; mỗi
  request một transaction để giới hạn thời gian khóa và WAL.
- Check có blocker vẫn có thể tiến cursor để thu đủ lỗi. Tổng hợp lỗi của **mọi**
  batch, không suy toàn company sạch từ riêng response cuối.
- completed chỉ nói đã đọc hết phạm vi ID; không chứng minh mọi nghiệp vụ kho hợp lệ.

## 3. Bảng bị tác động

| Bảng | Ghi dữ liệu bởi API `/sync` |
|---|---|
| `item` | Chỉ UPDATE bốn cột HSD khi khác giá trị cũ |
| `item_expiry_policy_history` | INSERT cấu hình hiện tại còn thiếu, không sửa/xóa history |
| `inv_transaction` | Chỉ UPDATE `data.expiryPolicy` của GR status=2 đúng header/company, không DOCUMENT-CANCEL |
| `inv_header` | Đọc/khóa GR2/5, không UPDATE; phiếu APPROVED=1 không khóa |
| `lot_master`, `lot_catalog`, `lot_master_migrate` | Không ghi, không suy/tính lại ngày từ Item |
| Tồn/site/warehouse/history, serial, accounting | Không ghi |

Giữ nguyên NSX/HSD, status, version JPA, modified_date, số lượng/giá và lô/catalog
đã chọn. JSON khác như serialPolicy/manual giữ nguyên giá trị; dòng được bổ sung
snapshot serialize JSONB nên khoảng trắng/thứ tự key của data có thể thay đổi.

| SQL Flyway | Vai trò giữ trong SQL |
|---|---|
| V20261012_01 / V20261014_03 | Baseline HSD và phiên bản nullable đã có, không sửa |
| V20261014_04 | DEFAULT flag false, DEFAULT version1/nullable; thêm manufactured_at cho bảng làm việc cũ nếu tồn tại |
| V20261015_01 | Đổi sáu bảng làm việc `_v2` thành `_migrate`; nếu cùng tồn tại cả hai tên thì chặn để đối soát |
| V20261015_02 | Index `inv_transaction(company_id,id)` cho keyset/MAX; index lưu lâu dài, tạo trong maintenance window |
| `db/manual/item-expiry-finalize-schema.sql` | Sau khi API hoàn tất mọi company mới SET NOT NULL flag; giữ version nullable |

Schema có thể được `/schema` bổ sung như mục2; bảng trên chỉ nói thay đổi dữ liệu.
File `db/manual/item-expiry-prepare-schema.sql` là DDL cố định API sử dụng, cũng
có trong source để tra cứu; không chứa backfill/rename/hàm hỗ trợ.

Sáu bảng chuẩn vẫn là `item_site`, `item_site_history`, `item_warehouse`,
`item_warehouse_history`, `lot_master`, `lot_history`. `/sync` không tạo object;
`/schema` chỉ bổ sung các object HSD chuẩn đã nêu, không tạo object hỗ trợ tạm.

## 4. Rule và ví dụ trước/sau

### Item

- Item10: bốn field HSD đều NULL, chưa có history, shelf_life=999 →
  `false/null/null/1`, thêm history ID=-10. shelf_life vẫn999.
- Flag/version thiếu có latest history khớp → phục hồi theo history đó.
- Disabled có method/days thừa → chuẩn hóa về NULL khi đủ căn cứ và khớp history.
- Managed=true thiếu method/days, version<=0 hoặc history mâu thuẫn → BLOCK.
- Version NULL riêng lẻ được hiểu là1 ở runtime; cutover chuẩn hóa khi xử lý Item,
  có history thì đối chiếu đúng phiên bản, không reset một policy đã có lịch sử.

### GR chờ duyệt (status=2)

Thiếu snapshot → thêm marker sau, giữ mọi ngày/lô/lượng đã có, kể cả Item hiện tại
vừa bật HSD. Marker không chứa managed/method/days/policyVersion:

```json
{
  "schemaVersion": 2,
  "kind": "LEGACY_PRESERVED",
  "itemId": 10,
  "frozen": true,
  "timezone": "Asia/Ho_Chi_Minh",
  "migrationId": "ITEM_EXPIRY_CUTOVER_V1"
}
```

- Snapshot hợp lệ version6/+20 giữ nguyên dù Item hiện tại version7/+30.
- Thiếu riêng policyVersion: kiểm tra toàn bộ schema/config/ngày trước; chỉ phục hồi
  khi đúng **một** history khớp tồn tại trước cutover. Loại history có reason bắt đầu
  `ITEM_EXPIRY_CUTOVER_V1:` để retry không tự tạo căn cứ lịch sử giả.
- Snapshot sai/JSON lỗi/trùng khóa/ambiguous → BLOCK theo ID; không thay bằng marker.
- Dùng lại `ReceiptExpiryPolicy.validateStored` để kiểm tra công thức, frozen,
  timezone, miền số và ngày. Không dùng ngày hiện tại để kết luận phiếu cũ hết hạn
  trong cutover; runtime nghiệp vụ tiếp tục dùng quy tắc HSD đã thống nhất.

### GR nháp (status=5), APPROVED và tham chiếu lỗi

- Nháp: giữ data/ngày/snapshot; không marker/freeze, kể cả JSON cũ sai. Khi lưu/gửi
  tiếp phải thỏa cấu hình Item hiện tại. Thiếu Item vẫn BLOCK.
- APPROVED=1: bỏ qua, không parse JSON/validate snapshot/khóa/ghi header hay dòng.
- Mất header hoặc header khác tenant: cảnh báo, giữ nguyên, đối soát riêng.
- GR2/5 đúng header nhưng mất Item: BLOCK. GI/TRANSFER/DOCUMENT-CANCEL bỏ qua.

### Lô thủ công

GR2 chọn catalogId123/lotId999, NSX=01/10 và HSD=31/10 → cấp marker khi thiếu snapshot,
giữ nguyên catalogId/lotId và ngày. Không cập nhật catalog/master, không lấy cấu hình
Item mới để tính lại. Null ngày của lô sắt thép không quản lý HSD vẫn giữ null.
GR nháp thủ công phải thỏa policy hiện tại khi được lưu/gửi tiếp như các nháp khác.

## 5. Hiệu năng, transaction và kiểm thử

Schema preflight hai query catalog cố định mỗi batch, không query từng cột.
Keyset theo company/id, giới hạn tối đa5000/tập; batch đọc Item/history/header/dòng.
Đếm history khớp trong DB, không tải toàn bộ history về RAM. Vòng lặp chỉ lập plan,
validate và tra map. Sau khi toàn plan hợp lệ mới chạy tối đa ba câu ghi theo tập.
Không query/save/API từng dòng, không gọi service khác hoặc phát Kafka.

Mỗi batch REPEATABLE_READ, timeout60s; khóa Item tăng dần, header tăng dần rồi
transaction tăng dần. Advisory try-lock theo company chặn hai cutover cùng lúc;
lock_timeout5s và statement_timeout55s ở lượt ghi. Kiểm tra lại tenant/status/data
tại UPDATE, số dòng ghi phải đủ, nếu thiếu rollback cả batch. Bất kỳ deadlock,
serialization conflict hoặc timeout nào cũng retry nguyên checkpoint sau khi kiểm
tra writer; không cam kết hết xung đột nếu writer nghiệp vụ chưa được dừng.

Test: planner/validation/auth/default DTO; SQL PostgreSQL thật trên database riêng
có guard database/data_directory; 2501 Item/dòng chia ba batch, retry, rollback toàn
batch, snapshot version thiếu/ambiguous, tenant, orphan, APPROVED không khóa và
bảo toàn lô thủ công/ngày/serialPolicy, data trắng và số thập phân dài của field
snapshot mở rộng. DDL cuối được kiểm tra trước/sau hoàn tất mọi company và retry.
Chưa chạy trên DB công ty/production.

## 6. Demo dữ liệu xuyên bước schema → sync

Ví dụ company137 có Item10 chưa cấu hình HSD, Item20 đã quản lý theo NSX30ngày,
version7/history7 khớp. Item10 có shelf_life999. Cột expiry_managed/version của
Item10 đang NULL; nếu cột thiếu hoàn toàn, bước schema cũng tạo NULL cho dòng cũ.

| Bảng/bản ghi | Trước | Sau `/schema` | Sau `/sync` ghi hợp lệ |
|---|---|---|---|
| item10 | NULL/NULL/NULL/NULL, shelf_life999 | Vẫn NULL; chỉ bổ sung schema/default cho INSERT sau | false/NULL/NULL/1; shelf_life999 |
| item20 | true/MANUFACTURE_DATE/30/7 | Giữ nguyên | Giữ nguyên nếu history khớp |
| history Item10 | Chưa có | Bảng thiếu thì tạo trống, chưa INSERT | Thêm current id=-10, version1, false |
| history Item20 | version7 đang có | Giữ nguyên | Giữ nguyên, không dựng history quá khứ |
| GR100 status2, dòng1000/Item10 | data có manual.catalogId123, chưa expiryPolicy | Giữ data; NSX/HSD thiếu cột thì thêm NULL | Thêm LEGACY_PRESERVED; giữ metadata/catalog/ngày |
| GR101 status2, dòng1001/Item20 | Snapshot version6 hợp lệ, Item nay version7 | Giữ nguyên | Snapshot version6 giữ nguyên |
| GR102 status5, dòng1002 | Nháp, chưa snapshot, ngày NULL | Giữ nguyên | Giữ nguyên; lần lưu/gửi tiếp kiểm Item hiện tại |
| GR103 status1, dòng1003 | Đã duyệt, có thể JSON cũ sai | Giữ nguyên | Bỏ qua hoàn toàn |
| inv_header | Ngày/trạng thái hiện có | Giữ nguyên | Chỉ đọc/khóa GR2/5, không UPDATE |
| lot_catalog123 / lot_master999 | NSX01/10, HSD31/10 hoặc NULL cho hàng không quản lý | Giữ ngày đã có; cột thiếu thêm NULL | Giữ nguyên cả ngày/lô/tham chiếu |
| lot_master_migrate | Đang có bảng/ngày nguồn | Thiếu NSX thì thêm NULL, không tạo bảng nếu chưa có | Không ghi dữ liệu |
| site/warehouse/lot_history/serial/accounting | Số dư/lịch sử hiện có | Không ghi dữ liệu | Không ghi dữ liệu |

Nếu Item20 có managed=true nhưng thiếu method/days hoặc history không khớp,
`/schema` vẫn có thể ready (đó là lỗi **dữ liệu**), nhưng `/sync` báo BLOCK theo ID,
không ghi bất kỳ dòng nào của batch và không tiến cursor ghi. Nếu cột sai kiểu,
`/schema` blocked và `/sync` dừng trước khi đọc dữ liệu. Không có cơ chế bỏ qua
lỗi cấu hình/snapshot để ép một batch thành công.

Sau khi sync xong mọi company: flag Item phải đủ, mọi action còn cần ghi phải0;
chạy file finalize để SET NOT NULL flag. Phiên bản vẫn nullable; ngày của lô
không quản lý HSD vẫn được NULL. Lưu/gửi/duyệt mới dùng validator nghiệp vụ runtime.

## 7. Bằng chứng kiểm thử bản bàn giao 2026-10-15

- Full compile service/SDK, service:test, sdk:test, bootJar: BUILD SUCCESSFUL2m39s.
  373 XML,2412 ca:2256 đạt,156 được cấu hình skipped,0 failures/errors.
  SDK test NO-SOURCE; không tính skipped là pass.
- Sau thông báo schema riêng và bổ sung postflight rollback, focused bản cuối:
  75/75 đạt,0 failures/errors/skipped, bootJar thành công1m16s.
  Controller3, service19, planner28, schema service4, PostgreSQL cutover/schema18,
  PostgreSQL ItemRepo3. Resource DDL và class schema có trong bootJar;
  đăng ký resource/DTO cho native, chưa build native image.
- PostgreSQL17 riêng có guard database/data_directory, không H2. Kiểm tra thiếu
  cột/history/index, chỉ check không ghi, thêm cột giữ NULL dòng cũ/default cho
  INSERT sau, retry no-op, kiểu cột sai/thiếu bảng gốc/history dở dang/index trùng
  tên/NOT NULL ngày đều chặn, rollback DDL lỗi và postflight chưa đạt.
- Khóa schema độc quyền/chia sẻ và khóa theo company chạy trên DB thật; timeout
  khi lot_catalog bị giữ khóa phải rollback cột Item đã thêm trước đó, retry đạt.
- HSD 2501 Item/dòng,3batch, tenant, retry, rollback DML, snapshot phiên bản thiếu,
  JSON lỗi, APPROVED bỏ qua, nháp giữ nguyên, lô thủ công/ngày/serialPolicy giữ nguyên.
- Không áp migration/writer lên DB công ty/production, không benchmark tải thật
  hoặc E2E Redis/Kafka/GL/FE. Index trên bảng rất lớn có thể vượt timeout API55s:
  chuẩn bị index bằng SQL chuẩn trong kế hoạch bảo trì rồi check API lại.
- Log local TEMP: scm-expiry-schema-full.log, scm-expiry-schema-delivery.log;
  full-summary JSON lưu riêng trước khi chạy focused. Git diff --check sạch.
