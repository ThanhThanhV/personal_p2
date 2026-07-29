# Kịch bản kiểm thử WMS

> Vị trí tài liệu: nhóm `testing`, dùng cho QA và kiểm thử hồi quy.

> Dùng cho API test, UI test, Mobile test và kiểm thử tích hợp. Mỗi case cần đối soát cả response lẫn dữ liệu sau giao dịch.

## 1. Chuẩn bị dữ liệu

Tạo một company test có:

- site `SITE-HCM`;
- kho nhận `WH-RAW`, kho thành phẩm `WH-FG`;
- vị trí `RECEIVING-01`, `A-01-02-03`, `STAGING-OUT-01`;
- item quản lý lot `ITEM-001`;
- lot `LOT-20260725-01`;
- tồn outbound 100 EA tại `WH-FG/A-01-02-03`;
- cấu hình WMS bật cả request planning, allocation và warehouse logistics.

Mỗi case nên dùng mã chứng từ và `idempotencyKey` riêng.

## 2. Inbound

| ID | Kịch bản | Kỳ vọng |
|---|---|---|
| IN-01 | Tạo REQ-GR 100 | Có header/line; tồn không đổi |
| IN-01A | Update phiếu nháp, thêm line mới | Line cũ đúng ID được sửa, line mới được thêm |
| IN-01B | Update có `deleteIds` | Chỉ line nằm trong `deleteIds` bị xóa |
| IN-01C | Gọi API lines-only và bỏ một line cũ khỏi body | Line bị bỏ không tự bị xóa |
| IN-01D | DELETE REQ-GR NEW | Header và lines bị xóa |
| IN-01E | DELETE REQ-GR PENDING/APPROVED | Bị từ chối |
| IN-02 | Search nguồn khi REQ-GR chưa duyệt | Không xuất hiện |
| IN-03 | Duyệt và search | Header/dòng xuất hiện, available=100 |
| IN-04 | GR nhận 60 | Tồn cấp kho +60; `item_location/history` chưa đổi; executed=60; remaining=40 |
| IN-05 | GR nhận tiếp 40 | REQ-GR hoàn tất; không còn trong available |
| IN-06 | Hai GR đồng thời cùng nhận 30 khi còn 40 | Chỉ tổng tối đa 40 thành công |
| IN-07 | Tạo PUT_AWAY 20 từ GR 60 | GR source available giảm 20 |
| IN-08 | Hai task cùng chiếm vượt phần GR còn lại | Request sau bị từ chối |
| IN-09 | Execute put-away 10/20 | Task `IN_PROGRESS`; vị trí đích +10 và history `INCREASE`; không trừ vị trí nguồn |
| IN-10 | Execute đủ | Task `COMPLETED`; vị trí đích cộng dồn đúng, tổng tồn cấp kho không tăng lần hai |
| IN-11 | Retry cùng idempotency key | Không tăng executed/lịch sử lần hai |
| IN-12 | Task sai item/site/warehouse/lot/location tham chiếu so với GR | Từ chối, không đổi dữ liệu |
| IN-13 | DELETE PUT_AWAY NEW | Task và lines bị xóa |
| IN-14 | DELETE PUT_AWAY PENDING/đã execute | Bị từ chối |
| IN-14A | DELETE PUT_AWAY NEW đang giữ một phần GR | Phần quantity được trả lại; GR/dòng GR xuất hiện lại trong `available-put-away` |
| IN-14B | CANCEL/REJECT PUT_AWAY chưa execute | Task terminal bị loại khỏi allocated; phần chưa cất kéo lại được |
| IN-14C | PUT_AWAY COMPLETED | Quantity tiếp tục được tính đã dùng; không xuất hiện lại trong nguồn |
| IN-14D | Sinh lại PUT_AWAY sau task cũ CANCELLED/REJECTED | Tạo task retry mới, không trả task terminal cũ và không giữ quantity trùng |

Đối soát IN-04:

```text
request.req = 100
request.executed = 60
available inbound = 40
inventory on-hand delta = +60
```

Đối soát IN-09:

```text
RECEIVING delta = 0
STORAGE delta = +10
item_warehouse delta = 0
```

PUT_AWAY là bước sinh tồn vật lý từ tồn cấp kho nên không coi location trên GR là
tồn nguồn để trừ.

Các case bổ sung cho nguồn GR và creation mode:

| ID | Kịch bản | Kỳ vọng |
|---|---|---|
| IN-15 | Lưu PUT_AWAY khi FE không truyền from location | Backend tự lấy location từ transaction GR; cho phép null nếu GR không có location |
| IN-16 | FE truyền from location khác GR | Backend bỏ giá trị FE và lưu lại location theo transaction GR |
| IN-17 | `AUTO_CREATE`, mọi dòng GR có location | Sau commit duyệt GR, task tự sinh, dùng location GR làm đích và tự hoàn tất |
| IN-18 | `AUTO_CREATE`, có dòng GR không location | Task vẫn sinh `NEW`, không tự execute; người dùng chọn đích sau |
| IN-19 | `MANUAL_CREATE` | Duyệt GR không sinh task và không đổi `item_location`; người dùng tự tạo PUT_AWAY |

