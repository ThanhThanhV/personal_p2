# Workflow chứng từ kho (`inv_header`)

Đầu vào: `InvHeaderService.startRequest/cancelRequest/finishRequest` chuyển tiếp
đến `InvHeaderWorkflowHandler`. API, DTO và trạng thái công khai được giữ nguyên.

Handler triển khai `WorkflowHandler<InvHeader>` dùng chung với kiểm kê. Hợp đồng
chỉ thống nhất start/cancel/finish; chính handler này giữ scope audit, khóa và
transaction. Submission/cancellation/posting vẫn chốt dữ liệu trong transaction
đã mở; interface không thêm lần save hoặc transaction lồng ngoài.

Header chỉ có một `WorkflowHandler`: `InvHeaderWorkflowHandler`. Class
`InvHeaderApprovalService` cùng package xử lý kết quả hoàn tất bên trong transaction
đó, tương tự SubmissionService/CancellationService. Không có package con `handler`.

## Start — gửi duyệt

```text
InvHeaderWorkflowHandler.start
  → LockService.planStart (snapshot trước khóa)
  → executeMultiLock cho cả Core và WMS
  → TransactionTemplate.execute
  → kiểm lại tập khóa phiếu/nguồn/tồn/lô/task dưới khóa
  → SubmissionService.submit [MANDATORY]
      → đọc lại, guard kiểm kê/trạng thái NEW/trường bắt buộc
      → ReceiptExpiryService.validateDraft: tái kiểm toàn bộ catalog/binding/phạm vi lô GR và chốt HSD
      → SnapshotService.freeze (cấu hình WMS của phiếu, chỉ sửa trong RAM)
      → kiểm tra kỳ mở
      → normalize dòng REQ-GI theo batch, validate dòng hàng/nguồn/LSX
      → serial, giữ tồn GI hoặc claim Transfer và kiểm lượng khả dụng
      → GI-SO: đọc lại DO/SO, kiểm phần giữ đúng bucket và chuyển trực tiếp giữ SO sang GI nếu có
      → usage PO nếu GR-PO, gọi workflow ngoài
      → trạng thái PENDING, đồng bộ trạng thái dòng GR-PO
      → InvHeaderWriter.update một lần cuối
  → commit/rollback → nhả khóa
```

`freeze` kế thừa snapshot từ request/chứng từ nguồn khi đúng nghiệp vụ; không tự
biến chứng từ Core trực tiếp thành WMS. Đây là snapshot cấu hình, không phải bảng
snapshot mới. `SubmissionValidator` gom Item/lô theo batch, không query từng dòng.

GR dùng chung guard catalog, binding và phạm vi Item–Site–Warehouse–Location tại
`LotAssignmentPolicyService` cho lưu, gửi duyệt và phê duyệt. Catalog chưa bind
cũng không được chọn cho nhiều bộ chiều trong cùng phiếu. Gửi duyệt phải chặn
trước serial/workflow/PENDING; phê duyệt đọc lại dưới khóa và kiểm trong vòng
prepare sẵn có trước khi resolve tạo binding/master. Không thêm vòng quét hoặc
query từng dòng để thực hiện kiểm tra này.

Các dòng chung catalog còn phải thống nhất NSX/HSD, kể cả catalog chưa có ngày.
Snapshot trong RAM giữ ngày đã kiểm của dòng trước để seed ngày còn thiếu và
chặn ngày khác nhau ngay tại lưu/import/gửi duyệt. Resolver phê duyệt dùng cùng
guard; catalog không bị cập nhật trong bước kiểm nháp.

GR đã lưu đang PENDING nhưng chưa có `data.expiryPolicy` được duyệt theo dữ liệu
cũ khi Item server đang active, kể cả Item hiện tại đã bật quản lý HSD. GRCalculationHandler
chỉ truyền Item batch cho nhánh tương thích này; AUTO/MANUAL đều giữ ngày và data
hiện có, không giả snapshot lịch sử. Snapshot đã có vẫn phải đúng/frozen, ngày
đã nhập và điều kiện catalog/binding vẫn kiểm tra đầy đủ. Phiếu mới, sync nguồn
và lưu/gửi duyệt nháp tiếp tục áp quy tắc HSD hiện hành.

## GI lấy nguồn DO

Mã phiếu lưu trữ/API vẫn là `GI-SO`; implementation dùng tên GI–DO để thể hiện
nguồn người dùng kéo từ DO. SO chỉ được tra tiếp khi DO có liên kết bán hàng.

