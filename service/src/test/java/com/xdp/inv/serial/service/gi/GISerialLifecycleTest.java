package com.xdp.inv.serial.service.gi;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.service.support.SerialInventorySelectionService;
import com.xdp.inv.serial.service.support.SerialDocumentReversalSupport;
import com.xdp.inv.serial.service.support.SerialReservationSupport;
import com.xdp.inv.serial.service.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GISerialLifecycleTest {

    private static final Long COMPANY_ID = 137L;
    private static final Long HEADER_ID = 100L;
    private static final Long TRANSACTION_ID = 200L;
    private static final Long ITEM_ID = 300L;
    private static final RequestContext CONTEXT = RequestContext.of(COMPANY_ID, "test");

    @Mock SerialInventorySelectionService selectionService;
    @Mock SerialTransactionSupport transactionSupport;
    @Mock InvHeaderRepo headerRepository;
    @Mock InvTransactionRepo transactionRepository;
    @Mock ItemRepo itemRepository;
    @Mock LotTransactionRepo lotTransactionRepository;
    @Mock SerialRepo serialRepository;
    @Mock InvTransactionSerialRepo transactionSerialRepository;
    @Mock SerialInventoryRepo serialInventoryRepository;
    @Mock SerialInventoryCustomRepo customRepository;

    GISerialDraftService draftService;
    GISerialApprovalService approvalService;
    GISerialReversalService reversalService;

    @BeforeEach
    void setUp() {
        SerialReservationSupport reservationSupport = new SerialReservationSupport(
                transactionSerialRepository, customRepository);
        draftService = new GISerialDraftService(
                selectionService, transactionSupport, reservationSupport);
        approvalService = new GISerialApprovalService(
                selectionService, transactionSupport, reservationSupport,
                serialInventoryRepository, customRepository);
        SerialDocumentReversalSupport reversalSupport = new SerialDocumentReversalSupport(
                transactionSupport, headerRepository, transactionRepository, itemRepository,
                serialRepository, transactionSerialRepository, serialInventoryRepository);
        reversalService = new GISerialReversalService(reversalSupport, customRepository);
    }

    @Test
    void taoDraftChiGhiReservationVaKhongXoaTon() {
        InvTransaction transaction = transaction(TRANSACTION_ID);
        Item item = item(true);
        SerialInventory inventory = inventory(501L, 601L);
        stubSelection(List.of(transaction), Map.of(ITEM_ID, item),
                Map.of(TRANSACTION_ID, List.of(inventory)));

        draftService.create(CONTEXT, HEADER_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InvTransactionSerial>> captor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertTransactionSerials(eq(CONTEXT), captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(history -> {
            assertThat(history.getSerialId()).isEqualTo(601L);
            assertThat(history.getTransactionId()).isEqualTo(TRANSACTION_ID);
            assertThat(history.getState()).isEqualTo("DRAFT");
        });
        verify(customRepository, never()).deleteAvailableAtPositions(eq(CONTEXT), anyList());
    }

    @Test
    void itemKhongQuanLySerialKhongTaoReservation() {
        InvTransaction transaction = transaction(TRANSACTION_ID);
        Item item = item(false);
        stubSelection(List.of(transaction), Map.of(ITEM_ID, item), Map.of());

        draftService.create(CONTEXT, HEADER_ID);

        verify(customRepository, never()).insertTransactionSerials(eq(CONTEXT), anyList());
    }

    @Test
    void raceKhiTaoReservationTraMaLoiSerialChuan() {
        InvTransaction transaction = transaction(TRANSACTION_ID);
        Item item = item(true);
        stubSelection(List.of(transaction), Map.of(ITEM_ID, item),
                Map.of(TRANSACTION_ID, List.of(inventory(501L, 601L))));
        doThrow(new DataIntegrityViolationException("duplicate reservation"))
                .when(customRepository).insertTransactionSerials(eq(CONTEXT), anyList());

        assertCode(
                ValidationCode.serial_validate_reservation_conflict,
                () -> draftService.create(CONTEXT, HEADER_ID));
    }

    @Test
    void capNhatDraftXoaReservationCuMotLanRoiLapLaiKeHoach() {
        InvTransaction transaction = transaction(TRANSACTION_ID);
        Item item = item(true);
        stubSelection(List.of(transaction), Map.of(ITEM_ID, item),
                Map.of(TRANSACTION_ID, List.of(inventory(501L, 601L))));

        draftService.update(CONTEXT, HEADER_ID);

        verify(transactionSerialRepository, times(1))
                .deleteByCompanyIdAndHeaderIdAndState(COMPANY_ID, HEADER_ID, "DRAFT");
        verify(customRepository, times(1)).insertTransactionSerials(eq(CONTEXT), anyList());
    }

    @Test
    void duyetMotNghinSerialChiXoaTonVaGhiHistoryTheoHaiBatch() {
        List<InvTransaction> transactions = IntStream.range(0, 1_000)
                .mapToObj(index -> transaction(10_000L + index)).toList();
        Map<Long, List<SerialInventory>> inventoryByTransaction = new HashMap<>();
        for (InvTransaction transaction : transactions) {
            inventoryByTransaction.put(transaction.getId(), List.of(inventory(
                    20_000L + transaction.getId(), 30_000L + transaction.getId())));
        }
        stubSelection(transactions, Map.of(ITEM_ID, item(true)), inventoryByTransaction);
        List<InvTransactionSerial> reservations = transactions.stream()
                .map(transaction -> draftHistory(
                        transaction.getId(), 30_000L + transaction.getId()))
                .toList();
        List<SerialInventory> inventories = inventoryByTransaction.values().stream()
                .flatMap(List::stream).toList();
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(reservations);
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                eq(COMPANY_ID), org.mockito.ArgumentMatchers.anySet()))
                .thenReturn(inventories);
        when(selectionService.selectReservedByTransactions(
                CONTEXT, transactions, Map.of(ITEM_ID, item(true)), reservations, inventories))
                .thenReturn(inventoryByTransaction);
        when(customRepository.deleteAvailableAtPositions(eq(CONTEXT), anyList()))
                .thenReturn(1_000);

        approvalService.approve(CONTEXT, HEADER_ID);

        verify(transactionSerialRepository, times(1))
                .deleteByCompanyIdAndHeaderIdAndState(COMPANY_ID, HEADER_ID, "DRAFT");
        verify(customRepository, times(1)).deleteAvailableAtPositions(eq(CONTEXT), anyList());
        verify(customRepository, times(1)).insertTransactionSerials(eq(CONTEXT), anyList());
    }

    @Test
    void duyetBiChanNeuTonSerialDaBiLuongKhacThayDoi() {
        InvTransaction transaction = transaction(TRANSACTION_ID);
        Item item = item(true);
        stubSelection(List.of(transaction), Map.of(ITEM_ID, item),
                Map.of(TRANSACTION_ID, List.of(inventory(501L, 601L))));
        InvTransactionSerial reservation = draftHistory(TRANSACTION_ID, 601L);
        SerialInventory inventory = inventory(501L, 601L);
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(List.of(reservation));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                COMPANY_ID, Set.of(601L))).thenReturn(List.of(inventory));
        when(selectionService.selectReservedByTransactions(
                CONTEXT, List.of(transaction), Map.of(ITEM_ID, item),
                List.of(reservation), List.of(inventory)))
                .thenReturn(Map.of(TRANSACTION_ID, List.of(inventory)));
        when(customRepository.deleteAvailableAtPositions(eq(CONTEXT), anyList())).thenReturn(0);

        assertCode(
                ValidationCode.serial_validate_inventory_position_changed,
                () -> approvalService.approve(CONTEXT, HEADER_ID));

        verify(customRepository, never()).insertTransactionSerials(eq(CONTEXT), anyList());
    }

    @Test
    void huyChungTuXuatKhoKhoiPhucTonVaGhiHistoryDaoTheoBatch() {
        InvHeaderDTO cancelHeader = cancelHeader();
        InvTransactionSerial sourceHistory = activeHistory();
        stubReversal(cancelHeader, sourceHistory);
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                COMPANY_ID, Set.of(601L))).thenReturn(List.of());

        reversalService.reverse(CONTEXT, List.of(cancelHeader));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SerialInventory>> inventoryCaptor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertInventories(eq(CONTEXT), inventoryCaptor.capture());
        assertThat(inventoryCaptor.getValue()).singleElement().satisfies(restored -> {
            assertThat(restored.getSerialId()).isEqualTo(601L);
            assertThat(restored.getState()).isEqualTo("AVAILABLE");
            assertThat(restored.getQuantity()).isEqualByComparingTo(BigDecimal.ONE);
        });
        verify(customRepository).insertTransactionSerials(eq(CONTEXT), anyList());
    }

    @Test
    void huyChungTuXuatKhoBiChanNeuSerialDaCoTrongTon() {
        InvHeaderDTO cancelHeader = cancelHeader();
        stubReversal(cancelHeader, activeHistory());
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                COMPANY_ID, Set.of(601L))).thenReturn(List.of(inventory(501L, 601L)));

        assertCode(
                ValidationCode.serial_validate_cancel_inventory_exists,
                () -> reversalService.reverse(CONTEXT, List.of(cancelHeader)));

        verify(customRepository, never()).insertInventories(eq(CONTEXT), anyList());
        verify(customRepository, never()).insertTransactionSerials(eq(CONTEXT), anyList());
    }

    @Test
    void raceKhiKhoiPhucTonDuocChuyenThanhLoiNghiepVu() {
        InvHeaderDTO cancelHeader = cancelHeader();
        stubReversal(cancelHeader, activeHistory());
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                COMPANY_ID, Set.of(601L))).thenReturn(List.of());
        doThrow(new DataIntegrityViolationException("duplicate inventory"))
                .when(customRepository).insertInventories(eq(CONTEXT), anyList());

        assertCode(
                ValidationCode.serial_validate_cancel_inventory_exists,
                () -> reversalService.reverse(CONTEXT, List.of(cancelHeader)));

        verify(customRepository, never()).insertTransactionSerials(eq(CONTEXT), anyList());
    }

    private void stubSelection(
            List<InvTransaction> transactions,
            Map<Long, Item> itemById,
            Map<Long, List<SerialInventory>> inventoryByTransaction
    ) {
        when(transactionSupport.loadTransactions(COMPANY_ID, HEADER_ID)).thenReturn(transactions);
        when(transactionSupport.loadItems(COMPANY_ID, transactions)).thenReturn(itemById);
        lenient().when(selectionService.selectByTransactions(CONTEXT, transactions, itemById))
                .thenReturn(inventoryByTransaction);
        for (InvTransaction transaction : transactions) {
            when(transactionSupport.requireItem(transaction, itemById))
                    .thenReturn(itemById.get(transaction.getItemId()));
        }
    }

    private void stubReversal(
            InvHeaderDTO cancelHeader,
            InvTransactionSerial sourceHistory
    ) {
        InvHeader sourceHeader = InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID)
                .code(cancelHeader.getRefCode()).transaction("GI").build();
        InvTransaction sourceTransaction = transaction(TRANSACTION_ID);
        InvTransaction cancelTransaction = transaction(901L);
        cancelTransaction.setInvHeaderId(cancelHeader.getId());
        cancelTransaction.setRefId(TRANSACTION_ID);
        Item item = item(true);
        when(headerRepository.findAllByCompanyIdAndCodeIn(
                COMPANY_ID, Set.of(cancelHeader.getRefCode()))).thenReturn(List.of(sourceHeader));
        when(transactionRepository.findByCompanyIdAndInvHeaderIdIn(
                COMPANY_ID, Set.of(HEADER_ID))).thenReturn(List.of(sourceTransaction));
        when(itemRepository.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
                .thenReturn(List.of(item));
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdInAndState(
                COMPANY_ID, Set.of(HEADER_ID), "ACTIVE")).thenReturn(List.of(sourceHistory));
        when(transactionSupport.requireItem(sourceTransaction, Map.of(ITEM_ID, item)))
                .thenReturn(item);
        when(transactionSupport.requireQuantity(BigDecimal.ONE)).thenReturn(1);
        when(serialRepository.countByCompanyIdAndIdInAndState(
                COMPANY_ID, Set.of(601L), "ACTIVE")).thenReturn(1L);
        when(transactionRepository.findByCompanyIdAndInvHeaderIdIn(
                COMPANY_ID, Set.of(cancelHeader.getId()))).thenReturn(List.of(cancelTransaction));
    }

    private InvHeaderDTO cancelHeader() {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(900L);
        header.setRefCode("GI-001");
        return header;
    }

    private InvTransaction transaction(Long id) {
        return InvTransaction.builder()
                .id(id).companyId(COMPANY_ID).invHeaderId(HEADER_ID).itemId(ITEM_ID)
                .siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.ONE).build();
    }

    private Item item(boolean serialRequired) {
        return Item.builder().id(ITEM_ID).companyId(COMPANY_ID)
                .code("PHONE-01").serialRequired(serialRequired).build();
    }

    private SerialInventory inventory(Long id, Long serialId) {
        return SerialInventory.builder()
                .id(id).companyId(COMPANY_ID).serialId(serialId).itemId(ITEM_ID)
                .siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.ONE).state("AVAILABLE").build();
    }

    private InvTransactionSerial activeHistory() {
        return InvTransactionSerial.builder()
                .id(701L).companyId(COMPANY_ID).headerId(HEADER_ID)
                .transactionId(TRANSACTION_ID).serialId(601L).itemId(ITEM_ID)
                .siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.ONE).state("ACTIVE").build();
    }

    private InvTransactionSerial draftHistory(Long transactionId, Long serialId) {
        return InvTransactionSerial.builder()
                .id(serialId + 10_000L).companyId(COMPANY_ID).headerId(HEADER_ID)
                .transactionId(transactionId).serialId(serialId).itemId(ITEM_ID)
                .siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.ONE).state("DRAFT").build();
    }

    private void assertCode(ValidationCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code.getCode(), exception.getCode());
    }
}
