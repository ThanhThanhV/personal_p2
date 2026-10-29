package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.inv.handler.ref_usage.RefUsageSoProcessor;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.repository.custom.InvAccountingCustomRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.Application;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class GiDoUsageDispatchTest {

    @ParameterizedTest
    @CsvSource({"GI_SO,false,false", "GI_SO,true,true", "GI_RET,false,true", "GI_RET,true,true"})
    void localDoIssuesLeaveUsageToPostingWhileLegacySyncStillSendsOneBatch(
            TransactionType type, boolean sourceOther, boolean legacyUsageExpected) {
        GICalculationHandler handler = new GICalculationHandler();
        RefUsageSoProcessor usages = mock(RefUsageSoProcessor.class);
        ItemWarehouseCustomRepo stock = mock(ItemWarehouseCustomRepo.class);
        ReflectionTestUtils.setField(handler, "refUsageSoProcessor", usages);
        ReflectionTestUtils.setField(handler, "itemWarehouseCustomRepo", stock);
        ReflectionTestUtils.setField(handler, "invTransactionCustomRepo", mock(InvTransactionCustomRepo.class));
        ReflectionTestUtils.setField(handler, "lotTransactionCustomRepo", mock(LotTransactionCustomRepo.class));
        ReflectionTestUtils.setField(handler, "invAccountingCustomRepo", mock(InvAccountingCustomRepo.class));
        RequestContext context = RequestContext.of(137L, "tester");
        Connection connection = mock(Connection.class);
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).transaction(TransactionType.GI.getValue())
                .transType(type.getValue()).application(Application.scm_so_service.getValue()).build();
        List<InvTransactionDTO> lines = List.of(line(11L, 21L), line(12L, 22L));
        CalculationResult result = CalculationResult.builder().invTransactions(lines)
                .itemWarehouses(List.of()).lotTransactions(List.of()).invAccountings(List.of()).build();

        handler.saveBatchOptionAll(connection, context, header, result, sourceOther);

        verify(stock).processSaveAll(connection, context, List.of());
        if (legacyUsageExpected) {
            verify(usages).save(eq(context), argThat(batch -> batch.size() == 2
                    && batch.get(0).getSourceTransId().equals(21L)
                    && batch.get(1).getSourceTransId().equals(22L)));
            verifyNoMoreInteractions(usages);
        } else {
            // GI lập tại Kho ghi usage sau chốt header; calculation không được gọi tuyến cũ thêm lần nữa.
            verifyNoInteractions(usages);
        }
    }

    private static InvTransactionDTO line(Long id, Long sourceId) {
        return InvTransactionDTO.builder().id(id).headerCode("GI-001").refHeaderCode("DO-001")
                .refId(sourceId).itemId(30L).quantity(BigDecimal.TEN).unit("PCS")
                .totalAmount(new BigDecimal("100")).build();
    }
}
