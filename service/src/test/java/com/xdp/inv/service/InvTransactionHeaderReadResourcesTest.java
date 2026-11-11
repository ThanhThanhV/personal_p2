package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.wms.operation.service.query.WmsPutAwayProgressService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Giữ số query theo batch và đóng cursor cả khi đọc dữ liệu lỗi.
 */
class InvTransactionHeaderReadResourcesTest {
    @ParameterizedTest
    @ValueSource(strings = {"success", "lots", "transactions"})
    void docHeaderChuaLuuTheoBatchVaDongStreamDungLuc(String outcome) {
        InvTransactionRepo transactions = mock(InvTransactionRepo.class);
        LotTransactionRepo lots = mock(LotTransactionRepo.class);
        InvHeaderWriter writer = mock(InvHeaderWriter.class);
        InvTransactionService service = new InvTransactionService(
                mock(WmsPutAwayProgressService.class), mock(InvHeaderRepo.class),
                mock(ReceiptExpiryService.class), mock(PoItemUsageClient.class), writer,
                mock(TransactionTemplate.class));
        ReflectionTestUtils.setField(service, "invTransactionRepo", transactions);
        ReflectionTestUtils.setField(service, "lotTransactionRepo", lots);
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        ReflectionTestUtils.setField(service, "mdCatalog", catalog);
        RequestContext context = RequestContext.of(137L, "tester");
        Set<Long> headerIds = Set.of(10L, 20L);
        Map<Long, InvHeaderDTO> headers = Map.of(
                10L, InvHeaderDTO.builder().id(10L).transaction("GR").status(1).build(),
                20L, InvHeaderDTO.builder().id(20L).transaction("GR").status(1).build());
        when(transactions.findByCompanyIdAndInvHeaderIdIn(137L, headerIds)).thenReturn(List.of(
                InvTransaction.builder().id(100L).baseQuantity(new BigDecimal("2"))
                        .unitBase("EA").pickingExecutionId(9L).build()));

        IllegalStateException failure = new IllegalStateException("read failed");
        AtomicBoolean lotsClosed = new AtomicBoolean();
        AtomicBoolean transactionsClosed = new AtomicBoolean();
        LotTransactionDTO lot = LotTransactionDTO.builder().id(101L).invTransactionId(100L).build();
        when(lots.findByHeaderIds(137L, headerIds)).thenReturn(Stream.of(lot)
                .peek(row -> {
                    if ("lots".equals(outcome)) {
                        throw failure;
                    }
                })
                .onClose(() -> lotsClosed.set(true)));
        when(transactions.findWithUnwrittenHeaders(137L, headerIds)).thenAnswer(call -> {
            assertThat(lotsClosed).isTrue();
            return Stream.of(InvTransactionDTO.builder().id(100L).invHeaderId(10L).build())
                    .peek(row -> {
                        if ("transactions".equals(outcome)) {
                            throw failure;
                        }
                    })
                    .onClose(() -> transactionsClosed.set(true));
        });

        if ("success".equals(outcome)) {
            assertThat(service.getListDTOByHeaderSnapshots(context, headers)).singleElement().satisfies(row -> {
                assertThat(row.getTransaction()).isEqualTo("GR");
                assertThat(row.getBaseQuantity()).isEqualByComparingTo("2");
                assertThat(row.getUnitBase()).isEqualTo("EA");
                assertThat(row.getPickingExecutionId()).isEqualTo(9L);
                assertThat(row.getLotTransactions()).containsExactly(lot);
            });
        } else {
            assertThatThrownBy(() -> service.getListDTOByHeaderSnapshots(context, headers)).isSameAs(failure);
        }

        assertThat(lotsClosed).isTrue();
        assertThat(transactionsClosed.get()).isEqualTo(!"lots".equals(outcome));
        verify(transactions).findByCompanyIdAndInvHeaderIdIn(137L, headerIds);
        verify(lots).findByHeaderIds(137L, headerIds);
        if (!"lots".equals(outcome)) verify(transactions).findWithUnwrittenHeaders(137L, headerIds);
        verifyNoMoreInteractions(transactions, lots);
        verifyNoInteractions(writer);
    }
}
