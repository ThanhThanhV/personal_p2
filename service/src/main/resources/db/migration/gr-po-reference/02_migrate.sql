-- Chạy 00_config.sql MỘT LẦN trên cùng connection trước khi chạy file này.
-- CID/database lấy từ 00_config.sql; IP/port tự thu thập tại connection chạy config.
-- Chạy 01_check.sql trước; xem từng vấn đề rồi mới chạy file này và 03_verify.sql sau đó.
-- Tên file không có tiền tố V/R: chạy tay, không được đổi thành migration Flyway tự động.
-- Dữ liệu beta đã migrate rồi: chỉ cần chạy check/verify, không cần apply lại nếu không có lệch.
-- MIGRATE THỦ CÔNG beta/nspace, company đã khai báo trong 00_config.sql. Chạy TOÀN BỘ file cùng session.
-- Không tự chạy bởi Flyway. Cuối file COMMIT; muốn chạy thử thì đổi thành ROLLBACK.
-- 00_config.sql tự thu thập IP/port; vẫn cần chọn đúng database/CID trước khi chạy.
-- Có thể xem: SELECT current_database(), inet_server_addr(), inet_server_port(), pg_is_in_recovery();
-- Theo yêu cầu migrate: Kho nhận đủ từng dòng GR-PO thì đóng GR, không chặn bởi FM.
-- CLOSED là trạng thái đóng GR theo Kho trong lượt migrate này; không xác nhận FM đã đóng.
-- Cuối file trả danh sách GR nhận đủ để đối soát/xử lý FM riêng sau, không tự gọi FM.
-- Có lỗi thì chạy ROLLBACK; trước khi chạy lại. Không bỏ guard hoặc sửa số kỳ vọng để ép chạy.
-- Không chạy lại file khi lượt trước còn transaction mở: BEGIN không tạo transaction lồng.
-- Nếu bỏ COMMIT cuối để xem dữ liệu, phải COMMIT hoặc ROLLBACK lượt đó trước khi chạy lại.
-- Backup trước sửa được lưu trong schema scm_migration_backup, tên bảng trả ở cuối file.
-- Cần quyền CREATE schema/table. Backup chứa dữ liệu công ty, giữ quyền truy cập phù hợp.
-- Trạng thái lấy từ code PO: ApplicationConstants.BusinessStatus (String, không phải số).
-- gr_header.request_status: open = Mở; partial = Một phần; close = Đóng.
-- GrInventoryProgressService.calculate tính riêng từng dòng; không bù thừa dòng này cho thiếu dòng khác.
-- Chưa nhận: open/NONE, inventory_synced=false, inventory_closed=false, close_state=NONE.
-- Nhận một phần: partial/PARTIAL, inventory_synced=true, inventory_closed=false, close_state=NONE.
-- Nhận đủ mọi dòng: close/COMPLETE, synced=true, closed=true, close_state=CLOSED, có close_date.
-- status là trạng thái phê duyệt riêng; không gán open/partial/close vào cột status.
-- Runtime có DRAFT/PENDING nhưng script chỉ sửa Kho approved hoặc pending đã chứng minh ghi sổ.
-- Bộ này cố định snapshot 425 COMPLETE + 1.080 NONE; nếu có PARTIAL mới sẽ dừng để đánh giá lại.
-- Tham chiếu: Kho.ref_id -> GR line.id; Kho.ref_header_code -> GR header.code; Kho.ref_code -> GR line.code.
-- ref_usage phía PO: GR(source_code/source_trans_id) -> INV-GR(target_code/target_trans_id).
-- Thiếu/trùng/sai usage thì dừng; chỉ gỡ usage mồ côi, không tạo bản ghi để hợp thức hóa.
-- receipt_order_quantity là lượng còn được nhận trước lần nhập; chỉ backfill 1:1, đủ lượng, cùng đơn vị cơ sở.
BEGIN ISOLATION LEVEL REPEATABLE READ;
SET LOCAL lock_timeout='5s';
SET LOCAL statement_timeout='90s';
SET LOCAL idle_in_transaction_session_timeout='60s';
DO $target$
BEGIN
 IF nullif(current_setting('scm_migrate.expected_database',true),'') IS NULL
 OR nullif(current_setting('scm_migrate.expected_server',true),'') IS NULL
 OR nullif(current_setting('scm_migrate.expected_port',true),'') IS NULL THEN
  RAISE EXCEPTION 'Chưa có cấu hình kết nối hợp lệ; chạy ROLLBACK rồi chạy riêng 00_config.sql trên cùng connection TCP'
   USING DETAIL=format('Kết nối hiện tại: database=%s, server=%s, port=%s, replica=%s',
    current_database(),host(inet_server_addr()),inet_server_port(),pg_is_in_recovery());
 END IF;
 IF current_database()<>current_setting('scm_migrate.expected_database')
 OR host(inet_server_addr()) IS DISTINCT FROM current_setting('scm_migrate.expected_server')
 OR inet_server_port()::text IS DISTINCT FROM current_setting('scm_migrate.expected_port') OR pg_is_in_recovery() THEN
  RAISE EXCEPTION 'Kết nối không khớp cấu hình hoặc đang ở máy dự phòng; không thực hiện migrate'
   USING DETAIL=format('Khai báo: database=%s, server=%s, port=%s. Hiện tại: database=%s, server=%s, port=%s, replica=%s',
    current_setting('scm_migrate.expected_database'),current_setting('scm_migrate.expected_server'),
    current_setting('scm_migrate.expected_port'),current_database(),host(inet_server_addr()),
    inet_server_port(),pg_is_in_recovery()),
   HINT='Chạy ROLLBACK; xác nhận đúng database/công ty rồi chạy lại 00_config.sql trên cùng connection. IP/port tự lấy từ PostgreSQL, không cần nhập port SSH tunnel.';
 END IF;
 IF EXISTS(SELECT 1 FROM pg_trigger g JOIN pg_class t ON t.oid=g.tgrelid
 JOIN pg_namespace n ON n.oid=t.relnamespace WHERE n.nspname IN('scm_inv_service','scm_po_service')
 AND NOT g.tgisinternal AND g.tgenabled<>'D') THEN
  RAISE EXCEPTION 'Có trigger tùy chỉnh đang hoạt động chưa được đánh giá; dừng để tránh tác động ngoài phạm vi';
 END IF;
