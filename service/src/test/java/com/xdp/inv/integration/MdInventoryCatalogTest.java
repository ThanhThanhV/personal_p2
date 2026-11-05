package com.xdp.inv.integration;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MdInventoryCatalogTest {

    @Test
    void migratedRuntimeBeansDoNotInjectClassesMarkedForRemoval() throws Exception {
        // Hàng rào giai đoạn 1: không đưa service/repo danh mục legacy trở lại luồng đang hoạt động.
        List<String> classes = List.of(
                "com.xdp.inv.service.pos.PosInvService", "com.xdp.inv.service.pos.PosService",
                "com.xdp.inv.service.GoodsIssueService", "com.xdp.inv.service.LotCatalogManagementService",
                "com.xdp.inv.service.InvAuditService", "com.xdp.inv.mobile.service.InvAuditMobileService",
                "com.xdp.inv.service.workflow.inv_audit.InvAuditScopeValidator",
                "com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness",
                "com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor",
                "com.xdp.inv.serial.support.SerialTransactionSupport",
                "com.xdp.inv.serial.handler.import_data.SerialImportHandler",
                "com.xdp.inv.wms.service.WmsEnrichmentService",
                "com.xdp.inv.report.closing_stock.service.ClosingStockV2Service",
                "com.xdp.inv.report.stock_card.service.StockCardService",
                "com.xdp.inv.report.inventory_movement_site.service.InventoryMovementSiteService",
                "com.xdp.inv.report.warehouse_monthly.service.WarehouseMonthlyReportService",
                "com.xdp.inv.service.report.InventoryReportService");
        for (String name : classes) {
            for (Field field : Class.forName(name).getDeclaredFields()) {
                Deprecated marker = field.getType().getAnnotation(Deprecated.class);
                assertFalse(marker != null && marker.forRemoval(),
                        name + " còn phụ thuộc class chờ bỏ: " + field.getType().getName());
            }
        }
    }
    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");
    @Mock private CategorySharedService categorySharedService;
    @Mock private ItemSharedService itemSharedService;
    @Mock private SiteSharedService siteSharedService;
    @Mock private WarehouseSharedService warehouseSharedService;
    @Mock private WarehouseLocationSharedService warehouseLocationSharedService;
    @InjectMocks private MdInventoryCatalog catalog;

    @Test
    void readsMdItemIdsDirectlyAndReturnsTheMdDto() {
        ItemDTO master = ItemDTO.builder().id(10L).code("ITEM01").unit("EA").name("Tên MD")
                .status(0).stock(false).expiryManaged(true).expiryDays(20).build();
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L, master));

        ItemDTO actual = catalog.validationItemsByIds(CONTEXT, Set.of(10L)).get(10L);

        assertSame(master, actual);
        assertEquals(0, actual.getStatus());
        assertEquals(false, actual.getStock());
        assertEquals(20, actual.getExpiryDays());
        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L));
        verifyNoMoreInteractions(itemSharedService);
    }

    @Test
    void resolvesCodesWithoutInventoryRowsAndLoadsMdExchangesAsOneBatch() {
        ItemDTO master = ItemDTO.builder().id(10L).code("ITEM01").unit("EA").build();
        ItemExchangeDTO exchange = ItemExchangeDTO.builder().itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(BigDecimal.TEN).status(1).build();
        when(itemSharedService.findMapByCodes(137L, "tester", Set.of("ITEM01"))).thenReturn(Map.of("ITEM01", master));
        when(itemSharedService.findExchangeMapByItemIds(137L, "tester", Set.of(10L)))
                .thenReturn(Map.of(10L, List.of(exchange)));

        ItemDTO actual = catalog.transactionItemsByCodes(CONTEXT, Set.of("ITEM01")).get("ITEM01");

        assertSame(master, actual);
        assertSame(exchange, actual.getExchanges().getFirst());
        verify(itemSharedService).findMapByCodes(137L, "tester", Set.of("ITEM01"));
        verify(itemSharedService).findExchangeMapByItemIds(137L, "tester", Set.of(10L));
        verifyNoMoreInteractions(itemSharedService);
    }

    @Test
    void chunksItemIdsAtTheMdLimit() {
        Set<Long> ids = LongStream.rangeClosed(1, 501).boxed().collect(Collectors.toSet());
        when(itemSharedService.findMapByIds(eq(137L), eq("tester"), anySet())).thenAnswer(call -> {
            Set<Long> selectors = call.getArgument(2);
            assertTrue(selectors.size() <= 500);
            return selectors.stream().collect(Collectors.toMap(id -> id, id -> ItemDTO.builder().id(id).build()));
        });

        assertEquals(501, catalog.itemsByIds(CONTEXT, ids).size());
        verify(itemSharedService, times(2)).findMapByIds(eq(137L), eq("tester"), anySet());
    }

    @Test
    void emptySelectorsDoNotCallMd() {
        assertEquals(Map.of(), catalog.itemsWithExchangesByIds(CONTEXT, Set.of()));
        assertEquals(Map.of(), catalog.locationsByCodes(CONTEXT, Set.of()));
        verifyNoInteractions(itemSharedService, warehouseLocationSharedService, warehouseSharedService);
    }

    @Test
    void propagatesMdFailureWithoutReturningEmptyData() {
        IllegalStateException failure = new IllegalStateException("MD unavailable");
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenThrow(failure);
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> catalog.itemsByIds(CONTEXT, Set.of(10L))));
    }

    @Test
    void readsSiteWarehouseAndLocationDtosFromMd() {
        SiteDTO site = SiteDTO.builder().id(1L).code("SITE01").role("member").build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(2L).code("WH01").siteId(1L).build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().id(3L).code("BIN01")
                .warehouseId(2L).siteId(1L).isLeaf(false).type("RACK").build();
        when(siteSharedService.findMapByIds(137L, "tester", Set.of(1L))).thenReturn(Map.of(1L, site));
        when(warehouseSharedService.findMapByIds(137L, "tester", Set.of(2L))).thenReturn(Map.of(2L, warehouse));
        when(warehouseLocationSharedService.findMapByIds(137L, "tester", Set.of(3L))).thenReturn(Map.of(3L, location));

        assertSame(site, catalog.sitesByIds(CONTEXT, Set.of(1L)).get(1L));
        assertSame(warehouse, catalog.warehousesByIds(CONTEXT, Set.of(2L)).get(2L));
        assertSame(location, catalog.locationsByIds(CONTEXT, Set.of(3L)).get(3L));
        assertEquals(false, location.getIsLeaf());
    }

    @Test
    void resolvesWarehouseRootAliasUsingMdOnly() {
        when(warehouseLocationSharedService.findMapByCodes(137L, "tester", Set.of("WH01"))).thenReturn(Map.of());
        when(warehouseSharedService.findMapByCodes(137L, "tester", Set.of("WH01"))).thenReturn(Map.of(
                "WH01", WarehouseDTO.builder().id(20L).code("WH01").siteId(1L).name("Kho MD").build()));

        WarehouseLocationDTO root = catalog.locationsByCodes(CONTEXT, Set.of("WH01")).get("WH01");
        assertEquals(20L, root.getId());
        assertEquals(20L, root.getWarehouseId());
        assertEquals("Kho MD", root.getName());
    }

    @Test
    void missingLocationChecksWarehouseAliasOnlyOnce() {
        Set<String> codes = Set.of("MISSING");
        when(warehouseLocationSharedService.findMapByCodes(137L, "tester", codes)).thenReturn(Map.of());
        when(warehouseSharedService.findMapByCodes(137L, "tester", codes)).thenReturn(Map.of());

        assertNull(catalog.locationIdByCode(CONTEXT, "MISSING"));
        verify(warehouseLocationSharedService).findMapByCodes(137L, "tester", codes);
        verify(warehouseSharedService).findMapByCodes(137L, "tester", codes);
        verifyNoMoreInteractions(warehouseLocationSharedService, warehouseSharedService);
    }

    @Test
    void physicalLocationLookupDoesNotResolveWarehouseAliases() {
        Set<String> codes = Set.of("WH01", "BIN01");
        WarehouseLocationDTO bin = WarehouseLocationDTO.builder().id(3L).code("BIN01").build();
        when(warehouseLocationSharedService.findMapByCodes(137L, "tester", codes))
                .thenReturn(Map.of("BIN01", bin));

        assertEquals(Map.of("BIN01", bin), catalog.physicalLocationsByCodes(CONTEXT, codes));
        verifyNoInteractions(warehouseSharedService);
    }

    @Test
    void categoryLookupUsesMdIdsAndScopedCodes() {
        CategoryDetailsDTO category = CategoryDetailsDTO.builder().id(10L).type("goods-group").code("GROUP01").build();
        when(categorySharedService.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L, category));
        when(categorySharedService.findMapByCodes(137L, "tester", "goods-group", Set.of("GROUP01")))
                .thenReturn(Map.of("GROUP01", category));

        assertSame(category, catalog.categoriesByIds(CONTEXT, Set.of(10L)).get(10L));
        assertSame(category, catalog.categoriesByTypeAndCodes(CONTEXT, "goods-group", Set.of("GROUP01")).get("GROUP01"));
    }
}
