-- Chạy 00_config.sql MỘT LẦN trên cùng connection trước khi chạy file này.
-- Chỉ đọc. Chạy sau migrate; tất cả mismatch/orphan phải bằng 0.
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL statement_timeout='60s';
SELECT current_database() database,inet_server_addr() server,pg_is_in_recovery() replica;
WITH active AS (
 SELECT t.* FROM scm_inv_service.inv_transaction t
 JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
 WHERE t.company_id=current_setting('scm_migrate.company_id')::bigint AND h.trans_type='GR-PO' AND h.status=1
 AND t.status IS DISTINCT FROM 0 AND t.status IS DISTINCT FROM 4
 AND NOT coalesce(h.canceled,false) AND coalesce(h.ref_type,'')<>'DOCUMENT-CANCEL'
)
SELECT count(*) warehouse_lines,
 count(*) FILTER(WHERE t.status IS DISTINCT FROM 1
 OR t.receipt_order_quantity IS DISTINCT FROM g.quantity OR t.quantity IS DISTINCT FROM g.quantity
 OR t.base_quantity IS DISTINCT FROM t.quantity OR t.base_unit IS DISTINCT FROM t.unit
 OR t.unit IS DISTINCT FROM g.unit OR t.item_id IS DISTINCT FROM g.item_id
 OR t.site_id IS DISTINCT FROM g.site_id OR t.warehouse_id IS DISTINCT FROM g.warehouse_id) metadata_mismatch,
 count(*) FILTER(WHERE g.id IS NULL OR gh.code IS DISTINCT FROM t.ref_header_code OR g.code IS DISTINCT FROM t.ref_code) reference_mismatch
FROM active t LEFT JOIN scm_po_service.gr_transaction g ON g.company_id=t.company_id AND g.id=t.ref_id
LEFT JOIN scm_po_service.gr_header gh ON gh.company_id=g.company_id AND gh.id=g.header_id;
SELECT count(*) active_usage,
 count(*) FILTER(WHERE t.id IS NULL) orphan_usage,
 count(*) FILTER(WHERE t.id IS NOT NULL AND (u.source_trans_id,u.source_code,u.target_code,u.quantity,u.unit,u.base_quantity,u.base_unit)
 IS DISTINCT FROM(t.ref_id,t.ref_header_code,h.code,t.quantity,t.unit,t.base_quantity,t.base_unit)) usage_mismatch
FROM scm_po_service.ref_usage u LEFT JOIN scm_inv_service.inv_transaction t ON t.company_id=u.company_id AND t.id=u.target_trans_id
LEFT JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
WHERE u.company_id=current_setting('scm_migrate.company_id')::bigint AND u.source_type='GR' AND u.target_type='INV-GR' AND u.status=1;
-- Kiểm lượng riêng từng dòng GR và quan hệ một dòng Kho / một usage.
-- Cả ba chỉ số bên dưới phải bằng 0; không lấy tổng toàn phiếu để bù chéo dòng.
WITH warehouse AS (
 SELECT t.* FROM scm_inv_service.inv_transaction t
 JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
 WHERE t.company_id=current_setting('scm_migrate.company_id')::bigint AND h.trans_type='GR-PO' AND h.status=1 AND t.status=1
 AND NOT coalesce(h.canceled,false) AND coalesce(h.ref_type,'')<>'DOCUMENT-CANCEL'
), over_received AS (
 SELECT g.id FROM warehouse t
 JOIN scm_po_service.gr_transaction g ON g.company_id=t.company_id AND g.id=t.ref_id
 GROUP BY g.id,g.quantity HAVING sum(t.quantity)>g.quantity
), over_usage AS (
 SELECT g.id FROM scm_po_service.ref_usage u
 JOIN scm_po_service.gr_transaction g ON g.company_id=u.company_id AND g.id=u.source_trans_id
 JOIN scm_inv_service.inv_transaction t ON t.company_id=u.company_id AND t.id=u.target_trans_id
 WHERE u.company_id=current_setting('scm_migrate.company_id')::bigint AND u.source_type='GR' AND u.target_type='INV-GR' AND u.status=1
 GROUP BY g.id,g.quantity HAVING sum(u.quantity)>g.quantity
), invalid_usage_count AS (
 SELECT t.id FROM warehouse t
 LEFT JOIN scm_po_service.ref_usage u ON u.company_id=t.company_id AND u.target_trans_id=t.id
 AND u.source_type='GR' AND u.target_type='INV-GR' AND u.status=1
 GROUP BY t.id HAVING count(u.id)<>1
)
SELECT (SELECT count(*) FROM over_received) so_dong_gr_vuot_luong_kho,
 (SELECT count(*) FROM over_usage) so_dong_gr_vuot_luong_usage,
 (SELECT count(*) FROM invalid_usage_count) so_dong_kho_thieu_hoac_trung_usage;
