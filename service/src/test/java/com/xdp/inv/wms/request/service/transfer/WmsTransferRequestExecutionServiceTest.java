package com.xdp.inv.wms.request.service.transfer;

import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsTransferRequestExecutionServiceTest {

    @Mock
    private WmsRequestHeaderRepo requestHeaderRepo;

    @Mock
    private WmsRequestLineRepo requestLineRepo;

    @Mock
    private WmsRequestFulfillmentRepo fulfillmentRepo;

    @Mock
    private ItemWarehouseAllocationRepo allocationRepo;

    @Mock
    private ItemWarehouseRepo itemWarehouseRepo;

    @Mock
    private LotMasterRepo lotMasterRepo;

    @Mock
    private LotTransactionRepo lotTransactionRepo;

    private WmsTransferRequestExecutionService service;

    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsTransferRequestExecutionService(
                requestHeaderRepo,
                requestLineRepo,
                fulfillmentRepo,
                allocationRepo,
                itemWarehouseRepo,
                lotMasterRepo,
                lotTransactionRepo
        );
        context = RequestContext.of(1L, "tester");
    }

    @Test
    @SuppressWarnings("unchecked")
    void reserveHoldsSourceStockAndLotForRequestLine() {
        WmsRequestHeader header = requestHeader();
        WmsRequestLine line = requestLine();
        line.setReqQuantity(new BigDecimal("4"));
        ItemWarehouse stock = sourceStock();
        LotMaster lot = sourceLot();

        when(requestLineRepo.streamAllByCompanyIdAndHeaderId(1L, 100L))
                .thenReturn(Stream.of(line));
        when(allocationRepo.streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                1L,
                ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                100L,
                ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(Stream.empty());
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(50L)))
                .thenReturn(Stream.of(lot));
        when(allocationRepo.sumActiveRemainingByLot(
                eq(1L),
                eq(Set.of(50L)),
                eq(ApplicationConstants.AllocationType.REQ_TRANSFER.getValue()),
                any(Set.class)
        )).thenReturn(List.of());
        when(itemWarehouseRepo.streamForOutboundReservation(1L, 100L))
                .thenReturn(Stream.of(stock));

        service.reserve(context, header);

        ArgumentCaptor<Collection<ItemWarehouseAllocation>> captor =
                ArgumentCaptor.forClass(Collection.class);
        verify(allocationRepo).saveAll(captor.capture());
        ItemWarehouseAllocation allocation = captor.getValue().iterator().next();

        assertEquals(50L, allocation.getLotId());
        assertEquals(new BigDecimal("4"), allocation.getReservedQuantity());
        assertEquals(BigDecimal.TEN, stock.getAllocatedGi());
        assertEquals(new BigDecimal("4"), stock.getAllocatedTransfer());
        assertEquals(new BigDecimal("86"), stock.getAvailable());
    }

    @Test
    @SuppressWarnings("unchecked")
    void reserveWithoutLotHoldsOnlyOfficialSourceBucket() {
        WmsRequestLine line = requestLine();
        line.setLotId(null);
        line.setReqQuantity(new BigDecimal("4"));
        ItemWarehouse stock = sourceStock();
        when(requestLineRepo.streamAllByCompanyIdAndHeaderId(1L, 100L))
                .thenReturn(Stream.of(line));
        when(allocationRepo.streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                1L, ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                100L, ApplicationConstants.STATUS_ACTIVE)).thenReturn(Stream.empty());
        when(itemWarehouseRepo.streamForOutboundReservation(1L, 100L))
                .thenReturn(Stream.of(stock));

        service.reserve(context, requestHeader());

        ArgumentCaptor<Collection<ItemWarehouseAllocation>> captor =
                ArgumentCaptor.forClass(Collection.class);
        verify(allocationRepo).saveAll(captor.capture());
        ItemWarehouseAllocation allocation = captor.getValue().iterator().next();
        assertEquals(null, allocation.getLotId());
        assertEquals(new BigDecimal("4"), allocation.getReservedQuantity());
        assertEquals(new BigDecimal("4"), stock.getAllocatedTransfer());
    }

    @Test
    @SuppressWarnings("unchecked")
    void claimMovesReservationOwnershipFromRequestToTransfer() {
        InvHeader transfer = transferHeader();
        LotTransaction source = sourceTransaction();
        LotTransaction target = targetTransaction();
        WmsRequestLine line = requestLine();
        WmsRequestHeader request = requestHeader();
        ItemWarehouseAllocation parent = parentAllocation();

        when(lotTransactionRepo.findByCompanyIdAndInvHeaderId(1L, 700L))
                .thenReturn(Stream.of(source, target));
        when(requestLineRepo.streamAllByCompanyIdAndIdIn(
                eq(1L),
                eq(Set.of(200L))
        )).thenReturn(Stream.of(line));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(
                eq(1L),
                eq(Set.of(100L))
        )).thenReturn(Stream.of(request));
        when(allocationRepo.findData(
                eq(1L),
                eq(Set.of(-1L)),
                eq(Set.of(200L)),
                eq(ApplicationConstants.AllocationType.REQ_TRANSFER.getValue()),
                any(Set.class)
        )).thenReturn(Stream.of(parent));
        when(fulfillmentRepo.streamAllByCompanyIdAndLotTransactionIdIn(
                1L,
                Set.of(701L)
        )).thenReturn(Stream.empty());

        service.claim(context, transfer);

        assertEquals(new BigDecimal("6"), parent.getRemainingQuantity());
        assertEquals(new BigDecimal("4"), parent.getExecutedQuantity());

        ArgumentCaptor<Collection<WmsRequestFulfillment>> captor =
                ArgumentCaptor.forClass(Collection.class);
        verify(fulfillmentRepo).saveAll(captor.capture());
        WmsRequestFulfillment fulfillment = captor.getValue().iterator().next();

        assertEquals(
                ApplicationConstants.TransactionType.TRANSFER.getValue(),
                fulfillment.getDocumentType()
        );
        assertEquals(701L, fulfillment.getLotTransactionId());
        assertEquals(new BigDecimal("4"), fulfillment.getClaimedQuantity());
    }

    @Test
    void requestReferenceCannotBypassClaimAsDirectTransfer() {
        InvHeader transfer = transferHeader();
        transfer.setRequestSourceType(
                ApplicationConstants.InventoryRequestSource.DIRECT.getCode());

        assertThrows(BusinessException.class, () -> service.claim(context, transfer));
        verifyNoInteractions(lotTransactionRepo, allocationRepo);
    }

    @Test
    void cancelClaimReturnsQuantityToRequestReservation() {
        ItemWarehouseAllocation parent = parentAllocation();
        parent.setExecutedQuantity(new BigDecimal("4"));
        parent.setRemainingQuantity(new BigDecimal("6"));
        ItemWarehouseAllocation child = childAllocation();
        WmsRequestFulfillment fulfillment = claimedFulfillment();

        when(fulfillmentRepo.streamAllByCompanyIdAndInvHeaderId(1L, 700L))
                .thenReturn(Stream.of(fulfillment));
        when(allocationRepo.findByCompanyIdAndIdIn(1L, Set.of(300L)))
                .thenReturn(Stream.of(parent));
        when(allocationRepo.findByCompanyIdAndIdIn(1L, Set.of(301L)))
                .thenReturn(Stream.of(child));

        service.cancelClaim(context, 700L);

        assertEquals(BigDecimal.TEN, parent.getRemainingQuantity());
        assertEquals(BigDecimal.ZERO, parent.getExecutedQuantity());
        assertEquals(
                ApplicationConstants.AllocationState.CANCELLED.name(),
                child.getState()
        );
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                fulfillment.getState()
        );
    }

    @Test
    void cancelClaimAlsoReturnsQuantityAfterTransferTaskWasPicked() {
        ItemWarehouseAllocation parent = parentAllocation();
        parent.setExecutedQuantity(new BigDecimal("4"));
        parent.setRemainingQuantity(new BigDecimal("6"));
        ItemWarehouseAllocation child = childAllocation();
        WmsRequestFulfillment fulfillment = claimedFulfillment();
        fulfillment.setPickedQuantity(new BigDecimal("4"));
        fulfillment.setState(
                ApplicationConstants.WmsFulfillmentState.PICKED.name()
        );

        when(fulfillmentRepo.streamAllByCompanyIdAndInvHeaderId(1L, 700L))
                .thenReturn(Stream.of(fulfillment));
        when(allocationRepo.findByCompanyIdAndIdIn(1L, Set.of(300L)))
                .thenReturn(Stream.of(parent));
        when(allocationRepo.findByCompanyIdAndIdIn(1L, Set.of(301L)))
                .thenReturn(Stream.of(child));

        service.cancelClaim(context, 700L);

        assertEquals(BigDecimal.TEN, parent.getRemainingQuantity());
        assertEquals(BigDecimal.ZERO, parent.getExecutedQuantity());
        assertEquals(
                ApplicationConstants.AllocationState.CANCELLED.name(),
                child.getState()
        );
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                fulfillment.getState()
        );
    }

    @Test
    void completeReleasesHoldAndClosesFullyTransferredRequest() {
        ItemWarehouseAllocation child = childAllocation();
        WmsRequestFulfillment fulfillment = claimedFulfillment();
        ItemWarehouse stock = sourceStock();
        WmsRequestLine line = requestLine();
        line.setReqQuantity(new BigDecimal("4"));
        WmsRequestHeader header = requestHeader();

        when(fulfillmentRepo.streamAllByCompanyIdAndInvHeaderId(1L, 700L))
                .thenReturn(Stream.of(fulfillment));
        when(allocationRepo.findByCompanyIdAndIdIn(1L, Set.of(301L)))
                .thenReturn(Stream.of(child));
        when(itemWarehouseRepo.findByCompanyIdAndIdIn(1L, Set.of(400L)))
                .thenReturn(Stream.of(stock));
        when(requestLineRepo.findAllByCompanyIdAndHeaderIdIn(1L, Set.of(100L)))
                .thenReturn(List.of(line));
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(
                1L,
                Set.of(200L)
        )).thenAnswer(ignored -> Stream.of(fulfillment));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(100L)))
                .thenReturn(Stream.of(header));

        service.complete(context, 700L);

        assertEquals(new BigDecimal("6"), stock.getAllocatedGi());
        assertEquals(BigDecimal.ZERO, stock.getAllocatedTransfer());
        assertEquals(new BigDecimal("94"), stock.getAvailable());
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.TRANSFERRED.name(),
                fulfillment.getState()
        );
        assertEquals(new BigDecimal("4"), line.getExecutedQuantity());
        assertEquals(
                ApplicationConstants.WmsRequestState.COMPLETED.getCode(),
                header.getState()
        );
    }

    private InvHeader transferHeader() {
        return InvHeader.builder()
                .id(700L)
                .companyId(1L)
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .requestSourceType(
                        ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                )
                .refCode("REQ-TRANSFER-001")
                .build();
    }

    private WmsRequestHeader requestHeader() {
        return WmsRequestHeader.builder()
                .id(100L)
                .companyId(1L)
                .code("REQ-TRANSFER-001")
                .type(ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
    }

    private WmsRequestLine requestLine() {
        return WmsRequestLine.builder()
                .id(200L)
                .headerId(100L)
                .companyId(1L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .toSiteId(21L)
                .toWarehouseId(31L)
                .toLocationId(41L)
                .unit("EA")
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.ZERO)
                .build();
    }

    private ItemWarehouseAllocation parentAllocation() {
        return ItemWarehouseAllocation.builder()
                .id(300L)
                .companyId(1L)
                .itemWarehouseId(400L)
                .headerId(100L)
                .transactionId(200L)
                .type(ApplicationConstants.AllocationType.REQ_TRANSFER.getValue())
                .reservedQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(BigDecimal.TEN)
                .state(ApplicationConstants.AllocationState.HOLD.name())
                .build();
    }

    private ItemWarehouseAllocation childAllocation() {
        return ItemWarehouseAllocation.builder()
                .id(301L)
                .companyId(1L)
                .itemWarehouseId(400L)
                .headerId(700L)
                .transactionId(701L)
                .type(ApplicationConstants.AllocationType.TRANSFER.getValue())
                .reservedQuantity(new BigDecimal("4"))
                .executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(new BigDecimal("4"))
                .state(ApplicationConstants.AllocationState.HOLD.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    private WmsRequestFulfillment claimedFulfillment() {
        return WmsRequestFulfillment.builder()
                .id(500L)
                .companyId(1L)
                .requestHeaderId(100L)
                .requestLineId(200L)
                .requestAllocationId(300L)
                .invHeaderId(700L)
                .lotTransactionId(701L)
                .documentAllocationId(301L)
                .documentType(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .claimedQuantity(new BigDecimal("4"))
                .transferredQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    private ItemWarehouse sourceStock() {
        return ItemWarehouse.builder()
                .id(400L)
                .companyId(1L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .onHand(new BigDecimal("100"))
                .allocatedSo(BigDecimal.ZERO)
                .allocatedGi(BigDecimal.TEN)
                .allocated(BigDecimal.TEN)
                .available(new BigDecimal("90"))
                .build();
    }

    private LotMaster sourceLot() {
        return LotMaster.builder()
                .id(50L)
                .companyId(1L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .unit("EA")
                .available(new BigDecimal("100"))
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    private LotTransaction sourceTransaction() {
        return LotTransaction.builder()
                .id(701L)
                .invHeaderId(700L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .refId(200L)
                .refHeaderCode("REQ-TRANSFER-001")
                .refCode("PAIR-01")
                .refType(ApplicationConstants.TransferType.SOURCE.getValue())
                .unit("EA")
                .quantity(new BigDecimal("4"))
                .build();
    }

    private LotTransaction targetTransaction() {
        return LotTransaction.builder()
                .id(702L)
                .invHeaderId(700L)
                .itemId(10L)
                .siteId(21L)
                .warehouseId(31L)
                .locationId(41L)
                .refCode("PAIR-01")
                .refType(ApplicationConstants.TransferType.TARGET.getValue())
                .unit("EA")
                .quantity(new BigDecimal("4"))
                .build();
    }
}
