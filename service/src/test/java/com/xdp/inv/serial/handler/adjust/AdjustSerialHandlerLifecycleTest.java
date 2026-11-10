package com.xdp.inv.serial.handler.adjust;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.support.SupplierSerialSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdjustSerialHandlerLifecycleTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");
    private static final Long HEADER_ID = 100L;

    @Test
    void auditTangTaoDuHaiSerialSystemBangMotLanCapMaVaHaiBatch() {
        SerialTransactionSupport transactionSupport = mock(SerialTransactionSupport.class);
        SerialInventoryCustomRepo customRepository = mock(SerialInventoryCustomRepo.class);
        SerialReservationSupport reservationSupport = mock(SerialReservationSupport.class);
        SerialCodeGenerationSupport generationSupport = mock(SerialCodeGenerationSupport.class);
        SupplierSerialSupport supplierSupport = mock(SupplierSerialSupport.class);
        InvTransaction transaction = transaction();
        ItemDTO item = item();
        Map<Long, ItemDTO> itemById = Map.of(item.getId(), item);
        when(transactionSupport.loadTransactions(137L, HEADER_ID))
                .thenReturn(List.of(transaction));
        when(transactionSupport.loadItems(any(), eq(List.of(transaction)))).thenReturn(itemById);
        when(transactionSupport.requireItem(transaction, itemById)).thenReturn(item);
        when(transactionSupport.requireQuantity(BigDecimal.valueOf(2))).thenReturn(2);
        when(generationSupport.generate(CONTEXT, 2))
                .thenReturn(List.of("SN-0001", "SN-0002"));
        AdjustInSerialHandler handler = new AdjustInSerialHandler(
                transactionSupport, mock(InvTransactionRepo.class), mock(SerialRepo.class),
                mock(SerialTransactionRepo.class), customRepository, reservationSupport,
                generationSupport, mock(EntityManager.class), supplierSupport);

        handler.create(CONTEXT, HEADER_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> serialCaptor = ArgumentCaptor.forClass(List.class);
        verify(generationSupport, times(1)).generate(CONTEXT, 2);
        verify(customRepository, times(1)).insertSerials(eq(CONTEXT), serialCaptor.capture());
        verify(reservationSupport, times(1)).reserve(eq(CONTEXT), anyList());
        verify(supplierSupport, times(1)).claimAvailable(
                CONTEXT, List.of(transaction), itemById);
        assertThat(serialCaptor.getValue())
                .extracting(Serial::getSerialCode)
                .containsExactly("SN-0001", "SN-0002");
    }

    @Test
    void auditGiamTaoReservationVaDuyetBangBulkKhongChonLaiSerial() {
        SerialInventorySelectionSupport selectionSupport =
                mock(SerialInventorySelectionSupport.class);
        SerialTransactionSupport transactionSupport = mock(SerialTransactionSupport.class);
        SerialReservationSupport reservationSupport = mock(SerialReservationSupport.class);
        SerialInventoryRepo inventoryRepository = mock(SerialInventoryRepo.class);
        SerialInventoryCustomRepo customRepository = mock(SerialInventoryCustomRepo.class);
        InvTransaction transaction = transaction();
        ItemDTO item = item();
        Map<Long, ItemDTO> itemById = Map.of(item.getId(), item);
        List<SerialInventory> inventories = List.of(inventory(501L), inventory(502L));
        when(transactionSupport.loadTransactions(137L, HEADER_ID))
                .thenReturn(List.of(transaction));
        when(transactionSupport.loadItems(any(), eq(List.of(transaction)))).thenReturn(itemById);
        when(transactionSupport.requireItem(transaction, itemById)).thenReturn(item);
        when(selectionSupport.selectByTransactions(
                CONTEXT, List.of(transaction), itemById))
                .thenReturn(Map.of(transaction.getId(), inventories));
        AdjustOutSerialHandler handler = new AdjustOutSerialHandler(
                selectionSupport, transactionSupport, reservationSupport,
                inventoryRepository, customRepository);

        handler.create(CONTEXT, HEADER_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SerialTransaction>> reservationCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(reservationSupport).reserveOutbound(eq(CONTEXT), reservationCaptor.capture());
        assertThat(reservationCaptor.getValue()).hasSize(2);

        List<SerialTransaction> reservations = reservationCaptor.getValue();
        Set<Long> serialIds = Set.of(501L, 502L);
        when(reservationSupport.loadDrafts(137L, HEADER_ID)).thenReturn(reservations);
        when(inventoryRepository.findByCompanyIdAndSerialIdIn(137L, serialIds))
                .thenReturn(inventories);
        when(selectionSupport.selectReservedByTransactions(
                CONTEXT, List.of(transaction), itemById, reservations, inventories))
                .thenReturn(Map.of(transaction.getId(), inventories));
        when(customRepository.deleteAvailableAtPositions(CONTEXT, inventories))
                .thenReturn(2);

        handler.approve(CONTEXT, HEADER_ID);

        verify(selectionSupport, times(1)).selectReservedByTransactions(
                CONTEXT, List.of(transaction), itemById, reservations, inventories);
        verify(customRepository, times(1)).deleteAvailableAtPositions(CONTEXT, inventories);
        verify(reservationSupport, times(1)).release(CONTEXT, HEADER_ID);
        verify(customRepository, times(1)).insertSerialTransactions(eq(CONTEXT), anyList());
    }

    @Test
    void auditGiamCoDanhSachChiGiuDungSerialVatLyCallerGui() {
        SerialInventorySelectionSupport selectionSupport =
                mock(SerialInventorySelectionSupport.class);
        SerialTransactionSupport transactionSupport = mock(SerialTransactionSupport.class);
        SerialReservationSupport reservationSupport = mock(SerialReservationSupport.class);
        InvTransaction transaction = transaction();
        ItemDTO item = item();
        Map<Long, ItemDTO> itemById = Map.of(item.getId(), item);
        List<SerialDTO> requested = List.of(
                SerialDTO.builder().serialCode("SN-0001").build(),
                SerialDTO.builder().serialCode("SN-0002").build());
        List<SerialInventory> selected = List.of(inventory(501L), inventory(502L));
        when(transactionSupport.loadTransactions(137L, HEADER_ID))
                .thenReturn(List.of(transaction));
        when(transactionSupport.loadItems(any(), eq(List.of(transaction)))).thenReturn(itemById);
        when(transactionSupport.requireItem(transaction, itemById)).thenReturn(item);
        when(selectionSupport.selectRequestedByTransactions(
                CONTEXT, List.of(transaction), itemById, requested))
                .thenReturn(Map.of(transaction.getId(), selected));
        AdjustOutSerialHandler handler = new AdjustOutSerialHandler(
                selectionSupport, transactionSupport, reservationSupport,
                mock(SerialInventoryRepo.class), mock(SerialInventoryCustomRepo.class));
        InvHeaderDTO header = InvHeaderDTO.builder().id(HEADER_ID).type("AUDIT")
                .transaction("ADJ-OUT").serials(requested).build();

        handler.handle(new SerialCommand(
                CONTEXT, header, SerialOperation.ADJ_OUT, SerialAction.CREATE));

        verify(selectionSupport).selectRequestedByTransactions(
                CONTEXT, List.of(transaction), itemById, requested);
        verify(selectionSupport, org.mockito.Mockito.never()).selectByTransactions(
                CONTEXT, List.of(transaction), itemById);
        verify(reservationSupport).reserveOutbound(eq(CONTEXT), anyList());
    }

    private InvTransaction transaction() {
        return InvTransaction.builder()
                .id(200L).companyId(137L).invHeaderId(HEADER_ID)
                .itemId(300L).siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.valueOf(2)).build();
    }

    private ItemDTO item() {
        return ItemDTO.builder().id(300L).companyId(137L).code("PHONE-01")
                .serialRequired(true).serialSupplierRequired(false)
                .build();
    }

    private SerialInventory inventory(Long serialId) {
        return SerialInventory.builder()
                .id(1_000L + serialId).companyId(137L).serialId(serialId).itemId(300L)
                .siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.ONE).state("AVAILABLE").build();
    }
}
