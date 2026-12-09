-- CHỈ KHAI BÁO MỘT LẦN trong cùng tab SQL/connection; không sửa CID ở file khác.
-- 1. Chạy file này ngoài transaction (autocommit), sau đó chạy 00_check.sql.
-- 2. Nếu cần sửa, xác minh target và FM, chỉnh các giá trị dưới đây rồi chạy lại config;
--    chạy toàn bộ 01_migrate.sql, cuối cùng 02_verify.sql.
-- 3. Đổi tab/kết nối hoặc reconnect thì chạy lại config. SET chỉ giữ trong session hiện tại.
-- Không dùng SET LOCAL: các file check ROLLBACK nhưng tham số session vẫn được giữ.
-- Phạm vi đã kiểm chứng: beta/nspace; snapshot 1.448 dòng Kho, 425 GR đủ, 1.080 GR chưa nhận.
-- Chỉ đổi CID không biến bộ này thành migrate prod tổng quát; khác snapshot phải đối soát lại.
SET scm_migrate.company_id='8399534749773824';
SET scm_migrate.expected_database='nspace';
SET scm_migrate.expected_server=''; -- IP máy chủ thực tế, lấy từ kết quả 00_check.sql.
SET scm_migrate.expected_port='';   -- Cổng máy chủ thực tế, lấy từ kết quả 00_check.sql.
SET scm_migrate.fm_disabled_confirmed='false'; -- Chỉ true sau xác minh FM runtime success=true/data=false.

SELECT current_setting('scm_migrate.company_id')::bigint AS company_id,
 current_database() AS database,inet_server_addr() AS server,inet_server_port() AS port;