END $target$;
-- Chỉ dọn bảng tạm thuộc session hiện tại, không xóa bảng cùng tên ở schema nghiệp vụ/public.
-- Không dùng IF NOT EXISTS để tái sử dụng kế hoạch cũ có thể thuộc CID hoặc snapshot khác.
DROP TABLE IF EXISTS pg_temp.receipt_plan;
DROP TABLE IF EXISTS pg_temp.orphan_usage;
DROP TABLE IF EXISTS pg_temp.gr_plan;
DROP TABLE IF EXISTS pg_temp.migration_backup_manifest;
LOCK TABLE md_service.item,scm_inv_service.inv_header,scm_inv_service.inv_transaction,
 scm_po_service.gr_header,scm_po_service.gr_transaction,scm_po_service.po_header,
 scm_po_service.po_transaction,scm_po_service.ref_usage IN SHARE ROW EXCLUSIVE MODE;
-- Chặn lượng vượt trước khi lọc kế hoạch, để không che lỗi bằng điều kiện quantity bằng nhau.
DO $quantity$
DECLARE invalid_source bigint;
BEGIN
 SELECT g.id INTO invalid_source
 FROM scm_inv_service.inv_transaction t
 JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
 JOIN scm_po_service.gr_transaction g ON g.company_id=t.company_id AND g.id=t.ref_id
 WHERE t.company_id=current_setting('scm_migrate.company_id')::bigint AND h.trans_type='GR-PO' AND h.status=1
 AND t.status IN(1,2) AND NOT coalesce(h.canceled,false)
 AND coalesce(h.ref_type,'')<>'DOCUMENT-CANCEL' AND g.status NOT IN(0,4) AND t.unit=g.unit
 GROUP BY g.id,g.quantity HAVING sum(t.quantity)>g.quantity LIMIT 1;
 IF FOUND THEN
  RAISE EXCEPTION 'Dòng GR ID %: tổng số lượng Kho vượt số lượng GR; dừng toàn bộ, không cắt lượng hoặc bù chéo dòng', invalid_source;
 END IF;
 SELECT g.id INTO invalid_source
 FROM scm_po_service.ref_usage u
 JOIN scm_po_service.gr_transaction g ON g.company_id=u.company_id AND g.id=u.source_trans_id
 JOIN scm_inv_service.inv_transaction t ON t.company_id=u.company_id AND t.id=u.target_trans_id
 WHERE u.company_id=current_setting('scm_migrate.company_id')::bigint AND u.source_type='GR' AND u.target_type='INV-GR'
 AND u.status=1 AND u.unit=g.unit AND g.status NOT IN(0,4)
 GROUP BY g.id,g.quantity HAVING sum(u.quantity)>g.quantity LIMIT 1;
 IF FOUND THEN
  RAISE EXCEPTION 'Dòng GR ID %: tổng số lượng ref_usage có phiếu Kho đích vượt số lượng GR; kiểm tra lượng và tham chiếu trùng', invalid_source;
 END IF;
