# Workflow Inventory — bản đồ đọc code

Phạm vi: `start-request`, `cancel-request`, `finish-request` của chứng từ kho và
kiểm kê. Đây là hướng dẫn bảo trì nằm cạnh source theo yêu cầu; đặc tả nghiệp vụ
và tài liệu liên service vẫn nằm trong `${SCM_DOCS_ROOT}` (mặc định
`D:\DOCUMENT\scm-docs`).

## Bắt đầu từ đâu?

`WorkflowHandler<T>` là hợp đồng chung gồm `start`, `cancel`, `finish`; T là kiểu
đầu phiếu của nghiệp vụ. Header và Audit triển khai trực tiếp, không thêm factory,
dispatcher hay lớp cha để chuyển tiếp. Facade inject handler tương ứng; callback
`updateAudit` chỉ thuộc Audit và không mở rộng hợp đồng chung.

| Nghiệp vụ | Đầu vào từ facade | Luồng chi tiết |
|---|---|---|
| Chứng từ kho | `InvHeaderService` → `inv_header.InvHeaderWorkflowHandler` | [inv_header/README.md](inv_header/README.md) |
| Kiểm kê | `InvAuditService` → `inv_audit.InvAuditWorkflowHandler` | [inv_audit/README.md](inv_audit/README.md) |
| Audit theo thread | `support.RequestContextScope` | Đặt và khôi phục company/người thao tác/thời gian cho callback JPA trong `finish` Header/Audit |

```text
controller → facade tương thích API → workflow theo nghiệp vụ
                                      ├─ khóa/transaction theo nghiệp vụ
                                      ├─ đọc lại, kiểm tra dữ liệu
                                      ├─ xử lý claim/tồn/serial hoặc snapshot kiểm kê
                                      └─ chốt trạng thái, lưu cuối, commit rồi nhả khóa
```

Header dùng khóa bao transaction qua `TransactionTemplate`; Audit dùng khóa gắn
với transaction qua `acquireTransactionLock`. Đọc README riêng trước khi thay đổi
thứ tự này. Không áp một cơ chế khóa chung chỉ vì hai API có cùng tên.

Phần dùng chung hiện có là hợp đồng và `RequestContextScope` (composition).
Chưa cần abstract: không có thuật toán chung start/cancel/finish để kế thừa mà vẫn
giữ nguyên thứ tự khóa/transaction/log của hai nghiệp vụ.

Phân biệt tenant datasource và audit context:

- HTTP filter `HttpInterceptor` của ns-lib chọn datasource theo `X-TENANT`, rồi
  `curCid`/`cid`, và clear khi kết thúc request. Không gọi lại setCurrentTenant từ
  company trong workflow vì có thể ghi đè tenant mà filter đã chọn.
- Kafka/job hoặc gọi trên thread riêng phải chuẩn bị tenant ở biên trước khi mở
  transaction/connection; chỉ truyền RequestContext không chọn datasource mới.
- Finish Header/Audit mở `RequestContextScope` cho callback JPA đọc company,
  requester/requestTime; scope sống qua commit/rollback và log của Audit rồi
  khôi phục caller. Scope không đổi tenant datasource hay tự truyền sang thread khác.
- Không mở/đóng scope audit trong thân start/cancel đang `@Transactional` rồi kỳ
  vọng scope còn đến commit của Spring proxy; commit xảy ra sau khi method trả về.
  Nếu gọi start/cancel/updateAudit ngoài HTTP, caller mở scope ở ngoài lần gọi
  bean Spring và chỉ đóng sau khi bean trả về; finish tự sở hữu scope của mình.

Interface không có annotation transaction hoặc method mặc định gọi qua lại.
Annotation của Audit ở public method của implementation và phải được gọi qua
bean Spring. Các facade giữ dependency kiểu handler cụ thể; Spring Boot dùng
proxy theo class để vẫn gọi được callback riêng `updateAudit`. Khi thay cấu hình
proxy phải kiểm tra lại wiring, không tự chuyển sang JDK proxy rồi cast về class.

## Cách mở rộng

- Giữ controller và facade mỏng; không gọi ngược từ workflow về facade.
- Giống WMS, bộ điều phối quản lý lifecycle; một `InvHeaderApprovalService` xử lý
  các kết quả hoàn tất bằng method trong cùng class. Không tạo factory/interface
  hoặc một bean cho mỗi nhánh release chỉ để chuyển tiếp một lời gọi.
  Audit chưa cần tách service xử lý kết quả vì chỉ cập nhật snapshot, không ghi sổ tồn kho.
