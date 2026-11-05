package com.xdp.inv.serial.validation;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialValidationHandlerTest {

    @Mock InvHeaderRepo headerRepository;
    @Mock SerialTransactionRepo serialTransactionRepository;
    @Mock SerialInventoryRepo serialInventoryRepository;
    @Mock SerialRepo serialRepository;
    @Mock SerialTransactionSupport transactionSupport;
    @InjectMocks SerialValidationHandler service;

    private final RequestContext context = RequestContext.of(137L, "tester");
    private final InvTransaction transaction = InvTransaction.builder()
            .id(10L)
            .itemId(20L)
            .quantity(BigDecimal.valueOf(2))
            .build();
    private final ItemDTO serialItem = ItemDTO.builder()
            .id(20L)
            .serialRequired(true)
            .build();

    @BeforeEach
    void setUpCommonData() {
        when(transactionSupport.loadTransactions(137L, 99L))
                .thenReturn(List.of(transaction));
        when(transactionSupport.loadItems(any(), eq(List.of(transaction))))
                .thenReturn(Map.of(20L, serialItem));
        when(transactionSupport.requireItem(transaction, Map.of(20L, serialItem)))
                .thenReturn(serialItem);
    }

    @Test
    void validateGRMoiDoiChieuDraftVaMasterDraft() {
        mockHeader("GR", ApplicationConstants.STATUS_NEW);
        mockSerialQuantity();
        List<SerialTransaction> drafts = histories(1L, 2L, SerialState.DRAFT.getValue());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.DRAFT.getValue())).thenReturn(drafts);
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.ACTIVE.getValue())).thenReturn(List.of());
        when(serialRepository.countByCompanyIdAndIdInAndState(
                137L, Set.of(1L, 2L), SerialState.DRAFT.getValue())).thenReturn(2L);
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1L, 2L))).thenReturn(List.of());

        SerialValidationResult result = service.validate(context, 99L);

        assertThat(result.valid()).isTrue();
        assertThat(result.expectedQuantity()).isEqualTo(2);
        assertThat(result.draftHistoryQuantity()).isEqualTo(2);
        assertThat(result.masterQuantity()).isEqualTo(2);
        assertThat(result.issues()).isEmpty();
    }

    @Test
    void validateAuditTangDinhTuyenAdjInVaDoiChieuMasterDraft() {
        when(headerRepository.findByCompanyIdAndId(137L, 99L))
                .thenReturn(Optional.of(InvHeader.builder()
                        .id(99L).companyId(137L).transaction("ADJ-IN").type("AUDIT")
                        .status(ApplicationConstants.STATUS_NEW).build()));
        mockSerialQuantity();
        List<SerialTransaction> drafts = histories(1L, 2L, SerialState.DRAFT.getValue());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.DRAFT.getValue())).thenReturn(drafts);
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.ACTIVE.getValue())).thenReturn(List.of());
        when(serialRepository.countByCompanyIdAndIdInAndState(
                137L, Set.of(1L, 2L), SerialState.DRAFT.getValue())).thenReturn(2L);
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1L, 2L))).thenReturn(List.of());

        SerialValidationResult result = service.validate(context, 99L);

        assertThat(result.operation()).isEqualTo("ADJ_IN");
        assertThat(result.valid()).isTrue();
        assertThat(result.masterQuantity()).isEqualTo(2);
    }

    @Test
    void validateGIDaDuyetKhongDungTonHienTaiDeKetLuanSai() {
        mockHeader("GI", ApplicationConstants.STATUS_APPROVED);
        mockSerialQuantity();
        List<SerialTransaction> active = histories(1L, 2L, SerialState.ACTIVE.getValue());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.DRAFT.getValue())).thenReturn(List.of());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.ACTIVE.getValue())).thenReturn(active);
        when(serialRepository.countByCompanyIdAndIdInAndState(
                137L, Set.of(1L, 2L), SerialState.ACTIVE.getValue())).thenReturn(2L);
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1L, 2L))).thenReturn(List.of());

        SerialValidationResult result = service.validate(context, 99L);

        assertThat(result.valid()).isTrue();
        assertThat(result.currentInventoryQuantity()).isZero();
        assertThat(result.activeHistoryQuantity()).isEqualTo(2);
    }

    @Test
    void validateGiRetTheoTransTypeDuTransactionLaGi() {
        when(headerRepository.findByCompanyIdAndId(137L, 99L))
                .thenReturn(Optional.of(InvHeader.builder()
                        .id(99L)
                        .companyId(137L)
                        .transaction("GI")
                        .transType("GI-RET")
                        .status(ApplicationConstants.STATUS_APPROVED)
                        .build()));
        mockSerialQuantity();
        List<SerialTransaction> active = histories(1L, 2L, SerialState.ACTIVE.getValue());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.DRAFT.getValue())).thenReturn(List.of());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.ACTIVE.getValue())).thenReturn(active);
        when(serialRepository.countByCompanyIdAndIdInAndState(
                137L, Set.of(1L, 2L), SerialState.ACTIVE.getValue())).thenReturn(2L);
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1L, 2L))).thenReturn(List.of());

        SerialValidationResult result = service.validate(context, 99L);

        assertThat(result.operation()).isEqualTo("GI_RET");
        assertThat(result.valid()).isTrue();
    }

    @Test
    void validateTransferPendingBaoSaiKhiThieuReservation() {
        mockHeader("TRANSFER", ApplicationConstants.STATUS_PENDING);
        mockSerialQuantity();
        List<SerialTransaction> drafts = histories(1L, SerialState.DRAFT.getValue());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.DRAFT.getValue())).thenReturn(drafts);
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.ACTIVE.getValue())).thenReturn(List.of());
        when(serialRepository.countByCompanyIdAndIdInAndState(
                137L, Set.of(1L), SerialState.ACTIVE.getValue())).thenReturn(1L);
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                137L, Set.of(1L))).thenReturn(List.of());

        SerialValidationResult result = service.validate(context, 99L);

        assertThat(result.valid()).isFalse();
        assertThat(result.issues()).extracting(SerialValidationIssue::messageKey)
                .containsExactly(SerialValidationHandler.DRAFT_HISTORY_MISMATCH);
    }

    @Test
    void validateKhongQueryMasterVaInventoryKhiChungTuKhongCoSerial() {
        mockHeader("GR", ApplicationConstants.STATUS_NEW);
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.DRAFT.getValue())).thenReturn(List.of());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                137L, 99L, SerialState.ACTIVE.getValue())).thenReturn(List.of());
        when(transactionSupport.requireItem(transaction, Map.of(20L, serialItem)))
                .thenReturn(ItemDTO.builder().id(20L).serialRequired(false).build());

        SerialValidationResult result = service.validate(context, 99L);

        assertThat(result.valid()).isTrue();
        verify(serialRepository, never()).countByCompanyIdAndIdInAndState(
                org.mockito.ArgumentMatchers.eq(137L), anySet(),
                org.mockito.ArgumentMatchers.anyString());
        verify(serialInventoryRepository, never())
                .findByCompanyIdAndSerialIdIn(org.mockito.ArgumentMatchers.eq(137L), anySet());
    }

    private void mockHeader(String operation, Integer status) {
        when(headerRepository.findByCompanyIdAndId(137L, 99L))
                .thenReturn(Optional.of(InvHeader.builder()
                        .id(99L)
                        .companyId(137L)
                        .transaction(operation)
                        .status(status)
                        .build()));
    }

    private void mockSerialQuantity() {
        when(transactionSupport.requireQuantity(BigDecimal.valueOf(2))).thenReturn(2);
    }

    private List<SerialTransaction> histories(
            Long firstSerialId,
            Long secondSerialId,
            String state
    ) {
        return List.of(history(firstSerialId, state), history(secondSerialId, state));
    }

    private List<SerialTransaction> histories(Long serialId, String state) {
        return List.of(history(serialId, state));
    }

    private SerialTransaction history(Long serialId, String state) {
        return SerialTransaction.builder()
                .transactionId(10L)
                .serialId(serialId)
                .state(state)
                .build();
    }
}