-- Trạng thái yêu cầu (String): open=Mở, partial=Một phần, close=Đóng.
-- Kỳ vọng snapshot này: 425 close/COMPLETE/CLOSED/true/true; 1.080 open/NONE/NONE/false/false.
SELECT request_status,inventory_progress,inventory_close_state,inventory_synced,inventory_closed,count(*)
FROM scm_po_service.gr_header WHERE company_id=current_setting('scm_migrate.company_id')::bigint AND trans_type='GR-PO' AND status=1
GROUP BY 1,2,3,4,5 ORDER BY 1;
ROLLBACK;

-- Báo cáo chi tiết độc lập, cùng tiêu chí với 01_check.sql.
-- Chạy 00_config.sql MỘT LẦN trên cùng connection trước khi chạy file này.
-- CHỈ ĐỌC: chạy toàn bộ file trước và sau migrate, không sửa dữ liệu.
-- Phạm vi cố định beta/nspace company đã khai báo trong 00_config.sql; không phải script prod tổng quát.
-- Dòng tổng đầu tiên cho biết tổng lỗi. Tối đa 200 lỗi chi tiết kèm ID/mã phiếu ở phía dưới.
-- Có lỗi không có nghĩa cứ chạy migrate là sửa được: 02_migrate.sql sẽ dừng khi không đủ bằng chứng.
-- Không so sánh hoặc cộng quantity khác đơn vị; các trường hợp đó được báo lỗi riêng.
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL statement_timeout='60s';
SELECT current_database() AS database,inet_server_addr() AS server,
       inet_server_port() AS port,pg_is_in_recovery() AS replica;