END $quantity$;
CREATE TEMP TABLE receipt_plan ON COMMIT DROP AS
      SELECT t.id,t.item_id,t.inv_header_id,h.code inv_code,t.ref_id,g.header_id gr_header_id,gh.code gr_code,
        g.code gr_line_code,t.quantity,t.unit,m.unit base_unit,g.quantity order_quantity,
        t.status old_status,t.base_quantity old_base,t.base_unit old_unit,t.ref_code old_ref_code,
        t.receipt_order_quantity old_order_quantity
      FROM scm_inv_service.inv_transaction t
      JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
      JOIN scm_po_service.gr_transaction g ON g.company_id=t.company_id AND g.id=t.ref_id
      JOIN scm_po_service.gr_header gh ON gh.company_id=g.company_id AND gh.id=g.header_id AND gh.code=t.ref_header_code
      JOIN md_service.item m ON m.company_id=t.company_id AND m.id=t.item_id
      WHERE t.company_id=current_setting('scm_migrate.company_id')::bigint AND h.trans_type='GR-PO' AND h.status=1 AND t.status IN(1,2)
        AND NOT coalesce(h.canceled,false) AND coalesce(h.ref_type,'')<>'DOCUMENT-CANCEL'
        AND gh.trans_type='GR-PO' AND gh.status=1 AND g.status NOT IN(0,4)
        AND g.item_id=t.item_id AND g.item_code IS NOT DISTINCT FROM t.item_code
        AND g.site_id=t.site_id AND g.warehouse_id=t.warehouse_id
        AND g.unit=t.unit AND t.unit=m.unit AND t.quantity>0 AND g.quantity=t.quantity
    ;

CREATE TEMP TABLE orphan_usage ON COMMIT DROP AS SELECT u.id FROM scm_po_service.ref_usage u
      WHERE u.company_id=current_setting('scm_migrate.company_id')::bigint AND u.source_type='GR' AND u.target_type='INV-GR' AND u.status=1
      AND NOT EXISTS(SELECT 1 FROM scm_inv_service.inv_transaction t WHERE t.company_id=u.company_id AND t.id=u.target_trans_id);

CREATE TEMP TABLE gr_plan ON COMMIT DROP AS
      WITH line AS (
        SELECT g.header_id,g.id,g.quantity required,coalesce(sum(p.quantity),0) received
        FROM scm_po_service.gr_transaction g LEFT JOIN receipt_plan p ON p.ref_id=g.id
        WHERE g.company_id=current_setting('scm_migrate.company_id')::bigint AND g.status IS DISTINCT FROM 0 AND g.status IS DISTINCT FROM 4 AND g.quantity>0 GROUP BY g.header_id,g.id,g.quantity
      ), progress AS (
        SELECT header_id,bool_or(received>required) over_received,
          CASE WHEN bool_and(received=required) THEN 'COMPLETE'
               WHEN bool_or(received>0) THEN 'PARTIAL' ELSE 'NONE' END progress
        FROM line GROUP BY header_id
      )
      SELECT h.id,h.code,coalesce(p.progress,'NONE') progress,coalesce(p.over_received,false) over_received,
        CASE WHEN p.progress='COMPLETE' THEN 'close' WHEN p.progress='PARTIAL' THEN 'partial' ELSE 'open' END request_status,
        CASE WHEN p.progress='COMPLETE' THEN 'CLOSED' ELSE 'NONE' END close_state,
        coalesce(p.progress='COMPLETE',false) inventory_closed,coalesce(p.progress IN('COMPLETE','PARTIAL'),false) synced
      FROM scm_po_service.gr_header h LEFT JOIN progress p ON p.header_id=h.id
      WHERE h.company_id=current_setting('scm_migrate.company_id')::bigint AND h.trans_type='GR-PO' AND h.status=1
    ;
