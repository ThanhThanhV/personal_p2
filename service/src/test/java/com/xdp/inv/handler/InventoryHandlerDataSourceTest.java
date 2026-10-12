package com.xdp.inv.handler;

import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.repository.custom.AbstractSqlProvider;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryHandlerDataSourceTest {

    @ParameterizedTest
    @MethodSource("providers")
    void jdbcTaiSuDungConnectionCuaSpringProxy(Object provider, Function<RequestContext, DataSource> getter)
            throws Exception {
        DataSource target = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(target.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        LazyConnectionDataSourceProxy springDataSource = new LazyConnectionDataSourceProxy(target);
        springDataSource.setDefaultAutoCommit(true);
        springDataSource.setDefaultTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        ReflectionTestUtils.setField(provider, "springDataSource", springDataSource);
        TenantManager tenantManager = mock(TenantManager.class);
        if (provider instanceof AbstractImportHandler) {
            ReflectionTestUtils.setField(provider, "tenantManager", tenantManager);
        }

        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(tenantManager);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(springDataSource));
            transaction.executeWithoutResult(status -> {
                Connection springConnection = DataSourceUtils.getConnection(springDataSource);
                DataSource handlerDataSource = getter.apply(RequestContext.of(137L, "test"));
                Connection jdbcConnection = DataSourceUtils.getConnection(handlerDataSource);
                assertThat(jdbcConnection).isSameAs(springConnection);
                assertThat(DataSourceUtils.isConnectionTransactional(jdbcConnection, handlerDataSource)).isTrue();
                DataSourceUtils.releaseConnection(jdbcConnection, handlerDataSource);
                DataSourceUtils.releaseConnection(springConnection, springDataSource);
            });
            verify(tenantManager).setCurrentTenant("137");
            verify(tenantManager, never()).getCurrentDataSource();
            verify(tenantManager, never()).getMultiTenantDataSource();
        }
    }

    @ParameterizedTest
    @MethodSource("providers")
    void loiTenantDuocGiuNguyenNguyenNhanVaTraMaSo(Object provider, Function<RequestContext, DataSource> getter)
            throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        TenantNotFoundException original = new TenantNotFoundException("Tenant unavailable");
        doThrow(original).when(tenantManager).setCurrentTenant("137");
        if (provider instanceof AbstractImportHandler) {
            ReflectionTestUtils.setField(provider, "tenantManager", tenantManager);
        }
        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(tenantManager);
            assertThatThrownBy(() -> getter.apply(RequestContext.of(137L, "test")))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> {
                        assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_datasource_unavailable.getCode());
                        assertThat(failure.getCause()).isSameAs(original);
                    });
        }
    }

    private static Stream<Arguments> providers() {
        AbstractSqlProvider sql = mock(AbstractSqlProvider.class, CALLS_REAL_METHODS);
        BaseTransactionHandler<?> transaction = mock(BaseTransactionHandler.class, CALLS_REAL_METHODS);
        BaseSyncHandler sync = mock(BaseSyncHandler.class, CALLS_REAL_METHODS);
        AbstractCalculationHandler calculation = mock(AbstractCalculationHandler.class, CALLS_REAL_METHODS);
        AbstractImportHandler importHandler = mock(AbstractImportHandler.class, CALLS_REAL_METHODS);
        return Stream.of(
                Arguments.of(sql, (Function<RequestContext, DataSource>) sql::getDataSource),
                Arguments.of(transaction, (Function<RequestContext, DataSource>) transaction::getDataSource),
                Arguments.of(sync, (Function<RequestContext, DataSource>) sync::getDataSource),
                Arguments.of(calculation, (Function<RequestContext, DataSource>) calculation::getDataSource),
                Arguments.of(importHandler, (Function<RequestContext, DataSource>) importHandler::getDataSource));
    }
}
