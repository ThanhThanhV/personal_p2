# Nhật ký Học hỏi & Kiến thức Dự án (Lessons Learned & Code History)

Tài liệu này ghi chép các kiến thức nghiệp vụ cốt lõi, bài học kinh nghiệm thu được trong quá trình phát triển dự án và lịch sử các thay đổi mã nguồn quan trọng.

---

## 1. Kiến thức Nghiệp vụ Tích lũy (Domain Knowledge)

### A. Phương pháp Tính Giá vốn (Average Cost)
*   Hệ thống sử dụng **Moving Average (Bình quân gia quyền di động)** để tính giá vốn ngay khi duyệt phiếu nhập kho (Goods Receipt).
*   Đơn giá trung bình (`averageCost`) được cập nhật tại bảng `ItemSite` ở cấp độ Nhà máy (Site).
*   **Lưu ý**: Đối với các giao dịch xuất kho (Goods Issue), đơn giá xuất được lấy trực tiếp từ `averageCost` hiện tại của `ItemSite` làm `unitCost` trên dòng chi tiết phiếu kho.

### B. Cơ chế Đồng bộ Chứng từ (Kafka & Sync Handlers)
*   Khi có sự kiện từ PO hoặc SO, consumer sẽ đẩy vào `SyncTransactionService`.
*   Tùy thuộc vào cấu hình `syncAuto = true`, hệ thống tự động duyệt phiếu kho và thực hiện tính toán số lượng khả dụng/giá vốn qua các bộ `CalculationHandler`.

---

## 2. Các Mẫu Thiết kế Cốt lõi (Design Patterns & Performance)

### A. Ghi Batch hiệu năng cao (`XDPBaseBatchSaver`)
*   Không sử dụng lưu từng dòng bằng JPA/Hibernate vì chi phí kết nối và kiểm tra thực thể lớn.
*   Sử dụng JDBC Connection thuần, gom nhóm câu lệnh INSERT/UPDATE bằng `PreparedStatement.addBatch()` và thực thi theo lô (`batchSize`).

### B. Table Partitioning (Phân vùng bảng)
*   Các bảng lịch sử có lượng bản ghi khổng lồ (`item_warehouse_history`, `lot_history`, `item_site_history`) được phân vùng theo tháng.
*   **Quy tắc**: Khi viết truy vấn SQL native, bắt buộc phải có điều kiện lọc theo trường phân vùng (`trans_date` hoặc `create_date`) để PostgreSQL tối ưu hóa kế hoạch quét phân vùng (partition pruning), tránh quét toàn bộ bảng (full table scan).

---

## 3. Lịch sử Thay đổi Code Quan trọng (Important Code History)

*   **2026-06-22**: 
    *   Tổ chức lại toàn bộ cấu trúc thư mục agent: di chuyển `AGENTS.md` và `chats/` vào thư mục [.agents/](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/.agents).
    *   Tích hợp thêm bộ công cụ script tự động kiểm soát cổng bị chiếm dụng và tắt tiến trình Java bị treo [.agents/scripts/](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/.agents/scripts).
    *   Khởi tạo tài liệu học hỏi kiến trúc tổng thể [.agents/learning.md](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/.agents/learning.md).

---

## 4. Nhật ký tự học của Agent (Self-learning Log)

> [!TIP]
> Mỗi khi giải quyết xong một lỗi khó hoặc cài đặt một nghiệp vụ mới phức tạp, Agent nên ghi nhận vào phần này để các phiên Agent tiếp theo có thể kế thừa ngay lập tức mà không mất thời gian nghiên cứu lại từ đầu.

*   **2026-06-24 - Nâng cấp Cột Code & Khắc phục lỗi DDL cho Bảng Phân Vùng**:
    *   **Vấn đề**: Các bảng phân vùng PostgreSQL (`lot_history`, `item_warehouse_history`, `item_site_history`, `warehouse_monthly_summary`) gặp lỗi khi Hibernate `ddl-auto: update` cố gắng tự động thêm cột (`site_code`, `warehouse_code`, `item_code`, `location_code`) hoặc tạo lại Index.
    *   **Khắc phục**: 
        *   Tất cả các thao tác DDL (thêm cột, tạo index, unique index/constraint) đối với các bảng phân vùng phải được thực hiện thông qua script SQL chạy trực tiếp trên CSDL để tránh lỗi của Hibernate.
        *   Khi tạo Index, Unique Index hoặc Primary Key trên bảng phân vùng, bắt buộc phải bao gồm cả cột phân vùng (như `trans_date`, `create_date` hoặc `month_date`).
        *   Đã lưu trữ kịch bản script chuyển đổi dữ liệu và index chi tiết từ dạng ID sang Code tại file [.agents/migration_partition_tables_to_code.sql](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/.agents/migration_partition_tables_to_code.sql).


