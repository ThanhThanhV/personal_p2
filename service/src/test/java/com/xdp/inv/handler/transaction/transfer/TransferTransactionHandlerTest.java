package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.InvAccountingCustomRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferTransactionHandlerTest {

    @Test
    void serializesDetailSaveWithTheSameDocumentLockAsWorkflowTransitions() {
        RedisLockService lockService = mock(RedisLockService.class);
        doAnswer(invocation -> invocation.getArgument(1, Supplier.class).get())
                .when(lockService)
                .executeMultiLock(any(), any(), anyInt(), anyLong());

        TestTransferTransactionHandler handler = new TestTransferTransactionHandler(
                mock(DataSource.class),
                mock(TransferTransactionBusiness.class),
                lockService
        );

        Map<Long, List<InfoMessageDTO>> result = handler.processSave(
                RequestContext.builder().companyId(1L).build(),
                InvHeader.builder().id(10L).build(),
                TransactionRequest.<LotTransactionDTO>builder()
                        .deleteIds(Set.of())
                        .build()
        );

        verify(lockService).executeMultiLock(
                eq(List.of(
                        RedisLockService.LockKeyBuilder.wmsRequest(1L, 10L)
                )),
                any(),
                eq(2),
                eq(100L)
        );
        assertTrue(result.isEmpty());
    }

    @Test
    void rollsBackLocalJdbcTransactionWhenBatchSaveFails() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        LotTransactionCustomRepo lotTransactionRepo = mock(LotTransactionCustomRepo.class);
        InvAccountingCustomRepo accountingRepo = mock(InvAccountingCustomRepo.class);
        InvHeaderCustomRepo headerRepo = mock(InvHeaderCustomRepo.class);

        when(dataSource.getConnection()).thenReturn(connection);
        doThrow(new IllegalStateException("save failed"))
                .when(lotTransactionRepo)
                .processSaveAll(any(), any(), any());

        TestTransferTransactionHandler handler = new TestTransferTransactionHandler(
                dataSource,
                mock(TransferTransactionBusiness.class),
                mock(RedisLockService.class)
        );
        handler.configure(lotTransactionRepo, accountingRepo, headerRepo);

        RefTransactionResponse response = new RefTransactionResponse();
        response.getLotTransactionDTOMap().put(1L, LotTransactionDTO.builder()
                .id(1L)
                .refCode("TRN-1")
                .refType("source")
                .quantity(BigDecimal.TEN)
                .build());
        response.getLotTransactionDTOMap().put(2L, LotTransactionDTO.builder()
                .id(2L)
                .refCode("TRN-1")
                .refType("target")
                .quantity(BigDecimal.TEN)
                .build());

        assertThrows(BusinessException.class, () -> handler.persist(
                RequestContext.builder().companyId(1L).build(),
                InvHeader.builder().id(10L).build(),
                response
        ));

        verify(connection).setAutoCommit(false);
        verify(connection).rollback();
        verify(connection).close();
    }

    private static class TestTransferTransactionHandler extends TransferTransactionHandler {

        private final DataSource dataSource;

        TestTransferTransactionHandler(
                DataSource dataSource,
                TransferTransactionBusiness business,
                RedisLockService redisLockService
        ) {
            super(business, redisLockService);
            this.dataSource = dataSource;
        }

        @Override
        public DataSource getDataSource(RequestContext context) {
            return dataSource;
        }

        void configure(
                LotTransactionCustomRepo lotTransactionRepo,
                InvAccountingCustomRepo accountingRepo,
                InvHeaderCustomRepo headerRepo
        ) {
            this.lotTransactionCustomRepo = lotTransactionRepo;
            this.invAccountingCustomRepo = accountingRepo;
            this.invHeaderCustomRepo = headerRepo;
        }

        void persist(
                RequestContext context,
                InvHeader header,
                RefTransactionResponse response
        ) {
            persistAll(context, header, response, null);
        }
    }
}
