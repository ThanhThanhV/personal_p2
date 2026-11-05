package com.xdp.inv.serial.handler.transfer;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferSerialHandlerLifecycleTest {

    private static final Long COMPANY_ID = 137L;
    private static final Long HEADER_ID = 677134909626880L;
    private static final Long ITEM_ID = 100L;
    private static final RequestContext CONTEXT = RequestContext.of(COMPANY_ID, "test");

    private TransferSerialPlanner planningService;
    private SerialInventorySelectionSupport selectionService;
    private SerialReservationSupport reservationSupport;
    private SerialTransactionRepo serialTransactionRepository;
    private SerialInventoryRepo serialInventoryRepository;
    private SerialInventoryCustomRepo customRepository;
    private TransferSerialHandler draftService;
    private TransferSerialHandler approvalService;

    @BeforeEach
    void setUp() {
        planningService = mock(TransferSerialPlanner.class);
        selectionService = mock(SerialInventorySelectionSupport.class);
        reservationSupport = mock(SerialReservationSupport.class);
        serialTransactionRepository = mock(SerialTransactionRepo.class);
        serialInventoryRepository = mock(SerialInventoryRepo.class);
        customRepository = mock(SerialInventoryCustomRepo.class);
        draftService = new TransferSerialHandler(
                planningService, selectionService, new SerialTransactionSupport(
                        mock(com.xdp.inv.repository.InvTransactionRepo.class),
                        mock(MdInventoryCatalog.class)),
                reservationSupport, serialTransactionRepository,
                serialInventoryRepository, customRepository, mock(EntityManager.class));
        approvalService = draftService;
    }

    @Test
    void taoDraftNhieuCapLotChiChonTonVaGhiReservationTheoBatchMotLan() {
        TransferPair first = pair(1L, 2L, 11L, 21L, 1);
        TransferPair second = pair(3L, 4L, 12L, 22L, 1);
        SerialInventory firstInventory = inventory(101L, 201L, first.source());
        SerialInventory secondInventory = inventory(102L, 202L, second.source());
        when(planningService.load(CONTEXT, HEADER_ID))
                .thenReturn(new TransferPlan(List.of(first, second)));
        when(selectionService.selectByLots(
                CONTEXT, List.of(first.source(), second.source())))
                .thenReturn(Map.of(
                        first.source().getId(), List.of(firstInventory),
                        second.source().getId(), List.of(secondInventory)));

        draftService.create(CONTEXT, HEADER_ID);

        verify(reservationSupport, times(1)).release(CONTEXT, HEADER_ID);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SerialTransaction>> captor = ArgumentCaptor.forClass(List.class);
        verify(reservationSupport, times(1)).reserveOutbound(eq(CONTEXT), captor.capture());
        assertThat(captor.getValue()).hasSize(2);
        assertThat(captor.getValue()).extracting(SerialTransaction::getSerialId)
                .containsExactly(201L, 202L);
        assertThat(captor.getValue()).allSatisfy(history -> {
            assertThat(history.getHeaderId()).isEqualTo(HEADER_ID);
            assertThat(history.getState()).isEqualTo("DRAFT");
            assertThat(history.getToWarehouseId()).isNotNull();
        });
    }

    @Test
    void importDieuChuyenGiuDungDanhSachSerialDichDanh() {
        TransferPair pair = pair(1L, 2L, 11L, 21L, 1);
        SerialInventory inventory = inventory(101L, 201L, pair.source());
        SerialDTO requested = SerialDTO.builder().serialCode("SN-001")
                .transactionCheckId(11L).build();
        when(planningService.load(CONTEXT, HEADER_ID))
                .thenReturn(new TransferPlan(List.of(pair)));
        when(selectionService.selectRequestedByTransferLots(
                CONTEXT, List.of(pair.source()), List.of(requested)))
                .thenReturn(Map.of(pair.source().getId(), List.of(inventory)));
        InvHeaderDTO header = InvHeaderDTO.builder().id(HEADER_ID)
                .transaction("TRANSFER").serials(List.of(requested)).build();

        draftService.handle(new SerialCommand(
                CONTEXT, header, SerialOperation.TRANSFER, SerialAction.CREATE));

        verify(selectionService).selectRequestedByTransferLots(
                CONTEXT, List.of(pair.source()), List.of(requested));
        verify(selectionService, never()).selectByLots(CONTEXT, List.of(pair.source()));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SerialTransaction>> captor = ArgumentCaptor.forClass(List.class);
        verify(reservationSupport).reserveOutbound(eq(CONTEXT), captor.capture());
        assertThat(captor.getValue()).singleElement()
                .satisfies(value -> assertThat(value.getSerialId()).isEqualTo(201L));
    }

    @Test
    void capNhatDieuChuyenLapLaiKeHoachVaGhiDungDichMoi() {
        TransferPair changedPair = pair(1L, 2L, 11L, 99L, 1);
        SerialInventory inventory = inventory(101L, 201L, changedPair.source());
        when(planningService.load(CONTEXT, HEADER_ID))
                .thenReturn(new TransferPlan(List.of(changedPair)));
        when(selectionService.selectByLots(CONTEXT, List.of(changedPair.source())))
                .thenReturn(Map.of(changedPair.source().getId(), List.of(inventory)));

        draftService.update(CONTEXT, HEADER_ID);

        verify(reservationSupport, times(1)).release(CONTEXT, HEADER_ID);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SerialTransaction>> captor = ArgumentCaptor.forClass(List.class);
        verify(reservationSupport).reserveOutbound(eq(CONTEXT), captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(reservation -> {
            assertThat(reservation.getSerialId()).isEqualTo(201L);
            assertThat(reservation.getToWarehouseId()).isEqualTo(99L);
            assertThat(reservation.getState()).isEqualTo("DRAFT");
        });
        verifyNoInventoryWrite();
    }

    @Test
    void huyDraftChiNhaReservationKhongDoiTon() {
        draftService.cancel(CONTEXT, HEADER_ID);

        verify(reservationSupport).release(CONTEXT, HEADER_ID);
        verifyNoInventoryWrite();
    }

    @Test
    void callbackDuyetLapKhongDiChuyenSerialLanHai() {
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "ACTIVE"))
                .thenReturn(List.of(SerialTransaction.builder().id(1L).build()));

        approvalService.approve(CONTEXT, HEADER_ID);

        verify(planningService, never()).loadForExecution(
                eq(CONTEXT), eq(HEADER_ID), org.mockito.ArgumentMatchers.anySet());
        verifyNoInventoryWrite();
    }

    @Test
    void duyetDungReservationHienTaiVaDiChuyenMotNghinSerialBangHaiBatch() {
        List<TransferPair> pairs = new ArrayList<>();
        List<SerialTransaction> reservations = new ArrayList<>();
        List<SerialInventory> inventories = new ArrayList<>();
        IntStream.range(0, 1_000).forEach(index -> {
            TransferPair pair = pair(
                    10_000L + index * 2L, 10_001L + index * 2L,
                    20_000L + index, 30_000L + index, 1);
            long serialId = 40_000L + index;
            pairs.add(pair);
            reservations.add(reservation(50_000L + index, serialId, pair));
            inventories.add(inventory(60_000L + index, serialId, pair.source()));
        });
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of());
        when(planningService.loadForExecution(
                eq(CONTEXT), eq(HEADER_ID), org.mockito.ArgumentMatchers.anySet()))
                .thenReturn(new TransferPlan(pairs));
        when(reservationSupport.loadDrafts(COMPANY_ID, HEADER_ID)).thenReturn(reservations);
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                eq(COMPANY_ID), org.mockito.ArgumentMatchers.anySet()))
                .thenReturn(inventories);
        when(customRepository.moveAvailableInventories(eq(CONTEXT), anyList()))
                .thenReturn(1_000);
        when(customRepository.activateSerialTransactions(eq(CONTEXT), anyList()))
                .thenReturn(1_000);

        approvalService.approve(CONTEXT, HEADER_ID);

        verify(reservationSupport, times(1)).loadDrafts(COMPANY_ID, HEADER_ID);
        verify(serialInventoryRepository, times(1))
                .findByCompanyIdAndSerialIdIn(eq(COMPANY_ID),
                        org.mockito.ArgumentMatchers.anySet());
        verify(customRepository, times(1))
                .moveAvailableInventories(eq(CONTEXT), anyList());
        verify(customRepository, times(1))
                .activateSerialTransactions(CONTEXT, reservations);
        verify(reservationSupport, never()).release(CONTEXT, HEADER_ID);
    }

    @Test
    void duyetBiChanNeuReservationKhongConKhopChungTu() {
        TransferPair pair = pair(1L, 2L, 11L, 21L, 2);
        SerialTransaction reservation = reservation(1L, 201L, pair);
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of());
        when(planningService.loadForExecution(
                eq(CONTEXT), eq(HEADER_ID), org.mockito.ArgumentMatchers.anySet()))
                .thenReturn(new TransferPlan(List.of(pair)));
        when(reservationSupport.loadDrafts(COMPANY_ID, HEADER_ID))
                .thenReturn(List.of(reservation));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                COMPANY_ID, Set.of(201L)))
                .thenReturn(List.of(inventory(101L, 201L, pair.source())));

        assertCode(ValidationCode.serial_validate_transfer_reservation_mismatch,
                () -> approvalService.approve(CONTEXT, HEADER_ID));

        verifyNoInventoryWrite();
    }

    @Test
    void duyetRollbackNeuTonDaBiLuongKhacDiChuyen() {
        TransferPair pair = pair(1L, 2L, 11L, 21L, 1);
        SerialTransaction reservation = reservation(1L, 201L, pair);
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of());
        when(planningService.loadForExecution(
                eq(CONTEXT), eq(HEADER_ID), org.mockito.ArgumentMatchers.anySet()))
                .thenReturn(new TransferPlan(List.of(pair)));
        when(reservationSupport.loadDrafts(COMPANY_ID, HEADER_ID))
                .thenReturn(List.of(reservation));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                COMPANY_ID, Set.of(201L)))
                .thenReturn(List.of(inventory(101L, 201L, pair.source())));
        when(customRepository.moveAvailableInventories(eq(CONTEXT), anyList()))
                .thenReturn(0);

        assertCode(ValidationCode.serial_validate_inventory_position_changed,
                () -> approvalService.approve(CONTEXT, HEADER_ID));

        verify(customRepository, never())
                .activateSerialTransactions(eq(CONTEXT), anyList());
    }

    private TransferPair pair(
            Long sourceId,
            Long targetId,
            Long transactionId,
            Long targetWarehouseId,
            int quantity
    ) {
        LotTransaction source = LotTransaction.builder()
                .id(sourceId).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
                .invTransactionId(transactionId).itemId(ITEM_ID)
                .lotId(40L).siteId(10L).warehouseId(20L).locationId(30L)
                .quantity(BigDecimal.valueOf(quantity)).refCode("PAIR-" + sourceId)
                .refType("source").build();
        LotTransaction target = LotTransaction.builder()
                .id(targetId).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
                .invTransactionId(transactionId).itemId(ITEM_ID)
                .lotId(41L).siteId(11L).warehouseId(targetWarehouseId).locationId(31L)
                .quantity(BigDecimal.valueOf(quantity)).refCode("PAIR-" + sourceId)
                .refType("target").build();
        return new TransferPair(source, target, quantity);
    }

    private SerialInventory inventory(Long id, Long serialId, LotTransaction source) {
        return SerialInventory.builder()
                .id(id).companyId(COMPANY_ID).serialId(serialId).itemId(ITEM_ID)
                .lotId(source.getLotId()).siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId()).locationId(source.getLocationId())
                .quantity(BigDecimal.ONE).state("AVAILABLE").build();
    }

    private SerialTransaction reservation(
            Long id,
            Long serialId,
            TransferPair pair
    ) {
        return SerialTransaction.builder()
                .id(id).companyId(COMPANY_ID).headerId(HEADER_ID)
                .transactionId(pair.source().getInvTransactionId()).itemId(ITEM_ID)
                .serialId(serialId).quantity(BigDecimal.ONE)
                .lotId(pair.source().getLotId()).siteId(pair.source().getSiteId())
                .warehouseId(pair.source().getWarehouseId())
                .locationId(pair.source().getLocationId())
                .toLotId(pair.target().getLotId()).toSiteId(pair.target().getSiteId())
                .toWarehouseId(pair.target().getWarehouseId())
                .toLocationId(pair.target().getLocationId()).state("DRAFT").build();
    }

    private void verifyNoInventoryWrite() {
        verify(customRepository, never()).moveAvailableInventories(eq(CONTEXT), anyList());
        verify(customRepository, never()).activateSerialTransactions(eq(CONTEXT), anyList());
    }

    private void assertCode(ValidationCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code.getCode(), exception.getCode());
    }
}
