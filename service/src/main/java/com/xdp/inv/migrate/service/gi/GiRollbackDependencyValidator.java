package com.xdp.inv.migrate.service.gi;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Chặn sửa/rollback GI khi một movement phát sinh sau đã chạm cùng site, kho,
 * vị trí hoặc lô. Xóa một movement GI ở giữa timeline có thể làm thay đổi WAC
 * và nguồn giá của các giao dịch sau dù tồn cuối không âm, vì vậy validator
 * chủ động fail-closed thay vì cố suy đoán lại chứng từ phụ thuộc.
 */
@Component
public class GiRollbackDependencyValidator {

    private static final Map<String, String> HISTORY_PARENTS = Map.of(
            "item_site_history", "item_site_id",
            "item_warehouse_history", "item_warehouse_id",
            "lot_history", "lot_id");

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final MdInventoryCatalog mdCatalog;

    public GiRollbackDependencyValidator(NamedParameterJdbcTemplate jdbcTemplate, MdInventoryCatalog mdCatalog) {
        this.jdbcTemplate = jdbcTemplate;
        this.mdCatalog = mdCatalog;
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    public ValidationSummary validate(Long companyId, Long headerId, String code) {
        Map<String, Object> params = Map.of(
                "companyId", companyId, "headerId", headerId, "code", code);
        List<Map<String, Object>> documentReferences = findDocumentReferences(params);
        if (!documentReferences.isEmpty()) {
            throw new IllegalStateException("Không thể rollback/điều chỉnh phiếu GI " + code
                    + ": đang được chứng từ khác tham chiếu qua ref_code/ref_header_code. "
                    + "Phải xử lý chứng từ phụ thuộc trước: " + documentReferences);
        }
        Map<String, Integer> historyCounts = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : HISTORY_PARENTS.entrySet()) {
            String table = entry.getKey();
            String parentColumn = entry.getValue();
            List<Map<String, Object>> later = findLaterHistory(table, parentColumn, params);
            historyCounts.put(table, later.size());
            if (!later.isEmpty()) {
                throw new IllegalStateException(buildHistoryMessage(code, table, later));
            }
        }

        List<Map<String, Object>> lotReferences = findLaterLotReferences(params);
        if (!lotReferences.isEmpty()) {
            throw new IllegalStateException(buildLotReferenceMessage(code, lotReferences));
        }
        List<Map<String, Object>> allocations = findLaterAllocations(params);
        if (!allocations.isEmpty()) {
            throw new IllegalStateException(buildAllocationMessage(code, allocations));
        }
        validateCurrentMasterSnapshots(params, code);
        return new ValidationSummary(historyCounts, lotReferences.size(), allocations.size());
    }
    */

    public ValidationSummary validate(RequestContext context, Long headerId, String code) {
        Long companyId = context.getCompanyId();
        Map<String, Object> params = Map.of(
                "companyId", companyId, "headerId", headerId, "code", code);
        List<Map<String, Object>> documentReferences = findDocumentReferences(params);
        if (!documentReferences.isEmpty()) {
            throw new IllegalStateException("Không thể rollback/điều chỉnh phiếu GI " + code
                    + ": đang được chứng từ khác tham chiếu qua ref_code/ref_header_code. "
                    + "Phải xử lý chứng từ phụ thuộc trước: " + documentReferences);
        }
        Map<String, Integer> historyCounts = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : HISTORY_PARENTS.entrySet()) {
            String table = entry.getKey();
            String parentColumn = entry.getValue();
            List<Map<String, Object>> later = findLaterHistory(table, parentColumn, params);
            historyCounts.put(table, later.size());
            if (!later.isEmpty()) {
                throw new IllegalStateException(buildHistoryMessage(code, table, mdCatalog.enrichCatalogMaps(context, later)));
            }
        }