WITH warehouse AS (
 SELECT t.*,h.code inv_code FROM scm_inv_service.inv_transaction t
 JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
 WHERE t.company_id=current_setting('scm_migrate.company_id')::bigint AND h.trans_type='GR-PO' AND h.status=1
 AND t.status IS DISTINCT FROM 0 AND t.status IS DISTINCT FROM 4
 AND NOT coalesce(h.canceled,false) AND coalesce(h.ref_type,'')<>'DOCUMENT-CANCEL'
), usage AS (
 SELECT * FROM scm_po_service.ref_usage WHERE company_id=current_setting('scm_migrate.company_id')::bigint
 AND source_type='GR' AND target_type='INV-GR' AND status=1
), matched AS (
 SELECT t.*,g.id gr_line_id,g.header_id gr_header_id,g.code gr_line_code,gh.code gr_code,
 g.quantity gr_quantity,g.unit gr_unit,m.unit md_unit,g.ref_id po_line_id,
 g.ref_header_code po_header_code,
 (g.item_id,g.item_code,g.site_id,g.warehouse_id) IS NOT DISTINCT FROM
 (t.item_id,t.item_code,t.site_id,t.warehouse_id) dimensions_match,
 gh.status gr_status,g.status gr_line_status
 FROM warehouse t
 LEFT JOIN scm_po_service.gr_transaction g ON g.company_id=t.company_id AND g.id=t.ref_id
 LEFT JOIN scm_po_service.gr_header gh ON gh.company_id=g.company_id AND gh.id=g.header_id
 LEFT JOIN md_service.item m ON m.company_id=t.company_id AND m.id=t.item_id
), received AS (
 SELECT ref_id,sum(quantity) quantity FROM warehouse GROUP BY ref_id
), consumed AS (
 SELECT source_trans_id,sum(quantity) quantity FROM usage GROUP BY source_trans_id
), gr_progress AS (
 SELECT h.id,h.code,h.request_status,h.inventory_progress,h.inventory_synced,
 h.inventory_closed,h.inventory_close_state,h.close_date,
 CASE WHEN count(g.id)>0 AND bool_and(coalesce(r.quantity,0)=g.quantity) THEN 'COMPLETE'
 WHEN bool_or(coalesce(r.quantity,0)>0) THEN 'PARTIAL' ELSE 'NONE' END expected_progress
 FROM scm_po_service.gr_header h
 LEFT JOIN scm_po_service.gr_transaction g ON g.company_id=h.company_id AND g.header_id=h.id
 AND g.status IS DISTINCT FROM 0 AND g.status IS DISTINCT FROM 4 AND g.quantity>0
 LEFT JOIN received r ON r.ref_id=g.id
 WHERE h.company_id=current_setting('scm_migrate.company_id')::bigint AND h.trans_type='GR-PO' AND h.status=1
 GROUP BY h.id,h.code,h.request_status,h.inventory_progress,h.inventory_synced,
 h.inventory_closed,h.inventory_close_state,h.close_date
), issues AS (
 SELECT 'WAREHOUSE_METADATA' rule,t.id id,t.inv_code code,
 'Kho thiếu/sai GR nguồn, mã phiếu/dòng, trạng thái, hàng/site/kho, đơn vị hoặc snapshot lượng lệnh nhập' message,
 jsonb_build_object('gr_line_id',t.ref_id,'gr_code',t.gr_code,'warehouse_qty',t.quantity,
 'gr_qty',t.gr_quantity,'warehouse_unit',t.unit,'gr_unit',t.gr_unit,'md_unit',t.md_unit,
 'receipt_order_quantity',t.receipt_order_quantity) detail
 FROM matched t WHERE t.gr_line_id IS NULL OR t.status IS DISTINCT FROM 1
 OR t.gr_status IS DISTINCT FROM 1 OR t.gr_line_status IN(0,4) OR NOT t.dimensions_match
 OR t.ref_header_code IS DISTINCT FROM t.gr_code OR t.ref_code IS DISTINCT FROM t.gr_line_code
 OR t.unit IS DISTINCT FROM t.gr_unit OR t.unit IS DISTINCT FROM t.md_unit
 OR t.base_unit IS DISTINCT FROM t.unit OR t.base_quantity IS DISTINCT FROM t.quantity
 OR t.quantity IS DISTINCT FROM t.gr_quantity OR t.quantity<=0
 OR t.receipt_order_quantity IS DISTINCT FROM t.gr_quantity
 UNION ALL
 SELECT 'PO_REFERENCE',t.id,t.inv_code,'GR thiếu hoặc sai tham chiếu về PO nguồn',
 jsonb_build_object('gr_line_id',t.ref_id,'po_line_id',t.po_line_id,'po_code',t.po_header_code)
 FROM matched t WHERE NOT EXISTS(
 SELECT 1 FROM scm_po_service.po_transaction p JOIN scm_po_service.po_header h
 ON h.company_id=p.company_id AND h.id=p.header_id
 WHERE p.company_id=t.company_id AND p.id=t.po_line_id AND h.code=t.po_header_code
 AND p.item_id=t.item_id)
 UNION ALL
 SELECT 'USAGE_COUNT',t.id,t.inv_code,'Dòng Kho phải có đúng một ref_usage hoạt động',
 jsonb_build_object('usage_count',count(u.id),'gr_line_id',t.ref_id)
 FROM warehouse t LEFT JOIN usage u ON u.target_trans_id=t.id
 GROUP BY t.id,t.inv_code,t.ref_id HAVING count(u.id)<>1
 UNION ALL
 SELECT 'USAGE_REFERENCE',u.id,u.target_code,'ref_usage mồ côi hoặc sai nguồn/đích/lượng/đơn vị',
 jsonb_build_object('warehouse_line_id',u.target_trans_id,'gr_line_id',u.source_trans_id)
 FROM usage u LEFT JOIN warehouse t ON t.id=u.target_trans_id
 WHERE t.id IS NULL OR (u.source_trans_id,u.source_code,u.target_code,u.quantity,u.unit,u.base_quantity,u.base_unit)
 IS DISTINCT FROM(t.ref_id,t.ref_header_code,t.inv_code,t.quantity,t.unit,t.base_quantity,t.base_unit)
 UNION ALL
 SELECT 'OVER_RECEIVED',g.id,NULL,'Tổng lượng Kho vượt lượng dòng GR; không được cắt hoặc bù chéo dòng',
 jsonb_build_object('gr_qty',g.quantity,'warehouse_qty',r.quantity)
 FROM received r JOIN scm_po_service.gr_transaction g ON g.id=r.ref_id AND g.company_id=current_setting('scm_migrate.company_id')::bigint
 WHERE r.quantity>g.quantity AND NOT EXISTS(SELECT 1 FROM warehouse t WHERE t.ref_id=g.id AND t.unit IS DISTINCT FROM g.unit)
 UNION ALL
 SELECT 'OVER_USAGE',g.id,NULL,'Tổng lượng ref_usage vượt lượng dòng GR',
 jsonb_build_object('gr_qty',g.quantity,'usage_qty',u.quantity)
 FROM consumed u JOIN scm_po_service.gr_transaction g ON g.id=u.source_trans_id AND g.company_id=current_setting('scm_migrate.company_id')::bigint
 WHERE u.quantity>g.quantity AND NOT EXISTS(SELECT 1 FROM usage x WHERE x.source_trans_id=g.id AND x.unit IS DISTINCT FROM g.unit)
 UNION ALL
 SELECT 'GR_PROGRESS',g.id,g.code,'Trạng thái GR không khớp lượng Kho thực nhận; xem trạng thái mong đợi',
 jsonb_build_object('actual_request_status',g.request_status,'actual_progress',g.inventory_progress,
 'actual_closed',g.inventory_closed,'expected_progress',g.expected_progress,
 'expected_request_status',CASE g.expected_progress WHEN 'COMPLETE' THEN 'close' WHEN 'PARTIAL' THEN 'partial' ELSE 'open' END,
 'actual_close_date',g.close_date,
 'note','Kho nhận đủ thì đóng GR theo chính sách migrate; FM xử lý riêng sau, SQL không xác nhận FM đã đóng')
 FROM gr_progress g WHERE (g.request_status,g.inventory_progress,g.inventory_synced,g.inventory_closed,g.inventory_close_state)
 IS DISTINCT FROM (
 CASE g.expected_progress WHEN 'COMPLETE' THEN 'close' WHEN 'PARTIAL' THEN 'partial' ELSE 'open' END,
 g.expected_progress,g.expected_progress IN('COMPLETE','PARTIAL'),g.expected_progress='COMPLETE',
 CASE WHEN g.expected_progress='COMPLETE' THEN 'CLOSED' ELSE 'NONE' END)
 OR (g.expected_progress='COMPLETE' AND g.close_date IS NULL)
 UNION ALL
 SELECT 'SNAPSHOT_SCOPE',NULL,NULL,'Phạm vi khác snapshot đã duyệt; không chạy 02_migrate.sql hoặc đổi số guard để ép chạy',
 jsonb_build_object('warehouse_lines',(SELECT count(*) FROM warehouse),'expected_warehouse_lines',1448,
 'gr_complete',(SELECT count(*) FROM gr_progress WHERE expected_progress='COMPLETE'),'expected_complete',425,
 'gr_none',(SELECT count(*) FROM gr_progress WHERE expected_progress='NONE'),'expected_none',1080,
 'gr_partial',(SELECT count(*) FROM gr_progress WHERE expected_progress='PARTIAL'))
 WHERE (SELECT count(*) FROM warehouse)<>1448
 OR (SELECT count(*) FROM gr_progress WHERE expected_progress='COMPLETE')<>425
 OR (SELECT count(*) FROM gr_progress WHERE expected_progress='NONE')<>1080
 OR EXISTS(SELECT 1 FROM gr_progress WHERE expected_progress='PARTIAL')
), report AS (
 SELECT 0 sort,'SUMMARY' rule,NULL::bigint id,NULL::text code,
 CASE WHEN count(*)=0 THEN 'Không phát hiện lệch trong các kiểm tra của snapshot này'
 ELSE 'Có vấn đề cần xem chi tiết; chỉ hiển thị tối đa 200 dòng, tổng số lỗi trong detail' END message,
 jsonb_build_object('total_issues',count(*),'company_id',current_setting('scm_migrate.company_id')::bigint,
 'warehouse_lines',(SELECT count(*) FROM warehouse),'active_usage',(SELECT count(*) FROM usage),
 'issues_by_rule',(SELECT coalesce(jsonb_object_agg(rule,quantity),'{}'::jsonb)
 FROM (SELECT rule,count(*) quantity FROM issues GROUP BY rule) counts)) detail FROM issues
 UNION ALL
 SELECT 1,rule,id,code,message,detail FROM (SELECT * FROM issues ORDER BY rule,id LIMIT 200) first_issues
)
SELECT rule AS ma_kiem_tra,id AS id_dong,code AS ma_phieu,message AS thong_bao,detail AS chi_tiet
FROM report ORDER BY sort,rule,id;
ROLLBACK;
