package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SoReservationStorageTest {
    @Test
    void inactiveSiteCannotReserveEvenWhenWarehouseHasEnoughStock() {
        site.setStatus(0);
        assertFailure("8694", List.of(line(200L, "10")));
    }

    @Mock private ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    @Mock private ItemWarehouseRepo itemWarehouseRepo;
    @Mock private ItemWarehouseService itemWarehouseService;
    @Mock private MdItemExchangeService mdItemExchangeService;
    @Mock private MdInventoryCatalog mdCatalog;
    @InjectMocks private ItemWarehouseAllocationService service;
    private final RequestContext context = RequestContext.of(137L, "tester");
    private ItemDTO item;
    private SiteDTO site;
    private WarehouseDTO warehouse;
    private ItemWarehouse stock;
    private Map<String, ItemWarehouse> stockRows;

    @BeforeEach
    void setUp() {
        item = ItemDTO.builder().id(10L).code("TPS-000377").name("Komucha cam đào sả").unit("CHAI").status(1).build();
        site = SiteDTO.builder().id(20L).code("06QTGINZA").name("Ginza").isLocation(false).status(1).build();
        warehouse = WarehouseDTO.builder().id(30L).siteId(20L).siteCode("06QTGINZA")
                .code("MLBEP0101").name("Kho bếp").status(1).build();
        stock = ItemWarehouse.builder().id(500L).companyId(137L).status(1).itemId(10L).siteId(20L).warehouseId(30L)
                .unit("CHAI").onHand(new BigDecimal("100")).allocated(BigDecimal.ZERO)
                .allocatedSo(BigDecimal.ZERO).allocatedGi(BigDecimal.ZERO).allocatedTransfer(BigDecimal.ZERO)
                .available(new BigDecimal("100")).build();
        lenient().when(itemWarehouseAllocationRepo.findData(eq(137L), anySet(), anySet(), eq("SO"), anySet()))
                .thenAnswer(call -> Stream.empty());
        when(mdItemExchangeService.loadMdItemsWithExchanges(context, Set.of(10L))).thenReturn(Map.of(10L, item));
        when(mdCatalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(20L, site));
        when(mdCatalog.warehousesByIds(context, Set.of(30L))).thenReturn(Map.of(30L, warehouse));
        stockRows = new HashMap<>(Map.of("stock", stock));
        when(itemWarehouseService.getItemWarehouseByCodesMap(137L, Set.of("TPS-000377"), Set.of("MLBEP0101"),
                Set.of("06QTGINZA"))).thenReturn(stockRows);
        lenient().when(itemWarehouseService.buildItemWarehouseKey("CHAI", 10L, 20L, 30L, null)).thenReturn("stock");
        lenient().when(mdItemExchangeService.convertQuantity(eq(10L), any(), eq("CHAI"), any(), eq(item)))
                .thenAnswer(call -> {
                    BigDecimal value = call.getArgument(3);
                    return "BOX".equals(call.getArgument(1)) ? value.multiply(BigDecimal.TEN) : value;
                });
    }

    @ParameterizedTest
    @CsvSource({"true,", "true,rack", "false,rack"})
    void reservationUsesActualWarehouseStockRegardlessOfLocationConfiguration(boolean siteLocations, String level) {
        site.setIsLocation(siteLocations);
        warehouse.setMaxLocationType(level);
        service.processSO(context, "AUTO", List.of(line(200L, "10")));
        assertThat(stock.getAllocatedSo()).isEqualByComparingTo("10");
        assertThat(stock.getAvailable()).isEqualByComparingTo("90");
        verify(itemWarehouseAllocationRepo).saveAll(any());
        verify(itemWarehouseRepo).saveAll(any());
    }

    @Test
    void validWarehouseLevelHoldUpdatesBothTablesInBaseUnits() {
        BaseTransactionDTO row = line(200L, "2");
        row.setUnit("BOX");
        service.processSO(context, "AUTO", List.of(row));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<ItemWarehouseAllocation>> saved = ArgumentCaptor.forClass(Iterable.class);
        verify(itemWarehouseAllocationRepo).saveAll(saved.capture());
        assertThat(saved.getValue()).singleElement().satisfies(allocation -> {
            assertThat(allocation.getType()).isEqualTo("SO");
            assertThat(allocation.getHeaderId()).isEqualTo(100L);
            assertThat(allocation.getTransactionId()).isEqualTo(200L);
            assertThat(allocation.getItemWarehouseId()).isEqualTo(500L);
            assertThat(allocation.getLocationId()).isNull();
            assertThat(allocation.getReservedQuantity()).isEqualByComparingTo("20");
            assertThat(allocation.getRemainingQuantity()).isEqualByComparingTo("20");
            assertThat(allocation.getExecutedQuantity()).isZero();
        });
        assertThat(stock.getOnHand()).isEqualByComparingTo("100");
        assertThat(stock.getAllocatedSo()).isEqualByComparingTo("20");
        assertThat(stock.getAllocated()).isEqualByComparingTo("20");
        assertThat(stock.getAvailable()).isEqualByComparingTo("80");
        verify(itemWarehouseRepo).saveAll(any());
    }

    @Test
    void aPositionCannotBeHiddenByNormalizingItToTheWarehouse() {
        BaseTransactionDTO row = line(200L, "10");
        row.setLocationId(40L);
        site.setIsLocation(true);
        assertFailure("8689", List.of(row));
    }

    @Test
    void warehouseFromAnotherSiteIsRejectedAsAMismatchedScope() {
        warehouse.setSiteId(999L);
        warehouse.setSiteCode("OTHER-SITE");
        site.setIsLocation(true);
        assertFailure("8684", List.of(line(200L, "10")));
    }

    @Test
    void cannotReserveTheSameSourceTwiceInOneBatch() {
        assertFailure("8688", List.of(line(200L, "10"), line(200L, "10")));
    }

    @Test
    void anExistingReservationCannotBeCreatedAgain() {
        when(itemWarehouseAllocationRepo.findData(eq(137L), anySet(), anySet(), eq("SO"), anySet()))
                .thenAnswer(call -> Stream.of(ItemWarehouseAllocation.builder().id(700L).companyId(137L).status(1)
                        .type("SO").headerId(100L).transactionId(200L).siteId(20L).warehouseId(30L)
                        .state("HOLD").reservedQuantity(BigDecimal.TEN).remainingQuantity(BigDecimal.TEN).build()));
        assertFailure("8688", List.of(line(200L, "10")));
        assertThat(stock.getAllocatedSo()).isZero();
    }

    @Test
    void severalRowsCannotReuseTheSameAvailableStock() {
        assertFailure("8690", List.of(line(200L, "60"), line(201L, "60")));
    }

    @Test
    void inconsistentBalancesAreNotSilentlyRecalculatedDuringReservation() {
        stock.setAllocatedSo(BigDecimal.TEN);
        assertFailure("8691", List.of(line(200L, "10")));
    }

    @Test
    void aLocationStockRecordCannotReplaceAMissingWarehouseRecord() {
        stock.setLocationId(40L);
        stockRows.clear();
        stockRows.put("position-stock", stock);
        assertFailure("8689", List.of(line(200L, "10")));
    }

    @Test
    void stockAtAnotherLevelCannotCoverAZeroWarehouseBalance() {
        stock.setOnHand(BigDecimal.ZERO);
        stock.setAvailable(BigDecimal.ZERO);
        stockRows.put("position-stock", ItemWarehouse.builder().id(501L).companyId(137L).status(1)
                .itemId(10L).siteId(20L).warehouseId(30L).locationId(40L).unit("CHAI")
                .onHand(new BigDecimal("100")).available(new BigDecimal("100")).build());
        assertFailure("8690", List.of(line(200L, "10")));
    }

    private BaseTransactionDTO line(Long id, String quantity) {
        return BaseTransactionDTO.builder().id(id).code("SO-001-" + id).headerId(100L).headerCode("SO-001")
                .itemId(10L).itemCode("TPS-000377").siteId(20L).siteCode("06QTGINZA")
                .warehouseId(30L).warehouseCode("MLBEP0101").unit("CHAI").quantity(new BigDecimal(quantity)).build();
    }

    private void assertFailure(String code, List<BaseTransactionDTO> rows) {
        assertThatThrownBy(() -> service.processSO(context, "AUTO", rows))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(code);
                    assertThat(List.of(failure.getArgs())).contains("SO-001", "TPS-000377", "Komucha cam đào sả");
                });
        verify(itemWarehouseAllocationRepo, never()).saveAll(any());
        verify(itemWarehouseRepo, never()).saveAll(any());
    }
}
