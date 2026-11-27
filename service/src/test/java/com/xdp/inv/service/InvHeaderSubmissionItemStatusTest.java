package com.xdp.inv.service;

import com.xdp.inv.integration.MdItemExchangeService;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.header.InvHeaderWorkflowTestFixture;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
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
        MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        when(mdItemExchangeService.loadMdItemsWithExchanges(context, Set.of(20L))).thenReturn(Map.of(20L,
                ItemDTO.builder().id(20L).code("TPS-000389").unit("EA").status(1).build()));
        doCallRealMethod().when(mdCatalog).validateActiveItems(context, Set.of(20L));
        when(mdCatalog.validationItemsByIds(context, Set.of(20L))).thenAnswer(call -> (Stream.of(
                ItemDTO.builder().id(20L).code("TPS-000389").status(1).build())).collect(Collectors.toMap(ItemDTO::getId, Function.identity())));

        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(MdInventoryCatalog.class)).thenReturn(mdCatalog);
            beans.when(() -> StaticContextAccessor.getBean(MdItemExchangeService.class)).thenReturn(mdItemExchangeService);
            beans.when(() -> StaticContextAccessor.getBean(InvTransactionService.class)).thenReturn(transactions);
            beans.when(() -> StaticContextAccessor.getBean(InvAccountingRepo.class)).thenReturn(accounts);
            beans.when(() -> StaticContextAccessor.getBean(SiteService.class)).thenReturn(mock(SiteService.class));
            assertThatCode(() -> workflow.submissionValidator().validateTransaction(context, header))
                    .doesNotThrowAnyException();
            for (String itemType : List.of("service", "asset")) {
                when(mdCatalog.validationItemsByIds(context, Set.of(20L))).thenAnswer(call -> (Stream.of(
                        ItemDTO.builder().id(20L).code("TPS-000389").status(1).itemType(itemType).build())).collect(Collectors.toMap(ItemDTO::getId, Function.identity())));
                assertThatThrownBy(() -> workflow.submissionValidator().validateTransaction(context, header))
                        .isInstanceOfSatisfying(BusinessException.class, error -> {
                            assertThat(error.getCode()).isEqualTo("6413");
                            assertThat(error.getArgs()).containsExactly("TPS-000389");
                        });
            }
            when(mdCatalog.validationItemsByIds(context, Set.of(20L))).thenAnswer(call -> (Stream.of(
                    ItemDTO.builder().id(20L).code("TPS-000389").status(0).build())).collect(Collectors.toMap(ItemDTO::getId, Function.identity())));
            assertThatThrownBy(() -> workflow.submissionValidator().validateTransaction(context, header))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.getCode()).isEqualTo("6403");
                        assertThat(error.getArgs()).containsExactly("TPS-000389");
                    });
        }
        verify(mdCatalog, times(4)).validationItemsByIds(context, Set.of(20L));
        verify(mdCatalog, times(4)).validateActiveItems(context, Set.of(20L));
        verifyNoMoreInteractions(mdCatalog);
    }

    private LotTransaction lot(String refType, long warehouseId, long lotId) {
        return LotTransaction.builder().id(warehouseId).invTransactionId(10L).itemId(20L)
                .siteId(30L).warehouseId(warehouseId).lotId(lotId).unit("EA")
                .refType(refType).refCode("PAIR-1").quantity(BigDecimal.ONE).build();
    }
}