```text
GIDOTransactionHandler.processSave
  → khóa cả DO cũ và DO trong request đến commit
  → enrichOtherReferences: nạp DO theo batch, kiểm item/Site/kho/vị trí trước cấu hình
  → batch JDBC → GiDoReferenceService.validateDoReference trên ảnh cuối
gửi duyệt → validateDoReference → chuyển trực tiếp giữ SO sang allocation GI (không tăng tổng allocated)
ghi sổ → validateDoReferenceForPosting → trừ tồn/giữ GI → chốt header → recordApprovedDoUsage
rollback xác định → releaseDoGiUsages đúng snapshot; UNKNOWN cần đối soát
```

`DoInventoryReferenceClient.getDoLinesForReference` chỉ lấy theo mã phần DO chưa
có trong batch ID. Các vòng tính chỉ tra snapshot; query/API nằm ngoài vòng và
ghi allocation/tồn theo batch ở cuối. GI đã claim SO không được trừ SO/DO hoặc
allocatedSo lần nữa khi ghi sổ. Hủy gửi duyệt trả phần chưa dùng về đúng SO; chỉ hoàn về DO cho claim lịch sử.
DO start/cancel/finish không tạo/nhả allocation và không tự sync GI.

Contract và giới hạn xuyên service nằm trong kho tài liệu `SCM_DOCS_ROOT`, tại
`integration/contracts/do-gi-inventory-quantity.md`.

## Cancel — hủy yêu cầu

`InvHeaderWorkflowHandler.cancel` lập tập khóa hiện hành bằng `planCancel`, rồi mở
transaction, kiểm lại tập khóa rồi gọi `CancellationService.cancel [MANDATORY]`:

1. Đọc lại phiếu và kiểm trạng thái: chỉ NEW/PENDING hoặc WMS RELEASED chưa ghi sổ được hủy.
2. Nhả usage PO, claim Transfer hoặc task thuộc phiếu nếu nghiệp vụ cho phép.
3. Dùng `WorkflowResources` hoàn reservation/serial. GI từ REQ-GI chỉ trả claim;
   Picking của request vẫn thuộc request. GI trực tiếp chỉ hủy Picking của nó.
4. Gọi hủy workflow ngoài khi phiếu đã gửi duyệt; phiếu NEW bỏ bước này.
5. Đồng bộ dòng GR-PO và gọi `InvHeaderWriter.update` một lần cuối.

Cancel dùng cùng bộ khóa với start/finish và posting sau WMS. Nếu duyệt đã commit
trong lúc request hủy chờ khóa, guard phải từ chối hủy phiếu đã ghi sổ; API này
không được chỉ đổi trạng thái rồi để lại biến động tồn. Muốn đảo tồn phải dùng
nghiệp vụ chứng từ đảo. WMS RELEASED vẫn đi qua kiểm tra task/claim trước khi hủy;
GI RELEASED phải hoàn reservation/Picking và serial nháp, không chỉ đổi trạng thái.

## Finish — callback hoàn tất

```text
InvHeaderWorkflowHandler.finish
  → RequestContextScope.open (bao cả retry/commit, đóng sẽ khôi phục context cũ)
  → LockService.plan/execute → TransactionTemplate
  → kiểm lại nguồn dưới khóa → CompletionValidator
  → ApprovalService.complete → đúng một nhánh → commit
```

| Nhánh trong `InvHeaderApprovalService` | Khi nào | Nơi chốt header |
|---|---|---|
| `reject` | Từ chối/hủy callback | Hoàn tài nguyên, đồng bộ dòng, writer cuối |
| Release Transfer trong `complete` | TRANSFER cần task WMS | Execution release, writer cuối; tạo task sau commit |
| Release GI trong `complete` | GI trực tiếp cần local Picking | Execution release, writer cuối |
| `post` | Nhánh duyệt ghi sổ ngay | Posting tính tồn/giá/tổng tiền rồi writer cuối |

ApprovalService xét release trước guard PENDING của posting để giữ cơ chế retry/replay
hiện hành. Không đổi thứ tự nếu chưa kiểm tra marker RELEASED/POSTED và task đã có.

Package Header còn 10 class: một workflow handler điều phối start/cancel/finish, một approval
service, submission/cancellation, hai validator, snapshot cấu hình, resources,
rules và lock service. Không còn CompletionService, factory hoặc interface chọn
handler. Chính sách local Picking được đọc một lần trong nhánh duyệt rồi dùng lại
cho release/marker; kiểm dữ liệu dưới khóa và validation nguồn vẫn giữ đúng vị trí.

