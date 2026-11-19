package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.service.StockLimitService;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.LotAssignmentPolicyService;
import com.xdp.inv.service.ReceiptExpiryService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class InvHeaderSubmissionManualLotTest {

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GR-PO", "GR-PROD", "GR-MATERIAL"})
    void submissionRejectsSharedManualCatalogBeforeWorkflowSerialAndPendingWrites(String transType) {
        RequestContext context = RequestContext.of(137L, "tester");
        Instant time = Instant.parse("2026-10-27T03:00:00Z");
        InvHeader header = InvHeader.builder().id(100L).companyId(137L)
                .transaction(TransactionType.GR.getValue()).transType(transType)
                .transDate(time).status(ApplicationConstants.STATUS_NEW).build();
        InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
        when(documents.findById(context, 100L)).thenReturn(header);
        InvTransactionRepo transactions = mock(InvTransactionRepo.class);
        when(transactions.findWithUnwrittenHeaders(137L, Set.of(100L)))
                .thenAnswer(call -> Stream.of(line(11L, 10L), line(12L, 20L)));
        MdInventoryCatalog items = mock(MdInventoryCatalog.class);
        when(items.validationItemsByIds(context, Set.of(10L, 20L))).thenAnswer(call -> (Stream.of(
                ItemDTO.builder().id(10L).code("ITEM-A").status(1).useManualLot(true)
                        .expiryManaged(false).expiryPolicyVersion(1L).build(),
                ItemDTO.builder().id(20L).code("ITEM-B").status(1).useManualLot(true)
                        .expiryManaged(false).expiryPolicyVersion(1L).build())).collect(Collectors.toMap(ItemDTO::getId, Function.identity())));
        ManualLotReceiptCustomRepo catalogRepo = mock(ManualLotReceiptCustomRepo.class);
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-SHARED").status(1)
                .validFrom(time.minusSeconds(86400)).validTo(time.plusSeconds(86400)).build();
        when(catalogRepo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        InvTransactionCustomRepo transactionWriter = mock(InvTransactionCustomRepo.class);
        ReceiptExpiryService receiptValidation = new ReceiptExpiryService(transactions, items,
                mock(RedisLockService.class), new LotAssignmentPolicyService(catalogRepo), transactionWriter);
        InvHeaderSubmissionValidator validator = mock(InvHeaderSubmissionValidator.class);
        InvHeaderWorkflowSnapshotService snapshots = mock(InvHeaderWorkflowSnapshotService.class);
        InvHeaderWorkflowResources resources = mock(InvHeaderWorkflowResources.class);
        InvHeaderWriter headerWriter = mock(InvHeaderWriter.class);
        SupportService support = mock(SupportService.class);
        SerialFacade serials = mock(SerialFacade.class);
        GrPoRefService grPoRefs = mock(GrPoRefService.class);
        WorkflowService workflow = mock(WorkflowService.class);
        InvHeaderSubmissionService submission = new InvHeaderSubmissionService(documents, validator,
                snapshots, resources, headerWriter, transactions, null, support, serials, null,
                grPoRefs, receiptValidation, workflow, null, null, null, null, null,
                mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class), mock(StockLimitService.class));

        assertThatThrownBy(() -> submission.submit(context, 100L))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode());
                    assertThat(MessageContext.getMessage(failure.getMessage(), failure.getArgs(),
                            Locale.forLanguageTag("vi")))
                            .contains("ITEM-B", "LOT-SHARED", "ITEM-A", "Vui lòng chọn lô riêng")
                            .doesNotContain("{0}", "{1}");
                });

        assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_NEW);
        verify(validator).validateHeader(context, header);
        verifyNoMoreInteractions(validator);
        verifyNoInteractions(transactionWriter, snapshots, resources, headerWriter, support, serials, grPoRefs,
                workflow);
        verify(catalogRepo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(catalogRepo);
    }

    private static InvTransactionDTO line(Long id, Long itemId) {
        return InvTransactionDTO.builder().id(id).itemId(itemId).siteId(30L).warehouseId(40L)
                .itemCode(itemId.equals(10L) ? "ITEM-A" : "ITEM-B")
                .useManualLot(true).selectedLotCatalogId(50L).build();
    }
}
