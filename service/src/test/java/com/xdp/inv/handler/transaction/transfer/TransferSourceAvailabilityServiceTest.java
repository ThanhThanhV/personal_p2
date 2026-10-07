package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.request.TransferSourceAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceBulkAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceOptionsRequest;
import com.xdp.inv.dto.response.TransferWarehouseBalanceResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferSourceAvailabilityServiceTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "tester");

    @Mock ItemRepo itemRepo;
    @Mock ItemWarehouseRepo itemWarehouseRepo;
    @Mock LotMasterRepo lotMasterRepo;
    @Mock LotTransactionRepo lotTransactionRepo;
    @Mock WarehouseRepo warehouseRepo;
    @Mock WarehouseLocationRepo warehouseLocationRepo;
    @Mock SiteRepo siteRepo;
    @Mock ItemExchangeService itemExchangeService;

    TransferSourceAvailabilityService service;

    @BeforeEach
    void setUp() {
        service = new TransferSourceAvailabilityService(
                itemRepo, itemWarehouseRepo, lotMasterRepo, lotTransactionRepo, warehouseRepo,
                warehouseLocationRepo, siteRepo, itemExchangeService);
    }

    @Test
    void returnsLotWarehouseAndTransferableAvailabilityInSelectedAndBaseUnits() {
        Item item = Item.builder()
                .id(10L).code("ITEM-1").name("Item 1").unit("EA")
                .stock(true).lotManaged(true).pricingMethod("MANUAL_SPECIFIC_COST")
                .companyId(1L).status(1).build();
        ItemDTO itemDTO = ItemDTO.builder()
                .id(10L).code("ITEM-1").name("Item 1").unit("EA")
                .exchanges(List.of(ItemExchangeDTO.builder()
                        .fromUnit("BOX").toUnit("EA").rate(new BigDecimal("2")).build()))
                .build();
        Warehouse warehouse = Warehouse.builder()
                .id(20L).code("WH-1").name("Warehouse 1").siteId(30L)
                .companyId(1L).status(1).build();
        Site site = Site.builder()
                .id(30L).code("SITE-1").name("Site 1").isLocation(false)
                .companyId(1L).status(1).build();
        LotMaster laterLot = LotMaster.builder()
                .id(102L).code("LOT-2").available(new BigDecimal("4"))
                .receiverDate(Instant.parse("2026-02-01T00:00:00Z")).build();
        LotMaster firstLot = LotMaster.builder()
                .id(101L).code("LOT-1").available(new BigDecimal("8"))
                .receiverDate(Instant.parse("2026-01-01T00:00:00Z")).build();

        when(itemRepo.findByCompanyIdAndCode(1L, "ITEM-1")).thenReturn(Optional.of(item));
        when(itemExchangeService.getItemWithExchanges(CONTEXT, 10L)).thenReturn(Optional.of(itemDTO));
        when(warehouseRepo.findByCompanyIdAndCode(1L, "WH-1")).thenReturn(Optional.of(warehouse));
        when(siteRepo.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(site));
        when(lotMasterRepo.findAvailableLotsForTransferV2(
                anyLong(), anyLong(), anyString(), anyLong(), anyLong(), any(), anyInt()))
                .thenReturn(List.of(laterLot, firstLot));
        TransferWarehouseBalanceResponse warehouseBalance = mock(TransferWarehouseBalanceResponse.class);
        when(warehouseBalance.getOnHand()).thenReturn(new BigDecimal("15"));
        when(warehouseBalance.getAllocated()).thenReturn(new BigDecimal("5"));
        when(warehouseBalance.getAllocatedSo()).thenReturn(new BigDecimal("3"));
        when(warehouseBalance.getAllocatedGi()).thenReturn(new BigDecimal("2"));
        when(warehouseBalance.getAvailable()).thenReturn(new BigDecimal("10"));
        when(itemWarehouseRepo.getBalanceForTransfer(
                anyLong(), anyLong(), anyLong(), anyLong(), any(), anyString(), anyInt()))
                .thenReturn(warehouseBalance);
        when(lotTransactionRepo.sumPendingQuantities(anyLong(), any(), anyLong()))
                .thenReturn(Collections.singletonList(new Object[]{101L, new BigDecimal("2")}));

        var responses = service.getAvailabilities(CONTEXT, List.of(
                TransferSourceAvailabilityRequest.builder()
                        .checkId(-1001L).itemCode("item-1").warehouseCode("wh-1").unit("box").build(),
                TransferSourceAvailabilityRequest.builder()
                        .checkId(-1002L).itemCode(" ITEM-1 ").warehouseCode(" WH-1 ").unit(" BOX ").build()));
        var response = responses.getFirst();

        assertThat(responses).hasSize(2);
        assertThat(response.getCheckId()).isEqualTo(-1001L);
        assertThat(responses.get(1).getCheckId()).isEqualTo(-1002L);
        assertThat(response.getBaseUnit()).isEqualTo("EA");
        assertThat(response.getSelectedUnit()).isEqualTo("BOX");
        assertThat(response.getItemName()).isEqualTo("Item 1");
        assertThat(response.getSiteName()).isEqualTo("Site 1");
        assertThat(response.getWarehouseName()).isEqualTo("Warehouse 1");
        assertThat(response.getLocationName()).isNull();
        assertThat(response.getUnits()).containsExactly("EA", "BOX");
        assertThat(response.getLotCount()).isEqualTo(2);
        assertThat(response.getLotAvailableBeforePendingBase()).isEqualByComparingTo("12");
        assertThat(response.getPendingTransferBase()).isEqualByComparingTo("2");
        assertThat(response.getLotAvailableBase()).isEqualByComparingTo("10");
        assertThat(response.getWarehouseAvailableBase()).isEqualByComparingTo("10");
        assertThat(response.getWarehouseOnHandBase()).isEqualByComparingTo("15");
        assertThat(response.getWarehouseAllocatedBase()).isEqualByComparingTo("5");
        assertThat(response.getWarehouseAllocatedSoBase()).isEqualByComparingTo("3");
        assertThat(response.getWarehouseAllocatedGiBase()).isEqualByComparingTo("2");
        assertThat(response.getWarehouseHeldBase()).isEqualByComparingTo("5");
        assertThat(response.getWarehouseAvailableAfterPendingBase()).isEqualByComparingTo("8");
        assertThat(response.getWarehouseOnHand()).isEqualByComparingTo("7.5");
        assertThat(response.getWarehouseAllocated()).isEqualByComparingTo("2.5");
        assertThat(response.getWarehouseAvailableAfterPending()).isEqualByComparingTo("4");
        assertThat(response.getTransferableAvailableBase()).isEqualByComparingTo("8");
        assertThat(response.getTransferableAvailable()).isEqualByComparingTo("4");
        assertThat(response.getLotAvailableByUnit().get("BOX")).isEqualByComparingTo("5");
        assertThat(response.getLotSelectionRequired()).isTrue();
        assertThat(response.getLots()).extracting("lotCode").containsExactly("LOT-1", "LOT-2");
        assertThat(response.getLots().getFirst().getPendingTransferBase()).isEqualByComparingTo("2");
        assertThat(response.getLots().getFirst().getAvailable()).isEqualByComparingTo("3");
        verify(lotMasterRepo, times(1)).findAvailableLotsForTransferV2(
                anyLong(), anyLong(), anyString(), anyLong(), anyLong(), any(), anyInt());
    }

    @Test
    void sourceOptionsExcludesUnreadableLotsFromListAndLotTotals() {
        Item item = Item.builder().id(10L).code("ITEM-1").unit("EA").stock(true)
                .pricingMethod("FIFO").companyId(1L).status(1).build();
        Warehouse warehouse = Warehouse.builder().id(20L).code("WH-1").siteId(30L)
                .companyId(1L).status(1).build();
        Site site = Site.builder().id(30L).code("SITE-1").isLocation(false)
                .companyId(1L).status(1).build();
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item));
        when(warehouseRepo.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(warehouse));
        when(siteRepo.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(site));
        when(itemExchangeService.getItemWithExchanges(CONTEXT, 10L))
                .thenReturn(Optional.of(ItemDTO.builder().exchanges(List.of()).build()));
        var candidate = mock(com.xdp.inv.dto.response.TransferSourceCandidateResponse.class);
        when(candidate.getItemId()).thenReturn(10L);
        when(candidate.getWarehouseId()).thenReturn(20L);
        when(itemWarehouseRepo.findTransferSourceCandidates(eq(1L), eq("tester"), eq(10L),
                nullable(Long.class), nullable(Long.class), nullable(Long.class), eq(1), any()))
                .thenReturn(List.of(candidate));
        when(lotMasterRepo.findAvailableLotsForTransferV2(1L, 10L, "EA", 30L, 20L, null, 1))
                .thenReturn(List.of(
                        LotMaster.builder().id(101L).code("VISIBLE").available(BigDecimal.TEN).build(),
                        LotMaster.builder().id(102L).code("HIDDEN").available(BigDecimal.ONE).build()));
        when(lotMasterRepo.findReadableTransferLotIds(1L, "tester", Set.of(101L, 102L)))
                .thenReturn(Set.of(101L));
        when(lotTransactionRepo.sumPendingQuantities(1L, Set.of(101L, 102L), 0L))
                .thenReturn(Collections.singletonList(new Object[]{102L, BigDecimal.ONE}));
        var balance = mock(TransferWarehouseBalanceResponse.class);
        when(balance.getAvailable()).thenReturn(BigDecimal.TEN);
        when(itemWarehouseRepo.getBalanceForTransfer(1L, 10L, 30L, 20L, null, "EA", 1))
                .thenReturn(balance);

        var response = service.getSourceOptions(CONTEXT,
                TransferSourceOptionsRequest.builder().itemId(10L).build()).getFirst();

        assertThat(response.getLots()).extracting("lotCode").containsExactly("VISIBLE");
        assertThat(response.getLotAvailableBeforePendingBase()).isEqualByComparingTo("10");
        assertThat(response.getLotAvailableBase()).isEqualByComparingTo("10");
        assertThat(response.getTransferableAvailableBase()).isEqualByComparingTo("9");
    }

    @Test
    void rejectsUnknownSelectedUnitBeforeQueryingAvailability() {
        Item item = Item.builder()
                .id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        ItemDTO itemDTO = ItemDTO.builder()
                .id(10L).code("ITEM-1").unit("EA").exchanges(List.of()).build();
        Warehouse warehouse = Warehouse.builder()
                .id(20L).code("WH-1").siteId(30L).companyId(1L).status(1).build();
        Site site = Site.builder()
                .id(30L).code("SITE-1").isLocation(false).companyId(1L).status(1).build();

        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item));
        when(itemExchangeService.getItemWithExchanges(CONTEXT, 10L)).thenReturn(Optional.of(itemDTO));
        when(warehouseRepo.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(warehouse));
        when(siteRepo.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(site));

        assertThatThrownBy(() -> service.getAvailability(CONTEXT,
                TransferSourceAvailabilityRequest.builder()
                        .itemId(10L).warehouseId(20L).unit("KG").build()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsEmptyNullOrOversizedBatch() {
        assertThatThrownBy(() -> service.getAvailabilities(CONTEXT, List.of()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getAvailabilities(CONTEXT, null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getAvailabilities(
                CONTEXT,
                java.util.Collections.nCopies(
                        TransferSourceAvailabilityService.MAX_BATCH_SIZE + 1,
                        TransferSourceAvailabilityRequest.builder()
                                .itemId(1L).warehouseId(1L).build())))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void supportsProgressiveItemWarehouseAndLocationOnlySearches() {
        Item item = Item.builder().id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        Warehouse warehouse = Warehouse.builder().id(20L).code("WH-1").siteId(40L)
                .companyId(1L).status(1).build();
        Site site = Site.builder().id(40L).code("SITE-1").companyId(1L).status(1).build();
        com.xdp.inv.model.WarehouseLocation location =
                com.xdp.inv.model.WarehouseLocation.builder()
                        .id(30L).code("LOC-1").warehouseId(20L).companyId(1L).status(1).build();
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item));
        when(warehouseRepo.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(warehouse));
        when(siteRepo.findByCompanyIdAndId(1L, 40L)).thenReturn(Optional.of(site));
        when(warehouseLocationRepo.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(location));
        when(itemWarehouseRepo.findTransferSourceCandidates(
                anyLong(), eq(CONTEXT.getRequester()), nullable(Long.class), nullable(Long.class), nullable(Long.class), nullable(Long.class),
                anyInt(), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(List.of());

        assertThat(service.getSourceOptions(CONTEXT,
                TransferSourceOptionsRequest.builder().itemId(10L).build())).isEmpty();
        assertThat(service.getSourceOptions(CONTEXT,
                TransferSourceOptionsRequest.builder().warehouseId(20L).build())).isEmpty();
        assertThat(service.getSourceOptions(CONTEXT,
                TransferSourceOptionsRequest.builder().locationId(30L).build())).isEmpty();

        verify(itemWarehouseRepo, times(3)).findTransferSourceCandidates(
                anyLong(), eq(CONTEXT.getRequester()), nullable(Long.class), nullable(Long.class), nullable(Long.class), nullable(Long.class),
                anyInt(), any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void rejectsOptionsWithoutAnyFilterOrUnitWithoutItem() {
        assertThatThrownBy(() -> service.getSourceOptions(
                CONTEXT, TransferSourceOptionsRequest.builder().build()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getSourceOptions(
                CONTEXT, TransferSourceOptionsRequest.builder()
                        .warehouseId(20L).unit("EA").build()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsMismatchedItemCodeAndId() {
        Item byCode = Item.builder().id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        Item byId = Item.builder().id(11L).code("ITEM-2").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        when(itemRepo.findByCompanyIdAndCode(1L, "ITEM-1")).thenReturn(Optional.of(byCode));
        when(itemRepo.findByCompanyIdAndId(1L, 11L)).thenReturn(Optional.of(byId));

        assertThatThrownBy(() -> service.getAvailability(
                CONTEXT,
                TransferSourceAvailabilityRequest.builder()
                        .itemCode("ITEM-1").itemId(11L).warehouseCode("WH-1").build()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void batchWithItemAndSiteCodesRoutesToOptionsInsteadOfRequiredError() {
        Item item = Item.builder().id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        Site site = Site.builder().id(30L).code("SITE-1").companyId(1L).status(1).build();
        when(itemRepo.findByCompanyIdAndCode(1L, "ITEM-1")).thenReturn(Optional.of(item));
        when(siteRepo.findByCompanyIdAndCode(1L, "SITE-1")).thenReturn(Optional.of(site));
        when(itemWarehouseRepo.findTransferSourceCandidates(
                eq(1L), eq(CONTEXT.getRequester()), eq(10L), eq(30L), nullable(Long.class), nullable(Long.class),
                eq(1), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(List.of());

        var response = service.getAvailabilities(CONTEXT, List.of(
                TransferSourceAvailabilityRequest.builder()
                        .checkId(-1L).itemCode("item-1").siteCode("site-1").build()));

        assertThat(response).isEmpty();
        verify(itemWarehouseRepo).findTransferSourceCandidates(
                eq(1L), eq(CONTEXT.getRequester()), eq(10L), eq(30L), nullable(Long.class), nullable(Long.class),
                eq(1), any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void singularUiEndpointRoutesItemOnlyPayloadToSourceOptions() {
        Item item = Item.builder().id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        when(itemRepo.findByCompanyIdAndCode(1L, "ITEM-1")).thenReturn(Optional.of(item));
        when(itemWarehouseRepo.findTransferSourceCandidates(
                eq(1L), eq(CONTEXT.getRequester()), eq(10L), nullable(Long.class), nullable(Long.class), nullable(Long.class),
                eq(1), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(List.of());

        Object response = service.getAvailabilityForUi(
                CONTEXT,
                TransferSourceAvailabilityRequest.builder()
                        .itemCode(" ITEM-1 ")
                        .build());

        assertThat(response).isInstanceOf(List.class);
        assertThat((List<?>) response).isEmpty();
        verify(itemWarehouseRepo).findTransferSourceCandidates(
                eq(1L), eq(CONTEXT.getRequester()), eq(10L), nullable(Long.class), nullable(Long.class), nullable(Long.class),
                eq(1), any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void bulkDeduplicatesTenThousandRowsAndUsesSetBasedQueries() {
        Item item = Item.builder()
                .id(10L).code("ITEM-1").name("Item 1").unit("EA")
                .stock(true).lotManaged(false).pricingMethod("FIFO")
                .companyId(1L).status(1).build();
        Warehouse warehouse = Warehouse.builder()
                .id(20L).code("WH-1").name("Warehouse 1").siteId(30L)
                .companyId(1L).status(1).build();
        Site site = Site.builder()
                .id(30L).code("SITE-1").name("Site 1").isLocation(false)
                .companyId(1L).status(1).build();
        ItemExchangeDTO exchange = ItemExchangeDTO.builder()
                .itemId(10L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("2")).status(1).build();
        ItemWarehouse inventory = ItemWarehouse.builder()
                .itemId(10L).siteId(30L).warehouseId(20L).unit("EA")
                .onHand(new BigDecimal("100")).available(new BigDecimal("90"))
                .allocated(new BigDecimal("10")).allocatedSo(new BigDecimal("6"))
                .allocatedGi(new BigDecimal("4")).status(1).build();
        LotMaster lot = LotMaster.builder()
                .id(40L).itemId(10L).siteId(30L).warehouseId(20L).unit("EA")
                .available(new BigDecimal("80")).status(1).build();

        when(itemRepo.findAllByCompanyIdAndCodeIn(1L, Set.of("ITEM-1")))
                .thenReturn(List.of(item));
        when(warehouseRepo.findByCompanyIdAndCodeIn(1L, Set.of("WH-1")))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.findAllByCompanyIdAndIdIn(1L, Set.of(30L)))
                .thenReturn(List.of(site));
        when(itemExchangeService.findMapByItemIds(CONTEXT, Set.of(10L)))
                .thenReturn(Map.of(10L, List.of(exchange)));
        when(itemWarehouseRepo.findTransferBalancesBulk(
                1L, Set.of(10L), Set.of(30L), Set.of(20L), 1))
                .thenReturn(List.of(inventory));
        when(lotMasterRepo.findTransferLotsBulk(
                1L, Set.of(10L), Set.of(30L), Set.of(20L), 1))
                .thenReturn(List.of(lot));
        when(lotTransactionRepo.sumPendingQuantities(1L, Set.of(40L), 0L))
                .thenReturn(Collections.singletonList(
                        new Object[]{40L, new BigDecimal("20")}));

        TransferSourceAvailabilityRequest row = TransferSourceAvailabilityRequest.builder()
                .checkId(-1L).itemCode("item-1").warehouseCode("wh-1").unit("box")
                .build();
        var response = service.getBulkAvailabilities(CONTEXT,
                TransferSourceBulkAvailabilityRequest.builder()
                        .rows(Collections.nCopies(10_000, row)).build());

        assertThat(response.getTotalRows()).isEqualTo(10_000);
        assertThat(response.getUniqueSourceCount()).isEqualTo(1);
        assertThat(response.getValidRows()).isEqualTo(10_000);
        assertThat(response.getInvalidRows()).isZero();
        assertThat(response.getRows()).hasSize(10_000);
        assertThat(response.getRows().getFirst().getLotAvailableBase())
                .isEqualByComparingTo("60");
        assertThat(response.getRows().getFirst().getWarehouseAvailableAfterPendingBase())
                .isEqualByComparingTo("70");
        assertThat(response.getRows().getFirst().getTransferableAvailable())
                .isEqualByComparingTo("30");
        assertThat(response.getRows().getFirst().getItemName()).isEqualTo("Item 1");
        assertThat(response.getRows().getFirst().getSiteName()).isEqualTo("Site 1");
        assertThat(response.getRows().getFirst().getWarehouseName()).isEqualTo("Warehouse 1");
        assertThat(response.getRows().getFirst().getLocationName()).isNull();

        verify(itemWarehouseRepo, times(1)).findTransferBalancesBulk(
                anyLong(), any(), any(), any(), anyInt());
        verify(lotMasterRepo, times(1)).findTransferLotsBulk(
                anyLong(), any(), any(), any(), anyInt());
        verify(itemWarehouseRepo, never()).getBalanceForTransfer(
                anyLong(), anyLong(), anyLong(), anyLong(), any(), anyString(), anyInt());
        verify(lotMasterRepo, never()).findAvailableLotsForTransferV2(
                anyLong(), anyLong(), anyString(), anyLong(), anyLong(), any(), anyInt());
    }

    @Test
    void bulkWarehouseBucketDoesNotRollUpLocationBalancesOrLots() {
        Item item = Item.builder().id(10L).code("ITEM-1").unit("EA")
                .stock(true).companyId(1L).status(1).build();
        Warehouse warehouse = Warehouse.builder().id(20L).code("WH-1").siteId(30L)
                .companyId(1L).status(1).build();
        Site site = Site.builder().id(30L).code("SITE-1").isLocation(false)
                .companyId(1L).status(1).build();
        ItemWarehouse warehouseBalance = ItemWarehouse.builder()
                .itemId(10L).siteId(30L).warehouseId(20L).locationId(null).unit("EA")
                .onHand(new BigDecimal("10")).available(new BigDecimal("10")).status(1).build();
        ItemWarehouse locationBalance = ItemWarehouse.builder()
                .itemId(10L).siteId(30L).warehouseId(20L).locationId(50L).unit("EA")
                .onHand(new BigDecimal("100")).available(new BigDecimal("100")).status(1).build();
        LotMaster warehouseLot = LotMaster.builder()
                .id(40L).itemId(10L).siteId(30L).warehouseId(20L).locationId(null).unit("EA")
                .available(new BigDecimal("8")).status(1).build();
        LotMaster locationLot = LotMaster.builder()
                .id(41L).itemId(10L).siteId(30L).warehouseId(20L).locationId(50L).unit("EA")
                .available(new BigDecimal("80")).status(1).build();

        when(itemRepo.findAllByCompanyIdAndCodeIn(1L, Set.of("ITEM-1"))).thenReturn(List.of(item));
        when(warehouseRepo.findByCompanyIdAndCodeIn(1L, Set.of("WH-1")))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.findAllByCompanyIdAndIdIn(1L, Set.of(30L))).thenReturn(List.of(site));
        when(itemExchangeService.findMapByItemIds(CONTEXT, Set.of(10L))).thenReturn(Map.of());
        when(itemWarehouseRepo.findTransferBalancesBulk(
                1L, Set.of(10L), Set.of(30L), Set.of(20L), 1))
                .thenReturn(List.of(warehouseBalance, locationBalance));
        when(lotMasterRepo.findTransferLotsBulk(
                1L, Set.of(10L), Set.of(30L), Set.of(20L), 1))
                .thenReturn(List.of(warehouseLot, locationLot));
        when(lotTransactionRepo.sumPendingQuantities(1L, Set.of(40L), 0L))
                .thenReturn(List.of());

        var response = service.getBulkAvailabilities(CONTEXT,
                TransferSourceBulkAvailabilityRequest.builder().rows(List.of(
                        TransferSourceAvailabilityRequest.builder()
                                .itemCode("ITEM-1").warehouseCode("WH-1").build()
                )).build()).getRows().getFirst();

        assertThat(response.getWarehouseOnHandBase()).isEqualByComparingTo("10");
        assertThat(response.getWarehouseAvailableBase()).isEqualByComparingTo("10");
        assertThat(response.getLotAvailableBase()).isEqualByComparingTo("8");
        assertThat(response.getTransferableAvailableBase()).isEqualByComparingTo("8");
    }

    @Test
    void bulkLocationBucketDoesNotIncludeWarehouseLevelBalancesOrLots() {
        Item item = Item.builder().id(10L).code("ITEM-1").unit("EA")
                .stock(true).companyId(1L).status(1).build();
        Warehouse warehouse = Warehouse.builder().id(20L).code("WH-1").siteId(30L)
                .companyId(1L).status(1).build();
        Site site = Site.builder().id(30L).code("SITE-1").isLocation(true)
                .companyId(1L).status(1).build();
        WarehouseLocation location = WarehouseLocation.builder()
                .id(50L).code("LOC-1").warehouseId(20L).isLeaf(true)
                .companyId(1L).status(1).build();
        ItemWarehouse warehouseBalance = ItemWarehouse.builder()
                .itemId(10L).siteId(30L).warehouseId(20L).locationId(null).unit("EA")
                .onHand(new BigDecimal("100")).available(new BigDecimal("100")).status(1).build();
        ItemWarehouse locationBalance = ItemWarehouse.builder()
                .itemId(10L).siteId(30L).warehouseId(20L).locationId(50L).unit("EA")
                .onHand(new BigDecimal("10")).available(new BigDecimal("10")).status(1).build();
        LotMaster warehouseLot = LotMaster.builder()
                .id(40L).itemId(10L).siteId(30L).warehouseId(20L).locationId(null).unit("EA")
                .available(new BigDecimal("80")).status(1).build();
        LotMaster locationLot = LotMaster.builder()
                .id(41L).itemId(10L).siteId(30L).warehouseId(20L).locationId(50L).unit("EA")
                .available(new BigDecimal("8")).status(1).build();

        when(itemRepo.findAllByCompanyIdAndCodeIn(1L, Set.of("ITEM-1"))).thenReturn(List.of(item));
        when(warehouseLocationRepo.findAllByCompanyIdAndCodeIn(1L, Set.of("LOC-1")))
                .thenReturn(List.of(location));
        when(warehouseRepo.findAllByCompanyIdAndIdIn(1L, Set.of(20L)))
                .thenReturn(List.of(warehouse));
        when(siteRepo.findAllByCompanyIdAndIdIn(1L, Set.of(30L))).thenReturn(List.of(site));
        when(itemExchangeService.findMapByItemIds(CONTEXT, Set.of(10L))).thenReturn(Map.of());
        when(itemWarehouseRepo.findTransferBalancesBulk(
                1L, Set.of(10L), Set.of(30L), Set.of(20L), 1))
                .thenReturn(List.of(warehouseBalance, locationBalance));
        when(lotMasterRepo.findTransferLotsBulk(
                1L, Set.of(10L), Set.of(30L), Set.of(20L), 1))
                .thenReturn(List.of(warehouseLot, locationLot));
        when(lotTransactionRepo.sumPendingQuantities(1L, Set.of(41L), 0L))
                .thenReturn(List.of());

        var response = service.getBulkAvailabilities(CONTEXT,
                TransferSourceBulkAvailabilityRequest.builder().rows(List.of(
                        TransferSourceAvailabilityRequest.builder()
                                .itemCode("ITEM-1").locationCode("LOC-1").build()
                )).build()).getRows().getFirst();

        assertThat(response.getWarehouseOnHandBase()).isEqualByComparingTo("10");
        assertThat(response.getWarehouseAvailableBase()).isEqualByComparingTo("10");
        assertThat(response.getLotAvailableBase()).isEqualByComparingTo("8");
        assertThat(response.getTransferableAvailableBase()).isEqualByComparingTo("8");
    }

    @Test
    void bulkReturnsReferenceErrorsPerRowWithoutFailingValidRows() {
        Item item = Item.builder().id(10L).code("ITEM-1").unit("EA")
                .stock(true).companyId(1L).status(1).build();
        Warehouse warehouse = Warehouse.builder().id(20L).code("WH-1").siteId(30L)
                .companyId(1L).status(1).build();
        Site site = Site.builder().id(30L).code("SITE-1").isLocation(false)
                .companyId(1L).status(1).build();

        when(itemRepo.findAllByCompanyIdAndCodeIn(
                1L, Set.of("ITEM-1", "MISSING"))).thenReturn(List.of(item));
        when(warehouseRepo.findByCompanyIdAndCodeIn(1L, Set.of("WH-1")))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.findAllByCompanyIdAndIdIn(1L, Set.of(30L)))
                .thenReturn(List.of(site));
        when(itemExchangeService.findMapByItemIds(CONTEXT, Set.of(10L)))
                .thenReturn(Map.of());
        when(itemWarehouseRepo.findTransferBalancesBulk(
                anyLong(), any(), any(), any(), anyInt())).thenReturn(List.of());
        when(lotMasterRepo.findTransferLotsBulk(
                anyLong(), any(), any(), any(), anyInt())).thenReturn(List.of());

        var response = service.getBulkAvailabilities(CONTEXT,
                TransferSourceBulkAvailabilityRequest.builder().rows(List.of(
                        TransferSourceAvailabilityRequest.builder()
                                .checkId(-1L).itemCode("ITEM-1").warehouseCode("WH-1").build(),
                        TransferSourceAvailabilityRequest.builder()
                                .checkId(-2L).itemCode("MISSING").warehouseCode("WH-1").build()
                )).build());

        assertThat(response.getValidRows()).isEqualTo(1);
        assertThat(response.getInvalidRows()).isEqualTo(1);
        assertThat(response.getRows().getFirst().getValid()).isTrue();
        assertThat(response.getRows().get(1).getValid()).isFalse();
        assertThat(response.getRows().get(1).getInfoMessages())
                .extracting("field").containsExactly("item");
    }

    @Test
    void bulkSplitsUniqueSourcesIntoBoundedQueryChunks() {
        Item item = Item.builder().id(10L).code("ITEM-1").unit("EA")
                .stock(true).companyId(1L).status(1).build();
        Site site = Site.builder().id(30L).code("SITE-1").isLocation(false)
                .companyId(1L).status(1).build();
        List<Warehouse> warehouses = new java.util.ArrayList<>();
        List<TransferSourceAvailabilityRequest> rows = new java.util.ArrayList<>();
        for (int index = 0; index <= TransferSourceAvailabilityService.BULK_QUERY_CHUNK_SIZE; index++) {
            String code = "WH-" + index;
            warehouses.add(Warehouse.builder().id(1_000L + index).code(code).siteId(30L)
                    .companyId(1L).status(1).build());
            rows.add(TransferSourceAvailabilityRequest.builder()
                    .checkId((long) index).itemCode("ITEM-1").warehouseCode(code).build());
        }

        when(itemRepo.findAllByCompanyIdAndCodeIn(1L, Set.of("ITEM-1")))
                .thenReturn(List.of(item));
        when(warehouseRepo.findByCompanyIdAndCodeIn(eq(1L), any()))
                .thenReturn(warehouses.stream());
        when(siteRepo.findAllByCompanyIdAndIdIn(1L, Set.of(30L)))
                .thenReturn(List.of(site));
        when(itemExchangeService.findMapByItemIds(CONTEXT, Set.of(10L)))
                .thenReturn(Map.of());
        when(itemWarehouseRepo.findTransferBalancesBulk(
                anyLong(), any(), any(), any(), anyInt())).thenReturn(List.of());
        when(lotMasterRepo.findTransferLotsBulk(
                anyLong(), any(), any(), any(), anyInt())).thenReturn(List.of());

        var response = service.getBulkAvailabilities(CONTEXT,
                TransferSourceBulkAvailabilityRequest.builder().rows(rows).build());

        assertThat(response.getUniqueSourceCount())
                .isEqualTo(TransferSourceAvailabilityService.BULK_QUERY_CHUNK_SIZE + 1);
        verify(itemWarehouseRepo, times(2)).findTransferBalancesBulk(
                anyLong(), any(), any(), any(), anyInt());
        verify(lotMasterRepo, times(2)).findTransferLotsBulk(
                anyLong(), any(), any(), any(), anyInt());
    }

    @Test
    void rejectsBulkLargerThanTenThousandRows() {
        assertThatThrownBy(() -> service.getBulkAvailabilities(
                CONTEXT,
                TransferSourceBulkAvailabilityRequest.builder()
                        .rows(Collections.nCopies(
                                TransferSourceAvailabilityService.MAX_BULK_SIZE + 1,
                                TransferSourceAvailabilityRequest.builder().build()))
                        .build()))
                .isInstanceOf(BusinessException.class);
    }
}
