// package com.xdp.inv.service;
//
// import com.xdp.inv.model.InvHeader;
// import com.xdp.inv.model.InvTransaction;
// import com.xdp.inv.model.InvTransactionSerial;
// import com.xdp.inv.model.Item;
// import com.xdp.inv.model.LotTransaction;
// import com.xdp.inv.model.SerialInventory;
// import com.xdp.inv.repository.InvHeaderRepo;
// import com.xdp.inv.repository.InvTransactionRepo;
// import com.xdp.inv.repository.InvTransactionSerialRepo;
// import com.xdp.inv.repository.ItemRepo;
// import com.xdp.inv.repository.LotTransactionRepo;
// import com.xdp.inv.repository.SerialInventoryRepo;
// import com.xdp.inv.repository.SerialRepo;
// import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
// import com.xdp.inv.repository.custom.SerialInventoryCustomRepo.InventoryMove;
// import com.xdp.inv.service.support.SequenceService;
// import com.xdp.lib.dto.RequestContext;
// import com.xdp.lib.exceptions.BusinessException;
// import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
// import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
// import org.junit.jupiter.api.Test;
// import jakarta.persistence.EntityManager;
// import org.junit.jupiter.api.extension.ExtendWith;
// import org.mockito.ArgumentCaptor;
// import org.mockito.InjectMocks;
// import org.mockito.Mock;
// import org.mockito.junit.jupiter.MockitoExtension;
// import org.springframework.dao.DataIntegrityViolationException;
//
// import java.math.BigDecimal;
// import java.util.List;
// import java.util.Optional;
// import java.util.Set;
// import java.util.stream.IntStream;
// import java.util.stream.Stream;
//
// import static org.assertj.core.api.Assertions.assertThat;
// import static org.junit.jupiter.api.Assertions.assertEquals;
// import static org.junit.jupiter.api.Assertions.assertThrows;
// import static org.mockito.ArgumentMatchers.anyList;
// import static org.mockito.ArgumentMatchers.anySet;
// import static org.mockito.ArgumentMatchers.eq;
// import static org.mockito.Mockito.doThrow;
// import static org.mockito.Mockito.never;
// import static org.mockito.Mockito.times;
// import static org.mockito.Mockito.verify;
// import static org.mockito.Mockito.when;
//
// @ExtendWith(MockitoExtension.class)
// class SerialServiceTransferTest {
//
//     private static final Long COMPANY_ID = 137L;
//     private static final Long HEADER_ID = 100L;
//     private static final Long TRANSACTION_ID = 200L;
//     private static final Long ITEM_ID = 300L;
//     private static final RequestContext CONTEXT = RequestContext.of(COMPANY_ID, "test");
//
//     @Mock InvTransactionRepo transactionRepository;
//     @Mock SerialRepo serialRepository;
//     @Mock InvTransactionSerialRepo transactionSerialRepository;
//     @Mock SerialInventoryRepo serialInventoryRepository;
//     @Mock SerialInventoryCustomRepo serialInventoryCustomRepository;
//     @Mock SequenceService sequenceService;
//     @Mock ItemRepo itemRepo;
//     @Mock LotTransactionRepo lotTransactionRepo;
//     @Mock InvHeaderRepo invHeaderRepo;
//     @Mock EntityManager entityManager;
//
//     @InjectMocks SerialService service;
//
//     @Test
//     void draftSkipsItemThatDoesNotRequireSerial() {
//         stubTransfer(false, pair("PAIR-1", 1L, 11L, 21L, 31L, "source"),
//                 pair("PAIR-1", 0L, 12L, 22L, 32L, "target"));
//
//         service.createTransferSerialDraft(CONTEXT, HEADER_ID);
//
//         verify(transactionSerialRepository).deleteByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT");
//         verify(serialInventoryCustomRepository, never())
//                 .findAvailableInventories(eq(CONTEXT), anyList());
//         verify(serialInventoryCustomRepository, never())
//                 .insertTransactionSerials(eq(CONTEXT), anyList());
//     }
//
//     @Test
//     void approvedSupportsMultipleLotPairsAndKeepsTransactionAndLocations() {
//         LotTransaction sourceOne = pair("PAIR-1", 1L, 11L, 21L, 31L, "source");
//         LotTransaction targetOne = pair("PAIR-1", 101L, 12L, 22L, 32L, "target");
//         LotTransaction sourceTwo = pair("PAIR-2", 2L, 11L, 21L, 33L, "source");
//         LotTransaction targetTwo = pair("PAIR-2", 102L, 12L, 22L, 34L, "target");
//         stubTransfer(true, sourceOne, targetOne, sourceTwo, targetTwo);
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of());
//         SerialInventory first = inventory(501L, 601L, 1L, 11L, 21L, 31L);
//         SerialInventory second = inventory(502L, 602L, 2L, 11L, 21L, 33L);
//         when(serialInventoryCustomRepository.findAvailableInventories(eq(CONTEXT), anyList()))
//                 .thenReturn(List.of(first, second));
//         when(serialInventoryCustomRepository.moveAvailableInventories(eq(CONTEXT), anyList()))
//                 .thenReturn(2);
//
//         service.createTransferSerialApproved(CONTEXT, HEADER_ID);
//
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<InvTransactionSerial>> captor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).insertTransactionSerials(
//                 eq(CONTEXT), captor.capture());
//         assertThat(captor.getValue()).hasSize(2).allSatisfy(row -> {
//             assertThat(row.getHeaderId()).isEqualTo(HEADER_ID);
//             assertThat(row.getTransactionId()).isEqualTo(TRANSACTION_ID);
//             assertThat(row.getState()).isEqualTo("ACTIVE");
//         });
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<InventoryMove>> moveCaptor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).moveAvailableInventories(
//                 eq(CONTEXT), moveCaptor.capture());
//         assertThat(moveCaptor.getValue()).containsExactly(
//                 new InventoryMove(501L, 601L, ITEM_ID,
//                         1L, 11L, 21L, 31L,
//                         101L, 12L, 22L, 32L),
//                 new InventoryMove(502L, 602L, ITEM_ID,
//                         2L, 11L, 21L, 33L,
//                         102L, 12L, 22L, 34L));
//     }
//
//     @Test
//     void approvedLoadsAndWritesOneThousandTransferSerialsByBulkGroups() {
//         List<LotTransaction> rows = new java.util.ArrayList<>();
//         List<SerialInventory> inventories = new java.util.ArrayList<>();
//         for (int index = 0; index < 1_000; index++) {
//             long lotId = 10_000L + index;
//             rows.add(pair("PAIR-" + index, lotId, 11L, 21L, 30_000L + index, "source"));
//             rows.add(pair("PAIR-" + index, 20_000L + index, 12L, 22L,
//                     40_000L + index, "target"));
//             inventories.add(inventory(
//                     50_000L + index, 60_000L + index, lotId, 11L, 21L, 30_000L + index));
//         }
//         stubTransfer(true, rows.toArray(LotTransaction[]::new));
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of());
//         when(serialInventoryCustomRepository.findAvailableInventories(eq(CONTEXT), anyList()))
//                 .thenReturn(inventories);
//         when(serialInventoryCustomRepository.moveAvailableInventories(eq(CONTEXT), anyList()))
//                 .thenReturn(1_000);
//
//         service.createTransferSerialApproved(CONTEXT, HEADER_ID);
//
//         verify(serialInventoryCustomRepository, times(1))
//                 .findAvailableInventories(eq(CONTEXT), anyList());
//         verify(serialInventoryCustomRepository, times(1))
//                 .moveAvailableInventories(eq(CONTEXT), anyList());
//         verify(serialInventoryCustomRepository, times(1))
//                 .insertTransactionSerials(eq(CONTEXT), anyList());
//         verify(lotTransactionRepo, times(1))
//                 .findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID);
//     }
//
//     @Test
//     void draftRejectsWhenSerialInventoryIsNotEnough() {
//         stubTransfer(true, pair("PAIR-1", 1L, 11L, 21L, 31L, "source"),
//                 pair("PAIR-1", 101L, 12L, 22L, 32L, "target"));
//         when(serialInventoryCustomRepository.findAvailableInventories(eq(CONTEXT), anyList()))
//                 .thenReturn(List.of());
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_not_enough_inventory,
//                 () -> service.createTransferSerialDraft(CONTEXT, HEADER_ID));
//     }
//
//     @Test
//     void draftDoesNotReuseSerialReservedByAnotherDocument() {
//         stubTransfer(true, pair("PAIR-1", 1L, 11L, 21L, 31L, "source"),
//                 pair("PAIR-1", 101L, 12L, 22L, 32L, "target"));
//         SerialInventory available = inventory(502L, 602L, 1L, 11L, 21L, 31L);
//         when(serialInventoryCustomRepository.findAvailableInventories(eq(CONTEXT), anyList()))
//                 .thenReturn(List.of(available));
//
//         service.createTransferSerialDraft(CONTEXT, HEADER_ID);
//
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<InvTransactionSerial>> captor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).insertTransactionSerials(
//                 eq(CONTEXT), captor.capture());
//         assertThat(captor.getValue()).extracting(InvTransactionSerial::getSerialId)
//                 .containsExactly(602L);
//     }
//
//     @Test
//     void concurrentDraftReservationConflictUsesSerialValidationCode() {
//         stubTransfer(true, pair("PAIR-1", 1L, 11L, 21L, 31L, "source"),
//                 pair("PAIR-1", 101L, 12L, 22L, 32L, "target"));
//         when(serialInventoryCustomRepository.findAvailableInventories(eq(CONTEXT), anyList()))
//                 .thenReturn(List.of(inventory(501L, 601L, 1L, 11L, 21L, 31L)));
//         doThrow(new DataIntegrityViolationException("duplicate reservation"))
//                 .when(serialInventoryCustomRepository)
//                 .insertTransactionSerials(eq(CONTEXT), anyList());
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_reservation_conflict,
//                 () -> service.createTransferSerialDraft(CONTEXT, HEADER_ID));
//     }
//
//     @Test
//     void duplicateApprovalIsIdempotent() {
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "ACTIVE")).thenReturn(List.of(new InvTransactionSerial()));
//
//         service.createTransferSerialApproved(CONTEXT, HEADER_ID);
//
//         verify(transactionSerialRepository, never())
//                 .deleteByCompanyIdAndHeaderIdAndState(COMPANY_ID, HEADER_ID, "DRAFT");
//         verify(lotTransactionRepo, never()).findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID);
//     }
//
//     @Test
//     void cancelDraftDeletesSerialReservations() {
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT"))
//                 .thenReturn(List.of(InvTransactionSerial.builder().serialId(601L).build()));
//
//         service.cancelTransferSerialDraft(CONTEXT, HEADER_ID);
//
//         verify(transactionSerialRepository).deleteByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT");
//         verify(serialRepository, never()).deleteByCompanyIdAndIdIn(eq(COMPANY_ID), anySet());
//     }
//
//     @Test
//     void cancelGoodsReceiptDraftDeletesGeneratedSerialMasters() {
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT"))
//                 .thenReturn(List.of(
//                         InvTransactionSerial.builder().serialId(601L).build(),
//                         InvTransactionSerial.builder().serialId(602L).build()));
//
//         service.cancelSerialDraft(CONTEXT, HEADER_ID, "GR");
//
//         verify(transactionSerialRepository).deleteByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT");
//         verify(serialRepository).deleteByCompanyIdAndIdIn(
//                 COMPANY_ID, Set.of(601L, 602L));
//     }
//
//     @Test
//     void cancelGoodsIssueDraftKeepsSerialMasterAndInventory() {
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT"))
//                 .thenReturn(List.of(InvTransactionSerial.builder().serialId(601L).build()));
//
//         service.cancelSerialDraft(CONTEXT, HEADER_ID, "GI");
//
//         verify(transactionSerialRepository).deleteByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT");
//         verify(serialRepository, never()).deleteByCompanyIdAndIdIn(eq(COMPANY_ID), anySet());
//         verify(serialInventoryRepository, never()).deleteAllInBatch(anyList());
//     }
//
//     @Test
//     void cancelApprovedReceiptRemovesInventoryCancelsMasterAndWritesHistory() {
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GR-001");
//         InvTransactionSerial sourceSerial = activeSerialHistory();
//         InvTransaction cancelTransaction = cancelTransaction(201L);
//         SerialInventory inventory = inventory(501L, 601L, 1L, 11L, 21L, 31L);
//         stubDocumentCancel(cancelHeader, sourceSerial, cancelTransaction);
//         when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
//                 COMPANY_ID, Set.of(601L))).thenReturn(List.of(inventory));
//         when(serialInventoryCustomRepository.deleteAvailableAtPositions(
//                 CONTEXT, List.of(inventory))).thenReturn(1);
//         when(serialRepository.updateStateByCompanyIdAndIds(
//                 COMPANY_ID, Set.of(601L), "ACTIVE", "CANCELLED")).thenReturn(1);
//
//         service.reverseDocumentCancelSerials(CONTEXT, List.of(cancelHeader), "GR");
//
//         verify(serialInventoryCustomRepository).deleteAvailableAtPositions(
//                 CONTEXT, List.of(inventory));
//         verify(serialRepository).updateStateByCompanyIdAndIds(
//                 COMPANY_ID, Set.of(601L), "ACTIVE", "CANCELLED");
//         assertReverseHistory(101L, 201L);
//     }
//
//     @Test
//     void cancelApprovedIssueRestoresInventoryAndWritesHistory() {
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GI-001");
//         InvTransactionSerial sourceSerial = activeSerialHistory();
//         stubDocumentCancel(cancelHeader, sourceSerial, cancelTransaction(201L));
//         when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
//                 COMPANY_ID, Set.of(601L))).thenReturn(List.of());
//
//         service.reverseDocumentCancelSerials(CONTEXT, List.of(cancelHeader), "GI");
//
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<SerialInventory>> inventoryCaptor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).insertInventories(
//                 eq(CONTEXT), inventoryCaptor.capture());
//         assertThat(inventoryCaptor.getValue()).singleElement().satisfies(restored -> {
//             assertThat(restored.getCompanyId()).isEqualTo(COMPANY_ID);
//             assertThat(restored.getSerialId()).isEqualTo(601L);
//             assertThat(restored.getItemId()).isEqualTo(ITEM_ID);
//             assertThat(restored.getLotId()).isEqualTo(1L);
//             assertThat(restored.getSiteId()).isEqualTo(11L);
//             assertThat(restored.getWarehouseId()).isEqualTo(21L);
//             assertThat(restored.getLocationId()).isEqualTo(31L);
//             assertThat(restored.getState()).isEqualTo("AVAILABLE");
//         });
//         verify(serialRepository, never()).updateStateByCompanyIdAndIds(
//                 COMPANY_ID, Set.of(601L), "ACTIVE", "CANCELLED");
//         assertReverseHistory(101L, 201L);
//     }
//
//     @Test
//     void cancelApprovedReceiptRejectsConcurrentInventoryChange() {
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GR-001");
//         stubDocumentCancel(cancelHeader, activeSerialHistory(), cancelTransaction(201L));
//         SerialInventory inventory = inventory(501L, 601L, 1L, 11L, 21L, 31L);
//         when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
//                 COMPANY_ID, Set.of(601L))).thenReturn(List.of(inventory));
//         when(serialInventoryCustomRepository.deleteAvailableAtPositions(
//                 CONTEXT, List.of(inventory))).thenReturn(0);
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_inventory_position_changed,
//                 () -> service.reverseDocumentCancelSerials(
//                         CONTEXT, List.of(cancelHeader), "GR"));
//
//         verify(serialRepository, never()).updateStateByCompanyIdAndIds(
//                 COMPANY_ID, Set.of(601L), "ACTIVE", "CANCELLED");
//         verify(serialInventoryCustomRepository, never()).insertTransactionSerials(
//                 eq(CONTEXT), anyList());
//     }
//
//     @Test
//     void cancelApprovedIssueTranslatesConcurrentRestoreConflict() {
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GI-001");
//         stubDocumentCancel(cancelHeader, activeSerialHistory(), cancelTransaction(201L));
//         when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
//                 COMPANY_ID, Set.of(601L))).thenReturn(List.of());
//         doThrow(new DataIntegrityViolationException("duplicate"))
//                 .when(serialInventoryCustomRepository).insertInventories(
//                         eq(CONTEXT), anyList());
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_cancel_inventory_exists,
//                 () -> service.reverseDocumentCancelSerials(
//                         CONTEXT, List.of(cancelHeader), "GI"));
//
//         verify(serialInventoryCustomRepository, never()).insertTransactionSerials(
//                 eq(CONTEXT), anyList());
//     }
//
//     @Test
//     void cancelApprovedDocumentRejectsInactiveSerialMaster() {
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GI-001");
//         InvTransactionSerial sourceSerial = activeSerialHistory();
//         InvHeader sourceHeader = InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID)
//                 .code(cancelHeader.getRefCode()).build();
//         when(invHeaderRepo.findAllByCompanyIdAndCodeIn(
//                 COMPANY_ID, Set.of(cancelHeader.getRefCode())))
//                 .thenReturn(List.of(sourceHeader));
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdInAndState(
//                 COMPANY_ID, Set.of(HEADER_ID), "ACTIVE")).thenReturn(List.of(sourceSerial));
//         stubSourceSerialTransaction();
//         when(serialRepository.countByCompanyIdAndIdInAndState(
//                 COMPANY_ID, Set.of(601L), "ACTIVE")).thenReturn(0L);
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_cancel_not_found_master,
//                 () -> service.reverseDocumentCancelSerials(
//                         CONTEXT, List.of(cancelHeader), "GI"));
//
//         verify(serialInventoryCustomRepository, never()).insertInventories(
//                 eq(CONTEXT), anyList());
//         verify(serialInventoryCustomRepository, never()).insertTransactionSerials(
//                 eq(CONTEXT), anyList());
//     }
//
//     @Test
//     void cancelApprovedReceiptRejectsSerialThatMovedAfterReceipt() {
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GR-001");
//         stubDocumentCancel(cancelHeader, activeSerialHistory(), cancelTransaction(201L));
//         SerialInventory moved = inventory(501L, 601L, 1L, 11L, 21L, 99L);
//         when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
//                 COMPANY_ID, Set.of(601L))).thenReturn(List.of(moved));
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_inventory_position_changed,
//                 () -> service.reverseDocumentCancelSerials(
//                         CONTEXT, List.of(cancelHeader), "GR"));
//
//         verify(serialInventoryCustomRepository, never()).deleteAvailableAtPositions(
//                 CONTEXT, List.of(moved));
//         verify(serialInventoryCustomRepository, never()).insertTransactionSerials(
//                 eq(CONTEXT), anyList());
//     }
//
//     @Test
//     void cancelApprovedIssueRejectsWhenSerialIsAlreadyInInventory() {
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GI-001");
//         stubDocumentCancel(cancelHeader, activeSerialHistory(), cancelTransaction(201L));
//         when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
//                 COMPANY_ID, Set.of(601L)))
//                 .thenReturn(List.of(inventory(501L, 601L, 1L, 11L, 21L, 31L)));
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_cancel_inventory_exists,
//                 () -> service.reverseDocumentCancelSerials(
//                         CONTEXT, List.of(cancelHeader), "GI"));
//
//         verify(serialInventoryCustomRepository, never()).insertInventories(
//                 eq(CONTEXT), anyList());
//         verify(serialInventoryCustomRepository, never()).insertTransactionSerials(
//                 eq(CONTEXT), anyList());
//     }
//
//     @Test
//     void documentCancelSerialRejectsUnsupportedTransferType() {
//         assertValidationCode(
//                 ValidationCode.serial_validate_cancel_invalid_transaction_type,
//                 () -> service.reverseDocumentCancelSerials(
//                         CONTEXT, List.of(cancelHeader(101L, "TRF-001")), "TRANSFER"));
//
//         verify(invHeaderRepo, never()).findAllByCompanyIdAndCodeIn(
//                 COMPANY_ID, Set.of("TRF-001"));
//     }
//
//     @Test
//     void documentCancelRejectsMissingSerialHistoryForTrackedItem() {
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GR-001");
//         InvHeader sourceHeader = InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID)
//                 .code(cancelHeader.getRefCode()).build();
//         when(invHeaderRepo.findAllByCompanyIdAndCodeIn(
//                 COMPANY_ID, Set.of(cancelHeader.getRefCode())))
//                 .thenReturn(List.of(sourceHeader));
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdInAndState(
//                 COMPANY_ID, Set.of(HEADER_ID), "ACTIVE")).thenReturn(List.of());
//         stubSourceSerialTransaction();
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_cancel_history_mismatch,
//                 () -> service.reverseDocumentCancelSerials(
//                         CONTEXT, List.of(cancelHeader), "GR"));
//
//         verify(serialInventoryCustomRepository, never()).deleteAvailableAtPositions(
//                 CONTEXT, List.of());
//     }
//
//     @Test
//     void cancelLargeReceiptLoadsAndWritesSerialDataInBulk() {
//         int quantity = 1_000;
//         InvHeaderDTO cancelHeader = cancelHeader(101L, "GR-001");
//         InvHeader sourceHeader = InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID)
//                 .code(cancelHeader.getRefCode()).build();
//         InvTransaction sourceTransaction = InvTransaction.builder()
//                 .id(TRANSACTION_ID).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
//                 .itemId(ITEM_ID).quantity(BigDecimal.valueOf(quantity)).build();
//         InvTransaction cancelTransaction = cancelTransaction(201L);
//         Item item = Item.builder().id(ITEM_ID).companyId(COMPANY_ID)
//                 .serialRequired(true).build();
//         List<InvTransactionSerial> histories = IntStream.range(0, quantity)
//                 .<InvTransactionSerial>mapToObj(index -> InvTransactionSerial.builder()
//                         .id(10_000L + index).companyId(COMPANY_ID).headerId(HEADER_ID)
//                         .transactionId(TRANSACTION_ID).serialId(20_000L + index)
//                         .itemId(ITEM_ID).lotId(1L).siteId(11L).warehouseId(21L)
//                         .locationId(31L).state("ACTIVE").quantity(BigDecimal.ONE).build())
//                 .toList();
//         List<SerialInventory> inventories = IntStream.range(0, quantity)
//                 .mapToObj(index -> inventory(
//                         30_000L + index, 20_000L + index, 1L, 11L, 21L, 31L))
//                 .toList();
//         Set<Long> serialIds = histories.stream()
//                 .map(InvTransactionSerial::getSerialId).collect(java.util.stream.Collectors.toSet());
//
//         when(invHeaderRepo.findAllByCompanyIdAndCodeIn(
//                 COMPANY_ID, Set.of("GR-001"))).thenReturn(List.of(sourceHeader));
//         when(transactionRepository.findByCompanyIdAndInvHeaderIdIn(
//                 COMPANY_ID, Set.of(HEADER_ID))).thenReturn(List.of(sourceTransaction));
//         when(itemRepo.findAllByCompanyIdAndIdIn(
//                 COMPANY_ID, Set.of(ITEM_ID))).thenReturn(List.of(item));
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdInAndState(
//                 COMPANY_ID, Set.of(HEADER_ID), "ACTIVE")).thenReturn(histories);
//         when(serialRepository.countByCompanyIdAndIdInAndState(
//                 COMPANY_ID, serialIds, "ACTIVE")).thenReturn((long) quantity);
//         when(transactionRepository.findByCompanyIdAndInvHeaderIdIn(
//                 COMPANY_ID, Set.of(101L))).thenReturn(List.of(cancelTransaction));
//         when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
//                 COMPANY_ID, serialIds)).thenReturn(inventories);
//         when(serialInventoryCustomRepository.deleteAvailableAtPositions(
//                 CONTEXT, inventories)).thenReturn(quantity);
//         when(serialRepository.updateStateByCompanyIdAndIds(
//                 COMPANY_ID, serialIds, "ACTIVE", "CANCELLED")).thenReturn(quantity);
//
//         service.reverseDocumentCancelSerials(CONTEXT, List.of(cancelHeader), "GR");
//
//         verify(invHeaderRepo, times(1)).findAllByCompanyIdAndCodeIn(
//                 COMPANY_ID, Set.of("GR-001"));
//         verify(transactionSerialRepository, times(1))
//                 .findByCompanyIdAndHeaderIdInAndState(
//                         COMPANY_ID, Set.of(HEADER_ID), "ACTIVE");
//         verify(serialInventoryRepository, times(1))
//                 .findByCompanyIdAndSerialIdIn(COMPANY_ID, serialIds);
//         verify(serialInventoryCustomRepository, times(1))
//                 .deleteAvailableAtPositions(CONTEXT, inventories);
//         verify(serialInventoryCustomRepository, times(1))
//                 .insertTransactionSerials(eq(CONTEXT), anyList());
//     }
//
//     private void stubDocumentCancel(InvHeaderDTO cancelHeader,
//                                     InvTransactionSerial sourceSerial,
//                                     InvTransaction cancelTransaction) {
//         InvHeader sourceHeader = InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID)
//                 .code(cancelHeader.getRefCode()).build();
//         when(invHeaderRepo.findAllByCompanyIdAndCodeIn(
//                 COMPANY_ID, Set.of(cancelHeader.getRefCode())))
//                 .thenReturn(List.of(sourceHeader));
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdInAndState(
//                 COMPANY_ID, Set.of(HEADER_ID), "ACTIVE")).thenReturn(List.of(sourceSerial));
//         stubSourceSerialTransaction();
//         when(serialRepository.countByCompanyIdAndIdInAndState(
//                 COMPANY_ID, Set.of(sourceSerial.getSerialId()), "ACTIVE")).thenReturn(1L);
//         when(transactionRepository.findByCompanyIdAndInvHeaderIdIn(
//                 COMPANY_ID, Set.of(cancelHeader.getId()))).thenReturn(List.of(cancelTransaction));
//     }
//
//     private void stubSourceSerialTransaction() {
//         InvTransaction sourceTransaction = InvTransaction.builder()
//                 .id(TRANSACTION_ID).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
//                 .itemId(ITEM_ID).quantity(BigDecimal.ONE).build();
//         Item serialItem = Item.builder()
//                 .id(ITEM_ID).companyId(COMPANY_ID).serialRequired(true).build();
//         when(transactionRepository.findByCompanyIdAndInvHeaderIdIn(
//                 COMPANY_ID, Set.of(HEADER_ID))).thenReturn(List.of(sourceTransaction));
//         when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
//                 .thenReturn(List.of(serialItem));
//     }
//
//     private InvHeaderDTO cancelHeader(Long id, String sourceCode) {
//         InvHeaderDTO header = new InvHeaderDTO();
//         header.setId(id);
//         header.setRefCode(sourceCode);
//         return header;
//     }
//
//     private InvTransaction cancelTransaction(Long id) {
//         return InvTransaction.builder().id(id).companyId(COMPANY_ID)
//                 .invHeaderId(101L).refId(TRANSACTION_ID).build();
//     }
//
//     private InvTransactionSerial activeSerialHistory() {
//         return InvTransactionSerial.builder()
//                 .id(401L).companyId(COMPANY_ID).headerId(HEADER_ID)
//                 .transactionId(TRANSACTION_ID).serialId(601L).itemId(ITEM_ID)
//                 .lotId(1L).siteId(11L).warehouseId(21L).locationId(31L)
//                 .state("ACTIVE").quantity(BigDecimal.ONE).build();
//     }
//
//     private void assertReverseHistory(Long cancelHeaderId, Long cancelTransactionId) {
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<InvTransactionSerial>> historyCaptor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).insertTransactionSerials(
//                 eq(CONTEXT), historyCaptor.capture());
//         assertThat(historyCaptor.getValue()).singleElement().satisfies(history -> {
//             assertThat(history.getHeaderId()).isEqualTo(cancelHeaderId);
//             assertThat(history.getTransactionId()).isEqualTo(cancelTransactionId);
//             assertThat(history.getSerialId()).isEqualTo(601L);
//             assertThat(history.getState()).isEqualTo("CANCELLED");
//             assertThat(history.getLotId()).isEqualTo(1L);
//             assertThat(history.getToLotId()).isNull();
//         });
//     }
//
//     private void assertValidationCode(ValidationCode validationCode, Runnable action) {
//         BusinessException exception = assertThrows(BusinessException.class, action::run);
//         assertEquals(validationCode.getCode(), exception.getCode());
//     }
//
//     private void stubTransfer(boolean serialRequired, LotTransaction... rows) {
//         BigDecimal transactionQuantity = java.util.Arrays.stream(rows)
//                 .filter(row -> "source".equals(row.getRefType()))
//                 .map(LotTransaction::getQuantity)
//                 .reduce(BigDecimal.ZERO, BigDecimal::add);
//         InvTransaction transaction = InvTransaction.builder()
//                 .id(TRANSACTION_ID).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
//                 .itemId(ITEM_ID).quantity(transactionQuantity).build();
//         Item item = Item.builder().id(ITEM_ID).companyId(COMPANY_ID)
//                 .serialRequired(serialRequired).build();
//         when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Stream.of(transaction));
//         when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
//                 .thenReturn(List.of(item));
//         when(lotTransactionRepo.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Stream.of(rows));
//     }
//
//     private LotTransaction pair(String refCode, Long lotId, Long siteId, Long warehouseId,
//                                 Long locationId, String refType) {
//         return LotTransaction.builder()
//                 .id(System.nanoTime()).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
//                 .invTransactionId(TRANSACTION_ID).itemId(ITEM_ID)
//                 .lotId(lotId).siteId(siteId).warehouseId(warehouseId).locationId(locationId)
//                 .refCode(refCode).refType(refType).quantity(BigDecimal.ONE).build();
//     }
//
//     private SerialInventory inventory(Long id, Long serialId, Long lotId, Long siteId,
//                                       Long warehouseId, Long locationId) {
//         return SerialInventory.builder()
//                 .id(id).companyId(COMPANY_ID).serialId(serialId).itemId(ITEM_ID)
//                 .lotId(lotId).siteId(siteId).warehouseId(warehouseId).locationId(locationId)
//                 .state("AVAILABLE").quantity(BigDecimal.ONE).build();
//     }
// }