DO $guard$
BEGIN
 IF NOT ((SELECT count(*) FROM receipt_plan) = 1448) THEN RAISE EXCEPTION 'Không đủ 1.448 dòng Kho hợp lệ: kiểm tra nguồn GR, mã phiếu, hàng hóa, site, kho, đơn vị và số lượng; không tự ghép tham chiếu thiếu'; END IF;
 IF NOT (NOT ((SELECT EXISTS(SELECT 1 FROM receipt_plan GROUP BY ref_id HAVING count(*)<>1)))) THEN RAISE EXCEPTION 'Một dòng GR được nhiều dòng Kho tham chiếu; chưa chứng minh được snapshot từng lần nhận, dừng để đối soát'; END IF;
 IF NOT ((SELECT count(*) FROM scm_inv_service.inv_transaction t JOIN scm_inv_service.inv_header h
      ON h.company_id=t.company_id AND h.id=t.inv_header_id WHERE t.company_id=current_setting('scm_migrate.company_id')::bigint AND h.trans_type='GR-PO'
      AND h.status=1 AND t.status IS DISTINCT FROM 0 AND t.status IS DISTINCT FROM 4 AND NOT coalesce(h.canceled,false)
      AND coalesce(h.ref_type,'')<>'DOCUMENT-CANCEL') = 1448) THEN RAISE EXCEPTION 'Phạm vi Kho đã thay đổi hoặc có dòng chưa đối chiếu được; không bỏ qua dòng có trạng thái hoặc tham chiếu bất thường'; END IF;
 IF NOT ((SELECT count(*) FROM receipt_plan p JOIN scm_po_service.ref_usage u
      ON u.company_id=current_setting('scm_migrate.company_id')::bigint AND u.source_type='GR' AND u.target_type='INV-GR' AND u.status=1
      AND u.source_trans_id=p.ref_id AND u.source_code=p.gr_code AND u.target_trans_id=p.id
      AND u.target_code=p.inv_code AND u.quantity=p.quantity AND u.unit=p.unit
      AND u.base_quantity=p.quantity AND u.base_unit=p.base_unit) = 1448) THEN RAISE EXCEPTION 'Tham chiếu GR sang Kho không khớp đủ: kiểm tra ID dòng, mã phiếu, lượng, lượng cơ sở và đơn vị của ref_usage'; END IF;
 IF NOT ((SELECT count(*) FROM receipt_plan p JOIN scm_po_service.gr_transaction g
      ON g.company_id=current_setting('scm_migrate.company_id')::bigint AND g.id=p.ref_id JOIN scm_po_service.po_transaction t
      ON t.company_id=g.company_id AND t.id=g.ref_id JOIN scm_po_service.po_header h
      ON h.company_id=t.company_id AND h.id=t.header_id AND h.code=g.ref_header_code
      WHERE t.item_id=g.item_id) = 1448) THEN RAISE EXCEPTION 'Thiếu hoặc sai đường tham chiếu GR về PO nguồn trong cùng công ty; không sửa dữ liệu khi chưa xác định đúng nguồn'; END IF;
 IF NOT (NOT ((SELECT EXISTS(SELECT 1 FROM receipt_plan p WHERE old_status=2 AND (
      NOT EXISTS(SELECT 1 FROM scm_inv_service.lot_transaction l WHERE l.company_id=current_setting('scm_migrate.company_id')::bigint AND l.inv_transaction_id=p.id)
      OR NOT EXISTS(SELECT 1 FROM scm_inv_service.item_site_history i WHERE i.company_id=current_setting('scm_migrate.company_id')::bigint AND i.inv_header_id=p.inv_header_id AND i.item_id=p.item_id)
      OR NOT EXISTS(SELECT 1 FROM scm_inv_service.migrate_item_site_history i WHERE i.company_id=current_setting('scm_migrate.company_id')::bigint AND i.inv_header_id=p.inv_header_id AND i.item_id=p.item_id)))))) THEN RAISE EXCEPTION 'Dòng Kho đang chờ duyệt thiếu bằng chứng đã ghi sổ từ lô hoặc lịch sử tồn; không được tự chuyển sang đã duyệt'; END IF;
 IF NOT (NOT ((SELECT EXISTS(SELECT p.id FROM receipt_plan p LEFT JOIN scm_po_service.ref_usage u
      ON u.company_id=current_setting('scm_migrate.company_id')::bigint AND u.source_type='GR' AND u.target_type='INV-GR' AND u.status=1
      AND (u.source_trans_id,u.source_code,u.target_trans_id,u.target_code,u.quantity,u.unit,u.base_quantity,u.base_unit)
      =(p.ref_id,p.gr_code,p.id,p.inv_code,p.quantity,p.unit,p.quantity,p.base_unit)
      GROUP BY p.id HAVING count(u.id)<>1)))) THEN RAISE EXCEPTION 'Mỗi dòng Kho phải có đúng một ref_usage hợp lệ; phát hiện tham chiếu thiếu, trùng hoặc sai dữ liệu'; END IF;
 IF NOT ((SELECT count(*) FROM scm_po_service.ref_usage WHERE company_id=current_setting('scm_migrate.company_id')::bigint
      AND source_type='GR' AND target_type='INV-GR' AND status=1) = (1448 + (SELECT count(*) FROM orphan_usage))) THEN RAISE EXCEPTION 'Có ref_usage hoạt động ngoài các dòng Kho đã đối chiếu và tham chiếu mồ côi được phép gỡ; dừng để kiểm tra'; END IF;
 IF NOT (NOT ((SELECT EXISTS(SELECT 1 FROM gr_plan WHERE over_received)))) THEN RAISE EXCEPTION 'Tổng lượng Kho vượt số lượng yêu cầu của ít nhất một dòng GR; không bù chéo giữa các dòng hoặc cắt lượng vượt'; END IF;
 IF NOT (NOT ((SELECT EXISTS(SELECT 1 FROM gr_plan p JOIN scm_po_service.gr_header h ON h.company_id=current_setting('scm_migrate.company_id')::bigint AND h.id=p.id
      WHERE h.request_status='close' AND NOT coalesce(h.inventory_closed,false)
      AND p.progress<>'COMPLETE')))) THEN RAISE EXCEPTION 'Có GR đóng thủ công nhưng Kho chưa nhận đủ; dừng để tránh tự mở lại phiếu'; END IF;
 IF (SELECT count(*) FROM gr_plan WHERE progress='COMPLETE')<>425 OR (SELECT count(*) FROM gr_plan WHERE progress='NONE')<>1080 THEN RAISE EXCEPTION 'Phạm vi GR khác snapshot đã đối soát: cần đúng 425 phiếu nhận đủ và 1.080 phiếu chưa nhận; không sửa số kiểm tra để ép chạy'; END IF;
