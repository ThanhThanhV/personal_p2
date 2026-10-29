package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemLocationHistory;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationHistoryRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemLocationCalculationProcessorPickingTest {

    @Mock
    private ItemLocationRepo itemLocationRepo;

    @Mock
    private ItemLocationHistoryRepo historyRepo;

    @Mock
    private WarehouseLocationRepo locationRepo;

    @Mock
    private WarehouseRepo warehouseRepo;

    @Mock
    private SiteRepo siteRepo;

    @Mock
    private InvTransactionRepo invTransactionRepo;

    @Mock
    private LotTransactionRepo lotTransactionRepo;

    private ItemLocationCalculationProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new ItemLocationCalculationProcessor(
                itemLocationRepo,
                historyRepo,
                locationRepo,
                warehouseRepo,
                siteRepo,
                invTransactionRepo,
                lotTransactionRepo
        );
    }

    @Test
    void stagingMovementKeepsWarehouseLocationTotalUnchanged() {
        RequestContext context = RequestContext.of(1L, "picker");
        Warehouse warehouse = Warehouse.builder()
                .id(3L)
                .companyId(1L)
                .siteId(2L)
                .build();
        Site site = Site.builder()
                .id(2L)
                .companyId(1L)
                .isLocation(true)
                .build();
        WarehouseLocation sourceLocation = WarehouseLocation.builder()
                .id(4L)
                .companyId(1L)
                .warehouseId(3L)
                .isLeaf(true)
                .build();
        WarehouseLocation stagingLocation = WarehouseLocation.builder()
                .id(5L)
                .companyId(1L)
                .warehouseId(3L)
                .isLeaf(true)
                .build();
        ItemLocation sourceStock = stock(10L, 4L, "10", "2");
        ItemLocation stagingStock = stock(11L, 5L, "1", "0");

        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PICK-GI-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .build();
        WmsTaskLine movement = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .siteId(2L)
                .warehouseId(3L)
                .itemId(6L)
                .lotId(7L)
                .fromLocationId(4L)
                .toLocationId(5L)
                .unit("EA")
                .executedQuantity(new BigDecimal("4"))
                .refType(ApplicationConstants.WmsRefType.GI.getCode())
                .refHeaderCode("GI-001")
                .refId(101L)
                .build();

        when(warehouseRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(3L)))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(2L)))
                .thenReturn(Stream.of(site));
        when(locationRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(4L, 5L)))
                .thenReturn(Stream.of(sourceLocation, stagingLocation));
        when(itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                        1L,
                        Set.of(2L),
                        Set.of(3L),
                        Set.of(4L, 5L),
                        Set.of(6L)
                ))
                .thenReturn(Stream.of(sourceStock, stagingStock));
        when(invTransactionRepo.findAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(List.of(InvTransaction.builder()
                        .id(101L)
                        .companyId(1L)
                        .invHeaderId(100L)
                        .build()));
        when(lotTransactionRepo.findAllByCompanyIdAndInvTransactionIdIn(1L, Set.of(101L)))
                .thenReturn(List.of(LotTransaction.builder()
                        .id(102L)
                        .companyId(1L)
                        .invHeaderId(100L)
                        .invTransactionId(101L)
                        .lotId(7L)
                        .locationId(4L)
                        .build()));

        processor.processTaskLocationStock(context, task, List.of(movement));

        assertEquals(new BigDecimal("6"), sourceStock.getOnHand());
        assertEquals(new BigDecimal("4"), sourceStock.getAvailable());
        assertEquals(new BigDecimal("5"), stagingStock.getOnHand());
        assertEquals(new BigDecimal("5"), stagingStock.getAvailable());
        assertEquals(
                new BigDecimal("11"),
                sourceStock.getOnHand().add(stagingStock.getOnHand())
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ItemLocationHistory>> historyCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(historyRepo).saveAll(historyCaptor.capture());
        assertEquals(2, historyCaptor.getValue().size());
        assertEquals(
                Set.of(100L),
                historyCaptor.getValue().stream()
                        .map(ItemLocationHistory::getInvHeaderId)
                        .collect(Collectors.toSet())
        );
        assertEquals(
                Set.of(101L),
                historyCaptor.getValue().stream()
                        .map(ItemLocationHistory::getInvTransactionId)
                        .collect(Collectors.toSet())
        );
        assertEquals(
                Set.of(102L),
                historyCaptor.getValue().stream()
                        .map(ItemLocationHistory::getLotTransactionId)
                        .collect(Collectors.toSet())
        );
        assertEquals(
                Set.of(
                        ApplicationConstants.Command.DECREASE.name(),
                        ApplicationConstants.Command.INCREASE.name()
                ),
                historyCaptor.getValue().stream()
                        .map(ItemLocationHistory::getCommand)
                        .collect(Collectors.toSet())
        );
        verify(itemLocationRepo).saveAll(anyList());
    }

    @Test
    void warehouseLevelReceiptDoesNotCreatePhysicalLocationStock() {
        RequestContext context = RequestContext.of(1L, "receiver");
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(20L)
                .code("GR-001")
                .build();
        InvTransactionDTO warehouseLevelLine = InvTransactionDTO.builder()
                .id(101L)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(null)
                .itemId(6L)
                .lotId(7L)
                .quantity(new BigDecimal("100"))
                .unit("EA")
                .build();

        processor.processLocationStock(
                context,
                header,
                List.of(warehouseLevelLine),
                ApplicationConstants.Command.INCREASE.name()
        );

        verify(itemLocationRepo, never()).saveAll(anyList());
        verify(historyRepo, never()).saveAll(anyList());
    }

    @Test
    void inPlacePutAwayCreatesAndAccumulatesMissingPhysicalStock() {
        RequestContext context = RequestContext.of(1L, "put-away-user");
        Warehouse warehouse = Warehouse.builder()
                .id(3L)
                .companyId(1L)
                .siteId(2L)
                .build();
        Site site = Site.builder()
                .id(2L)
                .companyId(1L)
                .isLocation(true)
                .build();
        WarehouseLocation location = WarehouseLocation.builder()
                .id(4L)
                .companyId(1L)
                .warehouseId(3L)
                .isLeaf(true)
                .build();
        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PUT-GR-001")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();
        WmsTaskLine firstAllocation = inPlacePutAwayLine(30L, "20", 101L);
        WmsTaskLine secondAllocation = inPlacePutAwayLine(31L, "30", 102L);

        when(warehouseRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(3L)))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(2L)))
                .thenReturn(Stream.of(site));
        when(locationRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(4L)))
                .thenReturn(Stream.of(location));
        when(itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                        1L,
                        Set.of(2L),
                        Set.of(3L),
                        Set.of(4L),
                        Set.of(6L)
                ))
                .thenReturn(Stream.empty());

        processor.processTaskLocationStock(
                context,
                task,
                List.of(firstAllocation, secondAllocation)
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ItemLocation>> stockCaptor = ArgumentCaptor.forClass(List.class);
        verify(itemLocationRepo).saveAll(stockCaptor.capture());

        assertEquals(1, stockCaptor.getValue().size());
        assertEquals(new BigDecimal("50"), stockCaptor.getValue().get(0).getOnHand());
        assertEquals(new BigDecimal("50"), stockCaptor.getValue().get(0).getAvailable());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ItemLocationHistory>> historyCaptor = ArgumentCaptor.forClass(List.class);
        verify(historyRepo).saveAll(historyCaptor.capture());

        assertEquals(2, historyCaptor.getValue().size());
        assertEquals(new BigDecimal("20"), historyCaptor.getValue().get(0).getOnHand());
        assertEquals(new BigDecimal("50"), historyCaptor.getValue().get(1).getOnHand());
        assertEquals(
                Set.of(ApplicationConstants.Command.INCREASE.name()),
                historyCaptor.getValue().stream()
                        .map(ItemLocationHistory::getCommand)
                        .collect(Collectors.toSet())
        );
    }

    @Test
    void inPlacePutAwayAddsReceiptQuantityToExistingPhysicalStock() {
        RequestContext context = RequestContext.of(1L, "put-away-user");
        Warehouse warehouse = Warehouse.builder()
                .id(3L)
                .companyId(1L)
                .siteId(2L)
                .build();
        Site site = Site.builder()
                .id(2L)
                .companyId(1L)
                .isLocation(true)
                .build();
        WarehouseLocation location = WarehouseLocation.builder()
                .id(4L)
                .companyId(1L)
                .warehouseId(3L)
                .isLeaf(true)
                .build();
        ItemLocation existingStock = stock(10L, 4L, "100", "0");
        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PUT-GR-001")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();

        when(warehouseRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(3L)))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(2L)))
                .thenReturn(Stream.of(site));
        when(locationRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(4L)))
                .thenReturn(Stream.of(location));
        when(itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                        1L,
                        Set.of(2L),
                        Set.of(3L),
                        Set.of(4L),
                        Set.of(6L)
                ))
                .thenReturn(Stream.of(existingStock));

        processor.processTaskLocationStock(
                context,
                task,
                List.of(inPlacePutAwayLine(30L, "20", 101L))
        );

        assertEquals(new BigDecimal("120"), existingStock.getOnHand());
        assertEquals(new BigDecimal("120"), existingStock.getAvailable());
        verify(itemLocationRepo).saveAll(List.of(existingStock));
        verify(historyRepo).saveAll(anyList());
    }

    @Test
    void putAwayWithAndWithoutSourceAddsStockToTargetLocation() {
        RequestContext context = RequestContext.of(1L, "put-away-user");
        Warehouse warehouse = Warehouse.builder()
                .id(3L).companyId(1L).siteId(2L).build();
        Site site = Site.builder()
                .id(2L).companyId(1L).isLocation(true).build();
        WarehouseLocation target = WarehouseLocation.builder()
                .id(4L).companyId(1L).warehouseId(3L).isLeaf(true).build();
        ItemLocation existingStock = stock(10L, 4L, "100", "0");
        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PUT-GR-001")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();
        WmsTaskLine line = inPlacePutAwayLine(30L, "20", 101L);
        line.setFromLocationId(null);
        WmsTaskLine lineWithDifferentSource = inPlacePutAwayLine(31L, "30", 102L);
        lineWithDifferentSource.setFromLocationId(5L);

        when(warehouseRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(3L)))
                .thenReturn(Stream.of(warehouse));
        when(siteRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(2L)))
                .thenReturn(Stream.of(site));
        when(locationRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(4L, 5L)))
                .thenReturn(Stream.of(target));
        when(itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                        1L, Set.of(2L), Set.of(3L), Set.of(4L, 5L), Set.of(6L)))
                .thenReturn(Stream.of(existingStock));

        processor.processTaskLocationStock(
                context,
                task,
                List.of(line, lineWithDifferentSource)
        );

        assertEquals(new BigDecimal("150"), existingStock.getOnHand());
        assertEquals(new BigDecimal("150"), existingStock.getAvailable());
        verify(itemLocationRepo).saveAll(List.of(existingStock));
        verify(historyRepo).saveAll(anyList());
    }

    private ItemLocation stock(
            Long id,
            Long locationId,
            String onHand,
            String allocated
    ) {
        BigDecimal onHandQuantity = new BigDecimal(onHand);
        BigDecimal allocatedQuantity = new BigDecimal(allocated);

        return ItemLocation.builder()
                .id(id)
                .companyId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(locationId)
                .itemId(6L)
                .lotId(7L)
                .unit("EA")
                .onHand(onHandQuantity)
                .allocated(allocatedQuantity)
                .available(onHandQuantity.subtract(allocatedQuantity))
                .build();
    }

    @Test
    void officialPickingAddsStagingStockAndHistoryWithoutDebitingMissingPhysicalSource() {
        RequestContext context = RequestContext.of(1L, "picker");
        WmsTask task = WmsTask.builder().id(20L).taskType("PICKING").build();
        WmsTaskLine movement = WmsTaskLine.builder().id(30L).siteId(2L).warehouseId(3L).itemId(6L).lotId(7L)
                .stockSource(PickingStockSource.OFFICIAL_STOCK)
                .toLocationId(5L).executedQuantity(new BigDecimal("4")).unit("EA").refType("REQ-GI").refId(101L).build();
        when(warehouseRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(3L)))
                .thenReturn(Stream.of(Warehouse.builder().id(3L).siteId(2L).build()));
        when(siteRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(2L)))
                .thenReturn(Stream.of(Site.builder().id(2L).isLocation(true).build()));
        when(locationRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(5L)))
                .thenReturn(Stream.of(WarehouseLocation.builder().id(5L).warehouseId(3L).isLeaf(true).build()));

        processor.processTaskLocationStock(context, task, List.of(movement));

        @SuppressWarnings("unchecked") ArgumentCaptor<List<ItemLocation>> stocks = ArgumentCaptor.forClass(List.class);
        verify(itemLocationRepo).saveAll(stocks.capture());
        assertEquals(1, stocks.getValue().size());
        assertEquals(5L, stocks.getValue().getFirst().getLocationId());
        assertEquals(new BigDecimal("4"), stocks.getValue().getFirst().getOnHand());
        @SuppressWarnings("unchecked") ArgumentCaptor<List<ItemLocationHistory>> histories = ArgumentCaptor.forClass(List.class);
        verify(historyRepo).saveAll(histories.capture());
        assertEquals(1, histories.getValue().size());
        assertEquals("INCREASE", histories.getValue().getFirst().getCommand());
        assertEquals("PICKING", histories.getValue().getFirst().getTransType());
    }

    private WmsTaskLine inPlacePutAwayLine(
            Long id,
            String executedQuantity,
            Long refId
    ) {
        return WmsTaskLine.builder()
                .id(id)
                .companyId(1L)
                .taskId(20L)
                .siteId(2L)
                .warehouseId(3L)
                .itemId(6L)
                .lotId(7L)
                .fromLocationId(4L)
                .toLocationId(4L)
                .unit("EA")
                .executedQuantity(new BigDecimal(executedQuantity))
                .refType("GR")
                .refHeaderCode("GR-001")
                .refId(refId)
                .build();
    }
}
