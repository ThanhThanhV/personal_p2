package com.xdp.inv.handler.sync;

import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.InvAccountingCustomRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiem tra boundary JDBC bang connection gia lap, khong tao database trong RAM. */
class BaseSyncHandlerTransactionTest {
    private final DataSource springDataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final TenantManager tenants = mock(TenantManager.class);
    private final TestHandler handler = new TestHandler();
    private final RequestContext context = RequestContext.of(137L, "test");
    private final HeaderRequest request = HeaderRequest.builder()
            .header(InvHeaderDTO.builder().id(1L).code("GR-1").build())
            .invTransactions(List.of()).invAccountings(List.of()).build();

    private TransactionTemplate transaction() throws Exception {
        when(springDataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        return new TransactionTemplate(new DataSourceTransactionManager(springDataSource));
    }

    @Test
    void batchThamGiaSpringTransactionKhongCommitSom() throws Exception {
        TransactionTemplate transaction = transaction();
        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(tenants);
            accessor.when(() -> StaticContextAccessor.getBean(DataSource.class)).thenReturn(springDataSource);
            transaction.executeWithoutResult(status -> {
                handler.save(context, request);
                assertThatCode(() -> {
                    verify(connection, never()).commit();
                    verify(connection, never()).close();
                }).doesNotThrowAnyException();
            });
        }

        verify(tenants).setCurrentTenant("137");
        verify(tenants, never()).getCurrentDataSource();
        verify(springDataSource).getConnection();
        verify(connection).commit();
        verify(connection, never()).rollback();
    }

    @Test
    void loiSauBatchPhaiRollbackCaPhieuNhap() throws Exception {
        TransactionTemplate transaction = transaction();
        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(tenants);
            accessor.when(() -> StaticContextAccessor.getBean(DataSource.class)).thenReturn(springDataSource);
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                handler.save(context, request);
                // Gia lap loi sau khi da ghi phieu: transaction ngoai phai dao toan bo.
                throw new IllegalStateException("after save failed");
            })).isInstanceOf(IllegalStateException.class);
        }

        verify(handler.invHeaderCustomRepo).processSave(connection, context, request.getHeader());
        verify(connection).rollback();
        verify(connection, never()).commit();
    }

    @Test
    void loiRepositoryPhaiRollbackBangCungConnection() throws Exception {
        TransactionTemplate transaction = transaction();
        doThrow(new IllegalStateException("header insert failed"))
                .when(handler.invHeaderCustomRepo).processSave(any(), any(), any());
        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(tenants);
            accessor.when(() -> StaticContextAccessor.getBean(DataSource.class)).thenReturn(springDataSource);
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> handler.save(context, request)))
                    .isInstanceOf(BusinessException.class);
        }

        verify(handler.invTransactionCustomRepo).processSaveAll(connection, context, request.getInvTransactions());
        verify(connection).rollback();
        verify(connection, never()).commit();
        verify(handler.invHeaderRepo, never()).updateTotalAmount(anyLong(), anyLong());
    }

    private static class TestHandler extends BaseSyncHandler {
        TestHandler() {
            invHeaderRepo = mock(InvHeaderRepo.class);
            invHeaderCustomRepo = mock(InvHeaderCustomRepo.class);
            invTransactionCustomRepo = mock(InvTransactionCustomRepo.class);
            invAccountingCustomRepo = mock(InvAccountingCustomRepo.class);
        }

        @Override
        public List<TransactionType> getTypes() {
            return List.of(TransactionType.GR_PO);
        }

        void save(RequestContext context, HeaderRequest request) {
            saveBatchAll(context, request);
        }
    }
}
