# Quy ước phát triển SCM Inventory Service

Tài liệu này là chỉ dẫn bắt buộc cho mọi AI coding agent và người đóng góp khi làm
việc trong repository. Phạm vi áp dụng là toàn bộ cây thư mục bên dưới file này.
Nếu một thư mục con có `AGENTS.md` riêng, file gần mã nguồn được sửa nhất được ưu
tiên; các quy tắc an toàn, dữ liệu và kiểm thử trong file gốc vẫn luôn có hiệu lực.

## 1. Thứ tự ưu tiên

Khi có mâu thuẫn, áp dụng theo thứ tự:

1. Yêu cầu trực tiếp của người dùng/chủ nhiệm công việc.
2. Quy tắc trong `AGENTS.md` gần file đang sửa nhất.
3. Quy tắc trong file này.
4. Tài liệu nghiệp vụ hiện hành trong `.agents/business/` và `docs/`.
5. Cách làm đã được sử dụng nhất quán trong module/package liên quan.

Không coi `.agents/chats/` là đặc tả chính thức. Chat chỉ là nguồn tham khảo để tìm
bối cảnh; phải kiểm chứng quyết định bằng code, test, migration hoặc tài liệu nghiệp
vụ hiện hành trước khi triển khai.

## 2. Bối cảnh kỹ thuật

- Java 21, Spring Boot, Gradle multi-module.
- `service`: ứng dụng chạy thực tế, package gốc `com.xdp.inv`.
- `sdk`: contract dùng chung cho service khác, package gốc `com.xdp.scm_inv.sdk`.
- PostgreSQL/Flyway, Spring Data JPA và custom JDBC.
- Kafka cho tích hợp bất đồng bộ; Redis cho cache/distributed lock.
- Có mục tiêu build GraalVM Native Image, Docker và Helm/Kubernetes.
- Schema chính: `scm_inv_service`.

Các lệnh chuẩn chạy từ repository root:

```powershell
.\gradlew.bat :service:compileJava
.\gradlew.bat :service:test
.\gradlew.bat :sdk:compileJava
.\gradlew.bat test
```

Ưu tiên chạy test hẹp trước, sau đó mới mở rộng:

```powershell
.\gradlew.bat :service:test --tests "com.xdp.inv.package.ClassNameTest"
```

Không tự ý chạy service, Docker Compose, migration trên database dùng chung, publish
artifact hoặc deploy nếu người dùng chưa yêu cầu rõ.

## 3. Quy trình bắt buộc trước khi sửa

1. Đọc `git status --short`; không ghi đè, hoàn nguyên hoặc format lại thay đổi có
   sẵn của người dùng.
2. Đọc trọn file cần sửa, test liên quan và các caller/callee trực tiếp.
3. Tìm `AGENTS.md` ở thư mục hiện tại và các thư mục cha.
4. Với nghiệp vụ WMS, bắt đầu từ `.agents/business/wms/README.md`, sau đó chỉ đọc
   tài liệu được README trỏ đến cho luồng liên quan.
5. Tìm implementation tương tự đang hoạt động trước khi tạo abstraction mới.
6. Xác định phạm vi ảnh hưởng: API/SDK, database, transaction, Kafka, cache, lịch sử
   tồn kho, accounting và native image.
7. Nếu yêu cầu còn mơ hồ nhưng có thể chọn phương án an toàn, nêu giả định và làm
   thay đổi nhỏ nhất. Chỉ hỏi lại khi lựa chọn có thể đổi contract, dữ liệu hoặc
   hành vi nghiệp vụ.

## 4. Nguyên tắc thay đổi

- Sửa đúng nguyên nhân gốc và giữ diff nhỏ, tập trung vào yêu cầu.
- Không refactor diện rộng, đổi tên hàng loạt, nâng dependency hoặc format file
  không liên quan trong cùng một thay đổi.
- Không xóa logic cũ chỉ vì trông dư thừa; trước tiên phải tìm caller, reflection,
  Spring wiring, serialization và consumer bên ngoài.
- Không thêm dependency nếu JDK hoặc thư viện hiện có đã giải quyết được.
- Không để code chết, import thừa, debug print, TODO không có ngữ cảnh hoặc file
  tạm trong commit.
