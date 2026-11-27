package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransferCalculationHandlerMultiLotTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "test");

    @Test
    void missingItemCodeAndCatalogFailsBeforeStockOrCodeGeneration() {
        ConfigService config = mock(ConfigService.class);
        LotService lots = mock(LotService.class);
        ItemWarehouseService warehouses = mock(ItemWarehouseService.class);
        ItemSiteService sites = mock(ItemSiteService.class);
        SupportService support = mock(SupportService.class);
        TestHandler handler = new TestHandler(config, lots, warehouses, sites, support);
        LotTransactionDTO source = source(1L, 101L, "P1", "2", "1000000");
        LotTransactionDTO target = target(2L, "P1", "2", "1000000");
        source.setItemCode(null);
        target.setItemCode(null);
        CalculationResult result = CalculationResult.builder()
                .validate(new HashMap<>(Map.of("status", "success")))
                .lotTransactions(List.of(source, target)).build();

        handler.processCalculation(CONTEXT, InvHeaderDTO.builder().id(500L).transaction("TRANSFER").build(),
                result, false, false);

        assertThat(result.getValidate()).containsEntry("status", "error");
        Mockito.verifyNoInteractions(lots, warehouses, sites, support);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void approvesOneTransactionAllocatedAcrossThreeLotsConsistently(boolean missingItemCode) {
        ConfigService configService = mock(ConfigService.class);
        LotService lotService = mock(LotService.class);
        ItemWarehouseService warehouseService = mock(ItemWarehouseService.class);
        ItemSiteService siteService = mock(ItemSiteService.class);
        SupportService supportService = mock(SupportService.class);
        TestHandler handler = new TestHandler(
                configService, lotService, warehouseService, siteService, supportService);

        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(500L).code("TRF-500").transCode("INV-21")
                .transaction("TRANSFER").transType("INV_TRN")
                .transDate(Instant.parse("2026-08-29T00:00:00Z"))
                .build();
        List<LotTransactionDTO> rows = List.of(
                source(1L, 101L, "P1", "10", "100"), target(11L, "P1", "10", "100"),
                source(2L, 102L, "P2", "15", "200"), target(12L, "P2", "15", "200"),
                source(3L, 103L, "P3", "25", "300"), target(13L, "P3", "25", "300")
        );
        Map<Long, LotMasterDTO> sourceLots = Map.of(
                101L, lot(101L, "LOT-1", "10", "100"),
                102L, lot(102L, "LOT-2", "15", "200"),
                103L, lot(103L, "LOT-3", "30", "300"));
        MdInventoryCatalog items = (MdInventoryCatalog) ReflectionTestUtils.getField(handler, "mdCatalog");
        when(items.itemsWithExchangesByIds(CONTEXT, Set.of(100L))).thenReturn(Map.of(100L,
                ItemDTO.builder().id(100L).code("ITEM-1").name("Item 1").unit("EA").status(1).build()));
        if (missingItemCode) {
            rows.forEach(row -> row.setItemCode(null));
            sourceLots.values().forEach(lot -> lot.setItemCode(null));
        }
        Instant sourceManufacture = Instant.parse("2026-08-01T00:00:00Z");
        Instant sourceExpiry = Instant.parse("2030-08-01T17:00:00Z");
        sourceLots.values().forEach(lot -> {
            lot.setManufacturedAt(sourceManufacture);
            lot.setExpiredDate(sourceExpiry);
        });

        ItemWarehouseDTO sourceWarehouse = warehouse(10L, 110L, "100");
        ItemWarehouseDTO targetWarehouse = warehouse(20L, 210L, "20");
        Map<String, ItemWarehouseDTO> warehouses = new LinkedHashMap<>();
        warehouses.put(CalculationBusiness.buildKeyItemWarehouseSource(rows.getFirst()), sourceWarehouse);
        warehouses.put(CalculationBusiness.buildKeyItemWarehouse(rows.get(1)), targetWarehouse);

        ItemSiteDTO sourceSite = itemSite(10L, "100", "250");
        ItemSiteDTO targetSite = itemSite(20L, "20", "400");
        Map<String, ItemSiteDTO> sites = new LinkedHashMap<>();
        sites.put(CalculationBusiness.buildKeyItemSite(false, rows.getFirst()), sourceSite);
        sites.put(CalculationBusiness.buildKeyItemSite(false, rows.get(1)), targetSite);

        when(configService.isCompany(CONTEXT)).thenReturn(false);
        when(lotService.getLotMasterDTOByIds(CONTEXT, Set.of(101L, 102L, 103L)))
                .thenReturn(sourceLots);
        when(lotService.getLotMasterDTOByIdsAnyStatus(CONTEXT, Set.of())).thenReturn(Map.of());
        when(warehouseService.getItemWarehouseDTOByIdsMap(
                any(), any(), any(), any(), any())).thenReturn(warehouses);
        when(siteService.getItemSiteDTOByIdsMap(any(), any(), any())).thenReturn(sites);
        when(supportService.generateCode(any(), any(), any(), anyMap()))
                .thenReturn("TARGET-LOT-1", "TARGET-LOT-2", "TARGET-LOT-3");

        CalculationResult result = CalculationResult.builder()
                .validate(new HashMap<>(Map.of("status", "success")))
                .lotTransactions(rows)
                .build();
        handler.processCalculation(CONTEXT, header, result, false, true);

        assertThat(result.getLots()).hasSize(6);
        assertThat(result.getLots()).allSatisfy(lot -> {
            assertThat(lot.getManufacturedAt()).isEqualTo(sourceManufacture);
            assertThat(lot.getExpiredDate()).isEqualTo(sourceExpiry);
        });
        assertThat(result.getLotHistories()).hasSize(6);
        assertThat(result.getLotHistories())
                .extracting(history -> history.getQuantity().abs())
                .containsExactlyInAnyOrder(
                        new BigDecimal("10"), new BigDecimal("10"),
                        new BigDecimal("15"), new BigDecimal("15"),
                        new BigDecimal("25"), new BigDecimal("25"));
        assertThat(result.getLotHistories())
                .extracting(history -> history.getCommand())
                .containsExactlyInAnyOrder(
                        "DECREASE", "INCREASE",
                        "DECREASE", "INCREASE",
                        "DECREASE", "INCREASE");
        assertThat(result.getLotHistories()).allSatisfy(history ->
                assertThat(history.getInvTransactionId()).isEqualTo(99L));
        assertThat(result.getLotTransactions()).hasSize(3);
        assertThat(result.getLotTransactions()).allSatisfy(target ->
                assertThat(target.getLotId()).isPositive());

        assertThat(sourceLots.get(101L).getAvailable()).isEqualByComparingTo("0");
        assertThat(sourceLots.get(102L).getAvailable()).isEqualByComparingTo("0");
        assertThat(sourceLots.get(103L).getAvailable()).isEqualByComparingTo("5");
        assertThat(sourceLots.get(101L).getQuantity()).isEqualByComparingTo("0");
        assertThat(sourceLots.get(102L).getQuantity()).isEqualByComparingTo("0");
        assertThat(sourceLots.get(103L).getQuantity()).isEqualByComparingTo("5");
        assertThat(sourceLots.get(101L).getTotalAmount()).isEqualByComparingTo("0");
        assertThat(sourceLots.get(102L).getTotalAmount()).isEqualByComparingTo("0");
        assertThat(sourceLots.get(103L).getTotalAmount()).isEqualByComparingTo("1500");
        assertThat(sourceLots.get(101L).getStatus())
                .isEqualTo(ApplicationConstants.STATUS_INACTIVE);
        assertThat(sourceLots.get(102L).getStatus())
                .isEqualTo(ApplicationConstants.STATUS_INACTIVE);
        assertThat(sourceLots.get(103L).getStatus())
                .isEqualTo(ApplicationConstants.STATUS_ACTIVE);
        assertThat(result.getLots().stream().filter(LotMasterDTO::isNew).toList())
                .extracting(LotMasterDTO::getAvailable)
                .containsExactlyInAnyOrder(
                        new BigDecimal("10"), new BigDecimal("15"), new BigDecimal("25"));
        assertThat(result.getLots().stream().filter(LotMasterDTO::isNew).toList())
                .allSatisfy(lot -> assertThat(lot.getItemCode()).isEqualTo("ITEM-1"));
        Mockito.verify(supportService, Mockito.times(3)).generateCode(
                Mockito.eq(CONTEXT), Mockito.eq(ApplicationConstants.EntityType.lot), Mockito.isNull(),
                Mockito.eq(Map.of(ApplicationConstants.GenCodeType.ITEM.getValue(), "ITEM-1")));

        assertThat(sourceWarehouse.getOnHand()).isEqualByComparingTo("50");
        assertThat(targetWarehouse.getOnHand()).isEqualByComparingTo("70");
        assertThat(result.getItemWarehouseHistories()).hasSize(6);
        assertThat(result.getItemWarehouseHistories()).allSatisfy(history -> {
            assertThat(history.getInvTransactionId()).isEqualTo(99L);
            assertThat(history.getLotTransactionId()).isNotNull();
        });
        assertThat(result.getItemWarehouseHistories())
                .extracting(history -> history.getQuantity().abs())
                .containsExactlyInAnyOrder(
                        new BigDecimal("10"), new BigDecimal("10"),
                        new BigDecimal("15"), new BigDecimal("15"),
                        new BigDecimal("25"), new BigDecimal("25"));

        assertThat(sourceSite.getAvailable()).isEqualByComparingTo("50");
        assertThat(sourceSite.getAverageCost()).isEqualByComparingTo("250");
        assertThat(targetSite.getAvailable()).isEqualByComparingTo("70");
        assertThat(targetSite.getAverageCost())
                .isEqualByComparingTo("278.5714285714285714285714285714286");
        assertThat(result.getItemSiteHistories()).hasSize(2);
        assertThat(result.getItemSiteHistories()).allSatisfy(history -> {
            assertThat(history.getQuantity()).isEqualByComparingTo("50");
            assertThat(history.getTransactionIds()).containsExactly(99L);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "EXPIRED", "POSTING_EXPIRED", "TARGET_MISMATCH" })
    void expiryGateBlocksTransferBeforeAnyStockMutation(String scenario) {
        ConfigService config = mock(ConfigService.class);
        LotService lots = mock(LotService.class);
        ItemWarehouseService warehouses = mock(ItemWarehouseService.class);
        ItemSiteService sites = mock(ItemSiteService.class);
        SupportService support = mock(SupportService.class);
        TestHandler handler = new TestHandler(config, lots, warehouses, sites, support);
        LotTransactionDTO source = source(1L, 101L, "P1", "10", "100");
        LotTransactionDTO target = target(11L, "P1", "10", "100");
        LotMasterDTO sourceLot = lot(101L, "SOURCE", "20", "100");
        Instant now = CONTEXT.getRequestTime();
        sourceLot.setExpiredDate(scenario.equals("EXPIRED") ? now.minusSeconds(1) : now.plusSeconds(86400));
        InvHeaderDTO header = InvHeaderDTO.builder().id(500L).transaction("TRANSFER")
                .transDate(scenario.equals("POSTING_EXPIRED") ? now.plusSeconds(172800) : now.minusSeconds(86400))
                .build();
        Map<Long, LotMasterDTO> targets = Map.of();
        if (scenario.equals("TARGET_MISMATCH")) {
            target.setLotId(201L);
            LotMasterDTO targetLot = lot(201L, "TARGET", "5", "100");
            targetLot.setSiteId(20L);
            targetLot.setWarehouseId(210L);
            targetLot.setSiteCode("SITE-20");
            targetLot.setWarehouseCode("WH-210");
            targetLot.setExpiredDate(sourceLot.getExpiredDate().plusSeconds(86400));
            targets = Map.of(201L, targetLot);
        }
        when(lots.getLotMasterDTOByIds(CONTEXT, Set.of(101L))).thenReturn(Map.of(101L, sourceLot));
        when(lots.getLotMasterDTOByIdsAnyStatus(CONTEXT, scenario.equals("TARGET_MISMATCH") ? Set.of(201L) : Set.of()))
                .thenReturn(targets);
        when(warehouses.getItemWarehouseDTOByIdsMap(any(), any(), any(), any(), any())).thenReturn(Map.of());
        when(sites.getItemSiteDTOByIdsMap(any(), any(), any())).thenReturn(Map.of());
        CalculationResult result = CalculationResult.builder().validate(new HashMap<>(Map.of("status", "success")))
                .lotTransactions(List.of(source, target)).build();
        Assertions
                .assertThatThrownBy(() -> handler.processCalculation(CONTEXT, header, result, false, true))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo((scenario.equals("TARGET_MISMATCH")
                                ? ApplicationConstants.ValidationCode.lot_master_expiry_dates_mismatch
                                : ApplicationConstants.ValidationCode.lot_master_expiry_expired).getCode()));
        assertThat(sourceLot.getQuantity()).isEqualByComparingTo("20");
        assertThat(sourceLot.getAvailable()).isEqualByComparingTo("20");
        Mockito.verifyNoInteractions(support);
    }

    private static LotTransactionDTO source(
            Long id, Long lotId, String pair, String qty, String cost
    ) {
        return row(id, lotId, pair, "source", 10L, 110L, qty, cost);
    }

    private static LotTransactionDTO target(
            Long id, String pair, String qty, String cost
    ) {
        return row(id, 0L, pair, "target", 20L, 210L, qty, cost);
    }

    private static LotTransactionDTO row(
            Long id, Long lotId, String pair, String refType,
            Long siteId, Long warehouseId, String qty, String cost
    ) {
        return LotTransactionDTO.builder()
                .id(id).invHeaderId(500L).invTransactionId(99L)
                .lotId(lotId).lotCode("LOT-" + lotId)
                .itemId(100L).itemCode("ITEM-1")
                .siteId(siteId).warehouseId(warehouseId)
                .siteCode("SITE-" + siteId).warehouseCode("WH-" + warehouseId)
                .unit("EA").unitBase("EA")
                .quantity(new BigDecimal(qty)).unitCost(new BigDecimal(cost))
                .unitCostAtTime(new BigDecimal(cost)).pricingMethod("FIFO")
                .refCode(pair).refType(refType)
                .action(ApplicationConstants.LotAction.TRANSFER.name())
                .build();
    }

    private static LotMasterDTO lot(Long id, String code, String qty, String cost) {
        return LotMasterDTO.builder()
                .id(id).code(code).itemId(100L).itemCode("ITEM-1")
                .siteId(10L).siteCode("SITE-10")
                .warehouseId(110L).warehouseCode("WH-110")
                .unit("EA").quantity(new BigDecimal(qty)).available(new BigDecimal(qty))
                .unitCost(new BigDecimal(cost))
                .totalAmount(new BigDecimal(qty).multiply(new BigDecimal(cost)))
                .status(1).isNew(false).build();
    }

    private static ItemWarehouseDTO warehouse(Long siteId, Long warehouseId, String qty) {
        return ItemWarehouseDTO.builder()
                .id(siteId + warehouseId).itemId(100L)
                .siteId(siteId).warehouseId(warehouseId).unit("EA")
                .onHand(new BigDecimal(qty)).available(new BigDecimal(qty))
                .allocated(BigDecimal.ZERO).status(1).build();
    }

    private static ItemSiteDTO itemSite(Long siteId, String qty, String averageCost) {
        return ItemSiteDTO.builder()
                .id(siteId + 1000L).itemId(100L).siteId(siteId).unit("EA")
                .available(new BigDecimal(qty)).averageCost(new BigDecimal(averageCost))
                .standardCost(new BigDecimal(averageCost)).status(1).build();
    }

    private static final class TestHandler extends TransferCalculationHandler {
        TestHandler(
                ConfigService configService,
                LotService lotService,
                ItemWarehouseService warehouseService,
                ItemSiteService siteService,
                SupportService supportService
        ) {
            this.mdCatalog = mock(MdInventoryCatalog.class);
            this.configService = configService;
            this.lotService = lotService;
            this.itemWarehouseService = warehouseService;
            this.itemSiteService = siteService;
            this.supportService = supportService;
        }

        @Override
        public String getType() {
            return "TRANSFER";
        }
    }
}
