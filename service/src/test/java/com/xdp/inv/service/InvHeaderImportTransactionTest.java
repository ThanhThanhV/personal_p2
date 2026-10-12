package com.xdp.inv.service;

import com.xdp.inv.handler.import_data.ImportHandlerFactory;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class InvHeaderImportTransactionTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void transactionTemplateRollbackKhiImportTraLoiVaGiuNguyenChiTiet(boolean hasError) throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        InvHeaderService service = mock(InvHeaderService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "transactionTemplate",
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
        ImportHandlerFactory factory = mock(ImportHandlerFactory.class);
        RequestContext context = RequestContext.of(137L, "test");
        ImportRequest request = new ImportRequest();
        request.setType("GR");
        request.setHeaders(List.of(InvHeaderDTO.builder().id(1L).build()));
        ImportErrors errors = new ImportErrors();
        errors.addHeaderText(1L, "serial", "Loi snapshot cau hinh serial");
        ImportResult result = hasError ? ImportResult.errors(1, errors) : ImportResult.success(1);
        when(factory.importData(context, request)).thenAnswer(call -> {
            Connection current = DataSourceUtils.getConnection(dataSource);
            assertThat(current).isSameAs(connection);
            DataSourceUtils.releaseConnection(current, dataSource);
            // Loi serial co the tra ve sau khi JDBC da luu header va chi tiet.
            return result;
        });

        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(ImportHandlerFactory.class)).thenReturn(factory);
            assertThat(service.importData(context, request)).isSameAs(result);
        }

        if (hasError) {
            verify(connection).rollback();
            verify(connection, never()).commit();
        } else {
            verify(connection).commit();
            verify(connection, never()).rollback();
        }
        verify(connection).close();
        verify(factory).importData(context, request);
    }
}
