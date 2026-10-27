package com.xdp.inv.service;

import com.xdp.inv.repository.custom.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SyncInvoiceHeaderTransactionTest {
    @ParameterizedTest @ValueSource(strings = {"success", "header", "gl"})
    void invoiceHeaderCuoiCungCungTransactionVaGlSauCommit(String outcome) throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        AtomicBoolean committed = new AtomicBoolean();
        doAnswer(call -> { committed.set(true); return null; }).when(connection).commit();
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        SyncInvoiceService service = mock(SyncInvoiceService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "springDataSource", dataSource);
        String[] repositories = {"invHeaderCustomRepo", "invTransactionCustomRepo", "lotTransactionCustomRepo", "invAccountingCustomRepo",
                "lotMasterCustomRepo", "lotHistoryCustomRepo", "itemWarehouseCustomRepo", "itemWarehouseHistoryCustomRepo", "itemSiteCustomRepo", "itemSiteHistoryCustomRepo"};
        Class<?>[] types = {InvHeaderCustomRepo.class, InvTransactionCustomRepo.class, LotTransactionCustomRepo.class, InvAccountingCustomRepo.class,
                LotMasterCustomRepo.class, LotHistoryCustomRepo.class, ItemWarehouseCustomRepo.class, ItemWarehouseHistoryCustomRepo.class, ItemSiteCustomRepo.class, ItemSiteHistoryCustomRepo.class};
        for (int index = 0; index < repositories.length; index++) ReflectionTestUtils.setField(service, repositories[index], mock(types[index]));
        InvHeaderCustomRepo headers = (InvHeaderCustomRepo) ReflectionTestUtils.getField(service, "invHeaderCustomRepo");
        ItemSiteHistoryCustomRepo histories = (ItemSiteHistoryCustomRepo) ReflectionTestUtils.getField(service, "itemSiteHistoryCustomRepo");
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder().id(10L).totalAmount(new BigDecimal("4500")).build();
        HeaderRequest request = HeaderRequest.builder().headers(List.of(header)).build();
        IllegalStateException failure = new IllegalStateException("header failed");
        doAnswer(call -> {
            assertThat(committed.get()).isFalse();
            assertThat(header.getTotalAmount()).isEqualByComparingTo("4500");
            if (outcome.equals("header")) throw failure;
            return null;
        }).when(headers).processSaveAll(connection, context, request.getHeaders());
        doAnswer(call -> {
            assertThat(committed.get()).isTrue();
            if (outcome.equals("gl")) throw new IllegalStateException("ERP unavailable");
            return null;
        }).when(service).syncGL(eq(context), eq(header), anyList(), any());
        try (var beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(mock(TenantManager.class));
            Runnable action = () -> transaction.executeWithoutResult(status -> ReflectionTestUtils.invokeMethod(
                    service, "saveBatchOptionAll", context, header, request));
            if (outcome.equals("header")) {
                assertThatThrownBy(action::run).isSameAs(failure);
                verify(connection).rollback();
                verify(connection, never()).commit();
                verify(service, never()).syncGL(any(), any(), anyList(), any());
            } else {
                action.run();
                verify(connection, times(1)).commit();
                verify(connection, never()).rollback();
                verify(service).syncGL(eq(context), eq(header), anyList(), any());
            }
        }
        var order = inOrder(histories, headers);
        order.verify(histories).processSaveAll(connection, context, request.getItemSiteHistories());
        order.verify(headers).processSaveAll(connection, context, request.getHeaders());
        verify(headers, never()).calculateTotals(any(), any(), any());
    }
}
