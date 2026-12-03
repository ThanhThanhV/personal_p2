# MCP Kho — cấu hình và vận hành nhanh

Tra cứu Tổng kho/Nhà máy (Site), kho, hàng, tồn, chứng từ và truy vết Kho.
Hướng dẫn này đủ để cấu hình kết nối cơ bản khi không có quyền xem scm-docs.

## 1. Luồng và quy tắc 3W

`Chat → MCP Center → /mcp → tool → kiểm quyền user/company → service đọc dữ liệu`.

- **When:** dùng tool đọc theo mốc thời gian và trạng thái nghiệp vụ được hỏi;
  cấu hình kết nối sau deploy hoặc khi thay token/URL.
- **Where:** dữ liệu của Kho, đúng company và phạm vi người dùng được xem;
  cấu hình trên container/namespace của chính scm-inv.
- **Who:** người vận hành cấp credential kết nối; user chat có assertion `sub`/`cid`,
  grant gọi tool và quyền nghiệp vụ. Không nhận uid/cid tự khai từ câu hỏi.

Ví dụ câu hỏi: Tổng kho/Nhà máy được xem, kho thuộc Site, tồn của hàng tại kho. Tool chỉ đọc; không tự duyệt hoặc sửa chứng từ.

## 2. Hành vi khi chưa cấu hình

Thiếu token/null/rỗng/chuỗi trắng thì server, registry và skills MCP đều tắt,
kể cả MCPC_ENABLED=true; ứng dụng nghiệp vụ vẫn khởi động. Có token thì giữ cờ
hiện hữu, MCPC_ENABLED=false vẫn tắt. Token sai/hết hạn do MCP Center xác thực.

CI không còn hook MCP, script patch cluster hoặc tự tạo Secret. Helm chỉ render
env người vận hành khai; push code không tự cấu hình Rancher. Không cần thêm
CI variable MCPC_REG_TOKEN theo luồng thủ công dưới đây.

## 3. Lấy token và nhập ở đâu

