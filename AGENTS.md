# SCM Inventory Service — AI Bootstrap

File này chỉ là điểm vào dành cho AI coding agent. Tài liệu chi tiết không được
lưu trong repository.

## Bắt buộc trước khi làm việc

1. Xác định thư mục tài liệu từ biến môi trường `SCM_DOCS_ROOT`. Nếu biến chưa
   được cấu hình trên máy Windows hiện tại, dùng:
   `D:\DOCUMENT\scm-docs`
2. Đọc mục lục tài liệu dùng chung tại:
   `${SCM_DOCS_ROOT}\README.md`
3. Đọc toàn bộ quy tắc riêng của Inventory Service tại:
   `${SCM_DOCS_ROOT}\services\scm-inv\governance\AGENTS.md`
4. Đọc mục lục của Inventory Service tại:
   `${SCM_DOCS_ROOT}\services\scm-inv\README.md`
5. Với nghiệp vụ WMS, bắt đầu từ:
   `${SCM_DOCS_ROOT}\services\scm-inv\business\wms\README.md`
6. Với luồng liên service, đọc thêm:
   `${SCM_DOCS_ROOT}\integration\README.md`
7. Chỉ đọc tiếp tài liệu của đúng phân hệ đang xử lý: inbound, outbound,
   transfer, item location, testing hoặc deployment.

Nếu không truy cập được các đường dẫn trên, phải báo người dùng và không tự suy
đoán các quy tắc hoặc quyết định nghiệp vụ có thể ảnh hưởng dữ liệu.

## Quy tắc lưu trữ

- Không tạo lại thư mục `.agents/`.
- Không lưu chat, báo cáo phân tích, tài liệu nghiệp vụ hoặc script migration thủ
  công trong repository.
- Tài liệu nghiệp vụ mới hoặc cập nhật phải lưu dưới:
  `${SCM_DOCS_ROOT}\services\scm-inv\business\`
- Ghi chú kỹ thuật dùng chung lưu dưới:
  `${SCM_DOCS_ROOT}\services\scm-inv\reference\`
- Script migration thủ công lưu dưới:
  `${SCM_DOCS_ROOT}\services\scm-inv\database\manual\`
- Flyway runtime bắt buộc vẫn tạo tại:
  `service/src/main/resources/db/migration/`
- Sau khi tạo Flyway runtime, đồng bộ bản tra cứu sang:
  `${SCM_DOCS_ROOT}\services\scm-inv\database\flyway\`

Khi bàn giao, nêu rõ tài liệu ngoài repository nào đã được đọc hoặc cập nhật.

## Hướng dẫn MCP trong source

Theo yêu cầu chủ nhiệm ngày 03/12/2026,
`service/src/main/java/com/xdp/inv/mcp/README.md` là ngoại lệ được giữ ngay trong
source: hướng dẫn cấu hình/vận hành tối thiểu cho người không truy cập scm-docs.
Giữ nội dung khớp implementation, không chứa credential; tài liệu mở rộng vẫn
lưu tại scm-docs.