Backlog test khi triển khai Put-away Strategy:

| ID | Kịch bản | Kỳ vọng |
|---|---|---|
| IN-F01 | `AUTO_CREATE + AUTO_ALLOCATE`, strategy tìm đủ vị trí | Task tự sinh/tự hoàn tất; chỉ đích tăng và history `INCREASE` đúng một lần |
| IN-F02 | Strategy phải tách một dòng GR sang nhiều vị trí | Tổng phân bổ bằng lượng GR; mỗi đích đúng capacity; không vượt lượng nguồn |
| IN-F03 | Không tìm đủ vị trí/capacity | GR vẫn approved; task `NEW`, không ghi `item_location/history` dở dang |
| IN-F04 | Retry callback sau khi đã tự phân bổ | Không tạo task trùng, không cộng tồn/history lần hai |
| IN-F05 | Đổi strategy config sau khi GR bắt đầu luồng | Dùng snapshot version/effective date của chứng từ, không đổi kết quả giữa chừng |

## 3. Outbound Phase 1–2

| ID | Kịch bản | Kỳ vọng |
|---|---|---|
| OUT-01 | Tạo REQ-GI 50 | Tồn/allocation chưa đổi |
| OUT-01A | Update REQ-GI NEW | Header/line đổi đúng, chưa giữ tồn |
| OUT-01B | DELETE REQ-GI NEW | Header/lines bị xóa |
| OUT-01C | DELETE REQ-GI sau gửi duyệt | Bị từ chối, allocation không bị xóa nhầm |
| OUT-02 | Gửi duyệt khi available=100 | allocatedGi +50; available còn 50; on-hand=100 |
| OUT-02A | Tồn chính thức cấp kho, REQ-GI để location trống | Giữ đúng bucket `item_warehouse.location_id=null` |
| OUT-02B | Tồn chính thức cấp kho nhưng REQ-GI truyền vị trí cất A | Từ chối; không fallback từ A về bucket cấp kho |
| OUT-02C | Tồn chính thức tại Z, hàng vật lý cất A/B/C | REQ-GI giữ Z; Picking lấy A/B/C; GI vẫn trừ Z |
| OUT-03 | Approve/callback sau khi đã giữ | Không giữ thêm lần hai |
| OUT-03A | Approve REQ-GI với `pickingCreationMode=AUTO_CREATE` | Sau commit tự sinh Picking từ request/allocation; không cần GI tồn tại |
| OUT-03B | Approve REQ-GI với `pickingCreationMode=MANUAL_CREATE` | Không tự sinh; người dùng gọi endpoint generate theo request |
| OUT-04 | Gửi duyệt yêu cầu vượt available | Rollback toàn bộ |
| OUT-05 | Search available outbound | Trả requested/reserved/remaining đúng |
| OUT-06 | Sinh Picking 30 từ REQ-GI và execute đủ | Picking ledger=30; chưa giảm tồn chính thức |
| OUT-07 | Tạo, gửi duyệt GI 30 sau Picking | Claim đúng picked-not-issued=30; tổng allocation không tăng trùng |
| OUT-08 | GI thứ hai gửi duyệt claim 20 | remainingToClaim=0; request biến mất khỏi available |
| OUT-09 | Hai GI cùng claim khi còn 20 | Tổng claim không vượt 20 |
| OUT-10 | Hủy GI trước issue | Claim trả về request đúng một lần |
| OUT-11 | GI không có `requestSourceType=WMS_REQUEST` | Không chạy claim WMS |
| OUT-12 | GI PO/SO/POS không truyền execution mode | Không tự sinh REQ-GI/PICKING; luồng DIRECT vẫn ghi sổ như cũ |
| OUT-13 | GI tích hợp truyền `data.wmsExecutionMode=LOCAL_WMS` | Có lập kế hoạch local và bị chặn ghi sổ đến khi picking đủ |
| OUT-14 | GI sync có `syncAuto=true` | Không phát sinh REQ-GI, allocation hoặc task mồ côi sau ghi sổ |
| OUT-15 | GI có `refType=DOCUMENT-CANCEL` | Mode REVERSAL, không yêu cầu PICKING |
| OUT-16 | Truyền mode sai hoặc truyền `REVERSAL` trong data | Từ chối request, không âm thầm rơi về DIRECT |
| OUT-17 | Tồn chính thức tại A nhưng hàng vật lý tại B/C/D | Task lấy B/C/D; GI vẫn trừ bucket chính thức A |
| OUT-18 | Picking 50, GI 40 | 10 còn picked-not-issued và dùng được cho GI sau |
| OUT-19 | REQ-GI giữ đủ 100, GI trực tiếp khác xuất 40 | GI trực tiếp bị chặn vì available chính thức bằng 0 |
| OUT-20 | Gọi `available-picking` sau khi đã lập Picking 30/50 | planned=30, remainingToPlan=20; dòng hết remaining không được trả |
| OUT-21 | Hai request sinh Picking đồng thời trên cùng pool | Redis lock tuần tự hóa; tổng planned không vượt reservation |
| OUT-22 | Picking 50, GI PENDING claim 40 | Không trừ kép; unclaimed plan=10 và remainingToPlan=50 nếu request ban đầu 100 |
| OUT-23 | Gọi legacy `generate-picking/{giCode}` với GI nguồn WMS_REQUEST | Bị từ chối; không sinh task ngược luồng |
| OUT-23A | Gửi duyệt/duyệt/post GI khi cấu hình AUTO_CREATE | Không sinh Picking mới; chỉ claim/issue Picking có sẵn từ REQ-GI |
| OUT-24 | API line tham chiếu | Trả đủ item/site/warehouse/location/lot theo cặp ID/code từ query join |
| OUT-25 | Sinh Picking không body với vật lý A/B/C | Backend tự tách ba task line, tổng không vượt reservation |
| OUT-26 | Sinh Picking body chọn A=40, B=35, C=25 cho cùng requestLineId | Một task, ba task line đúng vị trí/lô/số lượng |
| OUT-27 | FE chọn vị trí/lô không thuộc pool của dòng | Từ chối, không lưu task/fulfillment dở dang |
| OUT-28 | FE chọn vượt physicalAvailable hoặc reservation còn lại | Từ chối trong lock, không kéo vượt |
| OUT-29 | Mobile quét vị trí/lô khác task line đã chọn | Từ chối execution, không thay đổi item_location |
| OUT-30 | Hủy GI PENDING tham chiếu REQ-GI | Hoàn claim/issue-link đúng một lần; giữ Picking request và staging để GI khác dùng tiếp |
| OUT-31 | Request Planning + Allocation bật, Logistics tắt | REQ-GI giữ tồn; GI claim trực tiếp allocation cha và không yêu cầu Picking |
| OUT-32 | Gửi duyệt REQ-GI khi Allocation tắt | Bị từ chối trước khi reserve; không tạo dữ liệu dở dang |

