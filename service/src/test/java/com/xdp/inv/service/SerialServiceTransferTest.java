package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.service.support.SequenceService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialServiceTransferTest {

    private static final Long COMPANY_ID = 137L;
    private static final Long HEADER_ID = 100L;
    private static final Long TRANSACTION_ID = 200L;
    private static final Long ITEM_ID = 300L;
    private static final RequestContext CONTEXT = RequestContext.of(COMPANY_ID, "test");

    @Mock InvTransactionRepo transactionRepository;
    @Mock SerialRepo serialRepository;
    @Mock InvTransactionSerialRepo transactionSerialRepository;
    @Mock SerialInventoryRepo serialInventoryRepository;
    @Mock SequenceService sequenceService;
    @Mock ItemRepo itemRepo;
    @Mock LotTransactionRepo lotTransactionRepo;
    @Mock InvHeaderRepo invHeaderRepo;

    @InjectMocks SerialService service;

    @Test
    void draftSkipsItemThatDoesNotRequireSerial() {
        stubTransfer(false, pair("PAIR-1", 1L, 11L, 21L, 31L, "source"),
                pair("PAIR-1", 0L, 12L, 22L, 32L, "target"));

        service.createTransferSerialDraft(CONTEXT, HEADER_ID);

        verify(transactionSerialRepository).deleteByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT");
        verify(serialInventoryRepository, never())
                .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndLocationIdAndStateOrderByIdAsc(
                        COMPANY_ID, ITEM_ID, 1L, 11L, 21L, 31L, "AVAILABLE");
        verify(transactionSerialRepository, never()).saveAll(anyList());
    }

    @Test
    void approvedSupportsMultipleLotPairsAndKeepsTransactionAndLocations() {
        LotTransaction sourceOne = pair("PAIR-1", 1L, 11L, 21L, 31L, "source");
        LotTransaction targetOne = pair("PAIR-1", 101L, 12L, 22L, 32L, "target");
        LotTransaction sourceTwo = pair("PAIR-2", 2L, 11L, 21L, 33L, "source");
        LotTransaction targetTwo = pair("PAIR-2", 102L, 12L, 22L, 34L, "target");
        stubTransfer(true, sourceOne, targetOne, sourceTwo, targetTwo);
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of());
        SerialInventory first = inventory(501L, 601L, 1L, 11L, 21L, 31L);
        SerialInventory second = inventory(502L, 602L, 2L, 11L, 21L, 33L);
        when(serialInventoryRepository
                .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndLocationIdAndStateOrderByIdAsc(
                        COMPANY_ID, ITEM_ID, 1L, 11L, 21L, 31L, "AVAILABLE"))
                .thenReturn(List.of(first));
        when(serialInventoryRepository
                .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndLocationIdAndStateOrderByIdAsc(
                        COMPANY_ID, ITEM_ID, 2L, 11L, 21L, 33L, "AVAILABLE"))
                .thenReturn(List.of(second));

        service.createTransferSerialApproved(CONTEXT, HEADER_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InvTransactionSerial>> captor = ArgumentCaptor.forClass(List.class);
        verify(transactionSerialRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(2).allSatisfy(row -> {
            assertThat(row.getHeaderId()).isEqualTo(HEADER_ID);
            assertThat(row.getTransactionId()).isEqualTo(TRANSACTION_ID);
            assertThat(row.getState()).isEqualTo("ACTIVE");
        });
        assertThat(first.getLotId()).isEqualTo(101L);
        assertThat(first.getLocationId()).isEqualTo(32L);
        assertThat(second.getLotId()).isEqualTo(102L);
        assertThat(second.getLocationId()).isEqualTo(34L);
    }

    @Test
    void draftRejectsWhenSerialInventoryIsNotEnough() {
        stubTransfer(true, pair("PAIR-1", 1L, 11L, 21L, 31L, "source"),
                pair("PAIR-1", 101L, 12L, 22L, 32L, "target"));
        when(serialInventoryRepository
                .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndLocationIdAndStateOrderByIdAsc(
                        COMPANY_ID, ITEM_ID, 1L, 11L, 21L, 31L, "AVAILABLE"))
                .thenReturn(List.of());

        assertValidationCode(
                ValidationCode.serial_validate_not_enough_inventory,
                () -> service.createTransferSerialDraft(CONTEXT, HEADER_ID));
    }

    @Test
    void draftDoesNotReuseSerialReservedByAnotherDocument() {
        stubTransfer(true, pair("PAIR-1", 1L, 11L, 21L, 31L, "source"),
                pair("PAIR-1", 101L, 12L, 22L, 32L, "target"));
        SerialInventory reserved = inventory(501L, 601L, 1L, 11L, 21L, 31L);
        SerialInventory available = inventory(502L, 602L, 1L, 11L, 21L, 31L);
        when(serialInventoryRepository
                .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndLocationIdAndStateOrderByIdAsc(
                        COMPANY_ID, ITEM_ID, 1L, 11L, 21L, 31L, "AVAILABLE"))
                .thenReturn(List.of(reserved, available));
        when(transactionSerialRepository.findSerialIdsByCompanyIdAndState(COMPANY_ID, "DRAFT"))
                .thenReturn(List.of(601L));

        service.createTransferSerialDraft(CONTEXT, HEADER_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InvTransactionSerial>> captor = ArgumentCaptor.forClass(List.class);
        verify(transactionSerialRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).extracting(InvTransactionSerial::getSerialId)
                .containsExactly(602L);
    }

    @Test
    void duplicateApprovalIsIdempotent() {
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of(new InvTransactionSerial()));

        service.createTransferSerialApproved(CONTEXT, HEADER_ID);

        verify(transactionSerialRepository, never())
                .deleteByCompanyIdAndHeaderIdAndState(COMPANY_ID, HEADER_ID, "DRAFT");
        verify(lotTransactionRepo, never()).findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID);
    }

    @Test
    void cancelDraftDeletesSerialReservations() {
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT"))
                .thenReturn(List.of(InvTransactionSerial.builder().serialId(601L).build()));

        service.cancelTransferSerialDraft(CONTEXT, HEADER_ID);

        verify(transactionSerialRepository).deleteByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT");
        verify(serialRepository, never()).deleteAllByIdInBatch(anyList());
    }

    @Test
    void cancelGoodsReceiptDraftDeletesGeneratedSerialMasters() {
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT"))
                .thenReturn(List.of(
                        InvTransactionSerial.builder().serialId(601L).build(),
                        InvTransactionSerial.builder().serialId(602L).build()));

        service.cancelSerialDraft(CONTEXT, HEADER_ID, "GR");

        verify(transactionSerialRepository).deleteByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT");
        verify(serialRepository).deleteAllByIdInBatch(List.of(601L, 602L));
    }

    @Test
    void cancelGoodsIssueDraftKeepsSerialMasterAndInventory() {
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT"))
                .thenReturn(List.of(InvTransactionSerial.builder().serialId(601L).build()));

        service.cancelSerialDraft(CONTEXT, HEADER_ID, "GI");

        verify(transactionSerialRepository).deleteByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT");
        verify(serialRepository, never()).deleteAllByIdInBatch(anyList());
        verify(serialInventoryRepository, never()).deleteAllInBatch(anyList());
    }

    @Test
    void cancelApprovedReceiptRemovesInventoryCancelsMasterAndWritesHistory() {
        InvHeaderDTO cancelHeader = cancelHeader(101L, "GR-001");
        InvTransactionSerial sourceSerial = activeSerialHistory();
        InvTransaction cancelTransaction = cancelTransaction(201L);
        SerialInventory inventory = inventory(501L, 601L, 1L, 11L, 21L, 31L);
        Serial serial = Serial.builder().id(601L).companyId(COMPANY_ID).state("ACTIVE").build();
        stubDocumentCancel(cancelHeader, sourceSerial, cancelTransaction);
        when(serialInventoryRepository.findByCompanyIdAndSerialId(COMPANY_ID, 601L))
                .thenReturn(Optional.of(inventory));
        when(serialRepository.findAllById(Set.of(601L))).thenReturn(List.of(serial));

        service.reverseDocumentCancelSerials(CONTEXT, List.of(cancelHeader), "GR");

        verify(serialInventoryRepository).deleteAllInBatch(List.of(inventory));
        assertThat(serial.getState()).isEqualTo("CANCELLED");
        verify(serialRepository).saveAll(List.of(serial));
        assertReverseHistory(101L, 201L, "GR");
    }

    @Test
    void cancelApprovedIssueRestoresInventoryAndWritesHistory() {
        InvHeaderDTO cancelHeader = cancelHeader(101L, "GI-001");
        InvTransactionSerial sourceSerial = activeSerialHistory();
        stubDocumentCancel(cancelHeader, sourceSerial, cancelTransaction(201L));
        when(serialInventoryRepository.findByCompanyIdAndSerialId(COMPANY_ID, 601L))
                .thenReturn(Optional.empty());

        service.reverseDocumentCancelSerials(CONTEXT, List.of(cancelHeader), "GI");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SerialInventory>> inventoryCaptor = ArgumentCaptor.forClass(List.class);
        verify(serialInventoryRepository).saveAll(inventoryCaptor.capture());
        assertThat(inventoryCaptor.getValue()).singleElement().satisfies(restored -> {
            assertThat(restored.getCompanyId()).isEqualTo(COMPANY_ID);
            assertThat(restored.getSerialId()).isEqualTo(601L);
            assertThat(restored.getItemId()).isEqualTo(ITEM_ID);
            assertThat(restored.getLotId()).isEqualTo(1L);
            assertThat(restored.getSiteId()).isEqualTo(11L);
            assertThat(restored.getWarehouseId()).isEqualTo(21L);
            assertThat(restored.getLocationId()).isEqualTo(31L);
            assertThat(restored.getState()).isEqualTo("AVAILABLE");
        });
        verify(serialRepository, never()).saveAll(anyList());
        assertReverseHistory(101L, 201L, "GI");
    }

    @Test
    void cancelApprovedReceiptRejectsSerialThatMovedAfterReceipt() {
        InvHeaderDTO cancelHeader = cancelHeader(101L, "GR-001");
        stubDocumentCancel(cancelHeader, activeSerialHistory(), cancelTransaction(201L));
        SerialInventory moved = inventory(501L, 601L, 1L, 11L, 21L, 99L);
        when(serialInventoryRepository.findByCompanyIdAndSerialId(COMPANY_ID, 601L))
                .thenReturn(Optional.of(moved));

        assertValidationCode(
                ValidationCode.serial_validate_inventory_position_changed,
                () -> service.reverseDocumentCancelSerials(
                        CONTEXT, List.of(cancelHeader), "GR"));

        verify(serialInventoryRepository, never()).deleteAllInBatch(anyList());
        verify(transactionSerialRepository, never()).saveAll(anyList());
    }

    @Test
    void cancelApprovedIssueRejectsWhenSerialIsAlreadyInInventory() {
        InvHeaderDTO cancelHeader = cancelHeader(101L, "GI-001");
        stubDocumentCancel(cancelHeader, activeSerialHistory(), cancelTransaction(201L));
        when(serialInventoryRepository.findByCompanyIdAndSerialId(COMPANY_ID, 601L))
                .thenReturn(Optional.of(inventory(501L, 601L, 1L, 11L, 21L, 31L)));

        assertValidationCode(
                ValidationCode.serial_validate_cancel_inventory_exists,
                () -> service.reverseDocumentCancelSerials(
                        CONTEXT, List.of(cancelHeader), "GI"));

        verify(serialInventoryRepository, never()).saveAll(anyList());
        verify(transactionSerialRepository, never()).saveAll(anyList());
    }

    private void stubDocumentCancel(InvHeaderDTO cancelHeader,
                                    InvTransactionSerial sourceSerial,
                                    InvTransaction cancelTransaction) {
        InvHeader sourceHeader = InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID)
                .code(cancelHeader.getRefCode()).build();
        when(invHeaderRepo.findByCompanyIdAndCode(COMPANY_ID, cancelHeader.getRefCode()))
                .thenReturn(Optional.of(sourceHeader));
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of(sourceSerial));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, cancelHeader.getId()))
                .thenReturn(Stream.of(cancelTransaction));
    }

    private InvHeaderDTO cancelHeader(Long id, String sourceCode) {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(id);
        header.setRefCode(sourceCode);
        return header;
    }

    private InvTransaction cancelTransaction(Long id) {
        return InvTransaction.builder().id(id).companyId(COMPANY_ID)
                .invHeaderId(101L).refId(TRANSACTION_ID).build();
    }

    private InvTransactionSerial activeSerialHistory() {
        return InvTransactionSerial.builder()
                .id(401L).companyId(COMPANY_ID).headerId(HEADER_ID)
                .transactionId(TRANSACTION_ID).serialId(601L).itemId(ITEM_ID)
                .lotId(1L).siteId(11L).warehouseId(21L).locationId(31L)
                .state("ACTIVE").quantity(BigDecimal.ONE).build();
    }

    private void assertReverseHistory(Long cancelHeaderId, Long cancelTransactionId,
                                      String transactionType) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InvTransactionSerial>> historyCaptor = ArgumentCaptor.forClass(List.class);
        verify(transactionSerialRepository).saveAll(historyCaptor.capture());
        assertThat(historyCaptor.getValue()).singleElement().satisfies(history -> {
            assertThat(history.getHeaderId()).isEqualTo(cancelHeaderId);
            assertThat(history.getTransactionId()).isEqualTo(cancelTransactionId);
            assertThat(history.getSerialId()).isEqualTo(601L);
            assertThat(history.getState()).isEqualTo("CANCELLED");
            assertThat(history.getLotId()).isEqualTo(1L);
            if (!"TRANSFER".equals(transactionType)) {
                assertThat(history.getToLotId()).isNull();
            }
        });
    }

    private void assertValidationCode(ValidationCode validationCode, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(validationCode.getCode(), exception.getCode());
    }

    private void stubTransfer(boolean serialRequired, LotTransaction... rows) {
        BigDecimal transactionQuantity = java.util.Arrays.stream(rows)
                .filter(row -> "source".equals(row.getRefType()))
                .map(LotTransaction::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        InvTransaction transaction = InvTransaction.builder()
                .id(TRANSACTION_ID).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
                .itemId(ITEM_ID).quantity(transactionQuantity).build();
        Item item = Item.builder().id(ITEM_ID).companyId(COMPANY_ID)
                .serialRequired(serialRequired).build();
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction));
        when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
                .thenReturn(List.of(item));
        when(lotTransactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(rows));
    }

    private LotTransaction pair(String refCode, Long lotId, Long siteId, Long warehouseId,
                                Long locationId, String refType) {
        return LotTransaction.builder()
                .id(System.nanoTime()).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
                .invTransactionId(TRANSACTION_ID).itemId(ITEM_ID)
                .lotId(lotId).siteId(siteId).warehouseId(warehouseId).locationId(locationId)
                .refCode(refCode).refType(refType).quantity(BigDecimal.ONE).build();
    }

    private SerialInventory inventory(Long id, Long serialId, Long lotId, Long siteId,
                                      Long warehouseId, Long locationId) {
        return SerialInventory.builder()
                .id(id).companyId(COMPANY_ID).serialId(serialId).itemId(ITEM_ID)
                .lotId(lotId).siteId(siteId).warehouseId(warehouseId).locationId(locationId)
                .state("AVAILABLE").quantity(BigDecimal.ONE).build();
    }
}