- Dùng lại `InvHeaderWorkflowRules`, `InvHeaderWorkflowResources`, reader và các
  service posting/execution. Không tạo base class, interface hoặc handler chỉ để
  bao một lời gọi hay tách từng trạng thái.
- Mỗi thao tác Header chỉ có một nơi sở hữu lần ghi cuối. Service nghiệp vụ đã ghi thì bộ
  điều phối không ghi thêm. Release và posting sau thực thi là hai command riêng.
- Query theo company và bộ ID của phiếu; gom dữ liệu trước vòng tính toán, không
  query/gọi API theo từng dòng. Stream JPA phải có transaction và
  `try-with-resources`, kể cả khi validation ném lỗi.
- Query chỉ phục vụ Map/Set/tổng hợp thì collect trực tiếp từ cursor. List chỉ
  giữ khi cần nhiều bước validation hoặc ghi batch. `List.stream()` không biến
  List đã tải thành cursor DB; stream cũng không làm Map có bộ nhớ O(1).
- Query tổng hợp Transfer mới dùng fetch size 500. Map vẫn tăng theo số lô trong
  phiếu; không dùng cách này để đọc toàn bộ dữ liệu tenant. Tác vụ toàn kho phải
  có paging/chunk/checkpoint theo cơ chế batch hiện hữu.
- Comment tiếng Việt tập trung vào lý do, bất biến dữ liệu, retry và thứ tự lưu;
  không cần diễn giải lại từng câu lệnh.

## Format IntelliJ IDEA

Rule đặt ở `.editorconfig` và `config/intellij-code-style.xml` tại repository root:
Java dùng 4 dấu cách, continuation 8, lề 120, có ngoặc khối điều kiện/vòng lặp.
Trong IntelliJ bật EditorConfig, hoặc import XML tại
**Settings → Editor → Code Style → Java → Import Scheme → IntelliJ IDEA code style XML**.
Lệnh **Reformat Code** dùng cùng scheme; **Optimize Imports** xử lý import riêng.
Tên class/annotation phải khai báo ở block `import` và dùng tên ngắn trong code;
scheme tắt `Use fully qualified class names`. Chỉ giữ tên đầy đủ khi Java có xung đột
tên bắt buộc, hoặc bên trong chuỗi query/cấu hình cần chính xác tên class
(ví dụ JPQL `SELECT NEW ...`, vốn không dùng được import Java).
Biến phải khai báo kiểu dữ liệu tường minh, kể cả trong test, vòng lặp và
`try-with-resources`. Không dùng `var`, bao gồm cú pháp `(var value) -> ...` của lambda.

Chạy từ repository root bằng bản IntelliJ có formatter CLI hoạt động:

```powershell
.\tools\Format-Code.ps1 -IdeaHome '<thu-muc-cai-IntelliJ>'
.\tools\Format-Code.ps1 -IdeaHome '<thu-muc-cai-IntelliJ>' -Check
```

Mặc định chỉ format Java đang thay đổi, kể cả file mới; truyền `-Path` để chọn
file. Có thể truyền `-JavaHome` nếu cần JDK riêng. Script dùng cache/config tạm
riêng, không thay cấu hình IDE đang mở. `-Check` trả mã 1 khi còn file lệch format.

## Kiểm thử khi sửa

Chạy test hẹp `com.xdp.inv.service.workflow.*`, các test facade Header/Audit và
`com.xdp.inv.service.header.*`, sau đó toàn bộ `:service:test` và compile/test SDK.
Gradle chỉ chạy test khi application YAML bật `scm-build.tests.enabled`; chọn YAML
qua `-PtestApplication=<file>`. Không xem `SKIPPED` là test đã đạt. Giữ smoke DB
opt-in theo chính sách test, không dùng DB dev chung để thay cho unit test.

`WorkflowHandlerTransactionTest` đặt cả hai implementation trong cùng Spring
context, gọi qua hợp đồng chung và dùng transaction manager JDBC thật, mô phỏng
Connection/Redis I/O. Bao phủ thành công/lỗi nghiệp vụ/lỗi commit cho ba lệnh của
Header, ba lệnh của Audit và `updateAudit`: kiểm connection gắn với transaction,
commit/rollback trước nhả khóa, callback sau commit và log sau transaction. Lỗi
commit từ driver có thể có kết quả DB UNKNOWN; test yêu cầu truyền lỗi và không
phát thành công, không khẳng định DB đã rollback trong trường hợp chưa rõ kết quả.
