package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.inv.utils.ValidateUtils;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.text.MessageFormat;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TransferAvailabilityDiagnosticsTest {
    @Test
    void transferErrorTitlesNeverExposeUnresolvedPlaceholdersInAnyLocale() {
        for (String locale : List.of("", "_vi", "_lo")) {
            ResourceBundle bundle = ResourceBundle.getBundle("language/message" + locale);
            for (ApplicationConstants.ValidationCode code : List.of(
                    ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_pair,
                    ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_amount,
                    ApplicationConstants.ValidationCode.lot_transaction_validate_transfer_availability_conflicts)) {
                assertThat(bundle.getString(code.getTitle())).isNotBlank().doesNotContain("{", "}");
                assertThat(bundle.containsKey(code.getMsg())).isTrue();
            }
        }
        assertThat(Arrays.stream(ApplicationConstants.ValidationCode.values())
                .filter(code -> "9207".equals(code.getCode())).count()).isEqualTo(1);
    }

    @Test
    void emptyAutoLotsStillIdentifyItemStorageAndUnitWithoutEmptyLotLabel() {
        LotTransactionRepo repo = mock(LotTransactionRepo.class);
        InvTransactionDTO row = InvTransactionDTO.builder().itemCode("BEV20556")
                .itemName("Sparkling Nigori").unit("CHAI")
                .siteCode("06QTMELLOW").warehouseCode("MLBAR0101")
                .toSiteCode("06QTGINZA").toWarehouseCode("GZSAK0101").build();
        try (MockedStatic<MessageContext> messages = vietnameseMessages()) {
            Object[] args = TransferAvailabilityDiagnostics.describe(RequestContext.of(1L, "test"),
                    header(), "SAVE", 100L, List.of(), Map.of(), Map.of(), BigDecimal.ONE, repo, false, row);
            String message =
                    MessageContext.getMessage("lot_transaction.validate.transfer_availability_conflicts", args);
            assertThat(message).contains("BEV20556", "MLBAR0101", "GZSAK0101", "cần 1 CHAI",
                            "hiện còn 0 CHAI", "thiếu 1 CHAI")
                    .doesNotContain("Lô: .", "vị trí", "null", "dòng trước");
            verifyNoInteractions(repo);
        }
    }

    @Test
    void accountingMessageUsesBusinessContextAndOmitsMissingLocations() {
        InvTransactionDTO row = InvTransactionDTO.builder().id(707279616923904L)
                .itemCode("BEV20556").siteCode("06QTMELLOW").warehouseCode("MLBAR0101")
                .toSiteCode("06QTGINZA").toWarehouseCode("GZSAK0101").build();
        try (MockedStatic<MessageContext> messages = vietnameseMessages()) {
            String message = MessageContext.getMessage("inv_accounting.validate.invalid.transfer_pair",
                    new Object[]{TransferMessageContext.describe(row)});
            assertThat(message).contains("BEV20556", "06QTMELLOW", "MLBAR0101", "06QTGINZA", "GZSAK0101")
                    .doesNotContain("707", "vị trí", "null", "{0}");
            row.setLocationCode("A-01");
            row.setToLocationCode("B-01");
            assertThat(TransferMessageContext.describe(row)).contains("vị trí A-01", "vị trí B-01");
        }
    }

    @Test
    void saveKeepsRowErrorAndIncludesBlockingDocumentAndShortage() {
        LotTransactionRepo repo = conflicts();
        try (MockedStatic<MessageContext> messages = vietnameseMessages()) {
            Object[] args = TransferAvailabilityDiagnostics.describe(RequestContext.of(1L, "test"),
                    header(), "SAVE", 100L, List.of(lot()), Map.of(10L, new BigDecimal("30")),
                    Map.of(), new BigDecimal("25"), repo, false);
            Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();
            ValidateUtils.handleInfoMessages(true, errors, 100L, "quantity",
                    ApplicationConstants.ValidationCode.lot_transaction_validate_transfer_availability_conflicts, args);
            assertThat(errors).containsOnlyKeys(100L);
            assertThat(errors.get(100L).getFirst().getField()).isEqualTo("quantity");
            assertThat(errors.get(100L).getFirst().getMessage())
                    .contains("ADJ-OUT-001", "30 KG", "LOT-A", "hiện còn 20", "thiếu 5");
            verify(repo).findTransferAvailabilityConflicts(1L, Set.of(10L), 500L, false);
        }
    }

    @Test
    void submissionThrowsDetailedMessageAndReadsRequestHoldsToo() {
        LotTransactionRepo repo = conflicts();
        try (MockedStatic<MessageContext> messages = vietnameseMessages()) {
            assertThatThrownBy(() -> TransferAvailabilityDiagnostics.validateSubmission(
                    RequestContext.of(1L, "test"), header(), Map.of(10L, lot()),
                    Map.of(10L, new BigDecimal("30")), Map.of(10L, new BigDecimal("25")), repo))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(error -> {
                        BusinessException failure = (BusinessException) error;
                        // Exception giữ message key + args; advice của API mới resolve i18n.
                        assertThat(MessageContext.getMessage(failure.getMessage(), failure.getArgs()))
                                .contains("ADJ-OUT-001", "thiếu 5");
                    });
            verify(repo).findTransferAvailabilityConflicts(1L, Set.of(10L), 500L, true);
        }
    }

    @Test
    void successfulSubmissionDoesNotLoadDiagnosticDocuments() {
        LotTransactionRepo repo = mock(LotTransactionRepo.class);
        TransferAvailabilityDiagnostics.validateSubmission(RequestContext.of(1L, "test"), header(),
                Map.of(10L, lot()), Map.of(10L, new BigDecimal("30")),
                Map.of(10L, new BigDecimal("20")), repo);
        verifyNoInteractions(repo);
    }

    private LotTransactionRepo conflicts() {
        LotTransactionRepo repo = mock(LotTransactionRepo.class);
        when(repo.findTransferAvailabilityConflicts(anyLong(), anySet(), anyLong(), anyBoolean()))
                .thenReturn(Collections.singletonList(new Object[]{10L, "ADJ-OUT-001", "ADJ-OUT", "2",
                        new BigDecimal("30"), "KG"}));
        return repo;
    }

    private InvHeader header() {
        return InvHeader.builder().id(500L).code("TRANSFER-001").build();
    }

    private LotMaster lot() {
        return LotMaster.builder().id(10L).code("LOT-A").unit("KG").available(new BigDecimal("50")).build();
    }

    private MockedStatic<MessageContext> vietnameseMessages() {
        ResourceBundle bundle = ResourceBundle.getBundle("language/message_vi");
        MockedStatic<MessageContext> mock = mockStatic(MessageContext.class);
        mock.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                .thenAnswer(call -> MessageFormat.format(bundle.getString(call.getArgument(0)),
                        (Object[]) call.getArgument(1)));
        mock.when(() -> MessageContext.getMessage(anyString()))
                .thenAnswer(call -> bundle.getString(call.getArgument(0)));
        return mock;
    }
}
