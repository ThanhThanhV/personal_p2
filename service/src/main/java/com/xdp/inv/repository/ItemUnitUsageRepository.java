package com.xdp.inv.repository;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;

/** Đọc usage và số dư theo batch từ bảng nghiệp vụ; metadata kho lấy qua MD ở service. */
@Repository
@RequiredArgsConstructor
public class ItemUnitUsageRepository {

    private final EntityManager entityManager;

    private static final String USAGE_QUERY = buildUsageQuery();

    /**
    public Map<Long, StockBalance> findBlockingStock(Long companyId, Set<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        // Moi nguon so du chi doc mot lan; cac cot lay tu cung bucket dau tien.
        List<Object[]> rows = entityManager.createQuery("""
                SELECT i.id, stock.code, stock.onHand, stock.allocated, lot.code, lot.available
                FROM Item i
                LEFT JOIN LATERAL (
                    SELECT w.code AS code, r.onHand AS onHand, r.allocated AS allocated
                    FROM ItemWarehouse r
                    LEFT JOIN Warehouse w ON w.companyId = r.companyId AND w.id = r.warehouseId
                    WHERE r.companyId = i.companyId AND r.itemId = i.id
                      AND (r.onHand <> 0 OR r.allocated <> 0)
                    ORDER BY r.id LIMIT 1
                ) stock ON true
                LEFT JOIN LATERAL (
                    SELECT l.code AS code, l.available AS available
                    FROM LotMaster l
                    WHERE l.companyId = i.companyId AND l.itemId = i.id AND l.available <> 0
                    ORDER BY l.id LIMIT 1
                ) lot ON true
                WHERE i.companyId = :companyId AND i.id IN :itemIds
                """, Object[].class)
                .setParameter("companyId", companyId)
                .setParameter("itemIds", itemIds)
                .getResultList();
        Map<Long, StockBalance> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            if (row[2] != null || row[3] != null || row[5] != null) {
                result.put((Long) row[0], new StockBalance((String) row[1], (BigDecimal) row[2],
                        (BigDecimal) row[3], (String) row[4], (BigDecimal) row[5]));
            }
        }
        return result;
    }
    */