- Không sửa file sinh tự động, artifact trong `build/`, binary hoặc ZIP.
- Comment giải thích lý do/ràng buộc nghiệp vụ, không diễn giải lại câu lệnh Java.
- Mọi thay đổi hành vi phải có test hoặc giải thích rõ vì sao không thể test tự động.

## 5. Kiến trúc và ranh giới module

### `sdk`

- Chỉ chứa contract công khai: API interface, client, DTO, request/response, search,
  constant và utility thực sự dùng chung.
- Không phụ thuộc implementation trong `service`, entity JPA, repository hoặc cấu
  hình runtime nội bộ.
- Thay đổi DTO/API được xem là thay đổi contract. Phải kiểm tra tương thích JSON,
  nullability, enum/constant, consumer và source/binary compatibility.
- Ưu tiên bổ sung field tương thích ngược. Không đổi tên/xóa field hoặc endpoint
  nếu chưa có kế hoạch migration và xác nhận của người dùng.

### `service`

- Controller chỉ xử lý transport, validation đầu vào và gọi application/service.
  Không đặt tính toán tồn kho hoặc query phức tạp trong controller.
- Service điều phối transaction và use case; handler/policy chứa nhánh nghiệp vụ
  chuyên biệt; repository chỉ chịu trách nhiệm truy cập dữ liệu.
- Entity không được trả trực tiếp qua API. Map sang DTO/response rõ ràng.
- Không tạo phụ thuộc vòng giữa controller, service, handler và repository.
- Code mới theo feature/package nghiệp vụ hiện hữu, đặc biệt với WMS; không đẩy mọi
  lớp vào các package `service`, `utils` hoặc `common` chung chung.

## 6. Quy ước Java/Spring

- Tên class/interface là danh từ mô tả trách nhiệm; method là động từ. Dùng thuật
  ngữ nghiệp vụ đang có: `Request`, `Task`, `Picking`, `PutAway`, `Allocation`,
  `Fulfillment`, `Execution`.
- Một class nên có một trách nhiệm chính. Nếu class tiếp tục phình to, tách theo
  use case/policy/query thay vì tạo helper tổng hợp.
- Ưu tiên constructor injection. Dependency là `private final`; không thêm field
  injection mới.
- Không bắt `Exception` chung rồi bỏ qua. Giữ nguyên nguyên nhân lỗi và dùng cơ chế
  exception/message hiện có của dự án.
- Không dùng `System.out/err`. Log có cấu trúc, đúng level, không log token, mật
  khẩu, dữ liệu cá nhân hoặc toàn bộ payload nhạy cảm.
- Không dùng `double`/`float` cho tiền, giá hoặc số lượng cần độ chính xác. Dùng
  `BigDecimal`, quy định scale/rounding theo nghiệp vụ, so sánh bằng `compareTo`.
- Không dùng magic string/number cho trạng thái, command, transaction type hoặc
  message key. Tái sử dụng constant/enum hiện có; chỉ tạo mới tại nơi sở hữu khái
  niệm.
- Collection trả về nên rỗng thay vì `null` khi contract cho phép.
- Validation tại biên hệ thống, nhưng invariant quan trọng phải được kiểm tra lại
  ở service/domain vì caller không chỉ đến từ REST.
- Tôn trọng conventions/Lombok hiện có trong package; không trộn phong cách chỉ để
  “làm sạch”.

## 7. Transaction, đồng thời và hiệu năng

- Đặt `@Transactional` tại public service/use-case boundary. Method chỉ đọc dùng
  `readOnly = true` khi phù hợp.
- Không dựa vào `@Transactional` khi gọi self-invocation hoặc private method.
- Không thực hiện HTTP/Kafka chậm trong database transaction nếu có thể tách an
  toàn; nếu bắt buộc, ghi rõ lý do và hành vi retry/idempotency.
- Với cập nhật tồn kho, allocation, lot hoặc WMS execution, phải phân tích race
  condition, lost update và thứ tự lock. Dùng chiến lược locking hiện hữu và giữ
  thứ tự lock nhất quán.