END $guard$;
SELECT progress,count(*) FROM gr_plan GROUP BY progress;
-- Backup ba bảng của đúng công ty, trong cùng transaction, trước DML.
-- Mỗi lần chạy dùng tên riêng; không ghi đè backup cũ. ROLLBACK cũng hủy backup lượt thử.
CREATE SCHEMA IF NOT EXISTS scm_migration_backup;
CREATE TEMP TABLE migration_backup_manifest(source_table text, backup_table text) ON COMMIT DROP;
DO $backup$
DECLARE
 run_suffix text := to_char(clock_timestamp(), 'YYYYMMDD_HH24MISS_US') || '_' || pg_backend_pid();
 source_name text;
 backup_name text;
BEGIN
 FOREACH source_name IN ARRAY ARRAY['scm_inv_service.inv_transaction','scm_po_service.ref_usage','scm_po_service.gr_header'] LOOP
  backup_name := split_part(source_name,'.',2) || '_' || run_suffix;
  EXECUTE format('CREATE TABLE scm_migration_backup.%I AS SELECT * FROM %s WHERE company_id=$1', backup_name, source_name)
   USING current_setting('scm_migrate.company_id')::bigint;
  INSERT INTO migration_backup_manifest VALUES(source_name, 'scm_migration_backup.' || backup_name);
 END LOOP;
END $backup$;

