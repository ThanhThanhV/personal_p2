package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import java.util.LinkedHashSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Khóa cùng namespace với writer Kho, kể cả master đã mất và giao dịch mới ở kho khác của cùng hàng. */
@Service
@RequiredArgsConstructor
public class InventoryResyncLockService {
    private final NamedParameterJdbcTemplate jdbc;
    private final RedisLockService locks;
    private final MdInventoryCatalog mdCatalog;

    /** Giai đoạn 2: bản cũ đọc danh mục Kho, giữ để đối chiếu namespace khóa.
    public void acquire(RequestContext context, Map<Long, String> items) {
        locks.acquireItemLocksUntilTransactionCompletion(keys(context, items));
    }

    public List<String> keys(RequestContext context, Map<Long, String> items) {
        Long companyId = context.getCompanyId();
        Map<String, Object> params = Map.of("companyId", companyId,
                "resyncItemIds", InventoryResyncScope.bindIds(items.keySet()));
        List<Map<String, Object>> sites = jdbc.queryForList(
                "SELECT id,code FROM scm_inv_service.site WHERE company_id=:companyId", params);
        Set<String> keys = new TreeSet<>();
        for (Map.Entry<Long, String> item : items.entrySet()) {
            keys.add(RedisLockService.LockKeyBuilder.itemId(companyId, item.getKey()));
            keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, item.getKey(), 0L));
            for (Map<String, Object> site : sites) {
                keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, item.getKey(), id(site.get("id"))));
                if (item.getValue() != null && site.get("code") != null) {
                    keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, item.getValue(),
                            site.get("code").toString()));
                }
            }
        }
        List<Map<String, Object>> dimensions = jdbc.queryForList("""
                WITH dimensions AS (
                  SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.item_warehouse
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))
                  UNION SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.inv_transaction
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND status<>0
                  UNION SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.lot_transaction
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND status<>0
                  UNION SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.item_warehouse_allocation
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND status=1
                )
                SELECT d.*,s.code site_code,w.code warehouse_code FROM dimensions d
                LEFT JOIN scm_inv_service.site s ON s.company_id=:companyId AND s.id=d.site_id
                LEFT JOIN scm_inv_service.warehouse w ON w.company_id=:companyId AND w.id=d.warehouse_id
                """, params);
        for (Map<String, Object> dimension : dimensions) {
            Long itemId = id(dimension.get("item_id"));
            Long siteId = id(dimension.get("site_id"));
            Long warehouseId = id(dimension.get("warehouse_id"));
            if (itemId == null || siteId == null || warehouseId == null) {
                continue;
            }
            keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, itemId, siteId));
            keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(companyId, itemId, siteId, warehouseId,
                    id(dimension.get("location_id"))));
            if (items.get(itemId) != null && dimension.get("site_code") != null
                    && dimension.get("warehouse_code") != null) {
                keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(companyId, items.get(itemId),
                        dimension.get("site_code").toString(), dimension.get("warehouse_code").toString()));
            }
        }
        List<Map<String, Object>> lots = jdbc.queryForList("""
                SELECT id FROM scm_inv_service.lot_master WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))
                UNION SELECT lot_id FROM scm_inv_service.inv_transaction
                  WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND lot_id>0 AND status<>0
                UNION SELECT lot_id FROM scm_inv_service.lot_transaction
                  WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND lot_id>0 AND status<>0
                """, params);
        for (Map<String, Object> lot : lots) {
            keys.add(RedisLockService.LockKeyBuilder.lot(companyId, id(lot.get("id"))));
        }
        return new ArrayList<>(keys);
    }
    */