## Chỗ dùng chung và quy tắc lưu

- `InvHeaderWorkflowRules`: nhận diện chứng từ và guard thuần; dùng chung với CRUD.
- `InvHeaderWorkflowResources`: hoàn tài nguyên khi cancel/reject và sync dòng GR-PO.
- `service.header.InvHeaderDocumentReader`: đọc theo company, đóng cursor, detach
  header qua writer trước khi sửa để JPA không tự flush lại đầu phiếu.
- `service.header.posting.InvHeaderPostingService`: calculation/accounting/tổng
  tiền và ghi cuối; tái sử dụng cả cho POS/BOM, không đưa vào workflow độc quyền.
- `service.header.execution.InvHeaderExecutionService`: release, tạo task sau
  commit và posting sau khi task hoàn tất. Đây là command tiếp theo của WMS.
- `service.header.InvHeaderWriter`: giữ optimistic version, tenant/audit và JDBC
  batch hiện có. Refactor workflow không thay writer hoặc cơ chế import batch.

Một lần lưu cuối là **một lần cho mỗi command**: start, cancel, finish hoặc post
sau execution. Calculation cập nhật DTO/tổng tiền trước lần chốt; không thêm
`repo.save(header)` ở giữa để chuyển trạng thái hoặc ghi tổng. Cập nhật metadata
lỗi sau rollback là transaction phục hồi riêng, không phải lần lưu thành công thứ hai.

## Hiệu năng và điểm cần giữ

Mọi command luôn khóa `invHeader(company,id)` và key `wmsRequest` tương thích WMS.
Gom thêm khóa site/kho/vị trí/lô từ cả dòng hàng lẫn dòng lô; cấu hình giá cấp công
ty còn lấy khóa `itemSite(company,item,0)` để hai nhà máy không cập nhật cùng giá
đồng thời. Nguồn REQ-GR/REQ-GI/REQ-TRANSFER, LSX, manual lot và task giữ key hiện hữu.

Chờ tối đa 5 giây cho mỗi khóa ở mỗi lần thử; tối đa 3 lần, nghỉ 100 ms giữa các
lần lấy khóa thất bại. Các khóa đã lấy dở được nhả trước khi nghỉ. Chỉ retry lấy
khóa, không tự chạy lại calculation/HTTP khi nghiệp vụ đã bắt đầu. Thread bị ngắt
phải dừng ngay và giữ interrupt flag. Watchdog gia hạn đến commit/rollback;
transaction ngoài sở hữu khóa qua `afterCompletion` nếu action tham gia transaction đó.

Trước nghiệp vụ, dựng lại tập khóa từ dữ liệu hiện tại và kiểm tập khóa đã lấy
bao phủ đầy đủ. Nếu bucket/nguồn/task đã đổi trong lúc chờ thì báo lỗi trước khi
ghi; caller có thể gửi lại request mới. Không tự ghi tiếp dưới khóa của snapshot cũ.
Callback ghi sổ GI/Transfer sau execution dùng cùng `LockService` và scope audit.
Khóa Picking lấy thêm từ execution và issue-link còn hiệu lực, gồm lô/vị trí
thực lấy, staging và bucket tồn chính thức; không suy ra tất cả từ dòng kế hoạch.
Các entity đọc làm snapshot được detach trong RAM để cache L1/OSIV không che dữ
liệu mới khi kiểm tra lại sau khóa; không thêm query refresh theo từng dòng.
GR-PO chỉ đăng ký báo kết quả phê duyệt khi phiếu còn PENDING. Callback lặp bị
guard từ chối không được báo rollback ngược về PO cho lần duyệt trước đã thành công.

Không có query/API theo từng dòng trong cụm này. Reader có thể giữ List dòng của
một phiếu để lập khóa/validate/ghi batch; không tái sử dụng snapshot trước khóa để
bỏ lần đọc kiểm tra sau khóa. Với tổng pending/hold Transfer, collect trực tiếp
từ cursor có fetch size 500 rồi đóng trước query kế tiếp. Nhánh ADJ chỉ đếm dòng
và gom Item trực tiếp trên cursor; không tải List entity chỉ để đếm.

Test trọng tâm: lifecycle khóa/commit/rollback, tập khóa nguồn/đích, stream đóng cả
khi lỗi, audit context, một điểm ghi cuối, approval failure/retry và marker Transfer.
