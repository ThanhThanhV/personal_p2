package com.xdp.inv.service;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.projection.PickingLocationStock;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemWarehouseAllocationServicePickingTest {

    @Test
    void officialPickingCanBeReferencedByGiWithoutPhysicalLocation() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvTransactionDTO transaction = InvTransactionDTO.builder().refId(11L).pickingExecutionId(30L).quantity(BigDecimal.ONE).build();
        WmsPickingExecution execution = WmsPickingExecution.builder().id(30L).requestLineId(11L).inventoryStockId(12L)
                .siteId(20L).warehouseId(30L).itemId(10L).lotId(50L)
                .stockSource(PickingStockSource.OFFICIAL_STOCK)
                .locationMode("CONFIRM_ONLY").status(ApplicationConstants.STATUS_ACTIVE).build();
        when(pickingExecutionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(30L))).thenReturn(Stream.of(execution));
        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(WmsRequestLine.builder().id(11L).build()));
        when(lotService.getLotMasterDTOByIds(context, Set.of(50L))).thenReturn(Map.of(50L,
                LotMasterDTO.builder().id(50L).siteId(20L).warehouseId(30L).itemId(10L).available(BigDecimal.TEN).build()));

        service.normalizeRequestGiStorage(context, List.of(transaction));

        assertEquals(50L, transaction.getLotId());
        assertEquals(null, transaction.getLocationId());
        Mockito.verifyNoInteractions(itemLocationRepo);
    }

    @Mock
    ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    @Mock
    ItemWarehouseRepo itemWarehouseRepo;
    @Mock
    ItemLocationRepo itemLocationRepo;
    @Mock
    LotTransactionRepo lotTransactionRepo;
    @Mock
    InvTransactionRepo invTransactionRepo;
    @Mock
    MdInventoryCatalog mdCatalog;
    @Mock
    ItemSiteService itemSiteService;
    @Mock
    ItemWarehouseService itemWarehouseService;
    @Mock
    LotService lotService;
    @Mock
    MdItemExchangeService mdItemExchangeService;
    @Mock
    ConfigService configService;
    @Mock
    WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock
    WmsRequestLineRepo requestLineRepo;
    @Mock
    WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    WmsPickingExecutionRepo pickingExecutionRepo;
    @Mock
    WmsPickingExecutionCodeRepo pickingExecutionCodeRepo;
    @Mock
    WmsPickingIssueLinkRepo pickingIssueLinkRepo;
    @Mock
    WmsTaskRepo taskRepo;
    @Mock
    LotExpiryValidationService expiryValidation;

    @InjectMocks
    ItemWarehouseAllocationService service;

    @Test
    void clearsPhysicalLocationWhenReferencedInventoryIsWarehouseLevel() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .refId(11L)
                .locationId(99L)
                .locationCode("PHYSICAL-A")
                .locationName("Kệ vật lý A")
                .build();
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(11L)
                .locationId(null)
                .build();

        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(requestLine));

        service.normalizeRequestGiStorage(context, List.of(transaction));

        assertEquals(null, transaction.getLocationId());
        assertEquals(null, transaction.getLocationCode());
        assertEquals(null, transaction.getLocationName());
    }

    @Test
    void assignsOfficialLocationInsteadOfPhysicalPickingLocation() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .refId(11L)
                .locationId(99L)
                .locationCode("PHYSICAL-A")
                .build();
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(11L)
                .locationId(40L)
                .build();

        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(requestLine));

        service.normalizeRequestGiStorage(context, List.of(transaction));

        assertEquals(40L, transaction.getLocationId());
        assertEquals(null, transaction.getLocationCode());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void normalizesPickingReferenceAndChecksPhysicalLotStock(boolean splitPhysicalRows) {
        RequestContext context = RequestContext.of(1L, "tester");
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .refId(11L)
                .pickingExecutionId(30L)
                .locationId(99L)
                .lotId(51L)
                .quantity(new BigDecimal("4"))
                .build();
        WmsPickingExecution execution = WmsPickingExecution.builder()
                .id(30L)
                .requestLineId(11L)
                .inventoryLocationId(40L)
                .sourceLocationId(99L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .lotId(50L)
                .locationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(11L)
                .locationId(40L)
                .build();
        ItemLocation physicalStock = ItemLocation.builder()
                .siteId(20L)
                .warehouseId(30L)
                .locationId(99L)
                .itemId(10L)
                .lotId(50L)
                .onHand(new BigDecimal("10"))
                .build();

        when(pickingExecutionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(execution));
        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(requestLine));
        when(itemLocationRepo.findPickingStocks(
                1L, Set.of(20L), Set.of(30L), Set.of(99L), Set.of(10L), Set.of(50L)))
                .thenReturn(splitPhysicalRows
                        ? List.of(
                                new PickingLocationStock(20L, 30L, 99L, 10L, 50L, new BigDecimal("2")),
                                new PickingLocationStock(20L, 30L, 99L, 10L, 50L, new BigDecimal("2")))
                        : List.of(new PickingLocationStock(20L, 30L, 99L, 10L, 50L, physicalStock.getOnHand())));

        service.normalizeRequestGiStorage(context, List.of(transaction));

        assertEquals(11L, transaction.getRefId());
        assertEquals(30L, transaction.getPickingExecutionId());
        assertEquals(40L, transaction.getLocationId());
        assertEquals(50L, transaction.getLotId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsMixedPickingSourcesWhenCombinedQuantityExceedsLotStock(boolean officialFirst) {
        RequestContext context = RequestContext.of(1L, "tester");
        List<InvTransactionDTO> transactions = mixedPickingTransactions(
                context, BigDecimal.ONE, officialFirst
        );

        assertThrows(BusinessException.class,
                () -> service.normalizeRequestGiStorage(context, transactions));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void allowsMixedPickingSourcesWhenCombinedQuantityEqualsLotStock(boolean officialFirst) {
        RequestContext context = RequestContext.of(1L, "tester");
        List<InvTransactionDTO> transactions = mixedPickingTransactions(
                context, new BigDecimal("2"), officialFirst
        );

        service.normalizeRequestGiStorage(context, transactions);

        transactions.forEach(transaction -> assertEquals(50L, transaction.getLotId()));
        verify(lotService).getLotMasterDTOByIds(context, Set.of(50L));
    }

    private List<InvTransactionDTO> mixedPickingTransactions(
            RequestContext context,
            BigDecimal lotAvailable,
            boolean officialFirst
    ) {
        InvTransactionDTO physicalTransaction = InvTransactionDTO.builder()
                .refId(11L)
                .pickingExecutionId(30L)
                .quantity(BigDecimal.ONE)
                .build();
        InvTransactionDTO officialTransaction = InvTransactionDTO.builder()
                .refId(11L)
                .pickingExecutionId(31L)
                .quantity(BigDecimal.ONE)
                .build();
        WmsPickingExecution physicalExecution = WmsPickingExecution.builder()
                .id(30L)
                .requestLineId(11L)
                .inventoryStockId(12L)
                .sourceLocationId(99L)
                .siteId(20L)
                .warehouseId(30L)
                .itemId(10L)
                .lotId(50L)
                .stockSource(PickingStockSource.ITEM_LOCATION)
                .locationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        WmsPickingExecution officialExecution = WmsPickingExecution.builder()
                .id(31L)
                .requestLineId(11L)
                .inventoryStockId(12L)
                .siteId(20L)
                .warehouseId(30L)
                .itemId(10L)
                .lotId(50L)
                .stockSource(PickingStockSource.OFFICIAL_STOCK)
                .locationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        ItemLocation physicalStock = ItemLocation.builder()
                .siteId(20L)
                .warehouseId(30L)
                .locationId(99L)
                .itemId(10L)
                .lotId(50L)
                .onHand(BigDecimal.ONE)
                .build();
        LotMasterDTO lot = LotMasterDTO.builder()
                .id(50L)
                .siteId(20L)
                .warehouseId(30L)
                .itemId(10L)
                .available(lotAvailable)
                .build();

        when(pickingExecutionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(30L, 31L)))
                .thenReturn(Stream.of(physicalExecution, officialExecution));
        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(WmsRequestLine.builder().id(11L).build()));
        when(itemLocationRepo.findPickingStocks(
                1L, Set.of(20L), Set.of(30L), Set.of(99L), Set.of(10L), Set.of(50L)))
                .thenReturn(List.of(new PickingLocationStock(20L, 30L, 99L, 10L, 50L,
                        physicalStock.getOnHand())));
        when(lotService.getLotMasterDTOByIds(context, Set.of(50L)))
                .thenReturn(Map.of(50L, lot));

        return officialFirst
                ? List.of(officialTransaction, physicalTransaction)
                : List.of(physicalTransaction, officialTransaction);
    }

    @ParameterizedTest
    @CsvSource({
            "false, 1, 0, false",
            "true, 1, 0, false",
            "false, 11, 0, false",
            "false, 4, 8, false",
            "false, 6, 0, true",
            "false, 5, 0, true"
    })
    void validatesAndNormalizesWmsRequestGiWhenSavingDraft(
            boolean editWithoutExecutionId,
            int quantity,
            int previouslyClaimed,
            boolean duplicateExecution
    ) {
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeader header = InvHeader.builder()
                .id(100L)
                .requestSourceType(ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode())
                .build();
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .refId(11L)
                .refHeaderCode("TSK-PICKING-001")
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(999L)
                .unit("EA")
                .quantity(BigDecimal.valueOf(quantity))
                .build();
        List<InvTransactionDTO> transactions = duplicateExecution
                ? List.of(transaction, InvTransactionDTO.builder()
                        .refId(11L).refHeaderCode("TSK-PICKING-001").itemId(10L)
                        .unit("EA").quantity(BigDecimal.valueOf(quantity)).build())
                : List.of(transaction);
        if (editWithoutExecutionId) {
            transaction.setId(101L);
            when(invTransactionRepo.findAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                    .thenReturn(List.of(InvTransaction.builder().id(101L).refId(11L)
                            .pickingExecutionId(30L).build()));
        }
        WmsRequestLine line = WmsRequestLine.builder()
                .id(11L).headerId(12L).itemId(10L).siteId(20L)
                .warehouseId(30L).locationId(40L).lotId(50L).unit("EA").build();
        WmsRequestHeader request = WmsRequestHeader.builder()
                .id(12L).code("REQ-GI-001")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
        WmsTask pickingTask = WmsTask.builder()
                .id(20L)
                .code("TSK-PICKING-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .build();
        WmsPickingExecution execution = WmsPickingExecution.builder()
                .id(30L).taskId(20L).requestLineId(11L)
                .itemId(10L).siteId(20L).warehouseId(30L)
                .inventoryLocationId(40L).sourceLocationId(99L).lotId(50L)
                .quantity(BigDecimal.TEN)
                .unit("EA").state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .status(ApplicationConstants.STATUS_ACTIVE).build();
        ItemLocation physicalStock = ItemLocation.builder()
                .siteId(20L).warehouseId(30L).locationId(99L)
                .itemId(10L).lotId(50L).onHand(BigDecimal.TEN).build();

        if (!editWithoutExecutionId) {
            when(taskRepo.findAllByCompanyIdAndCodeIn(1L, Set.of("TSK-PICKING-001")))
                    .thenReturn(List.of(pickingTask));
            when(pickingExecutionRepo.streamAllByCompanyIdAndTaskIdInAndStateIn(
                    eq(1L), eq(Set.of(20L)), anySet()))
                    .thenReturn(Stream.of(execution));
        }
        when(pickingExecutionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(execution));
        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(line));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(12L)))
                .thenReturn(Stream.of(request));
        when(pickingIssueLinkRepo.streamAllByCompanyIdAndPickingExecutionIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(
                        issueLink(30L, 200L, Integer.toString(previouslyClaimed), ApplicationConstants.STATUS_ACTIVE),
                        issueLink(30L, 300L, "100", ApplicationConstants.STATUS_INACTIVE),
                        issueLink(30L, 100L, "1", ApplicationConstants.STATUS_ACTIVE)));

        if (quantity * transactions.size() > 10 - previouslyClaimed) {
            assertThrows(BusinessException.class,
                    () -> service.normalizeRequestGiStorage(context, header, transactions));
            Mockito.verifyNoInteractions(itemLocationRepo);
            return;
        }
        when(itemLocationRepo.findPickingStocks(
                1L, Set.of(20L), Set.of(30L), Set.of(99L), Set.of(10L), Set.of(50L)))
                .thenReturn(List.of(new PickingLocationStock(20L, 30L, 99L, 10L, 50L, physicalStock.getOnHand())));

        service.normalizeRequestGiStorage(context, header, transactions);

        assertEquals(40L, transaction.getLocationId());
        assertEquals(50L, transaction.getLotId());
        assertEquals(30L, transaction.getPickingExecutionId());
        assertEquals(20L, transaction.getSiteId());
        assertEquals(30L, transaction.getWarehouseId());
    }

    @Test
    void rejectsRestoringSelectionOntoAnotherRequestLine() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .id(101L).refId(12L).build();
        when(invTransactionRepo.findAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(List.of(InvTransaction.builder()
                        .id(101L).refId(11L).pickingExecutionId(30L).build()));

        assertThrows(BusinessException.class,
                () -> service.normalizeRequestGiStorage(context, List.of(transaction)));

        Mockito.verifyNoInteractions(pickingExecutionRepo, itemLocationRepo, pickingIssueLinkRepo);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsMissingOrAmbiguousPickingSelectionBeforeSaving(boolean ambiguous) {
        RequestContext context = RequestContext.of(1L, "tester");
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .refId(11L).refHeaderCode("TSK-PICKING-001")
                .itemId(10L).siteId(20L).warehouseId(30L).locationId(40L)
                .lotId(50L).unit("EA").quantity(BigDecimal.ONE).build();
        WmsTask task = WmsTask.builder().id(20L).code("TSK-PICKING-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode()).build();
        when(taskRepo.findAllByCompanyIdAndCodeIn(1L, Set.of("TSK-PICKING-001")))
                .thenReturn(List.of(task));
        when(pickingExecutionRepo.streamAllByCompanyIdAndTaskIdInAndStateIn(
                eq(1L), eq(Set.of(20L)), anySet()))
                .thenReturn(ambiguous ? Stream.of(
                        WmsPickingExecution.builder().id(30L).taskId(20L).requestLineId(11L)
                                .itemId(10L).siteId(20L).warehouseId(30L).inventoryLocationId(40L)
                                .lotId(50L).unit("EA").status(ApplicationConstants.STATUS_ACTIVE).build(),
                        WmsPickingExecution.builder().id(31L).taskId(20L).requestLineId(11L)
                                .itemId(10L).siteId(20L).warehouseId(30L).inventoryLocationId(40L)
                                .lotId(50L).unit("EA").status(ApplicationConstants.STATUS_ACTIVE).build())
                        : Stream.empty());

        assertThrows(BusinessException.class,
                () -> service.normalizeRequestGiStorage(context, List.of(transaction)));

        assertEquals(null, transaction.getPickingExecutionId());
        Mockito.verifyNoInteractions(itemLocationRepo, pickingIssueLinkRepo, requestLineRepo);
    }

    @Test
    void allowsWmsRequestGiDraftWhenRequestIsNoLongerInProgress() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeader header = InvHeader.builder().build();
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .refId(11L).refHeaderCode("TSK-PICKING-001")
                .itemId(10L).siteId(20L).warehouseId(30L)
                .unit("EA").quantity(BigDecimal.ONE).build();
        WmsRequestLine line = WmsRequestLine.builder()
                .id(11L).headerId(12L).itemId(10L).siteId(20L)
                .warehouseId(30L).locationId(40L).unit("EA").build();
        WmsRequestHeader request = WmsRequestHeader.builder()
                .id(12L).code("REQ-GI-001")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.COMPLETED.getCode())
                .build();

        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(line));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(12L)))
                .thenReturn(Stream.of(request));

        service.normalizeRequestGiStorage(context, header, List.of(transaction));

        assertEquals(40L, transaction.getLocationId());
    }
    @Test
    void claimsRequestAllocationDirectlyWhenPickingIsNotRequired() {
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeader giHeader = InvHeader.builder().id(100L).build();
        InvTransaction transaction = InvTransaction.builder()
                .id(101L)
                .invHeaderId(100L)
                .refId(11L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .quantity(new BigDecimal("4"))
                .unit("EA")
                .build();
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(11L)
                .headerId(12L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .build();
        WmsRequestHeader requestHeader = WmsRequestHeader.builder()
                .id(12L)
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
        ItemWarehouseAllocation parent = ItemWarehouseAllocation.builder()
                .id(13L)
                .headerId(12L)
                .transactionId(11L)
                .itemWarehouseId(14L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .reservedQuantity(new BigDecimal("10"))
                .executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(new BigDecimal("10"))
                .state(ApplicationConstants.AllocationState.HOLD.name())
                .build();

        when(configService.isCompany(context)).thenReturn(true);
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.of(transaction));
        when(mdCatalog.itemsByIds(context, Set.of(10L))).thenReturn(Map.of());
        when(itemWarehouseService.getItemWarehouseByIdsMap(
                1L, Set.of(10L), Set.of(30L), Set.of(20L)
        )).thenReturn(Map.of());
        when(itemSiteService.loadItemSiteMapByIds(
                1L, Set.of(10L), Set.of(20L), true
        )).thenReturn(Map.of());
        when(lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.empty());
        when(lotService.getLotMasterDTOByIds(context, Set.of())).thenReturn(Map.of());
        when(lotService.getLotMasterDTOGroupByIds(
                context, Set.of(10L), Set.of(20L), Set.of(30L)
        )).thenReturn(Map.of());
        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(requestLine));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(12L)))
                .thenReturn(Stream.of(requestHeader));
        when(itemWarehouseAllocationRepo.findData(
                eq(1L), eq(Set.of(-1L)), eq(Set.of(11L)),
                eq(ApplicationConstants.AllocationType.REQ_GI.getValue()), anySet()
        )).thenReturn(Stream.of(parent));
        when(fulfillmentRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.empty());

        service.claimRequestGI(context, giHeader, false);

        assertEquals(new BigDecimal("4"), parent.getExecutedQuantity());
        assertEquals(new BigDecimal("6"), parent.getRemainingQuantity());
        verify(pickingExecutionRepo, never())
                .streamAllByCompanyIdAndRequestLineIdInAndStateIn(
                        eq(1L), eq(Set.of(11L)), anySet());
        verify(fulfillmentRepo).saveAll(ArgumentMatchers.argThat(
                values -> values.iterator().hasNext()
        ));
    }

    @ParameterizedTest
    @CsvSource({
            "single, false, false", "single, true, false",
            "single, false, true", "single, true, true",
            "batch, false, false", "batch, true, false",
            "batch, false, true", "batch, true, true",
            "cumulative-exceeds-stock, false, false", "cumulative-exceeds-stock, true, false",
            "cumulative-exceeds-stock, false, true", "cumulative-exceeds-stock, true, true",
            "expired, false, false", "expired, true, false",
            "expired, false, true", "expired, true, true",
            "selected-unavailable, false, true", "selected-unavailable, true, true"
    })
    void claimsPickedStockByOfficialInventoryLocationNotPhysicalSourceLocation(
            String scenario,
            boolean official,
            boolean explicitExecution
    ) {
        boolean selectedUnavailable = scenario.equals("selected-unavailable");
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeader giHeader = InvHeader.builder().id(100L).build();
        InvTransaction transaction = InvTransaction.builder()
                .id(101L)
                .invHeaderId(100L)
                .refId(11L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .quantity(new BigDecimal("4"))
                .unit("EA")
                .build();
        List<InvTransaction> transactions = List.of(transaction);
        Set<Long> transactionIds = Set.of(101L);
        if (scenario.equals("batch") || scenario.equals("cumulative-exceeds-stock")) {
            InvTransaction second = InvTransaction.builder().id(102L).invHeaderId(100L).refId(11L)
                    .itemId(10L).siteId(20L).warehouseId(30L).locationId(40L).lotId(50L)
                    .quantity(new BigDecimal("4")).unit("EA").build();
            transactions = List.of(transaction, second);
            transactionIds = Set.of(101L, 102L);
        }
        if (explicitExecution) {
            transactions.forEach(row -> row.setPickingExecutionId(30L));
        }
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(11L)
                .headerId(12L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .build();
        WmsRequestHeader requestHeader = WmsRequestHeader.builder()
                .id(12L)
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
        ItemWarehouseAllocation parent = ItemWarehouseAllocation.builder()
                .id(13L)
                .headerId(12L)
                .transactionId(11L)
                .itemWarehouseId(14L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .reservedQuantity(new BigDecimal("10"))
                .executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(new BigDecimal("10"))
                .state(ApplicationConstants.AllocationState.HOLD.name())
                .build();
        WmsPickingExecution pickedAtPhysicalLocation = WmsPickingExecution.builder()
                .id(30L)
                .requestLineId(11L)
                .requestAllocationId(13L)
                .inventoryStockId(14L)
                .inventoryLocationId(40L)
                .sourceLocationId(99L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .lotId(50L)
                .quantity(new BigDecimal("8"))
                .issuedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        WmsPickingExecution earlierPicking = WmsPickingExecution.builder()
                .id(29L).requestLineId(11L).requestAllocationId(13L)
                .inventoryStockId(14L).inventoryLocationId(40L).sourceLocationId(99L)
                .itemId(10L).siteId(20L).warehouseId(30L).lotId(50L)
                .quantity(new BigDecimal("4")).unit("EA")
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        if (selectedUnavailable) {
            pickedAtPhysicalLocation.setQuantity(new BigDecimal("3"));
        }

        if (official) {
            pickedAtPhysicalLocation.setStockSource(PickingStockSource.OFFICIAL_STOCK);
            pickedAtPhysicalLocation.setSourceLocationId(40L);
            pickedAtPhysicalLocation.setLocationMode("CONFIRM_ONLY");
            if (!scenario.equals("expired") && !selectedUnavailable) {
                when(lotService.getLotMasterDTOByIds(context, Set.of(50L))).thenReturn(Map.of(50L,
                        LotMasterDTO.builder().id(50L).siteId(20L).warehouseId(30L).itemId(10L).locationId(40L)
                                .available(scenario.equals("cumulative-exceeds-stock")
                                        ? new BigDecimal("5") : BigDecimal.TEN).build()));
            }
        }
        when(configService.isCompany(context)).thenReturn(true);
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(transactions.stream());
        when(mdCatalog.itemsByIds(context, Set.of(10L))).thenReturn(Map.of());
        when(itemWarehouseService.getItemWarehouseByIdsMap(
                1L, Set.of(10L), Set.of(30L), Set.of(20L)
        )).thenReturn(Map.of());
        when(itemSiteService.loadItemSiteMapByIds(
                1L, Set.of(10L), Set.of(20L), true
        )).thenReturn(Map.of());
        when(lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(1L, transactionIds))
                .thenReturn(Stream.empty());
        when(lotService.getLotMasterDTOByIds(context, Set.of())).thenReturn(Map.of());
        when(lotService.getLotMasterDTOGroupByIds(
                context, Set.of(10L), Set.of(20L), Set.of(30L)
        )).thenReturn(Map.of());
        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(requestLine));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(12L)))
                .thenReturn(Stream.of(requestHeader));
        when(itemWarehouseAllocationRepo.findData(
                eq(1L), eq(Set.of(-1L)), eq(Set.of(11L)),
                eq(ApplicationConstants.AllocationType.REQ_GI.getValue()), anySet()
        )).thenReturn(Stream.of(parent));
        when(pickingExecutionRepo.streamAllByCompanyIdAndRequestLineIdInAndStateIn(
                eq(1L), eq(Set.of(11L)), anySet()))
                .thenReturn(explicitExecution
                        ? Stream.of(earlierPicking, pickedAtPhysicalLocation)
                        : Stream.of(pickedAtPhysicalLocation));
        if (!official && !scenario.equals("expired") && !selectedUnavailable) {
            when(itemLocationRepo.findPickingStocks(
                    1L, Set.of(20L), Set.of(30L), Set.of(99L), Set.of(10L), Set.of(50L)))
                    .thenReturn(List.of(new PickingLocationStock(20L, 30L, 99L, 10L, 50L,
                            scenario.equals("cumulative-exceeds-stock") ? new BigDecimal("5") : BigDecimal.TEN)));
        }
        when(pickingIssueLinkRepo.streamAllByCompanyIdAndPickingExecutionIdIn(
                1L,
                explicitExecution ? Set.of(29L, 30L) : Set.of(30L)
        )).thenReturn(Stream.empty());
        when(fulfillmentRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.empty());

        when(expiryValidation.prepare(context, Set.of(50L)))
                .thenReturn(new LotExpiryValidationService.ExpiryBatch(Map.of(50L,
                        LotMasterDTO.builder().id(50L).code("LOT-50")
                                .expiredDate(scenario.equals("expired") ? context.getRequestTime() : null).build()),
                        context.getRequestTime()));

        if (scenario.equals("cumulative-exceeds-stock") || scenario.equals("expired")) {
            assertThatThrownBy(() -> service.claimRequestGI(context, giHeader, true))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertEquals(
                            (scenario.equals("expired") ? ApplicationConstants.ValidationCode.lot_master_expiry_expired
                                    : official ? ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                                    : ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand).getCode(),
                            failure.getCode()));
            verify(itemWarehouseAllocationRepo, never()).saveAll(any());
            verify(pickingIssueLinkRepo, never()).saveAll(any());
            verify(fulfillmentRepo, never()).saveAll(any());
            return;
        }

        if (selectedUnavailable) {
            assertThatThrownBy(() -> service.claimRequestGI(context, giHeader, true))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertEquals(
                            ApplicationConstants.ValidationCode.wms_fulfillment_validate_exceed_remaining.getCode(),
                            failure.getCode()));
            assertEquals(new BigDecimal("10"), parent.getRemainingQuantity());
            verify(itemWarehouseAllocationRepo, never()).saveAll(any());
            verify(pickingIssueLinkRepo, never()).saveAll(any());
            verify(fulfillmentRepo, never()).saveAll(any());
            return;
        }

        service.claimRequestGI(context, giHeader, true);

        BigDecimal claimed = scenario.equals("batch") ? new BigDecimal("8") : new BigDecimal("4");
        assertEquals(claimed, parent.getExecutedQuantity());
        assertEquals(BigDecimal.TEN.subtract(claimed), parent.getRemainingQuantity());
        verify(expiryValidation).prepare(context, Set.of(50L));
        if (official) {
            Mockito.verifyNoInteractions(itemLocationRepo);
        } else {
            verify(itemLocationRepo).findPickingStocks(
                    1L, Set.of(20L), Set.of(30L), Set.of(99L), Set.of(10L), Set.of(50L));
        }
        verify(itemLocationRepo, never()).findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemIdAndLotId(
                any(), any(), any(), any(), any(), any());
        int expectedLinkCount = transactions.size();
        verify(pickingIssueLinkRepo).saveAll(ArgumentMatchers.argThat(values -> {
            int count = 0;
            BigDecimal total = BigDecimal.ZERO;
            for (WmsPickingIssueLink link : values) {
                if (!Long.valueOf(30L).equals(link.getPickingExecutionId())) {
                    return false;
                }
                count++;
                total = total.add(link.getQuantity());
            }
            return count == expectedLinkCount && total.compareTo(claimed) == 0;
        }));
    }

    @Test
    void recomputesPartialIssueFromAllActiveLinksAndIgnoresCancelledLinks() {
        RequestContext context = RequestContext.of(1L, "tester");

        WmsRequestFulfillment giFulfillment = WmsRequestFulfillment.builder()
                .requestHeaderId(10L)
                .requestLineId(11L)
                .requestAllocationId(20L)
                .documentAllocationId(21L)
                .documentType(ApplicationConstants.TransactionType.GI.getValue())
                .claimedQuantity(new BigDecimal("4"))
                .issuedQuantity(BigDecimal.ZERO)
                .varianceQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .build();
        ItemWarehouseAllocation parent = ItemWarehouseAllocation.builder()
                .id(20L)
                .executedQuantity(new BigDecimal("10"))
                .remainingQuantity(BigDecimal.ZERO)
                .reservedQuantity(new BigDecimal("10"))
                .build();
        ItemWarehouseAllocation child = ItemWarehouseAllocation.builder()
                .id(21L)
                .executedQuantity(new BigDecimal("4"))
                .remainingQuantity(BigDecimal.ZERO)
                .reservedQuantity(new BigDecimal("4"))
                .build();
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(11L)
                .headerId(10L)
                .reqQuantity(new BigDecimal("10"))
                .executedQuantity(BigDecimal.ZERO)
                .build();
        WmsRequestHeader requestHeader = WmsRequestHeader.builder()
                .id(10L)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();

        WmsPickingExecution execution = WmsPickingExecution.builder()
                .id(30L)
                .taskLineId(31L)
                .quantity(new BigDecimal("10"))
                .issuedQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();
        WmsPickingExecutionCode executionCode = WmsPickingExecutionCode.builder()
                .executionId(30L)
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();
        WmsRequestFulfillment pickingFulfillment = WmsRequestFulfillment.builder()
                .taskLineId(31L)
                .documentType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .claimedQuantity(new BigDecimal("10"))
                .issuedQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();

        WmsPickingIssueLink current = issueLink(30L, 100L, "4", ApplicationConstants.STATUS_ACTIVE);
        WmsPickingIssueLink previous = issueLink(30L, 99L, "2", ApplicationConstants.STATUS_ACTIVE);
        WmsPickingIssueLink cancelled = issueLink(30L, 98L, "9", ApplicationConstants.STATUS_CANCELLED);

        when(fulfillmentRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.of(giFulfillment));
        when(itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(1L, Set.of(21L)))
                .thenReturn(Stream.of(child));
        when(itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(1L, Set.of(20L)))
                .thenReturn(Stream.of(parent));
        when(requestLineRepo.findAllByCompanyIdAndHeaderIdIn(1L, Set.of(10L)))
                .thenReturn(List.of(requestLine));
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(giFulfillment));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenReturn(Stream.of(requestHeader));
        when(pickingIssueLinkRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.of(current));
        when(pickingExecutionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(execution));
        when(pickingIssueLinkRepo.streamAllByCompanyIdAndPickingExecutionIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(current, previous, cancelled));
        when(pickingExecutionCodeRepo.streamAllByCompanyIdAndExecutionIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(executionCode));
        when(fulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(1L, Set.of(31L)))
                .thenReturn(Stream.of(pickingFulfillment));
        when(pickingExecutionRepo.streamAllByCompanyIdAndTaskLineIdIn(1L, Set.of(31L)))
                .thenReturn(Stream.of(execution));

        service.completeRequestGI(context, 100L);

        assertEquals(new BigDecimal("6"), execution.getIssuedQuantity());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(), execution.getState());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(), executionCode.getState());
        assertEquals(new BigDecimal("6"), pickingFulfillment.getIssuedQuantity());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(), pickingFulfillment.getState());
        assertEquals(new BigDecimal("4"), requestLine.getExecutedQuantity());
        assertEquals(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(), requestHeader.getState());
    }

    private WmsPickingIssueLink issueLink(
            Long executionId,
            Long invHeaderId,
            String quantity,
            Integer status
    ) {
        return WmsPickingIssueLink.builder()
                .pickingExecutionId(executionId)
                .invHeaderId(invHeaderId)
                .quantity(new BigDecimal(quantity))
                .status(status)
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"single", "batch", "cumulative-exceeds-stock", "expired"})
    void claimsPickedStockInBatchAndRejectsExpiredLot(String scenario) {
        RequestContext context = RequestContext.of(1L, "tester");
        InvHeader giHeader = InvHeader.builder().id(100L).build();
        InvTransaction transaction = InvTransaction.builder()
                .id(101L)
                .invHeaderId(100L)
                .refId(11L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .quantity(new BigDecimal("4"))
                .unit("EA")
                .build();
        List<InvTransaction> transactions = List.of(transaction);
        Set<Long> transactionIds = Set.of(101L);
        if (scenario.equals("batch") || scenario.equals("cumulative-exceeds-stock")) {
            InvTransaction second = InvTransaction.builder().id(102L).invHeaderId(100L).refId(11L)
                    .itemId(10L).siteId(20L).warehouseId(30L).locationId(40L).lotId(50L)
                    .quantity(new BigDecimal("4")).unit("EA").build();
            transactions = List.of(transaction, second);
            transactionIds = Set.of(101L, 102L);
        }
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(11L)
                .headerId(12L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .build();
        WmsRequestHeader requestHeader = WmsRequestHeader.builder()
                .id(12L)
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
        ItemWarehouseAllocation parent = ItemWarehouseAllocation.builder()
                .id(13L)
                .headerId(12L)
                .transactionId(11L)
                .itemWarehouseId(14L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .reservedQuantity(new BigDecimal("10"))
                .executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(new BigDecimal("10"))
                .state(ApplicationConstants.AllocationState.HOLD.name())
                .build();
        WmsPickingExecution pickedAtPhysicalLocation = WmsPickingExecution.builder()
                .id(30L)
                .requestLineId(11L)
                .requestAllocationId(13L)
                .inventoryStockId(14L)
                .inventoryLocationId(40L)
                .sourceLocationId(99L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .lotId(50L)
                .quantity(new BigDecimal("8"))
                .issuedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();

        when(configService.isCompany(context)).thenReturn(true);
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(transactions.stream());
        when(mdCatalog.itemsByIds(context, Set.of(10L))).thenReturn(Map.of());
        when(itemWarehouseService.getItemWarehouseByIdsMap(
                1L, Set.of(10L), Set.of(30L), Set.of(20L)
        )).thenReturn(Map.of());
        when(itemSiteService.loadItemSiteMapByIds(
                1L, Set.of(10L), Set.of(20L), true
        )).thenReturn(Map.of());
        when(lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(1L, transactionIds))
                .thenReturn(Stream.empty());
        when(lotService.getLotMasterDTOByIds(context, Set.of())).thenReturn(Map.of());
        when(lotService.getLotMasterDTOGroupByIds(
                context, Set.of(10L), Set.of(20L), Set.of(30L)
        )).thenReturn(Map.of());
        when(requestLineRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(requestLine));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(12L)))
                .thenReturn(Stream.of(requestHeader));
        when(itemWarehouseAllocationRepo.findData(
                eq(1L), eq(Set.of(-1L)), eq(Set.of(11L)),
                eq(ApplicationConstants.AllocationType.REQ_GI.getValue()), anySet()
        )).thenReturn(Stream.of(parent));
        when(pickingExecutionRepo.streamAllByCompanyIdAndRequestLineIdInAndStateIn(
                eq(1L), eq(Set.of(11L)), anySet()))
                .thenReturn(Stream.of(pickedAtPhysicalLocation));
        if (!scenario.equals("expired")) {
            when(itemLocationRepo.findPickingStocks(
                    1L, Set.of(20L), Set.of(30L), Set.of(99L), Set.of(10L), Set.of(50L)))
                    .thenReturn(List.of(new PickingLocationStock(20L, 30L, 99L, 10L, 50L,
                            scenario.equals("cumulative-exceeds-stock") ? new BigDecimal("5") : BigDecimal.TEN)));
        }
        when(pickingIssueLinkRepo.streamAllByCompanyIdAndPickingExecutionIdIn(
                1L,
                Set.of(30L)
        )).thenReturn(Stream.empty());
        when(fulfillmentRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.empty());

        when(expiryValidation.prepare(context, Set.of(50L)))
                .thenReturn(new LotExpiryValidationService.ExpiryBatch(Map.of(50L,
                        LotMasterDTO.builder().id(50L).code("LOT-50")
                                .expiredDate(scenario.equals("expired") ? context.getRequestTime() : null).build()),
                        context.getRequestTime()));

        if (scenario.equals("cumulative-exceeds-stock") || scenario.equals("expired")) {
            assertThatThrownBy(() -> service.claimRequestGI(context, giHeader, true))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertEquals(
                            (scenario.equals("expired") ? ApplicationConstants.ValidationCode.lot_master_expiry_expired
                                    : ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand).getCode(),
                            failure.getCode()));
            verify(itemWarehouseAllocationRepo, never()).saveAll(any());
            verify(pickingIssueLinkRepo, never()).saveAll(any());
            verify(fulfillmentRepo, never()).saveAll(any());
            return;
        }

        service.claimRequestGI(context, giHeader, true);

        BigDecimal claimed = scenario.equals("batch") ? new BigDecimal("8") : new BigDecimal("4");
        assertEquals(claimed, parent.getExecutedQuantity());
        assertEquals(BigDecimal.TEN.subtract(claimed), parent.getRemainingQuantity());
        verify(expiryValidation).prepare(context, Set.of(50L));
        verify(itemLocationRepo).findPickingStocks(
                1L, Set.of(20L), Set.of(30L), Set.of(99L), Set.of(10L), Set.of(50L));
        verify(itemLocationRepo, never()).findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemIdAndLotId(
                any(), any(), any(), any(), any(), any());
        verify(pickingIssueLinkRepo).saveAll(ArgumentMatchers.argThat(
                values -> values.iterator().hasNext()
        ));
    }

}
