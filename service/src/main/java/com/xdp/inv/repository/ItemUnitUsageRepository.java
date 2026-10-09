package com.xdp.inv.repository;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/** Một query cho cả tập Item: phiếu kho đầu tiên và bảy cờ tồn tại dữ liệu kho. */
@Repository
@RequiredArgsConstructor
public class ItemUnitUsageRepository {

    private final EntityManager entityManager;

    private static final String DOCUMENT_FROM = """
            FROM InvTransaction t JOIN InvHeader h
                ON h.id = t.invHeaderId AND h.companyId = t.companyId
            WHERE t.companyId = i.companyId AND t.itemId = i.id AND h.status IN :statuses
            ORDER BY h.id, t.id LIMIT 1
            """;

    private static final String USAGE_QUERY = buildUsageQuery();

    public Map<Long, Usage> findUsage(Long companyId, Set<Long> itemIds, Set<Long> unitItemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        // Kiểm tra price-only không đọc các nguồn kho bổ sung. IN luôn có tập
        // không rỗng; checkStorage=false khiến mọi cờ kho trả false.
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

    private static String buildUsageQuery() {
        StringJoiner columns = new StringJoiner(", ", "SELECT i.id, (SELECT h.code " + DOCUMENT_FROM
                + "), (SELECT h.status " + DOCUMENT_FROM + "), ",
                " FROM Item i WHERE i.companyId = :companyId AND i.id IN :itemIds ORDER BY i.id");
        for (Source source : Source.values()) {
            // Chỉ dựng HQL từ tên entity cố định; vòng lặp này không truy cập DB.
            // EXISTS dừng ở dòng đầu tiên và không COUNT/tải các dòng history.
            // Không lọc status/state/số dư: dữ liệu cũ vẫn mang ý nghĩa đơn vị cũ.
            columns.add("(:checkStorage = true AND i.id IN :unitItemIds AND EXISTS (SELECT r.id FROM "
                    + source.getEntityName() + " r WHERE r.companyId = i.companyId AND r.itemId = i.id))");
        }
        return columns.toString();
    }

    public record Usage(String headerCode, Integer status, List<Source> storageSources) {
    }

    @Getter
    @RequiredArgsConstructor
    public enum Source {
        ITEM_SITE("ItemSite", "item.validate.usage.source.item_site"),
        ITEM_SITE_HISTORY("ItemSiteHistory", "item.validate.usage.source.item_site_history"),
        ITEM_WAREHOUSE("ItemWarehouse", "item.validate.usage.source.item_warehouse"),
        ITEM_WAREHOUSE_HISTORY("ItemWarehouseHistory", "item.validate.usage.source.item_warehouse_history"),
        LOT_MASTER("LotMaster", "item.validate.usage.source.lot_master"),
        LOT_HISTORY("LotHistory", "item.validate.usage.source.lot_history"),
        ITEM_WAREHOUSE_ALLOCATION("ItemWarehouseAllocation", "item.validate.usage.source.item_warehouse_allocation");

        private final String entityName;
        private final String messageKey;
    }
}
