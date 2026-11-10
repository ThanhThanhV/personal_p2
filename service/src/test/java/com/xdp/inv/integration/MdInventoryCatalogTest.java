package com.xdp.inv.integration;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.record.ItemRecords;
import com.xdp.md.sdk.dto.request.ItemRequests;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.scm_inv.sdk.dto.InventoryDimensionDTO;
import com.xdp.scm_inv.sdk.dto.InventoryMovementDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import java.util.concurrent.atomic.AtomicBoolean;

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
    void stockPricingCheckContinuesPastNonStockItemsAndStopsAtFirstMatch() {
        ItemRequests.SearchRequest first = new ItemRequests.SearchRequest(null, 1, null, null, null,
                0, 200, null, null, Set.of("AVERAGE_PERIOD"), null);
        ItemRequests.SearchRequest second = new ItemRequests.SearchRequest(null, 1, null, null, null,
                1, 200, null, null, Set.of("AVERAGE_PERIOD"), null);
        when(itemSharedService.searchV2(137L, "tester", first)).thenReturn(new ItemRecords.PageRecord(
                List.of(ItemDTO.builder().stock(false).build()), 201L, 0, 200));
        when(itemSharedService.searchV2(137L, "tester", second)).thenReturn(new ItemRecords.PageRecord(
                List.of(ItemDTO.builder().stock(true).build()), 201L, 1, 200));

        assertTrue(catalog.hasActiveStockItemsWithPricingMethod(RequestContext.of(137L, "tester"), "AVERAGE_PERIOD"));

        verify(itemSharedService).searchV2(137L, "tester", first);
        verify(itemSharedService).searchV2(137L, "tester", second);
        verifyNoMoreInteractions(itemSharedService);
    }

    @Test
    void stockPricingCheckReturnsFalseForNonStockItemsOnly() {
        ItemRequests.SearchRequest request = new ItemRequests.SearchRequest(null, 1, null, null, null,
                0, 200, null, null, Set.of("AVERAGE_PERIOD"), null);
        when(itemSharedService.searchV2(137L, "tester", request)).thenReturn(new ItemRecords.PageRecord(
                List.of(ItemDTO.builder().stock(false).build()), 1L, 0, 200));

        assertFalse(catalog.hasActiveStockItemsWithPricingMethod(RequestContext.of(137L, "tester"), "AVERAGE_PERIOD"));
    }

    @Test
    void migrationCodeLookupKeepsCaseInsensitiveFlagAndOriginalMdCodes() {
        ItemDTO item = ItemDTO.builder().id(10L).code("MixedCode").build();
        when(itemSharedService.findMapByCodes(137L, "tester", Set.of("MIXEDCODE"), true))
                .thenReturn(Map.of("MixedCode", item));

        Map<String, ItemDTO> result = catalog.itemsByCodes(
                RequestContext.of(137L, "tester"), Set.of("MIXEDCODE"), true);

        assertEquals(Map.of("MixedCode", item), result);
        verify(itemSharedService).findMapByCodes(137L, "tester", Set.of("MIXEDCODE"), true);
        verifyNoMoreInteractions(itemSharedService);
    }

    @Test
    void migrationConfigurationsUseOneMdBatchAndKeepDocumentPricingAndExactSnapshots() {
        RequestContext context = RequestContext.of(137L, "tester");
        Map<String, Object> first = Map.of("item_id", 10L, "pricing_method", "FIFO",
                "quantity", new BigDecimal("9007199254740993.123456789012"));
        Map<String, Object> second = Map.of("item_id", 10L, "item_site_id", 200L);
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).unit("EA").pricingMethod("STANDARD_COST")
                        .standardCost(new BigDecimal("12.123456789012")).build()));

        List<Map<String, Object>> result = catalog.enrichMigrationItemConfigurations(context, List.of(first, second));

        assertEquals("FIFO", result.getFirst().get("pricing_method"));
        assertEquals("STANDARD_COST", result.get(1).get("pricing_method"));
        assertEquals(new BigDecimal("12.123456789012"), result.getFirst().get("standard_cost"));
        assertEquals(first.get("quantity"), result.getFirst().get("quantity"));
        assertEquals("EA", result.getFirst().get("item_unit"));
        assertFalse(first.containsKey("standard_cost"));
        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L));
        verifyNoMoreInteractions(itemSharedService);
        verifyNoInteractions(siteSharedService, warehouseSharedService, warehouseLocationSharedService);
    }

    @Test
    void migrationConfigurationsFailClosedForMissingMdItemOrInvalidSourceId() {
        RequestContext context = RequestContext.of(137L, "tester");
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of());
        assertThrows(BusinessException.class, () -> catalog.enrichMigrationItemConfigurations(
                context, List.of(Map.of("item_id", 10L))));
        assertThrows(BusinessException.class, () -> catalog.enrichMigrationItemConfigurations(
                context, List.of(Map.of("item_id", 0L))));
        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L));
        verifyNoMoreInteractions(itemSharedService);
    }

    @Test
    void sqlConfigurationPayloadPreservesExchangePrecisionAndRevisionOrderingData() {
        ItemDTO item = ItemDTO.builder().id(10L).code("MD-ITEM").unit("EA").stock(true).build();
        item.setExchanges(List.of(ItemExchangeDTO.builder().id(11L).itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("12.123456789012")).status(1)
                .modifiedDate(Instant.parse("2026-11-01T01:02:03.123456Z")).build()));

        Map<String, Object> configuration = catalog.itemConfigurations(List.of(item)).getFirst();

        assertEquals(10L, configuration.get("id"));
        assertEquals("EA", configuration.get("unit"));
        assertEquals(true, configuration.get("stock"));
        assertEquals(List.of(Map.of("id", 11L, "from_unit", "BOX", "to_unit", "EA", "status", 1,
                "rate", new BigDecimal("12.123456789012"), "modified_date", "2026-11-01T01:02:03.123456Z")),
                configuration.get("exchanges"));
        verifyNoInteractions(itemSharedService, siteSharedService, warehouseSharedService, warehouseLocationSharedService);
    }

    @Test
    void diagnosticRowsResolveOnlyTheirIdsInOneBatchWithoutMutatingRepositoryMapsOrBalances() {
        RequestContext context = RequestContext.of(137L, "tester");
        Map<String, Object> first = Map.of("item_id", 10L, "site_id", 20L, "warehouse_id", 30L,
                "location_id", 40L, "quantity", new BigDecimal("-1.123456789012"));
        Map<String, Object> second = Map.of("item_id", 99L, "site_id", 20L, "warehouse_id", 30L,
                "location_id", 40L, "available", new BigDecimal("7.123456789012"));
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L, 99L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MD-ITEM").name("MD name").build()));
        when(siteSharedService.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L,
                SiteDTO.builder().id(20L).code("MD-SITE").build()));
        when(warehouseSharedService.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseDTO.builder().id(30L).code("MD-WH").build()));
        when(warehouseLocationSharedService.findMapByIds(137L, "tester", Set.of(40L))).thenReturn(Map.of(40L,
                WarehouseLocationDTO.builder().id(40L).code("MD-LOC").build()));

        List<Map<String, Object>> result = catalog.enrichCatalogMaps(context, List.of(first, second));

        assertEquals("MD-ITEM", result.getFirst().get("item_code"));
        assertEquals("MD name", result.getFirst().get("item_name"));
        assertEquals("MD-SITE", result.getFirst().get("site_code"));
        assertEquals("MD-WH", result.getFirst().get("warehouse_code"));
        assertEquals("MD-LOC", result.getFirst().get("location_code"));
        assertNull(result.get(1).get("item_code"));
        assertEquals(first.get("quantity"), result.getFirst().get("quantity"));
        assertEquals(second.get("available"), result.get(1).get("available"));
        assertFalse(first.containsKey("item_code"));
        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L, 99L));
        verify(siteSharedService).findMapByIds(137L, "tester", Set.of(20L));
        verify(warehouseSharedService).findMapByIds(137L, "tester", Set.of(30L));
        verify(warehouseLocationSharedService).findMapByIds(137L, "tester", Set.of(40L));
        verifyNoMoreInteractions(itemSharedService, siteSharedService, warehouseSharedService, warehouseLocationSharedService);
    }

    @Test
    void sqlLikeRefinementPreservesWildcardEscapeAndCaseRules() {
        assertTrue(catalog.sqlContains("XX AB12 CD", "ab__"));
        assertTrue(catalog.sqlContains("prefix AB%", "AB\\"));
        assertFalse(catalog.sqlContains("prefix AB\\suffix", "AB\\"));
        assertTrue(catalog.sqlContains("prefix A_B suffix", "A\\_B"));
        assertFalse(catalog.sqlContainsCaseSensitive("SITE-ABC", "site"));
        assertTrue(catalog.sqlContainsCaseSensitive("SITE-ABC", "SITE"));
    }

    @Test
    void parentLinesAndNestedLotsShareOneLookupAndKeepCostAndUnitSnapshots() {
        LotTransactionDTO lot = LotTransactionDTO.builder().itemId(10L).siteId(20L)
                .standardCost(new BigDecimal("9")).pricingMethod("FIFO").unitBase("OLD")
                .warehouseId(30L).build();
        InvTransactionDTO line = InvTransactionDTO.builder().itemId(10L).siteId(20L).warehouseId(30L)
                .lotTransactions(List.of(lot)).build();
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MD-ITEM").unit("EA").pricingMethod("MOVING_AVERAGE")
                        .standardCost(new BigDecimal("100")).build()));
        when(siteSharedService.findMapByIds(137L, "tester", Set.of(20L)))
                .thenReturn(Map.of(20L, SiteDTO.builder().id(20L).code("MD-SITE").build()));
        when(warehouseSharedService.findMapByIds(137L, "tester", Set.of(30L)))
                .thenReturn(Map.of(30L, WarehouseDTO.builder().id(30L).code("MD-WH").build()));

        catalog.enrichCatalogRows(CONTEXT, List.of(line));

        assertEquals("MD-ITEM", line.getItemCode());
        assertEquals("MD-ITEM", lot.getItemCode());
        assertEquals("MD-WH", lot.getWarehouseCode());
        assertEquals("OLD", lot.getUnitBase());
        assertEquals("FIFO", lot.getPricingMethod());
        assertEquals(new BigDecimal("9"), lot.getStandardCost());
        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L));
        verify(siteSharedService).findMapByIds(137L, "tester", Set.of(20L));
        verify(warehouseSharedService).findMapByIds(137L, "tester", Set.of(30L));
        verifyNoMoreInteractions(itemSharedService, siteSharedService, warehouseSharedService);
        verifyNoInteractions(warehouseLocationSharedService);
    }

    @Test
    void postingEligibilityUsesMdStockAndStatusAfterClosingTheRawCursor() {
        AtomicBoolean closed = new AtomicBoolean();
        InvTransactionDTO stock = InvTransactionDTO.builder().id(1L).itemId(10L).build();
        InvTransactionDTO nonStock = InvTransactionDTO.builder().id(2L).itemId(11L).build();
        InvTransactionDTO disabled = InvTransactionDTO.builder().id(3L).itemId(12L).build();
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L, 11L, 12L))).thenAnswer(call -> {
            assertTrue(closed.get());
            return Map.of(10L, ItemDTO.builder().id(10L).status(1).stock(true).build(),
                    11L, ItemDTO.builder().id(11L).status(1).stock(false).build(),
                    12L, ItemDTO.builder().id(12L).status(0).stock(true).build());
        });

        List<InvTransactionDTO> result = catalog.readStockTransactions(CONTEXT,
                Stream.of(stock, nonStock, disabled).onClose(() -> closed.set(true)), true);

        assertEquals(List.of(stock), result);
        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L, 11L, 12L));
        verifyNoMoreInteractions(itemSharedService);
        verifyNoInteractions(siteSharedService, warehouseSharedService, warehouseLocationSharedService);
    }

    @Test
    void warehouseLevelRowsWithNullCatalogIdsDoNotTriggerLookupOrFailOnEmptyMaps() {
        InventoryDimensionDTO row = new InventoryDimensionDTO();
        catalog.enrichCatalogRows(CONTEXT, List.of(row));
        catalog.enrichDimensions(CONTEXT, List.of(row));
        verifyNoInteractions(itemSharedService, siteSharedService, warehouseSharedService, warehouseLocationSharedService);
    }

    @Test
    void enrichesBothDirectionsInBatchesWithoutReplacingStockIds() {
        InventoryMovementDTO first = InventoryMovementDTO.builder().itemId(10L).siteId(20L)
                .warehouseId(30L).locationId(40L).toSiteId(21L).toWarehouseId(31L).toLocationId(41L).build();
        InventoryDimensionDTO missing = InventoryDimensionDTO.builder().itemId(11L).siteId(0L)
                .itemCode("STALE").build();
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L, 11L)))
                .thenReturn(Map.of(10L, ItemDTO.builder().id(10L).name("MD item").code("MD10").build()));
        when(siteSharedService.findMapByIds(137L, "tester", Set.of(20L, 21L)))
                .thenReturn(Map.of(21L, SiteDTO.builder().id(21L).code("TARGET_SITE").build()));
        when(warehouseSharedService.findMapByIds(137L, "tester", Set.of(30L, 31L)))
                .thenReturn(Map.of(30L, WarehouseDTO.builder().id(30L).code("SOURCE_WH").build()));
        when(warehouseLocationSharedService.findMapByIds(137L, "tester", Set.of(40L, 41L)))
                .thenReturn(Map.of(41L, WarehouseLocationDTO.builder().id(41L).code("TARGET_LOC").build()));

        catalog.enrichDimensions(CONTEXT, List.of(first, missing));

        assertEquals("MD10", first.getItemCode());
        assertEquals("MD item", first.getItemName());
        assertEquals("TARGET_SITE", first.getToSiteCode());
        assertEquals("SOURCE_WH", first.getWarehouseCode());
        assertEquals("TARGET_LOC", first.getToLocationCode());
        assertEquals(40L, first.getLocationId());
        assertNull(first.getLocationCode());
        assertEquals(11L, missing.getItemId());
        assertNull(missing.getItemCode());
        verify(itemSharedService).findMapByIds(137L, "tester", Set.of(10L, 11L));
        verify(siteSharedService).findMapByIds(137L, "tester", Set.of(20L, 21L));
        verify(warehouseSharedService).findMapByIds(137L, "tester", Set.of(30L, 31L));
        verify(warehouseLocationSharedService).findMapByIds(137L, "tester", Set.of(40L, 41L));
        verifyNoMoreInteractions(itemSharedService, siteSharedService, warehouseSharedService,
                warehouseLocationSharedService);
    }

    @Test
    void dimensionLookupFailureIsNotConvertedIntoMissingMetadata() {
        RuntimeException failure = new IllegalStateException("MD unavailable");
        when(itemSharedService.findMapByIds(137L, "tester", Set.of(10L))).thenThrow(failure);
        assertSame(failure, assertThrows(RuntimeException.class, () -> catalog.enrichDimensions(CONTEXT,
                List.of(InventoryDimensionDTO.builder().itemId(10L).build()))));
        verifyNoInteractions(siteSharedService, warehouseSharedService, warehouseLocationSharedService);
    }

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
