package com.xdp.inv.service;

import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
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
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialServiceReceiptIdentityTest {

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
    void receiptDraftCreatesNullIdentitySlotsInsteadOfDuplicatePlaceholders() {
        InvTransaction transaction = transaction(2);
        Item item = item(false);
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction));
        when(itemRepo.findByCompanyIdAndId(COMPANY_ID, ITEM_ID)).thenReturn(Optional.of(item));

        service.createReceiptSerialDraft(CONTEXT, HEADER_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
        verify(serialRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(2).allSatisfy(serial -> {
            assertThat(serial.getSerialCode()).isNull();
            assertThat(serial.getSupplierSerialCode()).isNull();
            assertThat(serial.getSourceType()).isEqualTo("supplier");
            assertThat(serial.getState()).isEqualTo("DRAFT");
        });
    }

    @Test
    void supplierImportStoresActualCodeAsCanonicalIdentity() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
        stubImport(serial, List.of(serialDto("  sup-001  ")));

        service.importData(CONTEXT, importRequest(List.of(serialDto("  sup-001  "))));

        assertThat(serial.getSerialCode()).isEqualTo("SUP-001");
        assertThat(serial.getSupplierSerialCode()).isEqualTo("SUP-001");
        verify(serialRepository).findExistingSerialCodes(
                COMPANY_ID, HEADER_ID, new String[]{"SUP-001"});
        verify(serialRepository).flush();
    }

    @Test
    void supplierImportRejectsCaseInsensitiveDuplicateInsidePayload() {
        Serial first = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
        Serial second = Serial.builder().id(502L).companyId(COMPANY_ID).state("DRAFT").build();
        stubImport(List.of(first, second), List.of(serialDto("SUP-001"), serialDto(" sup-001 ")));

        assertValidationCode(
                ValidationCode.serial_validate_import_duplicate_serial_code,
                () -> service.importData(
                        CONTEXT,
                        importRequest(List.of(serialDto("SUP-001"), serialDto(" sup-001 ")))));
    }

    @Test
    void supplierImportRejectsInternalWhitespaceAndSpecialCharacters() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
        stubImport(serial, List.of(serialDto("SUP 001/@")));

        assertValidationCode(
                ValidationCode.serial_validate_import_invalid_serial_code,
                () -> service.importData(
                        CONTEXT,
                        importRequest(List.of(serialDto("SUP 001/@")))));
    }

    @Test
    void supplierImportRejectsCodeExistingInAnyLifecycleState() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
        stubImport(serial, List.of(serialDto("SUP-001")));
        when(serialRepository.findExistingSerialCodes(
                COMPANY_ID, HEADER_ID, new String[]{"SUP-001"}))
                .thenReturn(Set.of("SUP-001"));

        assertValidationCode(
                ValidationCode.serial_validate_exists_code,
                () -> service.importData(CONTEXT, importRequest(List.of(serialDto("SUP-001")))));
    }

    @Test
    void concurrentUniqueConstraintIsTranslatedToSerialValidation() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID).state("DRAFT").build();
        stubImport(serial, List.of(serialDto("SUP-001")));
        doThrow(new DataIntegrityViolationException("duplicate")).when(serialRepository).flush();

        assertValidationCode(
                ValidationCode.serial_validate_exists_code,
                () -> service.importData(CONTEXT, importRequest(List.of(serialDto("SUP-001")))));
    }

    private void stubImport(Serial serial, List<SerialDTO> imports) {
        stubImport(List.of(serial), imports);
    }

    private void stubImport(List<Serial> serials, List<SerialDTO> imports) {
        InvTransaction transaction = transaction(serials.size());
        Item item = item(false);
        List<InvTransactionSerial> histories = serials.stream()
                .<InvTransactionSerial>map(serial -> InvTransactionSerial.builder()
                        .id(serial.getId() + 1000)
                        .companyId(COMPANY_ID)
                        .headerId(HEADER_ID)
                        .transactionId(TRANSACTION_ID)
                        .itemId(ITEM_ID)
                        .serialId(serial.getId())
                        .state("DRAFT")
                        .build())
                .toList();

        when(invHeaderRepo.findByCompanyIdAndId(COMPANY_ID, HEADER_ID))
                .thenReturn(Optional.of(InvHeader.builder()
                        .id(HEADER_ID).companyId(COMPANY_ID).transaction("GR").build()));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction));
        when(itemRepo.findAllByCompanyIdAndIdIn(COMPANY_ID, Set.of(ITEM_ID)))
                .thenReturn(List.of(item));
        when(transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(histories);
        when(serialRepository.findSerialsByHeaderId(COMPANY_ID, HEADER_ID)).thenReturn(serials);
        lenient().when(serialRepository.findExistingSerialCodes(
                        eq(COMPANY_ID), eq(HEADER_ID), any(String[].class)))
                .thenReturn(Set.of());
    }

    private InvTransaction transaction(int quantity) {
        return InvTransaction.builder()
                .id(TRANSACTION_ID)
                .companyId(COMPANY_ID)
                .invHeaderId(HEADER_ID)
                .itemId(ITEM_ID)
                .quantity(BigDecimal.valueOf(quantity))
                .build();
    }

    private Item item(boolean systemSerial) {
        return Item.builder()
                .id(ITEM_ID)
                .companyId(COMPANY_ID)
                .code("PHONE-01")
                .serialRequired(true)
                .systemSerial(systemSerial)
                .build();
    }

    private SerialDTO serialDto(String code) {
        return SerialDTO.builder().itemCode("PHONE-01").serialCode(code).build();
    }

    private ImportSerials importRequest(List<SerialDTO> serials) {
        ImportSerials request = new ImportSerials();
        request.setHeaderId(HEADER_ID);
        request.setSerials(serials);
        return request;
    }

    private void assertValidationCode(ValidationCode validationCode, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(validationCode.getCode(), exception.getCode());
    }
}
