# Hướng dẫn Dừng/Tác vụ (Kill Tasks & Port Killer Guide)

Dịch vụ `scm-inv-service` chạy trên nhiều cổng (port) khác nhau và sử dụng Redis lock cho các background jobs. Tài liệu này hướng dẫn cách dừng các tiến trình bị treo hoặc xung đột cổng.

## 1. Dọn dẹp cổng bị xung đột (Port Killer)

Nếu bạn gặp lỗi cổng đã được sử dụng (ví dụ `Port 8080 is already in use`), bạn có thể sử dụng script PowerShell được tạo sẵn:

*   **Đường dẫn script**: [.agents/scripts/kill-ports.ps1](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/.agents/scripts/kill-ports.ps1)
*   **Các cổng mặc định quét**: `8080` (Spring Boot), `5432` (PostgreSQL), `6379` (Redis), `9092` (Kafka), `5984` (CouchDB).
*   **Cách chạy**:
    ```powershell
    # Chạy mặc định quét toàn bộ cổng cấu hình
    powershell -ExecutionPolicy Bypass -File .agents/scripts/kill-ports.ps1

    # Hoặc truyền danh sách cổng cụ thể
    powershell -ExecutionPolicy Bypass -File .agents/scripts/kill-ports.ps1 -Ports 8080,8081
    ```

## 2. Dừng các tiến trình Java của dự án (Java Killer)

Nếu ứng dụng Spring Boot chạy ngầm hoặc bị đơ mà không tìm được PID, bạn có thể quét và tắt nhanh các tiến trình Java có dòng lệnh chứa chữ `scm-inv` hoặc `inv`:

*   **Đường dẫn script**: [.agents/scripts/kill-java.ps1](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/.agents/scripts/kill-java.ps1)
*   **Cách chạy**:
    ```powershell
    powershell -ExecutionPolicy Bypass -File .agents/scripts/kill-java.ps1
    ```

## 3. Các Background Jobs và Khóa Redis (Redis Redisson Lock)

Hệ thống sử dụng **Redisson Distributed Lock** qua `JobLockService` để khóa các jobs như:
*   `WarehouseMonthlySummaryJob` (Tổng hợp kho hàng tháng)
*   `PartitionMaintenanceJob` (Tạo phân vùng bảng)

Nếu các jobs này bị kẹt và khóa Redis chưa được giải phóng, các node khác sẽ không thể chạy được job. 
*   **Giải pháp**: Truy cập vào Redis client (`redis-cli`) và xóa các key lock tương ứng:
    ```bash
    # Kết nối vào redis và tìm key lock
    redis-cli
    keys *lock*
    
    # Xóa key lock để giải phóng
    del <key_lock_name>
    ```
