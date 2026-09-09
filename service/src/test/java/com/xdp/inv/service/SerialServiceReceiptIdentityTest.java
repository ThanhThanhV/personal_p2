// package com.xdp.inv.service;
//
// import com.xdp.inv.handler.import_data.dto.ImportSerials;
// import com.xdp.inv.model.InvHeader;
// import com.xdp.inv.model.InvTransaction;
// import com.xdp.inv.model.InvTransactionSerial;
// import com.xdp.inv.model.Item;
// import com.xdp.inv.model.LotTransaction;
// import com.xdp.inv.model.Serial;
// import com.xdp.inv.model.SerialInventory;
// import com.xdp.inv.repository.InvHeaderRepo;
// import com.xdp.inv.repository.InvTransactionRepo;
// import com.xdp.inv.repository.InvTransactionSerialRepo;
// import com.xdp.inv.repository.ItemRepo;
// import com.xdp.inv.repository.LotTransactionRepo;
// import com.xdp.inv.repository.SerialInventoryRepo;
// import com.xdp.inv.repository.SerialRepo;
// import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
// import com.xdp.inv.service.support.SequenceService;
// import com.xdp.lib.dto.RequestContext;
// import com.xdp.lib.exceptions.BusinessException;
// import com.xdp.scm_inv.sdk.dto.SerialDTO;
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
// import java.util.stream.Stream;
// import java.util.stream.IntStream;
//
// import static org.assertj.core.api.Assertions.assertThat;
// import static org.junit.jupiter.api.Assertions.assertEquals;
// import static org.junit.jupiter.api.Assertions.assertThrows;
// import static org.mockito.ArgumentMatchers.any;
// import static org.mockito.ArgumentMatchers.anyList;
// import static org.mockito.ArgumentMatchers.anySet;
// import static org.mockito.ArgumentMatchers.eq;
// import static org.mockito.Mockito.doThrow;
// import static org.mockito.Mockito.lenient;
// import static org.mockito.Mockito.never;
// import static org.mockito.Mockito.verify;
// import static org.mockito.Mockito.verifyNoInteractions;
// import static org.mockito.Mockito.times;
// import static org.mockito.Mockito.when;
//
// @ExtendWith(MockitoExtension.class)
// class SerialServiceReceiptIdentityTest {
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
//     void receiptDraftCreatesNullIdentitySlotsInsteadOfDuplicatePlaceholders() {
//         InvTransaction transaction = transaction(2);
//         Item item = item(false);
//         when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Stream.of(transaction));
//         when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
//                 .thenReturn(List.of(item));
//
//         service.createReceiptSerialDraft(CONTEXT, HEADER_ID);
//
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).insertSerials(eq(CONTEXT), captor.capture());
//         assertThat(captor.getValue()).hasSize(2).allSatisfy(serial -> {
//             assertThat(serial.getSerialCode()).isNull();
//             assertThat(serial.getSupplierSerialCode()).isNull();
//             assertThat(serial.getSourceType()).isEqualTo("supplier");
//             assertThat(serial.getState()).isEqualTo("DRAFT");
//         });
//     }
//
//     @Test
//     void receiptApprovalLoadsAndWritesOneThousandSerialsByBulkGroups() {
//         List<InvTransaction> transactions = IntStream.range(0, 1_000)
//                 .<InvTransaction>mapToObj(index -> InvTransaction.builder()
//                         .id(10_000L + index).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
//                         .itemId(ITEM_ID).quantity(BigDecimal.ONE).build())
//                 .toList();
//         Item item = item(true);
//         List<Serial> serials = transactions.stream()
//                 .<Serial>map(transaction -> Serial.builder()
//                         .id(20_000L + transaction.getId()).companyId(COMPANY_ID)
//                         .itemId(ITEM_ID).sourceTransactionId(transaction.getId())
//                         .state("DRAFT").build())
//                 .toList();
//         List<InvTransactionSerial> histories = transactions.stream()
//                 .<InvTransactionSerial>map(transaction -> InvTransactionSerial.builder()
//                         .id(30_000L + transaction.getId()).companyId(COMPANY_ID)
//                         .headerId(HEADER_ID).transactionId(transaction.getId())
//                         .itemId(ITEM_ID).serialId(20_000L + transaction.getId())
//                         .state("DRAFT").quantity(BigDecimal.ONE).build())
//                 .toList();
//         List<String> generatedCodes = IntStream.range(0, 1_000)
//                 .mapToObj(index -> "serial_" + String.format("%06d", index + 1))
//                 .toList();
//         when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(transactions.stream());
//         when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
//                 .thenReturn(List.of(item));
//         when(serialRepository.findByCompanyIdAndSourceTransactionIdInAndState(
//                 eq(COMPANY_ID), anySet(), eq("DRAFT"))).thenReturn(serials);
//         when(transactionSerialRepository.findByCompanyIdAndTransactionIdInAndState(
//                 eq(COMPANY_ID), anySet(), eq("DRAFT"))).thenReturn(histories);
//         when(sequenceService.nextSerialCodes(COMPANY_ID, "serial_", 1_000))
//                 .thenReturn(generatedCodes);
//         when(serialInventoryCustomRepository.activateSerials(eq(CONTEXT), anyList()))
//                 .thenReturn(1_000);
//         when(serialInventoryCustomRepository.activateTransactionSerials(eq(CONTEXT), anyList()))
//                 .thenReturn(1_000);
//
//         service.confirmReceiptSerialApproved(CONTEXT, HEADER_ID);
//
//         verify(itemRepo, times(1)).findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID));
//         verify(serialRepository, times(1)).findByCompanyIdAndSourceTransactionIdInAndState(
//                 eq(COMPANY_ID), anySet(), eq("DRAFT"));
//         verify(transactionSerialRepository, times(1)).findByCompanyIdAndTransactionIdInAndState(
//                 eq(COMPANY_ID), anySet(), eq("DRAFT"));
//         verify(sequenceService, times(1)).nextSerialCodes(COMPANY_ID, "serial_", 1_000);
//         verify(serialInventoryCustomRepository, times(1))
//                 .activateSerials(eq(CONTEXT), anyList());
//         verify(serialInventoryCustomRepository, times(1))
//                 .activateTransactionSerials(eq(CONTEXT), anyList());
//         verify(serialInventoryCustomRepository, times(1))
//                 .insertInventories(eq(CONTEXT), anyList());
//     }
//
//     @Test
//     void supplierImportStoresActualCodeAsCanonicalIdentity() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
//         stubImport(serial, List.of(serialDto("  sup-001  ")));
//
//         service.importData(CONTEXT, importRequest(List.of(serialDto("  sup-001  "))));
//
//         assertThat(serial.getSerialCode()).isEqualTo("SUP-001");
//         assertThat(serial.getSupplierSerialCode()).isEqualTo("SUP-001");
//         verify(serialRepository).findExistingSerialCodes(
//                 COMPANY_ID, HEADER_ID, new String[]{"SUP-001"}, "DRAFT");
//         verify(serialInventoryCustomRepository).updateDraftSerialIdentities(
//                 eq(CONTEXT), anyList());
//         verify(serialRepository, never()).flush();
//     }
//
//     @Test
//     void supplierImportRejectsMissingQuantity() {
//         Serial first = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
//         Serial second = Serial.builder().id(502L).companyId(COMPANY_ID).state("DRAFT").build();
//         stubImport(List.of(first, second), List.of(serialDto("SUP-001")));
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_import_not_enough_quantity,
//                 () -> service.importData(CONTEXT, importRequest(List.of(serialDto("SUP-001")))));
//     }
//
//     @Test
//     void supplierImportRejectsExcessQuantityInsteadOfIgnoringRows() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
//         List<SerialDTO> imports = List.of(serialDto("SUP-001"), serialDto("SUP-002"));
//         stubImport(serial, imports);
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_import_too_many_quantity,
//                 () -> service.importData(CONTEXT, importRequest(imports)));
//     }
//
//     @Test
//     void supplierImportRejectsSystemGeneratedItem() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
//         stubImport(List.of(serial), List.of(serialDto("SUP-001")), item(true));
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_import_system_item,
//                 () -> service.importData(CONTEXT, importRequest(List.of(serialDto("SUP-001")))));
//     }
//
//     @Test
//     void supplierImportIgnoresSystemSlotsInMixedReceiptQuantity() {
//         long systemTransactionId = 201L;
//         long systemItemId = 301L;
//         InvTransaction supplierTransaction = transaction(1);
//         InvTransaction systemTransaction = InvTransaction.builder()
//                 .id(systemTransactionId).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
//                 .itemId(systemItemId).quantity(BigDecimal.ONE).build();
//         Item supplierItem = item(false);
//         Item systemItem = Item.builder().id(systemItemId).companyId(COMPANY_ID)
//                 .code("PHONE-02").serialRequired(true).systemSerial(true).build();
//         Serial supplierSerial = Serial.builder().id(501L).companyId(COMPANY_ID)
//                 .sourceType("supplier").state("DRAFT").build();
//         Serial systemSerial = Serial.builder().id(502L).companyId(COMPANY_ID)
//                 .sourceType("system").state("DRAFT").build();
//         List<InvTransactionSerial> histories = List.of(
//                 InvTransactionSerial.builder().id(601L).companyId(COMPANY_ID)
//                         .headerId(HEADER_ID).transactionId(TRANSACTION_ID)
//                         .itemId(ITEM_ID).serialId(501L).state("DRAFT").build(),
//                 InvTransactionSerial.builder().id(602L).companyId(COMPANY_ID)
//                         .headerId(HEADER_ID).transactionId(systemTransactionId)
//                         .itemId(systemItemId).serialId(502L).state("DRAFT").build());
//         when(invHeaderRepo.findByCompanyIdAndId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Optional.of(InvHeader.builder()
//                         .id(HEADER_ID).companyId(COMPANY_ID).transaction("GR").build()));
//         when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Stream.of(supplierTransaction, systemTransaction));
//         when(itemRepo.findAllByCompanyIdAndIdIn(
//                 COMPANY_ID, Set.of(ITEM_ID, systemItemId)))
//                 .thenReturn(List.of(supplierItem, systemItem));
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(histories);
//         when(serialRepository.findSerialsByHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(List.of(supplierSerial, systemSerial));
//         when(serialRepository.findExistingSerialCodes(
//                 COMPANY_ID, HEADER_ID, new String[]{"SUP-001"}, "DRAFT"))
//                 .thenReturn(Set.of());
//         when(serialInventoryCustomRepository.updateDraftSerialIdentities(
//                 eq(CONTEXT), anyList())).thenReturn(1);
//
//         service.importData(CONTEXT, importRequest(List.of(serialDto("SUP-001"))));
//
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).updateDraftSerialIdentities(
//                 eq(CONTEXT), captor.capture());
//         assertThat(captor.getValue()).containsExactly(supplierSerial);
//         assertThat(systemSerial.getSerialCode()).isNull();
//     }
//
//     @Test
//     void supplierReimportReplacesIdentityUsingOneCustomBatch() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
//                 .serialCode("OLD-001").supplierSerialCode("OLD-001")
//                 .sourceType("supplier").state("DRAFT").build();
//         stubImport(serial, List.of(serialDto("NEW-001")));
//
//         service.importData(CONTEXT, importRequest(List.of(serialDto("NEW-001"))));
//
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).updateDraftSerialIdentities(
//                 eq(CONTEXT), captor.capture());
//         assertThat(captor.getValue()).singleElement().satisfies(updated -> {
//             assertThat(updated.getSerialCode()).isEqualTo("NEW-001");
//             assertThat(updated.getSupplierSerialCode()).isEqualTo("NEW-001");
//             assertThat(updated.getSourceType()).isEqualTo("supplier");
//         });
//     }
//
//     @Test
//     void receiptApprovalRejectsSupplierSlotWithoutImportedCode() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
//                 .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
//                 .sourceType("supplier").state("DRAFT").build();
//         stubReceiptApproval(serial, item(false));
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_receipt_supplier_code_required,
//                 () -> service.confirmReceiptSerialApproved(CONTEXT, HEADER_ID));
//     }
//
//     @Test
//     void receiptApprovalKeepsSupplierIdentityAndCreatesInventory() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
//                 .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
//                 .serialCode("SUP-001").supplierSerialCode("SUP-001")
//                 .sourceType("supplier").state("DRAFT").build();
//         stubReceiptApproval(serial, item(false));
//         when(serialInventoryCustomRepository.activateSerials(eq(CONTEXT), anyList()))
//                 .thenReturn(1);
//         when(serialInventoryCustomRepository.activateTransactionSerials(eq(CONTEXT), anyList()))
//                 .thenReturn(1);
//
//         service.confirmReceiptSerialApproved(CONTEXT, HEADER_ID);
//
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).activateSerials(eq(CONTEXT), captor.capture());
//         assertThat(captor.getValue()).singleElement().satisfies(approved -> {
//             assertThat(approved.getSerialCode()).isEqualTo("SUP-001");
//             assertThat(approved.getSupplierSerialCode()).isEqualTo("SUP-001");
//             assertThat(approved.getSourceType()).isEqualTo("supplier");
//         });
//         verify(serialInventoryCustomRepository).insertInventories(eq(CONTEXT), anyList());
//     }
//
//     @Test
//     void issuedSupplierSerialIsSelectedFromInventoryWithoutCheckingMasterSource() {
//         InvTransaction issueTransaction = InvTransaction.builder()
//                 .id(TRANSACTION_ID).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
//                 .itemId(ITEM_ID).quantity(BigDecimal.ONE).build();
//         Item serialItem = item(false);
//         LotTransaction issueLot = LotTransaction.builder()
//                 .id(701L).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
//                 .invTransactionId(TRANSACTION_ID).itemId(ITEM_ID)
//                 .lotId(1L).siteId(11L).warehouseId(21L).locationId(31L)
//                 .quantity(BigDecimal.ONE).build();
//         SerialInventory supplierInventory = SerialInventory.builder()
//                         .id(801L).companyId(COMPANY_ID).serialId(501L).itemId(ITEM_ID)
//                         .lotId(1L).siteId(11L).warehouseId(21L).locationId(31L)
//                         .quantity(BigDecimal.ONE).state("AVAILABLE").build();
//         when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Stream.of(issueTransaction));
//         when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
//                 .thenReturn(List.of(serialItem));
//         when(lotTransactionRepo.findAllByCompanyIdAndInvTransactionIdIn(
//                 COMPANY_ID, Set.of(TRANSACTION_ID))).thenReturn(List.of(issueLot));
//         when(serialInventoryCustomRepository.findAvailableInventories(
//                 eq(CONTEXT), anyList())).thenReturn(List.of(supplierInventory));
//
//         service.createIssueSerialDraft(CONTEXT, HEADER_ID);
//
//         @SuppressWarnings("unchecked")
//         ArgumentCaptor<List<InvTransactionSerial>> captor = ArgumentCaptor.forClass(List.class);
//         verify(serialInventoryCustomRepository).insertTransactionSerials(
//                 eq(CONTEXT), captor.capture());
//         assertThat(captor.getValue()).singleElement().satisfies(history ->
//                 assertThat(history.getSerialId()).isEqualTo(501L));
//         verifyNoInteractions(serialRepository);
//     }
//
//     @Test
//     void receiptApprovalRejectsSerialChangedByConcurrentImport() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
//                 .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
//                 .serialCode("SUP-001").supplierSerialCode("SUP-001")
//                 .sourceType("supplier").state("DRAFT").version(3L).build();
//         stubReceiptApproval(serial, item(false));
//         when(serialInventoryCustomRepository.activateSerials(eq(CONTEXT), anyList()))
//                 .thenReturn(0);
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_receipt_concurrent_changed,
//                 () -> service.confirmReceiptSerialApproved(CONTEXT, HEADER_ID));
//     }
//
//     @Test
//     void supplierImportRejectsCaseInsensitiveDuplicateInsidePayload() {
//         Serial first = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
//         Serial second = Serial.builder().id(502L).companyId(COMPANY_ID).state("DRAFT").build();
//         stubImport(List.of(first, second), List.of(serialDto("SUP-001"), serialDto(" sup-001 ")));
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_import_duplicate_serial_code,
//                 () -> service.importData(
//                         CONTEXT,
//                         importRequest(List.of(serialDto("SUP-001"), serialDto(" sup-001 ")))));
//     }
//
//     @Test
//     void supplierImportRejectsInternalWhitespaceAndSpecialCharacters() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
//         stubImport(serial, List.of(serialDto("SUP 001/@")));
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_import_invalid_serial_code,
//                 () -> service.importData(
//                         CONTEXT,
//                         importRequest(List.of(serialDto("SUP 001/@")))));
//     }
//
//     @Test
//     void supplierImportRejectsCodeExistingInAnyLifecycleState() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
//         stubImport(serial, List.of(serialDto("SUP-001")));
//         when(serialRepository.findExistingSerialCodes(
//                 COMPANY_ID, HEADER_ID, new String[]{"SUP-001"}, "DRAFT"))
//                 .thenReturn(Set.of("SUP-001"));
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_exists_code,
//                 () -> service.importData(CONTEXT, importRequest(List.of(serialDto("SUP-001")))));
//     }
//
//     @Test
//     void concurrentUniqueConstraintIsTranslatedToSerialValidation() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
//         stubImport(serial, List.of(serialDto("SUP-001")));
//         doThrow(new DataIntegrityViolationException("duplicate"))
//                 .when(serialInventoryCustomRepository)
//                 .updateDraftSerialIdentities(eq(CONTEXT), anyList());
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_exists_code,
//                 () -> service.importData(CONTEXT, importRequest(List.of(serialDto("SUP-001")))));
//     }
//
//     @Test
//     void concurrentReimportOfSameDraftIsRejectedInsteadOfOverwriting() {
//         Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
//                 .sourceType("supplier").state("DRAFT").version(3L).build();
//         stubImport(serial, List.of(serialDto("SUP-001")));
//         when(serialInventoryCustomRepository.updateDraftSerialIdentities(
//                 eq(CONTEXT), anyList())).thenReturn(0);
//
//         assertValidationCode(
//                 ValidationCode.serial_validate_import_concurrent_changed,
//                 () -> service.importData(CONTEXT, importRequest(List.of(serialDto("SUP-001")))));
//     }
//
//     private void stubImport(Serial serial, List<SerialDTO> imports) {
//         stubImport(List.of(serial), imports);
//     }
//
//     private void stubImport(List<Serial> serials, List<SerialDTO> imports) {
//         stubImport(serials, imports, item(false));
//     }
//
//     private void stubImport(List<Serial> serials, List<SerialDTO> imports, Item item) {
//         InvTransaction transaction = transaction(serials.size());
//         List<InvTransactionSerial> histories = serials.stream()
//                 .<InvTransactionSerial>map(serial -> InvTransactionSerial.builder()
//                         .id(serial.getId() + 1000)
//                         .companyId(COMPANY_ID)
//                         .headerId(HEADER_ID)
//                         .transactionId(TRANSACTION_ID)
//                         .itemId(ITEM_ID)
//                         .serialId(serial.getId())
//                         .state("DRAFT")
//                         .build())
//                 .toList();
//
//         when(invHeaderRepo.findByCompanyIdAndId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Optional.of(InvHeader.builder()
//                         .id(HEADER_ID).companyId(COMPANY_ID).transaction("GR").build()));
//         when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Stream.of(transaction));
//         when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
//                 .thenReturn(List.of(item));
//         when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
//                 COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(histories);
//         when(serialRepository.findSerialsByHeaderId(COMPANY_ID, HEADER_ID)).thenReturn(serials);
//         lenient().when(serialRepository.findExistingSerialCodes(
//                         eq(COMPANY_ID), eq(HEADER_ID), any(String[].class), eq("DRAFT")))
//                 .thenReturn(Set.of());
//         lenient().when(serialInventoryCustomRepository.updateDraftSerialIdentities(
//                         eq(CONTEXT), anyList()))
//                 .thenReturn(serials.size());
//     }
//
//     private void stubReceiptApproval(Serial serial, Item item) {
//         InvTransaction transaction = transaction(1);
//         InvTransactionSerial history = InvTransactionSerial.builder()
//                 .id(601L).companyId(COMPANY_ID).headerId(HEADER_ID)
//                 .transactionId(TRANSACTION_ID).itemId(ITEM_ID)
//                 .serialId(serial.getId()).state("DRAFT").quantity(BigDecimal.ONE)
//                 .build();
//         when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
//                 .thenReturn(Stream.of(transaction));
//         when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
//                 .thenReturn(List.of(item));
//         when(serialRepository.findByCompanyIdAndSourceTransactionIdInAndState(
//                 COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT")).thenReturn(List.of(serial));
//         when(transactionSerialRepository.findByCompanyIdAndTransactionIdInAndState(
//                 COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT")).thenReturn(List.of(history));
//         when(sequenceService.nextSerialCodes(COMPANY_ID, "serial_", 0))
//                 .thenReturn(List.of());
//     }
//
//     private InvTransaction transaction(int quantity) {
//         return InvTransaction.builder()
//                 .id(TRANSACTION_ID)
//                 .companyId(COMPANY_ID)
//                 .invHeaderId(HEADER_ID)
//                 .itemId(ITEM_ID)
//                 .quantity(BigDecimal.valueOf(quantity))
//                 .build();
//     }
//
//     private Item item(boolean systemSerial) {
//         return Item.builder()
//                 .id(ITEM_ID)
//                 .companyId(COMPANY_ID)
//                 .code("PHONE-01")
//                 .serialRequired(true)
//                 .systemSerial(systemSerial)
//                 .build();
//     }
//
//     private SerialDTO serialDto(String code) {
//         return SerialDTO.builder().itemCode("PHONE-01").serialCode(code).build();
//     }
//
//     private ImportSerials importRequest(List<SerialDTO> serials) {
//         ImportSerials request = new ImportSerials();
//         request.setHeaderId(HEADER_ID);
//         request.setSerials(serials);
//         return request;
//     }
//
//     private void assertValidationCode(ValidationCode validationCode, Runnable action) {
//         BusinessException exception = assertThrows(BusinessException.class, action::run);
//         assertEquals(validationCode.getCode(), exception.getCode());
//     }
// }
