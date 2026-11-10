package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryResyncLockServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void keepsIdAndCodeLockNamespacesAndCoversMdSitesWithoutAnyStockMaster() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        RedisLockService locks = mock(RedisLockService.class);
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        RequestContext context = RequestContext.of(137L, "tester");
        when(jdbc.queryForList(anyString(), anyMap())).thenAnswer(call -> {
            String sql = call.getArgument(0);
            assertThat(sql).doesNotContain("JOIN scm_inv_service.site ", "JOIN scm_inv_service.warehouse ",
                    "FROM scm_inv_service.site ");
            if (sql.contains("WITH dimensions AS")) {
                return List.of(Map.of("item_id", 10L, "site_id", 20L, "warehouse_id", 30L),
                        Map.of("item_id", 10L, "site_id", 22L, "warehouse_id", 99L, "location_id", 40L));
            }
            return List.of(Map.of("id", 500L));
        });
        when(catalog.allSites(context)).thenReturn(List.of(
                SiteDTO.builder().id(20L).code("MD-SITE").build(),
                SiteDTO.builder().id(21L).code("EMPTY-SITE").build()));
        when(catalog.warehousesByIds(context, Set.of(30L, 99L))).thenReturn(Map.of(
                30L, WarehouseDTO.builder().id(30L).code("MD-WH").build()));

        new InventoryResyncLockService(jdbc, locks, catalog).acquire(context, Map.of(10L, "MD-ITEM"));

        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(locks).acquireItemLocksUntilTransactionCompletion(keys.capture());
        assertThat(keys.getValue()).isSorted().doesNotHaveDuplicates().contains(
                RedisLockService.LockKeyBuilder.itemId(137L, 10L),
                RedisLockService.LockKeyBuilder.itemSite(137L, 10L, 0L),
                RedisLockService.LockKeyBuilder.itemSite(137L, 10L, 20L),
                RedisLockService.LockKeyBuilder.itemSite(137L, 10L, 21L),
                RedisLockService.LockKeyBuilder.itemSite(137L, "MD-ITEM", "MD-SITE"),
                RedisLockService.LockKeyBuilder.itemSite(137L, "MD-ITEM", "EMPTY-SITE"),
                RedisLockService.LockKeyBuilder.itemWarehouse(137L, 10L, 20L, 30L, null),
                RedisLockService.LockKeyBuilder.itemWarehouse(137L, "MD-ITEM", "MD-SITE", "MD-WH"),
                RedisLockService.LockKeyBuilder.itemWarehouse(137L, 10L, 22L, 99L, 40L),
                RedisLockService.LockKeyBuilder.lot(137L, 500L));
        verify(catalog).allSites(context);
        verify(catalog).warehousesByIds(context, Set.of(30L, 99L));
    }
}