Sau OUT-07:

```text
requested = 50
reserved = 50
claimed = 30
remainingToClaim = 20
onHand = 100
available = 50
```

## 4. Outbound Phase 3

| ID | Kịch bản | Kỳ vọng |
|---|---|---|
| PICK-01 | Sinh picking từ REQ-GI 30 | Task/line đúng request/allocation, fulfillment chuyển tiến độ |
| PICK-02 | Sinh trùng task cho cùng phần GI | Không tạo planned vượt GI |
| PICK-03 | Execute 10 | executed/picked=10; task `IN_PROGRESS` |
| PICK-04 | Execute vượt planned | Từ chối toàn bộ lần gọi |
| PICK-05 | Retry cùng key | Không tăng số lượng lần hai |
| PICK-06 | Cùng key nhưng payload khác | Từ chối conflict |
| PICK-07 | `CONFIRM_ONLY` | Không bắt buộc staging; trace nguồn đúng |
| PICK-08 | `MOVE_TO_STAGING` | Nguồn giảm, staging tăng, tổng tồn giữ nguyên |
| PICK-09 | Sai item/lot/location thực quét | Từ chối |
| PICK-10 | Post GI trước khi đủ điều kiện picking | Bị chặn |
| PICK-11 | Post GI sau picking đủ | Tồn giảm, allocation giải, fulfillment `ISSUED` |
| PICK-12 | Retry post/workflow | Không trừ tồn hai lần |
| PICK-13 | DELETE PICKING NEW chưa execute | Task/lines bị xóa |
| PICK-14 | DELETE PICKING đã đi workflow/execute | Bị từ chối |
| PICK-15 | Reject/close task đã execute một phần | Bị chặn; phải hủy từ GI để chạy put-back |
| PICK-16 | Hủy GI trực tiếp sau MOVE_TO_STAGING | Staging giảm, vị trí nguồn tăng lại, task/fulfillment do GI sở hữu bị hủy |
| PICK-17 | Tạo lại picking sau task cũ đã hủy | Sinh task retry `...-R...`; gate GI nhận đúng task mới |
| PICK-18 | Một task line quét nhiều cặp vị trí/lot trong cùng payload | Khóa và xử lý đủ từng execution, không mất cặp do map trùng lineId |
| PICK-19 | Hủy GI trực tiếp ở chế độ CONFIRM_ONLY | Hủy task/execution liên quan nhưng không ghi chuyển động put-back vị trí |
| PICK-20 | Hủy GI từ REQ-GI sau MOVE_TO_STAGING | Không hủy task request, không put-back; chỉ hoàn claim để GI khác dùng lượng đã picking |

