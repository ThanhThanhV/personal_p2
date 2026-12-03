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