- Event phụ thuộc dữ liệu đã commit phải chạy `AFTER_COMMIT` hoặc theo outbox/cơ
  chế hiện có; không phát event thành công trước khi transaction chắc chắn thành
  công.
- Kafka consumer/listener phải idempotent hoặc chống xử lý lặp. Không giả định
  message chỉ đến một lần hay luôn đúng thứ tự.
- Tránh N+1 query, query trong loop và load toàn bảng. Với batch lớn, chunk dữ liệu
  và tái sử dụng custom batch mechanism hiện có.
- Mọi cache phải có quy tắc key, tenant scope và invalidation rõ ràng. Không dùng
  cache để che lỗi consistency.

## 8. Bất biến dữ liệu kho bắt buộc bảo vệ

- Code nghiệp vụ là định danh liên service: `itemCode`, `siteCode`,
  `warehouseCode`, `locationCode`; không đưa lại phụ thuộc ID liên service.
- Entity/database dùng `lotId`/`lot_id`; API có thể dùng `lotCode`. Backend resolve
  code sang ID trước; chỉ fallback ID theo contract hiện hành.
- Không đưa lại `lotMasterId`/`lot_master_id`.
- `available` phải nhất quán với mô hình hiện hành, thông thường là
  `onHand - allocated`; không cập nhật một đại lượng mà bỏ quên các số dư liên quan.
- Mọi biến động được duyệt phải giữ đồng bộ giữa master, allocation, lot, history,
  WMS fulfillment/execution và accounting có liên quan.
- Transfer phải là cặp giảm nguồn/tăng đích cân bằng, cùng quantity/reference và có
  đủ lịch sử hai phía.
- Cancel/reversal phải đảo tác động theo nghiệp vụ, không xóa dấu vết của giao dịch
  đã phát sinh nếu đặc tả không cho phép.
- Không làm tròn ngầm hoặc ép số âm về 0 để “sửa” sai lệch. Fail rõ ràng khi vi
  phạm invariant.
- Mọi query/update dữ liệu tenant phải giữ tenant/company scope; không được để dữ
  liệu của tenant này đọc hoặc cập nhật tenant khác.

Chi tiết nghiệp vụ WMS nằm tại `.agents/business/wms/`. Nếu code và tài liệu không
khớp, không âm thầm chọn một bên: ghi nhận điểm lệch, kiểm tra test/migration gần
nhất và báo người dùng khi quyết định có thể ảnh hưởng dữ liệu.

## 9. API, validation và message

- Giữ nhất quán HTTP method, status, pagination và response envelope với controller
  lân cận.
- Endpoint mới phải có validation, authorization/permission theo cơ chế hiện tại
  và OpenAPI annotation nếu package đang dùng.
- Không lộ entity, stack trace, SQL, internal ID hoặc thông tin nhạy cảm trong lỗi.
- Message cho người dùng phải dùng message key/i18n hiện có. Nếu thêm key, cập nhật
  đồng thời:
  - `service/src/main/resources/language/message.properties`
  - `service/src/main/resources/language/message_vi.properties`
- Không tái sử dụng một message key cho ý nghĩa nghiệp vụ khác.
- API list/search cần giới hạn hoặc pagination; không tạo endpoint trả toàn bộ dữ
  liệu tăng trưởng không giới hạn.

## 10. Database và Flyway

- Thay đổi schema bắt buộc có migration mới trong
  `service/src/main/resources/db/migration/`.
- Không sửa migration đã được chia sẻ/triển khai. Tạo migration tiến mới để sửa.
- Tên file theo convention hiện tại `VyyyyMMdd_nn__mo_ta_snake_case.sql`; kiểm tra
  version chưa tồn tại.
- Migration phải an toàn với dữ liệu hiện có: cân nhắc default, backfill,
  nullability, index, unique constraint, foreign key và thời gian lock.
- Với cột bắt buộc trên bảng có dữ liệu: thêm nullable/default, backfill theo batch
  nếu cần, xác minh, rồi mới `NOT NULL`.
- Index phải dựa trên query thực tế và thứ tự cột; unique constraint phải đúng
  tenant/business key.
