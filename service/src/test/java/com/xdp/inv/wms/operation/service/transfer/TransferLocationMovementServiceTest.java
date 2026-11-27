package com.xdp.inv.wms.operation.service.transfer;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.wms.operation.service.transfer.TransferLocationMovementService;

import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemLocationHistory;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.ItemLocationHistoryRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTransferExecution;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferLocationMovementServiceTest {

    @Mock
    private ItemLocationRepo itemLocationRepo;

    @Mock
    private ItemLocationHistoryRepo historyRepo;

    @Mock
    private MdInventoryCatalog mdCatalog;

    @Mock
    private LotTransactionRepo lotTransactionRepo;

    private TransferLocationMovementService service;

    private RequestContext context;

    private ItemLocation sourceStock;

    private Map<Long, ItemLocation> stockStore;

    @BeforeEach
    void setUp() {
        service = new TransferLocationMovementService(
                itemLocationRepo,
                historyRepo,
                mdCatalog,
                lotTransactionRepo
        );
        context = RequestContext.of(1L, "tester");
        sourceStock = stock(
                100L,
                10L,
                1000L,
                new BigDecimal("10"),
                new BigDecimal("2")
        );
        stockStore = new LinkedHashMap<>();
        stockStore.put(sourceStock.getId(), sourceStock);

        when(mdCatalog.locationsByIds(any(), any()))
                .thenAnswer(ignored -> Stream.of(
                        location(10L, 100L),
                        location(20L, 200L)
                ).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        when(itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                ))
                .thenAnswer(ignored -> stockStore.values().stream());
        lenient().doAnswer(invocation -> {
            Iterable<ItemLocation> saved = invocation.getArgument(0);
            saved.forEach(stock -> stockStore.put(stock.getId(), stock));
            return List.copyOf(stockStore.values());
        }).when(itemLocationRepo).saveAll(any());
        lenient().when(historyRepo.saveAll(any())).thenAnswer(invocation ->
                invocation.getArgument(0));
        lenient().when(lotTransactionRepo.findAllByCompanyIdAndIdIn(
                        1L, Set.of(801L, 802L)))
                .thenReturn(List.of(
                        LotTransaction.builder()
                                .id(801L)
                                .companyId(1L)
                                .invHeaderId(800L)
                                .invTransactionId(811L)
                                .build(),
                        LotTransaction.builder()
                                .id(802L)
                                .companyId(1L)
                                .invHeaderId(800L)
                                .invTransactionId(812L)
                                .build()
                ));
    }

    @Test
    @SuppressWarnings("unchecked")
    void moveThenPutBackRestoresBothLocationsAndWritesReversalHistory() {
        WmsTransferExecution execution = execution(new BigDecimal("4"));
        WmsTask task = WmsTask.builder()
                .id(700L)
                .companyId(1L)
                .code("TSK-TRN-001")
                .build();

        service.move(context, task, List.of(execution));

        ItemLocation targetStock = stockStore.values().stream()
                .filter(stock -> stock.getLocationId().equals(20L))
                .findFirst()
                .orElseThrow();
        assertEquals(new BigDecimal("6"), sourceStock.getOnHand());
        assertEquals(new BigDecimal("4"), sourceStock.getAvailable());
        assertEquals(new BigDecimal("4"), targetStock.getOnHand());

        service.putBack(context, task, List.of(execution));

        assertEquals(new BigDecimal("10"), sourceStock.getOnHand());
        assertEquals(new BigDecimal("8"), sourceStock.getAvailable());
        assertEquals(BigDecimal.ZERO, targetStock.getOnHand());

        ArgumentCaptor<Collection<ItemLocationHistory>> histories =
                ArgumentCaptor.forClass(Collection.class);
        verify(historyRepo, org.mockito.Mockito.times(2))
                .saveAll(histories.capture());
        List<Collection<ItemLocationHistory>> batches =
                histories.getAllValues();
        assertTrue(batches.get(0).stream()
                .noneMatch(history -> Boolean.TRUE.equals(
                        history.getCancelled()
                )));
        assertTrue(batches.get(0).stream().allMatch(ItemLocationHistory::isNew));
        assertTrue(batches.get(1).stream()
                .allMatch(history -> Boolean.TRUE.equals(
                        history.getCancelled()
                )));
        assertTrue(batches.get(1).stream().allMatch(ItemLocationHistory::isNew));
        assertTrue(batches.stream()
                .flatMap(Collection::stream)
                .allMatch(history -> Long.valueOf(800L).equals(history.getInvHeaderId())));
        assertEquals(
                Set.of(811L, 812L),
                batches.stream()
                        .flatMap(Collection::stream)
                        .map(ItemLocationHistory::getInvTransactionId)
                        .collect(java.util.stream.Collectors.toSet())
        );
        assertEquals(
                Set.of(801L, 802L),
                batches.stream()
                        .flatMap(Collection::stream)
                        .map(ItemLocationHistory::getLotTransactionId)
                        .collect(java.util.stream.Collectors.toSet())
        );
    }

    @Test
    void moveRejectsQuantityThatWouldConsumeAllocatedPositionStock() {
        WmsTransferExecution execution = execution(new BigDecimal("9"));
        WmsTask task = WmsTask.builder()
                .id(700L)
                .companyId(1L)
                .code("TSK-TRN-001")
                .build();

        assertThrows(
                BusinessException.class,
                () -> service.move(context, task, List.of(execution))
        );
    }

    private WmsTransferExecution execution(BigDecimal quantity) {
        return WmsTransferExecution.builder()
                .id(900L)
                .companyId(1L)
                .taskId(700L)
                .taskLineId(701L)
                .invHeaderId(800L)
                .sourceLotTransactionId(801L)
                .targetLotTransactionId(802L)
                .sourceSiteId(1L)
                .sourceWarehouseId(100L)
                .sourceLocationId(10L)
                .sourceLotId(1000L)
                .targetSiteId(2L)
                .targetWarehouseId(200L)
                .targetLocationId(20L)
                .targetLotId(2000L)
                .itemId(300L)
                .quantity(quantity)
                .build();
    }

    private ItemLocation stock(
            Long id,
            Long locationId,
            Long lotId,
            BigDecimal onHand,
            BigDecimal allocated
    ) {
        return ItemLocation.builder()
                .id(id)
                .companyId(1L)
                .siteId(1L)
                .warehouseId(100L)
                .locationId(locationId)
                .itemId(300L)
                .lotId(lotId)
                .locationType("STORAGE")
                .unit("EA")
                .onHand(onHand)
                .allocated(allocated)
                .available(onHand.subtract(allocated))
                .build();
    }

    private WarehouseLocationDTO location(Long id, Long warehouseId) {
        return WarehouseLocationDTO.builder()
                .id(id)
                .companyId(1L)
                .warehouseId(warehouseId)
                .code("LOC-" + id)
                .type("STORAGE")
                .isLeaf(true)
                .build();
    }
}
