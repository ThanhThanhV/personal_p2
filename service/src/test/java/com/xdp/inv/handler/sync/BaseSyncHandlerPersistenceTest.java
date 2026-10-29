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
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BaseSyncHandlerPersistenceTest {

    @ParameterizedTest
    @ValueSource(strings = {"success", "details", "total"})
    void dongBoChiTietVaTongTienCungTransactionVaGiuNguyenValidation(String outcome) throws Exception {
        Fixture fixture = new Fixture();
        BusinessException original = new BusinessException(ValidationCode.item_validate_inactive, "TPS-000385");
        if (outcome.equals("details")) {
            doThrow(original).when(fixture.transactions).processSaveAll(any(), any(), any());
        } else if (outcome.equals("total")) {
            doThrow(original).when(fixture.headerSql).calculateTotals(any(), any(), any());
        }

        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(mock(TenantManager.class));
            Runnable action = () -> fixture.transaction.executeWithoutResult(status -> fixture.save());
            if (outcome.equals("success")) {
                action.run();
                verify(fixture.connection).commit();
                verify(fixture.connection, never()).rollback();
            } else {
                assertThatThrownBy(action::run).isSameAs(original);
                verify(fixture.connection).rollback();
                verify(fixture.connection, never()).commit();
            }
        }
        verify(fixture.transactions).processSaveAll(eq(fixture.connection), any(), any());
        if (outcome.equals("details")) {
            verifyNoInteractions(fixture.headers, fixture.headerSql, fixture.accountings);
        } else {
            verify(fixture.headerSql).calculateTotals(eq(fixture.connection), any(), any());
        }
        verify(fixture.connection).close();
    }

    @Test
    void khongCoTransactionThiChanTruocKhiGhi() throws Exception {
        Fixture fixture = new Fixture();
        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(mock(TenantManager.class));
            assertThatThrownBy(fixture::save).isInstanceOfSatisfying(BusinessException.class, failure ->
                    assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_transaction_required.getCode()));
        }
        verifyNoInteractions(fixture.transactions, fixture.accountings, fixture.headerSql, fixture.headers);
        verify(fixture.connection, never()).commit();
        verify(fixture.connection).close();
    }

    private static class Fixture {
        final DataSource dataSource = mock(DataSource.class);
        final Connection connection = mock(Connection.class);
        final BaseSyncHandler handler = mock(BaseSyncHandler.class, CALLS_REAL_METHODS);
        final InvTransactionCustomRepo transactions = mock(InvTransactionCustomRepo.class);
        final InvAccountingCustomRepo accountings = mock(InvAccountingCustomRepo.class);
        final InvHeaderCustomRepo headerSql = mock(InvHeaderCustomRepo.class);
        final InvHeaderRepo headers = mock(InvHeaderRepo.class);
        final TransactionTemplate transaction;
        final HeaderRequest request = HeaderRequest.builder().header(InvHeaderDTO.builder().id(1L).code("SYNC-1").build())
                .invTransactions(List.of()).invAccountings(List.of()).build();

        Fixture() throws Exception {
            doCallRealMethod().when(headerSql).processSaveWithTotals(any(), any(), any());
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            handler.setSpringDataSource(dataSource);
            ReflectionTestUtils.setField(handler, "invTransactionCustomRepo", transactions);
            ReflectionTestUtils.setField(handler, "invAccountingCustomRepo", accountings);
            ReflectionTestUtils.setField(handler, "invHeaderCustomRepo", headerSql);
            ReflectionTestUtils.setField(handler, "invHeaderRepo", headers);
            transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        }

        void save() {
            handler.handleProcess(RequestContext.of(137L, "test"), false, TransactionType.GI, request);
        }
    }
}