- DDL và JPA mapping phải khớp tên, kiểu, độ dài, precision/scale và nullability.
- Custom/native SQL phải dùng bind parameter. Không nối input vào SQL.
- Không chạy migration phá hủy hoặc script sửa dữ liệu production tự động.
  Destructive migration phải có xác nhận, kế hoạch backup/rollback và truy vấn kiểm
  tra trước/sau.

## 11. Bảo mật và cấu hình

- Không thêm secret, credential, token, private key hoặc dữ liệu production vào
  source, test, log hay tài liệu.
- Không sao chép các credential lịch sử đang có sang file mới. Khi chạm vào khu
  vực đó, đề xuất chuyển sang environment/secret manager nhưng không tự ý rotate.
- Cấu hình theo môi trường dùng environment variable/secret/config mechanism hiện
  có; không hard-code URL nội bộ hoặc giá trị của riêng một môi trường.
- Không tắt authentication, authorization, validation, TLS hoặc certificate check
  để làm test qua.
- Kiểm tra authorization ở server; không tin tenant/user/role do client tự khai.
- Validate filename/path/URL và chống injection/SSRF/path traversal tại biên.

## 12. Quy tắc kiểm thử

- Bug fix phải có regression test thất bại trước fix và thành công sau fix khi khả
  thi.
- Test business rule ở unit/service level; test mapping/query/constraint bằng JPA
  hoặc repository test; test contract ở controller/API level khi thay đổi API.
- Bao phủ happy path và các biên quan trọng: null/rỗng, zero/âm, thiếu tồn, duplicate,
  sai trạng thái, sai tenant, retry/idempotency và concurrent update nếu liên quan.
- Không làm test pass bằng cách giảm assertion, bỏ test, tăng timeout tùy tiện hoặc
  mock chính logic cần kiểm chứng.
- Test phải độc lập, deterministic; không phụ thuộc thứ tự chạy, đồng hồ thực, mạng
  bên ngoài hoặc database dùng chung.
- Dùng builder/fixture rõ nghĩa; không tạo setup khổng lồ che mất hành vi đang test.
- Sau thay đổi, tối thiểu chạy compile module và test hẹp liên quan. Khi thay đổi
  contract, persistence hoặc luồng nghiệp vụ dùng chung, chạy toàn bộ
  `:service:test` và test/compile `sdk` tương ứng nếu môi trường cho phép.

Nếu không chạy được test do dependency/hạ tầng, báo chính xác lệnh đã chạy, lỗi và
phần nào vẫn chưa được xác minh; không khẳng định “đã hoàn tất” chung chung.

## 13. Definition of Done

Một thay đổi chỉ hoàn tất khi:

- Yêu cầu và acceptance criteria đã được đáp ứng, không mở rộng ngoài phạm vi.
- Contract, invariant tồn kho, transaction, tenant và backward compatibility đã
  được rà soát.
- Code compile; test liên quan pass hoặc blocker được báo rõ.
- Có migration/message/documentation tương ứng nếu thay đổi yêu cầu chúng.
- `git diff --check` không báo lỗi và diff không chứa secret/debug/artifact.
- Tài liệu nghiệp vụ được cập nhật khi hành vi nghiệp vụ thực sự thay đổi.
- Bàn giao nêu ngắn gọn: đã đổi gì, file chính, test đã chạy, rủi ro hoặc việc còn
  lại.

## 14. Tổ chức tài liệu và mở rộng rule

- Tài liệu nghiệp vụ WMS: `.agents/business/wms/`.
- Tài liệu kỹ thuật/decision log đang được theo dõi: `docs/`.
- Không tạo báo cáo phân tích tạm thời ở repository root.
- Khi một bounded context lớn dần (ví dụ `wms/request`, `wms/operation`, `job`), có
  thể thêm `AGENTS.md` ngay tại root của context đó. Chỉ ghi quy tắc riêng của vùng,
  không sao chép toàn bộ file này.
- Rule mới phải kiểm chứng được, chỉ rõ phạm vi và lý do. Tránh các câu chủ quan như
  “code sạch”, “tối ưu”, “best practice” nếu không có tiêu chí cụ thể.
- Khi rule không còn đúng, sửa rule trong cùng thay đổi làm đổi kiến trúc/quy trình.