    /** Trả namespace lock để revalue giữ cùng khóa trong chặng publication. */
    public List<String> keys(RequestContext context, Map<Long, String> items) {
        Long companyId = context.getCompanyId();
        Map<String, Object> params = Map.of("companyId", companyId,
                "resyncItemIds", InventoryResyncScope.bindIds(items.keySet()));
        Set<String> keys = new TreeSet<>();
        for (Map.Entry<Long, String> item : items.entrySet()) {
            keys.add(RedisLockService.LockKeyBuilder.itemId(companyId, item.getKey()));
            keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, item.getKey(), 0L));
        }
        List<Map<String, Object>> dimensions = jdbc.queryForList("""
                WITH dimensions AS (
                  SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.item_warehouse
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))
                  UNION SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.inv_transaction
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND status<>0
                  UNION SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.lot_transaction
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND status<>0
                ) SELECT * FROM dimensions
                """, params);
        for (Map<String, Object> dimension : dimensions) {
            Long itemId = id(dimension.get("item_id"));
            Long siteId = id(dimension.get("site_id"));
            Long warehouseId = id(dimension.get("warehouse_id"));
            if (itemId == null || siteId == null || warehouseId == null) {
                continue;
            }
            keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, itemId, siteId));
            keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(companyId, itemId, siteId, warehouseId,
                    id(dimension.get("location_id"))));
        }
        List<Map<String, Object>> lots = jdbc.queryForList("""
                SELECT id FROM scm_inv_service.lot_master WHERE company_id=:companyId
                  AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))
                UNION SELECT lot_id FROM scm_inv_service.lot_transaction
                  WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))
                    AND lot_id>0 AND status<>0
                """, params);
        for (Map<String, Object> lot : lots) {
            keys.add(RedisLockService.LockKeyBuilder.lot(companyId, id(lot.get("id"))));
        }
        return new ArrayList<>(keys);
    }

    public void acquire(RequestContext context, Map<Long, String> items) {
        Long companyId = context.getCompanyId();
        Map<String, Object> params = Map.of("companyId", companyId,
                "resyncItemIds", InventoryResyncScope.bindIds(items.keySet()));
        Map<Long, SiteDTO> sites = mdCatalog.allSites(context).stream()
                .collect(Collectors.toMap(SiteDTO::getId, Function.identity()));
        Set<String> keys = new TreeSet<>();
        for (Map.Entry<Long, String> item : items.entrySet()) {
            keys.add(RedisLockService.LockKeyBuilder.itemId(companyId, item.getKey()));
            keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, item.getKey(), 0L));
            for (SiteDTO site : sites.values()) {
                keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, item.getKey(), site.getId()));
                if (item.getValue() != null && site.getCode() != null) {
                    keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, item.getValue(),
                            site.getCode()));
                }
            }
        }
        List<Map<String, Object>> dimensions = jdbc.queryForList("""
                WITH dimensions AS (
                  SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.item_warehouse
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))
                  UNION SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.inv_transaction
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND status<>0
                  UNION SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.lot_transaction
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND status<>0
                  UNION SELECT item_id,site_id,warehouse_id,location_id FROM scm_inv_service.item_warehouse_allocation
                    WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND status=1
                )
                SELECT d.* FROM dimensions d
                """, params);
        Set<Long> warehouseIds = new LinkedHashSet<>();
        for (Map<String, Object> dimension : dimensions) {
            Long warehouseId = id(dimension.get("warehouse_id"));
            if (warehouseId != null && warehouseId > 0) {
                warehouseIds.add(warehouseId);
            }
        }
        Map<Long, WarehouseDTO> warehouses = mdCatalog.warehousesByIds(context, warehouseIds);
        for (Map<String, Object> dimension : dimensions) {
            Long itemId = id(dimension.get("item_id"));
            Long siteId = id(dimension.get("site_id"));
            Long warehouseId = id(dimension.get("warehouse_id"));
            if (itemId == null || siteId == null || warehouseId == null) {
                continue;
            }
            keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, itemId, siteId));
            keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(companyId, itemId, siteId, warehouseId,
                    id(dimension.get("location_id"))));
            SiteDTO site = sites.get(siteId);
            WarehouseDTO warehouse = warehouses.get(warehouseId);
            if (items.get(itemId) != null && site != null && site.getCode() != null
                    && warehouse != null && warehouse.getCode() != null) {
                keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(companyId, items.get(itemId),
                        site.getCode(), warehouse.getCode()));
            }
        }
        List<Map<String, Object>> lots = jdbc.queryForList("""
                SELECT id FROM scm_inv_service.lot_master WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))
                UNION SELECT lot_id FROM scm_inv_service.inv_transaction
                  WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND lot_id>0 AND status<>0
                UNION SELECT lot_id FROM scm_inv_service.lot_transaction
                  WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])) AND lot_id>0 AND status<>0
                """, params);
        for (Map<String, Object> lot : lots) {
            keys.add(RedisLockService.LockKeyBuilder.lot(companyId, id(lot.get("id"))));
        }
        locks.acquireItemLocksUntilTransactionCompletion(new ArrayList<>(keys));
    }

    private Long id(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
