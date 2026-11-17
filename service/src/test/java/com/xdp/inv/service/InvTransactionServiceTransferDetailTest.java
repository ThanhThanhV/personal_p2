package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.inv.wms.operation.service.query.WmsPutAwayProgressService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvTransactionServiceTransferDetailTest {

    @Test
    void loadsTransferLinesWithLotPairsAndAccountingInThreeBatchQueries() {
        InvTransactionRepo transactionRepo = mock(InvTransactionRepo.class);
        LotTransactionRepo lotTransactionRepo = mock(LotTransactionRepo.class);
        InvAccountingService accountingService = mock(InvAccountingService.class);
        InvTransactionService service = new InvTransactionService(
                mock(WmsPutAwayProgressService.class), mock(InvHeaderRepo.class),
                mock(ReceiptExpiryService.class), mock(PoItemUsageClient.class),
                mock(InvHeaderWriter.class), mock(TransactionTemplate.class));
        ReflectionTestUtils.setField(service, "invTransactionRepo", transactionRepo);
        ReflectionTestUtils.setField(service, "lotTransactionRepo", lotTransactionRepo);
        ReflectionTestUtils.setField(service, "invAccountingService", accountingService);

        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        ReflectionTestUtils.setField(service, "mdCatalog", catalog);
        RequestContext context = RequestContext.of(1L, "tester");
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .id(10L).invHeaderId(20L)
                .siteCode("SITE-A").warehouseCode("WH-A")
                .toSiteCode("SITE-B").toWarehouseCode("WH-B")
                .build();
        LotTransactionDTO source = lot(100L, "PAIR-1", "source");
        LotTransactionDTO target = lot(101L, "PAIR-1", "target");
        InvAccountingDTO debit = InvAccountingDTO.builder()
                .id(200L).invTransactionId(10L).type("DEBIT").build();
        InvAccountingDTO credit = InvAccountingDTO.builder()
                .id(201L).invTransactionId(10L).type("CREDIT").build();

        when(transactionRepo.findTransferByHeaderIds(
                1L, Set.of(20L), ApplicationConstants.TransactionType.TRANSFER.getValue()))
                .thenReturn(Stream.of(transaction));
        when(lotTransactionRepo.findByHeaderIds(1L, Set.of(20L)))
                .thenReturn(Stream.of(source, target));
        when(accountingService.getDTOMapByTransactionIds(context, Set.of(10L)))
                .thenReturn(Map.of(10L, List.of(debit, credit)));

        List<InvTransactionDTO> result = service.getTransferDetailsByHeaderId(context, 20L);

        assertThat(result).containsExactly(transaction);
        assertThat(result.getFirst().getLotTransactions()).containsExactly(source, target);
        assertThat(result.getFirst().getInvAccountingDTOs()).containsExactly(debit, credit);
        verify(transactionRepo).findTransferByHeaderIds(
                1L, Set.of(20L), ApplicationConstants.TransactionType.TRANSFER.getValue());
        verify(lotTransactionRepo).findByHeaderIds(1L, Set.of(20L));
        verify(accountingService).getDTOMapByTransactionIds(context, Set.of(10L));
    }

    private LotTransactionDTO lot(Long id, String refCode, String refType) {
        return LotTransactionDTO.builder()
                .id(id)
                .invHeaderId(20L)
                .invTransactionId(10L)
                .refCode(refCode)
                .refType(refType)
                .quantity(BigDecimal.ONE)
                .build();
    }
}