    public Map<Long, StockBalance> findBlockingStock(Long companyId, Set<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        // Mỗi nguồn lấy bucket đầu tiên; không cộng gộp để che mất tồn âm/giữ tồn.
        List<Object[]> rows = entityManager.createNativeQuery("""
                WITH requested AS (
                    SELECT CAST(value AS bigint) AS id
                    FROM jsonb_array_elements_text(CAST(:itemIds AS jsonb))
                )
                SELECT i.id,
                       stock.warehouse_id,
                       stock.on_hand,
                       stock.allocated,
                       lot.code,
                       lot.available
                FROM requested i
                LEFT JOIN LATERAL (
                    SELECT r.warehouse_id, r.on_hand, r.allocated
                    FROM {h-schema}item_warehouse r
                    WHERE r.company_id = :companyId
                      AND r.item_id = i.id
                      AND (r.on_hand <> 0 OR r.allocated <> 0)
                    ORDER BY r.id
                    LIMIT 1
                ) stock ON true
                LEFT JOIN LATERAL (
                    SELECT l.code, l.available
                    FROM {h-schema}lot_master l
                    WHERE l.company_id = :companyId
                      AND l.item_id = i.id
                      AND l.available <> 0
                    ORDER BY l.id
                    LIMIT 1
                ) lot ON true
                ORDER BY i.id
                """, Object[].class)
                .setParameter("companyId", companyId)
                .setParameter("itemIds", idPayload(itemIds))
                .getResultList();
        Map<Long, StockBalance> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            if (row[2] != null || row[3] != null || row[5] != null) {
                result.put(((Number) row[0]).longValue(), new StockBalance(null, (BigDecimal) row[2],
                        (BigDecimal) row[3], (String) row[4], (BigDecimal) row[5],
                        row[1] == null ? null : ((Number) row[1]).longValue()));
            }
        }
        return result;
    }

    public record StockBalance(String warehouseCode, BigDecimal onHand, BigDecimal allocated,
                               String lotCode, BigDecimal available, Long warehouseId) {
    }

    /**
    public Map<Long, Usage> findUsage(Long companyId, Set<Long> itemIds, Set<Long> unitItemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        // Chi doi phuong phap tinh gia khong doc cac nguon lich su kho.
        // Tap IN luon khac rong; checkStorage=false tra cac co kho bang false.
        List<Object[]> rows = entityManager.createQuery(USAGE_QUERY, Object[].class)
                .setParameter("companyId", companyId)
                .setParameter("itemIds", itemIds)
                .setParameter("unitItemIds", unitItemIds.isEmpty() ? itemIds : unitItemIds)
                .setParameter("checkStorage", !unitItemIds.isEmpty())
                .setParameter("statuses", List.of(ApplicationConstants.STATUS_APPROVED,
                        ApplicationConstants.STATUS_PENDING, ApplicationConstants.STATUS_NEW))
                .getResultList();
        Map<Long, Usage> result = new LinkedHashMap<>();
        Source[] sources = Source.values();
        for (Object[] row : rows) {
            List<Source> usedSources = new ArrayList<>();
            for (int index = 0; index < sources.length; index++) {
                if (Boolean.TRUE.equals(row[index + 3])) {
                    usedSources.add(sources[index]);
                }
            }
            result.put((Long) row[0], new Usage((String) row[1], (Integer) row[2], List.copyOf(usedSources)));
        }
        return result;
    }
    */

    public Map<Long, Usage> findUsage(Long companyId, Set<Long> itemIds, Set<Long> unitItemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        // Một dòng cho mỗi ID đầu vào, kể cả khi bảng Item legacy đã được dọn.
        List<Object[]> rows = entityManager.createNativeQuery(USAGE_QUERY, Object[].class)
                .setParameter("companyId", companyId)
                .setParameter("itemIds", idPayload(itemIds))
                .setParameter("unitItemIds", unitItemIds.isEmpty() ? itemIds : unitItemIds)
                .setParameter("checkStorage", !unitItemIds.isEmpty())
                .setParameter("statuses", List.of(ApplicationConstants.STATUS_APPROVED,
                        ApplicationConstants.STATUS_PENDING, ApplicationConstants.STATUS_NEW))
                .getResultList();
        Map<Long, Usage> result = new LinkedHashMap<>();
        Source[] sources = Source.values();
        for (Object[] row : rows) {
            List<Source> usedSources = new ArrayList<>();
            for (int index = 0; index < sources.length; index++) {
                if (Boolean.TRUE.equals(row[index + 3])) {
                    usedSources.add(sources[index]);
                }
            }
            result.put(((Number) row[0]).longValue(), new Usage((String) row[1],
                    row[2] == null ? null : ((Number) row[2]).intValue(), List.copyOf(usedSources)));
        }
        return result;
    }

    /**
    private static String buildUsageQuery() {
        StringJoiner columns = new StringJoiner(", ", "SELECT i.id, "
                + "COALESCE(invDoc.code, auditDoc.code, requestDoc.code, taskDoc.code), "
                + "COALESCE(invDoc.status, auditDoc.status, requestDoc.status, taskDoc.status), ",
                " FROM Item i"
                        + documentJoin("InvTransaction", "InvHeader", "invHeaderId", "invDoc", "true")
                        + documentJoin("InvAuditDetail", "InvAudit", "auditId", "auditDoc", "invDoc.code IS NULL")
                        + documentJoin("WmsRequestLine", "WmsRequestHeader", "headerId", "requestDoc",
                                "invDoc.code IS NULL AND auditDoc.code IS NULL")
                        + documentJoin("WmsTaskLine", "WmsTask", "taskId", "taskDoc",
                                "invDoc.code IS NULL AND auditDoc.code IS NULL AND requestDoc.code IS NULL")
                        + " WHERE i.companyId = :companyId AND i.id IN :itemIds ORDER BY i.id");
        for (Source source : Source.values()) {
            // Chi ghep ten entity co dinh; EXISTS dung o dong dau, khong doc toan bo lich su.
            // Du lieu cu van giu y nghia don vi cu, khong loc status/state/so du.
            columns.add("(:checkStorage = true AND i.id IN :unitItemIds AND EXISTS (SELECT r.id FROM "
                    + source.getEntityName() + " r WHERE r.companyId = i.companyId AND r.itemId = i.id))");
        }
        return columns.toString();
    }
    */

    private static String buildUsageQuery() {
        StringJoiner columns = new StringJoiner(",\n       ", """
                WITH requested AS (
                    SELECT CAST(value AS bigint) AS id
                    FROM jsonb_array_elements_text(CAST(:itemIds AS jsonb))
                )
                SELECT i.id,
                       COALESCE(invDoc.code, auditDoc.code, requestDoc.code, taskDoc.code),
                       COALESCE(invDoc.status, auditDoc.status, requestDoc.status, taskDoc.status),
                """,
                "\nFROM requested i"
                        + documentJoin("inv_transaction", "inv_header", "inv_header_id", "invDoc", "true")
                        + documentJoin("inv_audit_detail", "inv_audit", "audit_id", "auditDoc", "invDoc.code IS NULL")
                        + documentJoin("wms_request_line", "wms_request_header", "header_id", "requestDoc",
                                "invDoc.code IS NULL AND auditDoc.code IS NULL")
                        + documentJoin("wms_task_line", "wms_task", "task_id", "taskDoc",
                                "invDoc.code IS NULL AND auditDoc.code IS NULL AND requestDoc.code IS NULL")
                        + "\nORDER BY i.id");
        for (Source source : Source.values()) {
            // Chỉ ghép tên bảng cố định. Mọi lịch sử vẫn chặn đổi đơn vị, bất kể trạng thái/số dư.
            columns.add("(:checkStorage = true AND i.id IN :unitItemIds AND EXISTS (SELECT 1 FROM "
                    + "{h-schema}" + source.getTableName() + " r WHERE r.company_id = :companyId AND r.item_id = i.id))");
        }
        return columns.toString();
    }

    /** Lay ma va trang thai trong cung mot lan doc; nguon truoc da co phieu thi bo qua nguon sau. */
    /**
    private static String documentJoin(String line, String header, String headerId, String alias, String previousClear) {
        return " LEFT JOIN LATERAL (SELECT h.code AS code, h.status AS status FROM " + line + " t JOIN " + header
                + " h ON h.id = t." + headerId + " AND h.companyId = t.companyId"
                + " WHERE t.companyId = i.companyId AND t.itemId = i.id AND h.status IN :statuses"
                + " AND " + previousClear + " ORDER BY h.id, t.id LIMIT 1) " + alias + " ON true";
    }
    */

    private static String documentJoin(String line, String header, String headerId, String alias, String previousClear) {
        return "\nLEFT JOIN LATERAL (\n"
                + "    SELECT h.code, h.status\n"
                + "    FROM {h-schema}" + line + " t\n"
                + "    JOIN {h-schema}" + header + " h ON h.id = t." + headerId + " AND h.company_id = t.company_id\n"
                + "    WHERE t.company_id = :companyId\n"
                + "      AND t.item_id = i.id\n"
                + "      AND h.status IN :statuses\n"
                + "      AND " + previousClear + "\n"
                + "    ORDER BY h.id, t.id\n"
                + "    LIMIT 1\n"
                + ") " + alias + " ON true";
    }

    private static String idPayload(Set<Long> ids) {
        return ids.stream().sorted().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
    }

    public record Usage(String headerCode, Integer status, List<Source> storageSources) {
    }

    @Getter
    @RequiredArgsConstructor
    public enum Source {
        ITEM_SITE("item_site", "item.validate.usage.source.item_site"),
        ITEM_SITE_HISTORY("item_site_history", "item.validate.usage.source.item_site_history"),
        ITEM_WAREHOUSE("item_warehouse", "item.validate.usage.source.item_warehouse"),
        ITEM_WAREHOUSE_HISTORY("item_warehouse_history", "item.validate.usage.source.item_warehouse_history"),
        LOT_MASTER("lot_master", "item.validate.usage.source.lot_master"),
        LOT_HISTORY("lot_history", "item.validate.usage.source.lot_history"),
        ITEM_WAREHOUSE_ALLOCATION("item_warehouse_allocation", "item.validate.usage.source.item_warehouse_allocation");

        private final String tableName;
        private final String messageKey;
    }
}
