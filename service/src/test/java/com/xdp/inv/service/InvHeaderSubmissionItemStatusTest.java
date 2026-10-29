package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.header.InvHeaderWorkflowTestFixture;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InvHeaderSubmissionItemStatusTest {
    @Mock
    ReceiptExpiryService receiptExpiryService;
    @Mock
    InvHeaderWriter headerWriter;
    @Mock
    InvTransactionRepo invTransactionRepo;
    @Mock
    LotTransactionRepo lotTransactionRepo;
    @Mock
    TransactionTemplate transactionTemplate;
    @InjectMocks
    InvHeaderService service;

    InvHeaderWorkflowTestFixture workflow;

    @BeforeEach
    void wireWorkflow() {
        workflow = InvHeaderWorkflowTestFixture.wire(service, this);
    }

    @ParameterizedTest
    @CsvSource({"GR,DIRECT", "GI,DIRECT", "ADJ-IN,DIRECT", "ADJ-OUT,DIRECT", "ADJ-IN,AUDIT", "ADJ-OUT,AUDIT",
            "TRANSFER,DIRECT"})
    void readsCurrentItemStatusInOneBatchForEveryPersistedTransactionType(String transaction, String type) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = InvHeader.builder().id(100L).companyId(137L)
                .transaction(transaction).transType(transaction).type(type).build();
        InvTransaction row = InvTransaction.builder().id(10L).itemId(20L).unit("EA")
                .siteId(30L).warehouseId(40L).toSiteId(30L).toWarehouseId(41L)
                .quantity(BigDecimal.ONE).unitCost(BigDecimal.TEN).pricingMethod("FIFO").totalAmount(BigDecimal.TEN)
                .build();
        InvTransactionService transactions = mock(InvTransactionService.class);
        InvAccountingRepo accounts = mock(InvAccountingRepo.class);
        if (Set.of("GR", "GI", "TRANSFER").contains(transaction)) {
            when(transactions.findByHeaderId(context, 100L)).thenReturn(List.of(row));
        } else if (!"AUDIT".equals(type)) {
            when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, 100L))
                    .thenAnswer(call -> Stream.of(row));
        }
        if (transaction.startsWith("ADJ")) {
            when(lotTransactionRepo.findByCompanyIdAndInvHeaderId(137L, 100L))
                    .thenAnswer(call -> Stream.of(LotTransaction.builder().id(11L).itemId(20L).build()));
        } else if ("TRANSFER".equals(transaction)) {
            when(transactionTemplate.execute(any())).thenAnswer(call ->
                    ((TransactionCallback<?>) call.getArgument(0))
                            .doInTransaction(null));
            when(lotTransactionRepo.findByCompanyIdAndInvHeaderId(137L, 100L)).thenAnswer(call -> Stream.of(
                    lot("source", 40L, 50L), lot("target", 41L, 0L)));
            when(accounts.getInvAccounting(137L, Set.of(10L))).thenAnswer(call -> Stream.empty());
        }
        ItemRepo itemRepo = mock(ItemRepo.class);
        ItemService items = mock(ItemService.class);
        ItemExchangeService exchanges = mock(ItemExchangeService.class);
        if (Set.of("GR", "GI").contains(transaction)) {
            when(exchanges.getItemMapWithExchanges(context, Set.of(20L))).thenReturn(Map.of(20L,
                    ItemDTO.builder().id(20L).code("TPS-000389").unit("EA").status(1).build()));
        }
        ReflectionTestUtils.setField(items, "itemRepo", itemRepo);
        doCallRealMethod().when(items).validateActiveItems(context, Set.of(20L));
        when(itemRepo.findItemDTOByIds(137L, Set.of(20L))).thenAnswer(call -> Stream.of(
                ItemDTO.builder().id(20L).code("TPS-000389").status(1).build()));

        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(ItemService.class)).thenReturn(items);
            beans.when(() -> StaticContextAccessor.getBean(ItemExchangeService.class)).thenReturn(exchanges);
            beans.when(() -> StaticContextAccessor.getBean(InvTransactionService.class)).thenReturn(transactions);
            beans.when(() -> StaticContextAccessor.getBean(InvAccountingRepo.class)).thenReturn(accounts);
            assertThatCode(() -> workflow.submissionValidator().validateTransaction(context, header))
                    .doesNotThrowAnyException();
            for (String itemType : List.of("service", "asset")) {
                when(itemRepo.findItemDTOByIds(137L, Set.of(20L))).thenAnswer(call -> Stream.of(
                        ItemDTO.builder().id(20L).code("TPS-000389").status(1).itemType(itemType).build()));
                assertThatThrownBy(() -> workflow.submissionValidator().validateTransaction(context, header))
                        .isInstanceOfSatisfying(BusinessException.class, error -> {
                            assertThat(error.getCode()).isEqualTo("6413");
                            assertThat(error.getArgs()).containsExactly("TPS-000389");
                        });
            }
            when(itemRepo.findItemDTOByIds(137L, Set.of(20L))).thenAnswer(call -> Stream.of(
                    ItemDTO.builder().id(20L).code("TPS-000389").status(0).build()));
            assertThatThrownBy(() -> workflow.submissionValidator().validateTransaction(context, header))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.getCode()).isEqualTo("6403");
                        assertThat(error.getArgs()).containsExactly("TPS-000389");
                    });
        }
        verify(itemRepo, times(4)).findItemDTOByIds(137L, Set.of(20L));
        verifyNoMoreInteractions(itemRepo);
    }

    private LotTransaction lot(String refType, long warehouseId, long lotId) {
        return LotTransaction.builder().id(warehouseId).invTransactionId(10L).itemId(20L)
                .siteId(30L).warehouseId(warehouseId).lotId(lotId).unit("EA")
                .refType(refType).refCode("PAIR-1").quantity(BigDecimal.ONE).build();
    }
}