UPDATE scm_inv_service.inv_transaction t SET
      status=1,base_quantity=p.quantity,base_unit=p.base_unit,ref_code=p.gr_line_code,
      receipt_order_quantity=p.order_quantity,version=coalesce(t.version,0)+1,modified_date=clock_timestamp(),update_by='migration-gr-inventory-20261208'
      FROM receipt_plan p WHERE t.company_id=current_setting('scm_migrate.company_id')::bigint AND t.id=p.id AND
      (t.status,t.base_quantity,t.base_unit,t.ref_code,t.receipt_order_quantity) IS DISTINCT FROM
      (1,p.quantity,p.base_unit,p.gr_line_code,p.order_quantity);

UPDATE scm_po_service.ref_usage u SET status=0,quantity=0,base_quantity=0,
      version=coalesce(u.version,0)+1,modified_date=clock_timestamp(),update_by='migration-gr-inventory-20261208'
      FROM orphan_usage p WHERE u.company_id=current_setting('scm_migrate.company_id')::bigint AND u.id=p.id;

UPDATE scm_po_service.gr_header h SET request_status=p.request_status,
      inventory_progress=p.progress,inventory_synced=p.synced,inventory_close_state=p.close_state,inventory_closed=p.inventory_closed,
      close_date=CASE WHEN p.inventory_closed THEN coalesce(h.close_date,clock_timestamp()) ELSE h.close_date END,
      version=coalesce(h.version,0)+1,modified_date=clock_timestamp(),update_by='migration-gr-inventory-20261208'
      FROM gr_plan p WHERE h.company_id=current_setting('scm_migrate.company_id')::bigint AND h.id=p.id AND
      ((h.request_status,h.inventory_progress,h.inventory_synced,h.inventory_close_state,h.inventory_closed)
      IS DISTINCT FROM(p.request_status,p.progress,p.synced,p.close_state,p.inventory_closed)
      OR (p.inventory_closed AND h.close_date IS NULL));
DELETE FROM orphan_usage;
DO $verify$
BEGIN
 IF NOT ((SELECT count(*) FROM receipt_plan p JOIN scm_inv_service.inv_transaction t ON t.company_id=current_setting('scm_migrate.company_id')::bigint AND t.id=p.id
      WHERE t.status=1 AND t.base_quantity=p.quantity AND t.base_unit=p.base_unit AND t.ref_code=p.gr_line_code
        AND t.receipt_order_quantity=p.order_quantity) = 1448) THEN RAISE EXCEPTION 'Hậu kiểm không đạt: metadata hoặc tham chiếu của 1.448 dòng Kho chưa khớp kế hoạch; không được commit'; END IF;
 IF NOT ((SELECT count(*) FROM scm_po_service.ref_usage WHERE company_id=current_setting('scm_migrate.company_id')::bigint AND source_type='GR' AND target_type='INV-GR' AND status=1) = 1448) THEN RAISE EXCEPTION 'Hậu kiểm không đạt: số ref_usage GR sang Kho đang hoạt động phải là 1.448; không được commit'; END IF;
 IF NOT ((SELECT count(*) FROM gr_plan p JOIN scm_po_service.gr_header h ON h.company_id=current_setting('scm_migrate.company_id')::bigint AND h.id=p.id
      WHERE (h.request_status,h.inventory_progress,h.inventory_synced,h.inventory_close_state,h.inventory_closed)
      IS NOT DISTINCT FROM(p.request_status,p.progress,p.synced,p.close_state,p.inventory_closed)
      AND (NOT p.inventory_closed OR h.close_date IS NOT NULL)) = 1505) THEN RAISE EXCEPTION 'Hậu kiểm không đạt: trạng thái yêu cầu, các cờ tiến độ hoặc ngày đóng của 1.505 GR chưa khớp; không được commit'; END IF;
END $verify$;
SELECT * FROM migration_backup_manifest ORDER BY source_table;
SELECT h.id AS gr_header_id,h.code AS gr_code,h.request_status,h.inventory_progress,
 h.inventory_synced,h.inventory_closed,h.inventory_close_state,h.close_date,
 'Đã đóng GR theo lượng Kho; FM chưa được SQL xác minh/thực hiện, xử lý riêng nếu cần' AS luu_y_fm
FROM gr_plan p JOIN scm_po_service.gr_header h
 ON h.company_id=current_setting('scm_migrate.company_id')::bigint AND h.id=p.id
WHERE p.progress='COMPLETE' ORDER BY h.id;
-- Chỉ đến đây khi toàn bộ guard/hậu kiểm đã đạt. Không chạy riêng COMMIT nếu trước đó có lỗi.
COMMIT;
