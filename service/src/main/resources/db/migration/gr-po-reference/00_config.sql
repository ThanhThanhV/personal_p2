-- CHỈ KHAI BÁO MỘT LẦN trong cùng tab SQL/connection; không sửa CID ở file khác.
-- 1. Chạy file này ngoài transaction (autocommit), sau đó chạy 01_check.sql.
-- 2. Nếu cần sửa, xác minh database/CID rồi chạy lại config;
--    chạy toàn bộ 02_migrate.sql, cuối cùng 03_verify.sql.
-- 3. Đổi tab/kết nối hoặc reconnect thì chạy lại config. SET chỉ giữ trong session hiện tại.
-- Không dùng SET LOCAL: các file check ROLLBACK nhưng tham số session vẫn được giữ.
-- Nếu migrate báo lỗi: chạy ROLLBACK; trước. Server/port tự lấy từ PostgreSQL,
-- không cần nhập localhost/port SSH tunnel. Tự lấy địa chỉ không xác minh được anh đã chọn đúng môi trường.
-- Nếu chạy 02 bỏ COMMIT cuối, hãy kết thúc lượt đó bằng COMMIT/ROLLBACK trước khi chạy lại.
-- Phạm vi đã kiểm chứng: beta/nspace; snapshot 1.448 dòng Kho, 425 GR đủ, 1.080 GR chưa nhận.
-- Chỉ đổi CID không biến bộ này thành migrate prod tổng quát; khác snapshot phải đối soát lại.
SET scm_migrate.company_id=''; -- Bắt buộc điền CID công ty cần chạy, chỉ tại dòng này.
SET scm_migrate.expected_database='nspace';
SELECT set_config('scm_migrate.expected_server',coalesce(host(inet_server_addr()),''),false),
       set_config('scm_migrate.expected_port',coalesce(inet_server_port()::text,''),false);
-- Quy tắc migrate: Kho nhận đủ từng dòng GR-PO thì đóng GR theo dữ liệu Kho.
-- Không gọi/xác nhận đóng FM trong SQL; nếu cần sẽ xử lý FM riêng sau.

DO $company$
BEGIN
 IF current_setting('scm_migrate.company_id') !~ '^[1-9][0-9]{0,18}$' THEN
  RAISE EXCEPTION 'Chưa khai báo CID hợp lệ: điền company_id trong 00_config.sql rồi chạy lại';
 END IF;
 IF current_setting('scm_migrate.company_id')::numeric>9223372036854775807 THEN
  RAISE EXCEPTION 'CID vượt giới hạn bigint; kiểm tra lại mã công ty';
 END IF;
END $company$;

SELECT current_setting('scm_migrate.company_id')::bigint AS company_id,
 current_database() AS database,inet_server_addr() AS server,inet_server_port() AS port,
 pg_is_in_recovery() AS replica,
 current_setting('scm_migrate.expected_database') AS expected_database,
 current_setting('scm_migrate.expected_server') AS expected_server,
 current_setting('scm_migrate.expected_port') AS expected_port;
