package com.xdp.inv.handler.import_data.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.LotAssignmentPolicyService;
import com.xdp.inv.service.LotAssignmentPolicyService.ReceiptCatalogs;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GrImportHandlerManualLotTest {

    private final RequestContext context = RequestContext.of(137L, "import-test");

    @Test
    void importGrReportsMissingManualCatalogOnTheSourceTransaction() {
        LotAssignmentPolicyService policy = mock(LotAssignmentPolicyService.class);
        ExposedGrImportHandler handler = new ExposedGrImportHandler(policy);
        Instant transDate = Instant.parse("2026-09-16T08:00:00Z");
        InvHeaderDTO header = InvHeaderDTO.builder().transDate(transDate).build();
        InvTransactionDTO row = InvTransactionDTO.builder()
                .checkId(9001L).itemId(10L).siteId(20L).warehouseId(30L).build();
        when(policy.applyImportDraftPolicy(isNull(), eq(transDate), eq(row), any(ReceiptCatalogs.class))).thenReturn(
                new BusinessException(ApplicationConstants.ValidationCode.lot_policy_manual_catalog_required));
        ImportErrors errors = new ImportErrors();

        handler.process(context, header, row, errors);

        assertThat(errors.getTransactions().get(9001L)).singleElement()
                .satisfies(error -> {
                    assertThat(error.getField()).isEqualTo("selectedLotCatalogId");
                    assertThat(error.getMessage()).isNotBlank();
                });
        verify(policy).applyImportDraftPolicy(isNull(), eq(transDate), eq(row), any(ReceiptCatalogs.class));
        verifyNoInteractions(handler.accountingService());
    }

    @Test
    void importGrReportsIneligibleManualCatalogBeforeAccountingOrPersistence() {
        LotAssignmentPolicyService policy = mock(LotAssignmentPolicyService.class);
        ExposedGrImportHandler handler = new ExposedGrImportHandler(policy);
        Instant transDate = Instant.parse("2026-09-16T08:00:00Z");
        InvHeaderDTO header = InvHeaderDTO.builder().transDate(transDate).build();
        InvTransactionDTO row = InvTransactionDTO.builder()
                .checkId(9002L).itemId(10L).siteId(20L).warehouseId(30L)
                .selectedLotCatalogId(501L).build();
        when(policy.applyImportDraftPolicy(isNull(), eq(transDate), eq(row), any(ReceiptCatalogs.class))).thenReturn(
                new BusinessException(ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible));
        ImportErrors errors = new ImportErrors();

        handler.process(context, header, row, errors);

        assertThat(errors.getTransactions().get(9002L)).singleElement()
                .satisfies(error -> assertThat(error.getField())
                        .isEqualTo("selectedLotCatalogId"));
        verify(policy).applyImportDraftPolicy(isNull(), eq(transDate), eq(row), any(ReceiptCatalogs.class));
        verifyNoInteractions(handler.accountingService());
    }

    private static final class ExposedGrImportHandler extends GrImportHandler {
        private ExposedGrImportHandler(LotAssignmentPolicyService policy) {
            this.lotAssignmentPolicyService = policy;
            this.invAccountingService = mock(InvAccountingService.class);
        }

        private void process(
                RequestContext context,
                InvHeaderDTO header,
                InvTransactionDTO row,
                ImportErrors errors
        ) {
            processBusinessTransaction(
                    context, header, row, new RefTransactionResponse(), errors);
        }

        private InvAccountingService accountingService() {
            return invAccountingService;
        }
    }
}