## 5. Outbound Phase 4

| ID | Kịch bản | Kỳ vọng |
|---|---|---|
| P4-01 | Amendment tăng 50→60, đủ tồn | `PENDING`, chưa đổi request |
| P4-02 | Duyệt amendment | Request/allocation cùng tăng 10 |
| P4-03 | Amendment tăng nhưng thiếu tồn | Duyệt lỗi, rollback toàn bộ |
| P4-04 | Amendment giảm dưới claimed | Từ chối |
| P4-05 | Tạo amendment pending thứ hai | Từ chối |
| P4-06 | Thêm dòng mới | Duyệt mới tạo request line/allocation |
| P4-07 | Variance âm khi allowPartialIssue=false | Từ chối |
| P4-08 | Variance âm thấp hơn picked | Từ chối |
| P4-09 | Variance dương với STRICT | Từ chối |
| P4-10 | Variance dương ALLOW_WITH_APPROVAL, đủ tồn | Duyệt và cập nhật đồng bộ |
| P4-11 | Đóng thiếu khi còn fulfillment hoạt động | Từ chối |
| P4-12 | Đóng thiếu hợp lệ | State `CLOSED_PARTIAL`, giải phần chưa claim |
| P4-13 | Summary | Tổng header bằng tổng lines/fulfillments |

## 6. Kiểm tra bất biến số lượng

Với mỗi mốc, tester lưu snapshot:

| Đại lượng | Nguồn đối soát |
|---|---|
| Requested | WMS request line |
| Reserved | Allocation đang hiệu lực |
| Claimed | Fulfillment chưa release/cancel |
| Picked | Fulfillment/task execution |
| Issued | GI đã ghi sổ |
| On-hand | Sổ tồn lõi |
| Available | On-hand trừ active allocation |

Điều kiện:

```text
requested >= 0
reserved >= 0
claimed >= 0
picked >= 0
issued >= 0
picked <= số GI đã được phép sau variance
available = on-hand - active allocation
task executed <= task planned
```

Không so sánh số lượng khác đơn vị khi chưa quy đổi.

## 7. Kiểm thử đồng thời

Các case bắt buộc chạy bằng hai request song song:

1. Hai lần duyệt REQ-GI tranh cùng tồn.
2. Hai GI claim cùng remaining.
3. Hai task PUT_AWAY tranh cùng giao dịch GR.
4. Hai lần execute cùng task line.
5. Hai amendment cùng pending.
6. Duyệt variance cùng lúc post GI.

Kỳ vọng chung:

- không số âm;
- không over-claim/over-execute;
- một transaction lỗi không để dữ liệu dở dang;
- không deadlock kéo dài;
- không cần repository `PESSIMISTIC_WRITE`; Redis lock và transaction bảo vệ khóa nghiệp vụ.

## 8. Contract test Web/Mobile

- Search gửi đúng field số ít.
- Pagination không mất/nhân bản bản ghi khi chuyển trang.
- Detail task giữ đủ `orgId`, `description`.
- Task line giữ đủ ID/code item, lot, from/to location và references.
- Mobile retry giữ cùng idempotency key.
- Client xử lý được lỗi nguồn đã hết bằng reload.
- Không lấy endpoint quản trị chung thay cho endpoint `available-*`.

## 9. Smoke test sau triển khai

1. `GET /wms/config` trả cấu hình company.
2. Tạo/duyệt một REQ-GR nhỏ, tạo GR và PUT_AWAY.
3. Tạo/duyệt một REQ-GI nhỏ, kiểm tra allocation.
4. Tạo GI, picking, post GI.
5. So sánh summary với tồn/allocation.
6. Retry một execution bằng cùng key.
7. Kiểm tra log không có lỗi migration/Redis/constraint.
8. Chạy một GI tích hợp DIRECT và một GI tích hợp LOCAL_WMS để xác nhận policy không làm đổi luồng ngoài ý muốn.
9. Hủy GI pending đã chuyển staging và đối soát put-back cùng allocation/fulfillment.

### Bổ sung theo cấu hình mới

- OUT-20: REQ-GI giữ 100, tắt Warehouse Logistics, GI claim 40; không sinh Picking, allocation cha còn 60.
- OUT-21: Tắt Allocation rồi gửi duyệt REQ-GI/REQ-TRN; bị từ chối trước khi reserve.
