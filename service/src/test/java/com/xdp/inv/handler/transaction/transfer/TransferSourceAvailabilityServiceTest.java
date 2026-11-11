package com.xdp.inv.handler.transaction.transfer;

import static org.mockito.Mockito.verifyNoMoreInteractions;
import java.util.ArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.controller.InvHeaderController;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.inv.dto.request.TransferSourceAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceBulkAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceOptionsRequest;
import com.xdp.inv.dto.response.TransferWarehouseBalanceResponse;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class TransferSourceAvailabilityServiceTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "tester");

    @Mock ItemWarehouseRepo itemWarehouseRepo;
    @Mock LotMasterRepo lotMasterRepo;
    @Mock LotTransactionRepo lotTransactionRepo;
    @Mock MdInventoryCatalog mdCatalog;

    TransferSourceAvailabilityService service;

    @BeforeEach
    void setUp() {
        service = new TransferSourceAvailabilityService(
                itemWarehouseRepo, mdCatalog, lotMasterRepo, lotTransactionRepo);
        lenient().when(mdCatalog.siteRoles(eq(CONTEXT), any())).thenAnswer(call -> {
            Set<Long> ids=call.getArgument(1);
            return ids.stream().collect(Collectors.toMap(Function.identity(), ignored -> "admin"));
        });
        lenient().when(mdCatalog.canReadSite(eq(CONTEXT), any(), any(), nullable(String.class))).thenCallRealMethod();
    }

    @Test
    void returnsLotWarehouseAndTransferableAvailabilityInSelectedAndBaseUnits() {
        ItemDTO item = ItemDTO.builder().exchanges(List.of())
                .id(10L).code("ITEM-1").name("ItemDTO 1").unit("EA")
                .stock(true).lotManaged(true).pricingMethod("MANUAL_SPECIFIC_COST")
                .companyId(1L).status(1).build();
        ItemDTO itemDTO = ItemDTO.builder().exchanges(List.of())
                .id(10L).code("ITEM-1").name("ItemDTO 1").unit("EA")
                .exchanges(List.of(ItemExchangeDTO.builder()
                        .fromUnit("BOX").toUnit("EA").rate(new BigDecimal("2")).build()))
                .build();
        WarehouseDTO warehouse = WarehouseDTO.builder()
                .id(20L).code("WH-1").name("WarehouseDTO 1").siteId(30L)
                .companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder()
                .id(30L).code("SITE-1").name("SiteDTO 1").isLocation(false)
                .companyId(1L).status(1).build();
        LotMaster laterLot = LotMaster.builder()
                .id(102L).code("LOT-2").available(new BigDecimal("4"))
                .receiverDate(Instant.parse("2026-02-01T00:00:00Z")).build();
        LotMaster firstLot = LotMaster.builder()
                .id(101L).code("LOT-1").available(new BigDecimal("8"))
                .receiverDate(Instant.parse("2026-01-01T00:00:00Z")).build();

        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"))).thenReturn(Map.of(item.getCode(), item));
        item.setExchanges(itemDTO.getExchanges());
        when(mdCatalog.warehousesByCodes(CONTEXT, Set.of("WH-1"))).thenReturn(Map.of(warehouse.getCode(), warehouse));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(30L))).thenReturn(Map.of(site.getId(), site));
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
        assertThat(response.getItemName()).isEqualTo("ItemDTO 1");
        assertThat(response.getSiteName()).isEqualTo("SiteDTO 1");
        assertThat(response.getWarehouseName()).isEqualTo("WarehouseDTO 1");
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA").stock(true)
                .pricingMethod("FIFO").companyId(1L).status(1).build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(20L).code("WH-1").siteId(30L)
                .companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(30L).code("SITE-1").isLocation(false)
                .companyId(1L).status(1).build();
        when(mdCatalog.itemsWithExchangesByIds(CONTEXT, Set.of(10L))).thenReturn(Map.of(item.getId(), item));
        when(mdCatalog.warehousesByIds(CONTEXT, Set.of(20L))).thenReturn(Map.of(warehouse.getId(), warehouse));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(30L))).thenReturn(Map.of(site.getId(), site));
        item.setExchanges(List.of());
        LotMaster candidate=LotMaster.builder().itemId(10L).siteId(30L).warehouseId(20L).createBy("tester").build();
        site.setPermission("READ_ONLY");
        when(mdCatalog.siteRoles(CONTEXT,Set.of(30L))).thenReturn(Map.of(30L,"member"));
        when(itemWarehouseRepo.findTransferSourceCandidates(eq(1L), eq("tester"), eq(10L),
                nullable(Long.class), nullable(Long.class), nullable(Long.class), eq(1), any()))
                .thenReturn(List.of(candidate));
        when(lotMasterRepo.findAvailableLotsForTransferV2(1L, 10L, "EA", 30L, 20L, null, 1))
                .thenReturn(List.of(
                        LotMaster.builder().id(101L).code("VISIBLE").createBy("tester").available(BigDecimal.TEN).build(),
                        LotMaster.builder().id(102L).code("HIDDEN").createBy("someone_else").available(BigDecimal.ONE).build()));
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of())
                .id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        ItemDTO itemDTO = ItemDTO.builder().exchanges(List.of())
                .id(10L).code("ITEM-1").unit("EA").exchanges(List.of()).build();
        WarehouseDTO warehouse = WarehouseDTO.builder()
                .id(20L).code("WH-1").siteId(30L).companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder()
                .id(30L).code("SITE-1").isLocation(false).companyId(1L).status(1).build();

        when(mdCatalog.itemsWithExchangesByIds(CONTEXT, Set.of(10L))).thenReturn(Map.of(item.getId(), item));
        item.setExchanges(itemDTO.getExchanges());
        when(mdCatalog.warehousesByIds(CONTEXT, Set.of(20L))).thenReturn(Map.of(warehouse.getId(), warehouse));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(30L))).thenReturn(Map.of(site.getId(), site));

        assertThatThrownBy(() -> service.getAvailability(CONTEXT,
                TransferSourceAvailabilityRequest.builder()
                        .itemId(10L).warehouseId(20L).unit("KG").build()))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void sourceOptionsReturnsEmptyForActiveMdItemWithoutStock(Boolean stock) {
        RequestContext context = RequestContext.of(137L, "tester");
        ItemDTO item = ItemDTO.builder().id(701810059934208L).code("ZIMJI")
                .companyId(137L).status(1).stock(stock).unit("PERCENT")
                .exchanges(List.of()).build();
        when(mdCatalog.itemsWithExchangesByCodes(context, Set.of("ZIMJI")))
                .thenReturn(Map.of("ZIMJI", item));

        assertThat(service.getSourceOptions(context,
                TransferSourceOptionsRequest.builder().itemCode("ZIMJI").build())).isEmpty();
        verifyNoInteractions(itemWarehouseRepo, lotMasterRepo, lotTransactionRepo);
    }

    @Test
    void exactAvailabilityStillRejectsNonStockItem() {
        ItemDTO item = ItemDTO.builder().id(10L).code("SERVICE-1")
                .companyId(1L).status(1).stock(false).unit("EA").exchanges(List.of()).build();
        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("SERVICE-1")))
                .thenReturn(Map.of("SERVICE-1", item));

        assertThatThrownBy(() -> service.getAvailability(CONTEXT,
                TransferSourceAvailabilityRequest.builder().itemCode("SERVICE-1").warehouseId(20L).build()))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(itemWarehouseRepo, lotMasterRepo, lotTransactionRepo);
    }

    @Test
    void sourceOptionsHttpReturns200WithEmptyDataForZimji() throws Exception {
        ItemDTO item = ItemDTO.builder().id(701810059934208L).code("ZIMJI")
                .companyId(137L).status(1).stock(false).unit("PERCENT").exchanges(List.of()).build();
        when(mdCatalog.itemsWithExchangesByCodes(any(RequestContext.class), eq(Set.of("ZIMJI"))))
                .thenReturn(Map.of("ZIMJI", item));
        InvHeaderController controller = new InvHeaderController(null, null, null, null, service);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

        mvc.perform(post("/inv-header/transfer/source-options")
                        .header("cid", "137").header("uid", "tester")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemCode":"ZIMJI","warehouseCode":null,"locationCode":null,
                                 "lotCode":null,"siteCode":null}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());
        verifyNoInteractions(itemWarehouseRepo, lotMasterRepo, lotTransactionRepo);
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(20L).code("WH-1").siteId(40L)
                .companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(40L).code("SITE-1").companyId(1L).status(1).build();
        WarehouseLocationDTO location =
                WarehouseLocationDTO.builder()
                        .id(30L).code("LOC-1").warehouseId(20L).companyId(1L).status(1).build();
        when(mdCatalog.itemsWithExchangesByIds(CONTEXT, Set.of(10L))).thenReturn(Map.of(item.getId(), item));
        when(mdCatalog.warehousesByIds(CONTEXT, Set.of(20L))).thenReturn(Map.of(warehouse.getId(), warehouse));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(40L))).thenReturn(Map.of(site.getId(), site));
        when(mdCatalog.locationsByIds(CONTEXT, Set.of(30L))).thenReturn(Map.of(location.getId(), location));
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
        ItemDTO byCode = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        ItemDTO byId = ItemDTO.builder().exchanges(List.of()).id(11L).code("ITEM-2").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"))).thenReturn(Map.of(byCode.getCode(), byCode));
        when(mdCatalog.itemsWithExchangesByIds(CONTEXT, Set.of(11L))).thenReturn(Map.of(byId.getId(), byId));

        assertThatThrownBy(() -> service.getAvailability(
                CONTEXT,
                TransferSourceAvailabilityRequest.builder()
                        .itemCode("ITEM-1").itemId(11L).warehouseCode("WH-1").build()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void batchWithItemAndSiteCodesRoutesToOptionsInsteadOfRequiredError() {
        ItemDTO item = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(30L).code("SITE-1").companyId(1L).status(1).build();
        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"))).thenReturn(Map.of(item.getCode(), item));
        when(mdCatalog.sitesByCodes(CONTEXT, Set.of("SITE-1"))).thenReturn(Map.of(site.getCode(), site));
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA").stock(true)
                .companyId(1L).status(1).build();
        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"))).thenReturn(Map.of(item.getCode(), item));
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of())
                .id(10L).code("ITEM-1").name("ItemDTO 1").unit("EA")
                .stock(true).lotManaged(false).pricingMethod("FIFO")
                .companyId(1L).status(1).build();
        WarehouseDTO warehouse = WarehouseDTO.builder()
                .id(20L).code("WH-1").name("WarehouseDTO 1").siteId(30L)
                .companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder()
                .id(30L).code("SITE-1").name("SiteDTO 1").isLocation(false)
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

        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"))).thenReturn(List.of(item).stream().collect(Collectors.toMap(ItemDTO::getCode, Function.identity())));
        when(mdCatalog.warehousesByCodes(CONTEXT, Set.of("WH-1"))).thenReturn(Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity())));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(30L))).thenReturn(List.of(site).stream().collect(Collectors.toMap(SiteDTO::getId, Function.identity())));
        item.setExchanges(Map.of(10L, List.of(exchange)).getOrDefault(10L, List.of()));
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
        assertThat(response.getRows().getFirst().getItemName()).isEqualTo("ItemDTO 1");
        assertThat(response.getRows().getFirst().getSiteName()).isEqualTo("SiteDTO 1");
        assertThat(response.getRows().getFirst().getWarehouseName()).isEqualTo("WarehouseDTO 1");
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA")
                .stock(true).companyId(1L).status(1).build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(20L).code("WH-1").siteId(30L)
                .companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(30L).code("SITE-1").isLocation(false)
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

        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"))).thenReturn(List.of(item).stream().collect(Collectors.toMap(ItemDTO::getCode, Function.identity())));
        when(mdCatalog.warehousesByCodes(CONTEXT, Set.of("WH-1"))).thenReturn(Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity())));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(30L))).thenReturn(List.of(site).stream().collect(Collectors.toMap(SiteDTO::getId, Function.identity())));
        item.setExchanges(List.of());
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA")
                .stock(true).companyId(1L).status(1).build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(20L).code("WH-1").siteId(30L)
                .companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(30L).code("SITE-1").isLocation(true)
                .companyId(1L).status(1).build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder()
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

        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"))).thenReturn(List.of(item).stream().collect(Collectors.toMap(ItemDTO::getCode, Function.identity())));
        when(mdCatalog.locationsByCodes(CONTEXT, Set.of("LOC-1"))).thenReturn(List.of(location).stream().collect(Collectors.toMap(WarehouseLocationDTO::getCode, Function.identity())));
        when(mdCatalog.warehousesByIds(CONTEXT, Set.of(20L))).thenReturn(List.of(warehouse).stream().collect(Collectors.toMap(WarehouseDTO::getId, Function.identity())));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(30L))).thenReturn(List.of(site).stream().collect(Collectors.toMap(SiteDTO::getId, Function.identity())));
        item.setExchanges(List.of());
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA")
                .stock(true).companyId(1L).status(1).build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(20L).code("WH-1").siteId(30L)
                .companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(30L).code("SITE-1").isLocation(false)
                .companyId(1L).status(1).build();

        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1", "MISSING"))).thenReturn(List.of(item).stream().collect(Collectors.toMap(ItemDTO::getCode, Function.identity())));
        when(mdCatalog.warehousesByCodes(CONTEXT, Set.of("WH-1"))).thenReturn(Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity())));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(30L))).thenReturn(List.of(site).stream().collect(Collectors.toMap(SiteDTO::getId, Function.identity())));
        item.setExchanges(List.of());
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
        ItemDTO item = ItemDTO.builder().exchanges(List.of()).id(10L).code("ITEM-1").unit("EA")
                .stock(true).companyId(1L).status(1).build();
        SiteDTO site = SiteDTO.builder().id(30L).code("SITE-1").isLocation(false)
                .companyId(1L).status(1).build();
        List<WarehouseDTO> warehouses = new ArrayList<>();
        List<TransferSourceAvailabilityRequest> rows = new ArrayList<>();
        for (int index = 0; index <= TransferSourceAvailabilityService.BULK_QUERY_CHUNK_SIZE; index++) {
            String code = "WH-" + index;
            warehouses.add(WarehouseDTO.builder().id(1_000L + index).code(code).siteId(30L)
                    .companyId(1L).status(1).build());
            rows.add(TransferSourceAvailabilityRequest.builder()
                    .checkId((long) index).itemCode("ITEM-1").warehouseCode(code).build());
        }

        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"))).thenReturn(List.of(item).stream().collect(Collectors.toMap(ItemDTO::getCode, Function.identity())));
        when(mdCatalog.warehousesByCodes(eq(CONTEXT), any())).thenReturn(warehouses.stream().collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity())));
        when(mdCatalog.sitesByIds(CONTEXT, Set.of(30L))).thenReturn(List.of(site).stream().collect(Collectors.toMap(SiteDTO::getId, Function.identity())));
        item.setExchanges(List.of());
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

    @Test
    void progressiveBatchResolvesMdReferencesOnceBeforeExpandingSources() {
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM-1").unit("EA").stock(true)
                .status(1).exchanges(List.of()).build();
        SiteDTO site = SiteDTO.builder().id(30L).code("SITE-1").status(1).build();
        when(mdCatalog.itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1")))
                .thenReturn(Map.of("ITEM-1", item));
        when(mdCatalog.sitesByCodes(CONTEXT, Set.of("SITE-1"))).thenReturn(Map.of("SITE-1", site));
        List<TransferSourceAvailabilityRequest> requests = List.of(
                TransferSourceAvailabilityRequest.builder().checkId(1L).itemCode("ITEM-1").siteCode("SITE-1").build(),
                TransferSourceAvailabilityRequest.builder().checkId(2L).itemCode("ITEM-1").siteCode("SITE-1").build());

        assertThat(service.getAvailabilities(CONTEXT, requests)).isEmpty();

        verify(mdCatalog).itemsWithExchangesByCodes(CONTEXT, Set.of("ITEM-1"));
        verify(mdCatalog).sitesByCodes(CONTEXT, Set.of("SITE-1"));
        verify(mdCatalog).siteRoles(CONTEXT,Set.of(30L));
        verifyNoMoreInteractions(mdCatalog);
    }
}