1. Trên MCP Center đúng môi trường, vào **Máy chủ MCP → Token đăng ký**.
   Dev: [Token đăng ký](https://dev-v3.xdp.vn/#/mcp-center/reg-tokens).
2. Tạo registration token: tên `scm-inv-dev` hoặc `scm-inv-beta`, slug pattern
   chính xác `scm-inv`, environment đúng đích; hết hạn/auto approve theo policy.
   Sao chép token đầy đủ `mcpr_...`, không dùng prefix trong bảng danh sách.
   Nếu đã có token của chính app/môi trường thì dùng lại; không lấy token app khác.
3. Trong Rancher, chọn đúng cluster/namespace, tạo Secret Generic/Opaque
   **`scm-inv-mcp`**, key **`MCPC_REG_TOKEN`**, value là token đầy đủ.
   Không lưu token vào Git/application YAML hoặc Secret dùng chung của DB.
4. Gắn env vào đúng container theo phần 4, lưu và rollout/restart. Token env
   không hot reload; cấp/đổi Secret xong phải tạo lại pod.

Không phải tạo MCP server thủ công trước khi dùng auto-registration: app gửi
đăng ký sau khi đã bật và có token. Approval/PENDING và grants vẫn xử lý riêng.

## 4. Cấu hình Rancher/Helm

| Môi trường | Namespace | Deployment/container/Service | MCPC_BASE_URL |
|---|---|---|---|
| Dev | scm | scm-inv-service | http://scm-inv-service.scm.svc.cluster.local:8080 |
| Beta | erp | scm-inv-service-v3 | http://scm-inv-service-v3.erp.svc.cluster.local:8080 |

Xác nhận tên Service, port và cluster thực tế trước khi áp. Gateway/orchestrator
bên dưới là ví dụ hạ tầng dev/beta đang tham chiếu, không phải URL Rancher.

### 4.1. Chọn cluster và project trên giao diện

Các tên trường dưới đã đối chiếu khi cấu hình PO trên Rancher dev 2.4.8 ngày
03/12/2026; dùng cùng cách thao tác cho Kho, thay đúng mapping của Kho trong bảng.
Đây không phải ghi nhận đã cấu hình lại Kho/beta trong lượt kiểm PO đó.

1. Mở [Rancher dev](https://manager.xdp.vn) → chọn cluster **dev**.
2. Chọn **Projects/Namespaces** → tìm và mở project **scm**.
3. Kiểm thanh điều hướng đang là **dev / scm**, namespace đích **scm**.
   Beta chọn project chứa namespace **erp**, workload **scm-inv-service-v3**.

### 4.2. Tạo Secret, giới hạn trong một namespace

1. Chọn **Resources → Secrets → Add Secret**.
2. **Name:** scm-inv-mcp.
3. **Scope:** chọn **Available to a single namespace**, rồi **Namespace: scm**
   cho dev hoặc **erp** cho beta. Không để mặc định all namespaces của project.
4. Trong **Secrets Values**: **Key** = MCPC_REG_TOKEN, **Value** = token đầy đủ
   của Kho ở môi trường đó. Nếu đã có token đúng đích thì dùng lại, không rotate
   hoặc lấy token PO/Project. Không chép token vào tài liệu/Git hoặc Secret DB.
5. Bấm **Save**; kiểm Secret scm-inv-mcp, đúng namespace và key MCPC_REG_TOKEN.

### 4.3. Gắn biến môi trường và nguồn token vào workload

1. Chọn **Resources → Workloads** → mở **scm-inv-service** trên dev.
2. Ở đầu trang workload, chọn **More Actions → Edit** → mở **Environment Variables**.
3. Dùng **Add Variable** để thêm bảng dưới. Biến đã có thì sửa dòng hiện hữu,
   không tạo trùng tên; không dán token vào nhóm biến literal này.

| Variable | Value |
|---|---|
| MCPC_ENABLED | true |
| MCPC_SLUG | scm-inv |
| MCPC_REG_URL | http://mcp-gateway.knowledge:8080 |
| MCPC_RUNTIME_URL | http://mcp-orchestrator.knowledge:8080 |
| MCPC_BASE_URL | Callback đúng hàng dev/beta ở đầu phần 4 |
| SPRING_CONFIG_IMPORT | classpath:mcp-config.yml, khi cấu hình runtime cũ chưa import MCP |

Source mới đã có import, nhưng ConfigMap mount ngoài có thể cũ. Nếu biến
SPRING_CONFIG_IMPORT hoặc spring.config.import đã chứa import khác thì gộp
danh sách, không ghi đè. Bản JAR triển khai phải có resource mcp-config.yml.

4. Trong **Inject Values From Another Resource**, bấm **Add From Source**:

| Trường trên Rancher | Giá trị |
|---|---|
| Type | Secret |
| Source | scm-inv-mcp |
| Key | Chọn MCPC_REG_TOKEN, không để All cho dòng mới |
| Prefix or Alias | MCPC_REG_TOKEN |

5. Giữ các dòng **Config Map / generic-config / All** và **Secret / db / All**
   đang có, env telemetry/nghiệp vụ, image, replica, ports và volume/mount.

Rancher 2.4.8 đã dùng không hiển thị tùy chọn optional ở biểu mẫu nguồn Secret;
thao tác này không đồng nghĩa đã đặt optional=true. Phải có Secret/key trước
khi Save. Muốn optional=true thì khai rõ trong manifest/Helm ở phần 4.6.
Secret required bị xóa/thiếu key có thể chặn pod trước khi Java chạy.

### 4.4. Health Check — chọn delay theo thời gian khởi động thực tế

Trong Edit Workload, mở **Health Check**; kiểm **Readiness Check** và **Liveness
Check** dùng cổng ứng dụng 8080. Giữ cấu hình Kho đang hoạt động nếu không có lỗi.
Nếu pod restart lúc chưa mở cổng, vào pod → **Events** tìm **Liveness probe failed:
connection refused** và **Container ... failed liveness probe, will be restarted**,
rồi đối chiếu log **Started Application in ... seconds** trước khi chỉnh riêng
**Start Checking After** của Liveness Check. Không chọn None để bỏ kiểm tra.

Tham khảo đã xác minh trên **PO dev**, không phải thông số đã áp cho Kho:
readiness bắt đầu sau 30 giây; liveness sau 180 giây; TCP 8080, interval=2 giây,
timeout=2 giây, unhealthy=3. PO cần khoảng 90 giây khởi động nên delay cũ 30 giây
gây vòng restart. Kho cần chọn ngưỡng theo thời gian khởi động thực tế của Kho.

### 4.5. Save và xác nhận đã áp vào pod mới

1. Bấm **Save** cuối Edit Workload. Kiểm đã quay về danh sách/chi tiết workload;
   nếu vẫn ở form thì kiểm validation và bấm lưu khi nút hiển thị đầy đủ.
2. Mở lại workload → **Environment Variables**: kiểm env MCP và dòng nguồn
   **scm-inv-mcp / MCPC_REG_TOKEN / MCPC_REG_TOKEN**, không có token literal.
3. Chờ workload **Active**, **Ready Scale: 1**, pod mới **Running**, restart không
   tăng. Không dùng trạng thái pod cũ còn chạy để kết luận bản mới đã sẵn sàng.
4. Cần xem lỗi: tại dòng pod mới → **More Actions → View Logs**; mở **Events**
   của pod để phân biệt thiếu Secret, lỗi probe và lỗi khởi động/kết nối.
5. Trên [MCP Registry dev](https://dev-v3.xdp.vn/#/mcp-center/mcp-registry), tải lại
   → scm-inv → **Xem**. Tab **Tổng quan** phải có ACTIVE/HEALTHY, callback đúng,
   instance UP và User context REQUIRED; xét duyệt nếu đang PENDING.
6. Kiểm 10 tool và skill inventory-query theo bản source triển khai.
   Quyền L1/L2 và chat bằng user thật kiểm riêng.

Nếu Save bị footer che trên màn hình hẹp, cuộn/đổi kích thước cửa sổ để thấy nút.
Nếu **View/Edit YAML** chỉ hiện "[object Object]", chọn Cancel rồi dùng Edit;
không lưu đè nội dung lỗi đó lên workload.

### 4.6. Mẫu values/manifest khi Helm hoặc GitOps quản lý

Nếu Helm/GitOps quản lý workload, **gộp** phần sau vào values/manifest của release
để lần upgrade sau giữ cấu hình; không thay toàn bộ env/envFrom đang có.
Chỉnh trực tiếp Deployment có thể bị Helm/GitOps ghi đè. Ví dụ **dev**:

```yaml
container:
  env:
    - name: MCPC_ENABLED
      value: "true"
    - name: MCPC_SLUG
      value: scm-inv
    - name: MCPC_REG_URL
      value: http://mcp-gateway.knowledge:8080
    - name: MCPC_RUNTIME_URL
      value: http://mcp-orchestrator.knowledge:8080
    - name: MCPC_BASE_URL
      value: http://scm-inv-service.scm.svc.cluster.local:8080
    - name: MCPC_REG_TOKEN
      valueFrom:
        secretKeyRef:
          name: scm-inv-mcp
          key: MCPC_REG_TOKEN
          optional: true
```

Beta: đổi callback theo bảng, Secret cùng tên trong namespace erp chứa token beta.
Rancher sửa workload trực tiếp thì khai tương đương tại phần Environment Variables,
MCPC_REG_TOKEN lấy từ Secret/key. optional=true tránh pod chờ khi chưa cấp Secret;
Java sẽ tắt MCP nếu không nhận token. Giữ các env nghiệp vụ, DB/Kafka/Redis,
image, replica, probe, envFrom và volume/mount; không khai trùng tên env.

Application entry point mới đã import `classpath:mcp-config.yml`. Nếu đang mount
ConfigMap application.yml cũ, bổ sung `spring.config.import: classpath:mcp-config.yml`
vào cấu hình quản lý; gộp với import khác đang có. Kiểm rendered manifest của
release thực tế vì shared chart CI có thể khác chart local trong repo.

## 5. Kiểm tra sau deploy và tắt kết nối

1. Pod Ready, đúng image/SHA và ứng dụng nghiệp vụ hoạt động.
2. Nếu log báo thiếu token: kiểm đúng Secret/key/namespace, env container và pod
   đã restart. Nếu token có mà chưa bật: kiểm MCPC_ENABLED và import YAML.
3. Gateway/orchestrator chạy, truy cập được callback `/mcp`; MCP Center nhận đúng
   slug, instance/heartbeat và tool REQUIRED. Xét duyệt server nếu đang PENDING.
4. Cấp nhóm tool/L1/L2 đúng đối tượng rồi chat thử user có/không có quyền.
   Giữ upstream key, user assertion và quyền dữ liệu; không tắt xác thực để test qua.
5. Tắt MCP bằng MCPC_ENABLED=false rồi rollout/restart. Việc bỏ automation trong
   source không tự xóa env/Secret đã có trên cluster.

Build JAR không cần token. Native/AOT cần kiểm riêng: cờ lúc build có thể loại
bean, không coi việc bật cờ runtime là đã phục hồi được bean đó.

## 6. Điểm đọc code và mở rộng

- [Cấu hình YAML](../../../../../resources/mcp-config.yml): identity, URL, transport, security và cờ bật/tắt.
- [Gate token](config/InvMcpEnvironmentPostProcessor.java): chạy sau ConfigData,
  trước điều kiện tạo bean; chỉ tắt ba thành phần MCP khi chưa có token.
- [Guard](config/InvMcpConfiguration.java): giữ các bất biến bảo vệ endpoint.
- `tool/`: khai báo tool/mô tả 3W; `service/`, `repository/`: đọc dữ liệu theo quyền.
- `support/`: user/tenant và lỗi; `dto/`: contract chat; `utils/`: logic thuần dùng chung.
- [Skills runtime](../../../../../resources/mcp/skills): hướng dẫn agent chọn tool, hỏi lại khi tên mơ hồ.
  README này dành cho người triển khai, không phải resource skill được công bố.

Khi thêm tool: xác định 3W, giữ quyền/tenant và giới hạn truy vấn, bổ sung DTO,
constants, test và cập nhật skill tương ứng. Giá trị môi trường lấy từ YAML/env;
không đưa token hoặc danh tính user vào mô tả tool.