        List<Map<String, Object>> lotReferences = findLaterLotReferences(params);
        if (!lotReferences.isEmpty()) {
            throw new IllegalStateException(buildLotReferenceMessage(code, mdCatalog.enrichCatalogMaps(context, lotReferences)));
        }
        List<Map<String, Object>> allocations = findLaterAllocations(params);
        if (!allocations.isEmpty()) {
            throw new IllegalStateException(buildAllocationMessage(code, mdCatalog.enrichCatalogMaps(context, allocations)));
        }
        validateCurrentMasterSnapshots(params, code);
        return new ValidationSummary(historyCounts, lotReferences.size(), allocations.size());
    }

    private List<Map<String, Object>> findDocumentReferences(Map<String, Object> params) {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT dependent.id inv_header_id,dependent.code header_code,
                       dependent.transaction header_transaction,
                       dependent.trans_type header_trans_type,dependent.status header_status
                FROM scm_inv_service.inv_header dependent
                LEFT JOIN scm_inv_service.inv_transaction tx
                  ON tx.company_id=dependent.company_id AND tx.inv_header_id=dependent.id
                 AND tx.status<>0
                WHERE dependent.company_id=:companyId AND dependent.id<>:headerId
                  AND dependent.status IN (1,2,3,5)
                  AND (dependent.ref_code=:code OR tx.ref_header_code=:code)
                ORDER BY dependent.id LIMIT 100
                """, params);
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private List<Map<String, Object>> findLaterHistory(
            String table, String parentColumn, Map<String, Object> params) {
        requireHistory(table, parentColumn);
        String warehouseId = "item_site_history".equals(table) ? "NULL::bigint" : "h.warehouse_id";
        String locationId = "item_site_history".equals(table) ? "NULL::bigint" : "h.location_id";
        String lotId = "lot_history".equals(table) ? "h.lot_id" : "NULL::bigint";
        return jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (%s) %s parent_id,
                           create_date movement_time,id
                    FROM scm_inv_service.%s
                    WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                    ORDER BY %s,create_date DESC,id DESC
                )
                SELECT h.id history_id,h.inv_header_id,ih.code header_code,
                       ih.transaction header_transaction,ih.trans_type header_trans_type,
                       ih.status header_status,h.command,h.quantity,h.available,
                       h.item_id,item.code item_code,item.name item_name,
                       h.site_id,site.code site_code,site.name site_name,
                       %s warehouse_id,warehouse.code warehouse_code,warehouse.name warehouse_name,
                       %s location_id,location.code location_code,location.name location_name,
                       %s lot_id,lot.code lot_code,COUNT(*) OVER() total_dependencies
                FROM scm_inv_service.%s h
                JOIN rollback_boundary boundary ON boundary.parent_id=h.%s
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                LEFT JOIN scm_inv_service.item item
                  ON item.company_id=h.company_id AND item.id=h.item_id
                LEFT JOIN scm_inv_service.site site
                  ON site.company_id=h.company_id AND site.id=h.site_id
                LEFT JOIN scm_inv_service.warehouse warehouse
                  ON warehouse.company_id=h.company_id AND warehouse.id=%s
                LEFT JOIN scm_inv_service.warehouse_location location
                  ON location.company_id=h.company_id AND location.id=%s
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=h.company_id AND lot.id=%s
                WHERE h.company_id=:companyId AND h.status=1
                  AND h.inv_header_id<>:headerId
                  AND (h.create_date>boundary.movement_time
                    OR (h.create_date=boundary.movement_time
                        AND h.id>boundary.id))
                ORDER BY h.create_date,h.id LIMIT 100
                """.formatted(parentColumn, parentColumn, table, parentColumn,
                warehouseId, locationId, lotId, table, parentColumn,
                warehouseId, locationId, lotId), params);
    }
    */

    private List<Map<String, Object>> findLaterHistory(
            String table, String parentColumn, Map<String, Object> params) {
        requireHistory(table, parentColumn);
        String warehouseId = "item_site_history".equals(table) ? "NULL::bigint" : "h.warehouse_id";
        String locationId = "item_site_history".equals(table) ? "NULL::bigint" : "h.location_id";
        String lotId = "lot_history".equals(table) ? "h.lot_id" : "NULL::bigint";
        return jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (%s) %s parent_id,
                           create_date movement_time,id
                    FROM scm_inv_service.%s
                    WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                    ORDER BY %s,create_date DESC,id DESC
                )
                SELECT h.id history_id,h.inv_header_id,ih.code header_code,
                       ih.transaction header_transaction,ih.trans_type header_trans_type,
                       ih.status header_status,h.command,h.quantity,h.available,
                       h.item_id,
                       h.site_id,
                       %s warehouse_id,
                       %s location_id,
                       %s lot_id,lot.code lot_code,COUNT(*) OVER() total_dependencies
                FROM scm_inv_service.%s h
                JOIN rollback_boundary boundary ON boundary.parent_id=h.%s
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=h.company_id AND lot.id=%s
                WHERE h.company_id=:companyId AND h.status=1
                  AND h.inv_header_id<>:headerId
                  AND (h.create_date>boundary.movement_time
                    OR (h.create_date=boundary.movement_time
                        AND h.id>boundary.id))
                ORDER BY h.create_date,h.id LIMIT 100
                """.formatted(parentColumn, parentColumn, table, parentColumn,
                warehouseId, locationId, lotId, table, parentColumn,
                lotId), params);
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private List<Map<String, Object>> findLaterLotReferences(Map<String, Object> params) {
        return jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (lot_id) lot_id,
                           create_date movement_time,id
                    FROM scm_inv_service.lot_history
                    WHERE company_id=:companyId AND inv_header_id=:headerId
                      AND status=1 AND lot_id IS NOT NULL
                    ORDER BY lot_id,create_date DESC,id DESC
                )
                SELECT tx.id lot_transaction_id,tx.inv_header_id,tx.inv_transaction_id,
                       ih.code header_code,ih.transaction header_transaction,
                       ih.trans_type header_trans_type,ih.status header_status,
                       tx.ref_type,tx.ref_code,tx.quantity,tx.unit,tx.lot_id,lot.code lot_code,
                       item.code item_code,site.code site_code,warehouse.code warehouse_code,
                       location.code location_code,COUNT(*) OVER() total_dependencies
                FROM scm_inv_service.lot_transaction tx
                JOIN rollback_boundary boundary ON boundary.lot_id=tx.lot_id
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=tx.company_id AND lot.id=tx.lot_id
                LEFT JOIN scm_inv_service.item item
                  ON item.company_id=tx.company_id AND item.id=tx.item_id
                LEFT JOIN scm_inv_service.site site
                  ON site.company_id=tx.company_id AND site.id=tx.site_id
                LEFT JOIN scm_inv_service.warehouse warehouse
                  ON warehouse.company_id=tx.company_id AND warehouse.id=tx.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location location
                  ON location.company_id=tx.company_id AND location.id=tx.location_id
                WHERE tx.company_id=:companyId AND tx.status<>0
                  AND tx.inv_header_id<>:headerId
                  AND (tx.create_date>boundary.movement_time
                    OR (tx.create_date=boundary.movement_time AND tx.id>boundary.id))
                ORDER BY tx.create_date,tx.id LIMIT 100
                """, params);
    }
    */

    private List<Map<String, Object>> findLaterLotReferences(Map<String, Object> params) {
        return jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (lot_id) lot_id,
                           create_date movement_time,id
                    FROM scm_inv_service.lot_history
                    WHERE company_id=:companyId AND inv_header_id=:headerId
                      AND status=1 AND lot_id IS NOT NULL
                    ORDER BY lot_id,create_date DESC,id DESC
                )
                SELECT tx.id lot_transaction_id,tx.inv_header_id,tx.inv_transaction_id,
                       ih.code header_code,ih.transaction header_transaction,
                       ih.trans_type header_trans_type,ih.status header_status,
                       tx.ref_type,tx.ref_code,tx.quantity,tx.unit,tx.lot_id,lot.code lot_code,
                       tx.item_id, tx.site_id, tx.warehouse_id, tx.location_id, COUNT(*) OVER() total_dependencies
                FROM scm_inv_service.lot_transaction tx
                JOIN rollback_boundary boundary ON boundary.lot_id=tx.lot_id
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=tx.company_id AND lot.id=tx.lot_id
                WHERE tx.company_id=:companyId AND tx.status<>0
                  AND tx.inv_header_id<>:headerId
                  AND (tx.create_date>boundary.movement_time
                    OR (tx.create_date=boundary.movement_time AND tx.id>boundary.id))
                ORDER BY tx.create_date,tx.id LIMIT 100
                """, params);
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private List<Map<String, Object>> findLaterAllocations(Map<String, Object> params) {
        return jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (item_warehouse_id)
                           item_warehouse_id,create_date,id
                    FROM scm_inv_service.item_warehouse_history
                    WHERE company_id=:companyId AND inv_header_id=:headerId
                      AND status=1 AND item_warehouse_id IS NOT NULL
                    ORDER BY item_warehouse_id,create_date DESC,id DESC
                )
                SELECT allocation.id allocation_id,allocation.header_id,
                       allocation.transaction_id,allocation.type,allocation.state,
                       allocation.reserved_quantity,allocation.executed_quantity,
                       allocation.remaining_quantity,ih.code header_code,
                       ih.transaction header_transaction,ih.status header_status,
                       item.code item_code,site.code site_code,
                       warehouse.code warehouse_code,location.code location_code,
                       COUNT(*) OVER() total_dependencies
                FROM scm_inv_service.item_warehouse_allocation allocation
                JOIN rollback_boundary boundary
                  ON boundary.item_warehouse_id=allocation.item_warehouse_id
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=allocation.company_id AND ih.id=allocation.header_id
                LEFT JOIN scm_inv_service.item item
                  ON item.company_id=allocation.company_id AND item.id=allocation.item_id
                LEFT JOIN scm_inv_service.site site
                  ON site.company_id=allocation.company_id AND site.id=allocation.site_id
                LEFT JOIN scm_inv_service.warehouse warehouse
                  ON warehouse.company_id=allocation.company_id AND warehouse.id=allocation.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location location
                  ON location.company_id=allocation.company_id AND location.id=allocation.location_id
                WHERE allocation.company_id=:companyId AND allocation.status<>0
                  AND allocation.header_id<>:headerId
                  AND UPPER(COALESCE(allocation.state,'')) IN ('HOLD','CONFIRMED')
                  AND COALESCE(allocation.remaining_quantity,0)>0
                  AND (allocation.create_date>boundary.create_date
                    OR (allocation.create_date=boundary.create_date
                        AND allocation.id>boundary.id))
                ORDER BY allocation.create_date,allocation.id LIMIT 100
                """, params);
    }
    */

    private List<Map<String, Object>> findLaterAllocations(Map<String, Object> params) {
        return jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (item_warehouse_id)
                           item_warehouse_id,create_date,id
                    FROM scm_inv_service.item_warehouse_history
                    WHERE company_id=:companyId AND inv_header_id=:headerId
                      AND status=1 AND item_warehouse_id IS NOT NULL
                    ORDER BY item_warehouse_id,create_date DESC,id DESC
                )
                SELECT allocation.id allocation_id,allocation.header_id,
                       allocation.transaction_id,allocation.type,allocation.state,
                       allocation.reserved_quantity,allocation.executed_quantity,
                       allocation.remaining_quantity,ih.code header_code,
                       ih.transaction header_transaction,ih.status header_status,
                       allocation.item_id, allocation.site_id, allocation.warehouse_id, allocation.location_id,
                       COUNT(*) OVER() total_dependencies
                FROM scm_inv_service.item_warehouse_allocation allocation
                JOIN rollback_boundary boundary
                  ON boundary.item_warehouse_id=allocation.item_warehouse_id
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=allocation.company_id AND ih.id=allocation.header_id
                WHERE allocation.company_id=:companyId AND allocation.status<>0
                  AND allocation.header_id<>:headerId
                  AND UPPER(COALESCE(allocation.state,'')) IN ('HOLD','CONFIRMED')
                  AND COALESCE(allocation.remaining_quantity,0)>0
                  AND (allocation.create_date>boundary.create_date
                    OR (allocation.create_date=boundary.create_date
                        AND allocation.id>boundary.id))
                ORDER BY allocation.create_date,allocation.id LIMIT 100
                """, params);
    }

    private String buildHistoryMessage(String code, String table, List<Map<String, Object>> rows) {
        StringBuilder message = new StringBuilder("Không thể rollback/điều chỉnh phiếu GI ")
                .append(code).append(": đã có giao dịch phía sau làm biến động cùng dữ liệu tồn. Bảng=")
                .append(table).append(", tổng phụ thuộc=").append(total(rows))
                .append(". Phải rollback/xử lý các phiếu phụ thuộc theo thứ tự mới nhất trước.");
        appendRows(message, rows, true);
        return message.toString();
    }

    private void validateCurrentMasterSnapshots(Map<String, Object> params, String code) {
        validateMasterSnapshot("item_site", "item_site_history", "item_site_id", """
                master.available IS DISTINCT FROM latest.available
                """, params, code);
        validateMasterSnapshot("item_warehouse", "item_warehouse_history", "item_warehouse_id", """
                master.available IS DISTINCT FROM latest.available
                OR master.on_hand IS DISTINCT FROM latest.on_hand
                OR master.allocated IS DISTINCT FROM latest.allocated
                OR master.allocated_so IS DISTINCT FROM latest.allocated_so
                OR master.allocated_gi IS DISTINCT FROM latest.allocated_gi
                """, params, code);
        validateMasterSnapshot("lot_master", "lot_history", "lot_id", """
                master.available IS DISTINCT FROM latest.available
                OR master.unit_cost IS DISTINCT FROM latest.unit_cost
                OR master.total_amount IS DISTINCT FROM
                   (COALESCE(latest.available,0)*COALESCE(latest.unit_cost,0))
                """, params, code);
    }

    private void validateMasterSnapshot(
            String masterTable, String historyTable, String parentColumn,
            String mismatch, Map<String, Object> params, String code) {
        requireHistory(historyTable, parentColumn);
        if (!Set.of("item_site", "item_warehouse", "lot_master").contains(masterTable)) {
            throw new IllegalArgumentException("Unsupported GI master: " + masterTable);
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                WITH affected AS (
                    SELECT DISTINCT %s parent_id FROM scm_inv_service.%s
                    WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                ), latest AS (
                    SELECT DISTINCT ON (h.%s) h.*
                    FROM scm_inv_service.%s h JOIN affected a ON a.parent_id=h.%s
                    WHERE h.company_id=:companyId AND h.status=1
                    ORDER BY h.%s,
                      h.create_date DESC,h.id DESC
                )
                SELECT master.id master_id,master.available current_available,
                       latest.available expected_available,latest.inv_header_id latest_header_id,
                       latest.id latest_history_id,COUNT(*) OVER() total_dependencies
                FROM scm_inv_service.%s master
                JOIN latest ON latest.%s=master.id
                WHERE master.company_id=:companyId AND (%s)
                ORDER BY master.id LIMIT 100
                """.formatted(parentColumn, historyTable, parentColumn, historyTable,
                parentColumn, parentColumn, masterTable, parentColumn, mismatch), params);
        if (!rows.isEmpty()) {
            throw new IllegalStateException("Không thể rollback/điều chỉnh phiếu GI " + code
                    + ": master " + masterTable
                    + " không khớp history mới nhất, có thể đã bị writer khác thay đổi trực tiếp. "
                    + "Không được ghi đè dữ liệu; cần đối soát trước: " + rows);
        }
    }

    private String buildLotReferenceMessage(String code, List<Map<String, Object>> rows) {
        StringBuilder message = new StringBuilder("Không thể rollback/điều chỉnh phiếu GI ")
                .append(code).append(": lô đã được phiếu phía sau chọn hoặc sử dụng. Tổng lot_transaction phụ thuộc=")
                .append(total(rows)).append(". Phải xóa/rollback các dòng phụ thuộc trước.");
        appendRows(message, rows, false);
        return message.toString();
    }

    private String buildAllocationMessage(String code, List<Map<String, Object>> rows) {
        StringBuilder message = new StringBuilder("Không thể rollback/điều chỉnh phiếu GI ")
                .append(code).append(": tồn kho/vị trí đang được phiếu phía sau giữ chỗ. Tổng allocation=")
                .append(total(rows)).append(". Phải hủy hoặc release giữ chỗ trước.");
        appendRows(message, rows, false);
        return message.toString();
    }

    private void appendRows(StringBuilder message, List<Map<String, Object>> rows, boolean history) {
        for (Map<String, Object> row : rows) {
            message.append("\n- phiếu=").append(show(row.get("header_code")))
                    .append(" (id=").append(show(row.get("inv_header_id") != null
                            ? row.get("inv_header_id") : row.get("header_id")))
                    .append(", loại=").append(show(row.get("header_transaction")))
                    .append('/').append(show(row.get("header_trans_type")))
                    .append(", status=").append(show(row.get("header_status"))).append(')');
            if (history) {
                message.append(", historyId=").append(show(row.get("history_id")))
                        .append(", command=").append(show(row.get("command")))
                        .append(", số lượng=").append(show(row.get("quantity")));
            } else if (row.get("lot_transaction_id") != null) {
                message.append(", lotTransactionId=").append(show(row.get("lot_transaction_id")))
                        .append(", lô=").append(show(row.get("lot_code")))
                        .append(" (id=").append(show(row.get("lot_id"))).append(')');
            } else {
                message.append(", allocationId=").append(show(row.get("allocation_id")))
                        .append(", state=").append(show(row.get("state")))
                        .append(", còn giữ=").append(show(row.get("remaining_quantity")));
            }
            message.append(", item=").append(show(row.get("item_code")))
                    .append(", site=").append(show(row.get("site_code")))
                    .append(", kho=").append(show(row.get("warehouse_code")))
                    .append(", vị trí=").append(show(row.get("location_code")))
                    .append(", lô=").append(show(row.get("lot_code")));
        }
        long total = total(rows);
        if (total > rows.size()) message.append("\n- Còn ").append(total - rows.size()).append(" phụ thuộc khác.");
    }

    private long total(List<Map<String, Object>> rows) {
        Object value = rows.getFirst().get("total_dependencies");
        return value instanceof Number number ? number.longValue() : rows.size();
    }

    private String show(Object value) {
        return value == null ? "-" : value.toString();
    }

    private void requireHistory(String table, String parentColumn) {
        if (!Objects.equals(HISTORY_PARENTS.get(table), parentColumn)) {
            throw new IllegalArgumentException("Unsupported GI rollback history: " + table);
        }
    }

    public record ValidationSummary(
            Map<String, Integer> downstreamHistoryCounts,
            int downstreamLotReferences,
            int downstreamAllocations) {
    }
}
