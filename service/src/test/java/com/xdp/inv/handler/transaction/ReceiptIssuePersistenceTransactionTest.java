package com.xdp.inv.handler.transaction;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.gi.BaseGITransactionHandler;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ReceiptIssuePersistenceTransactionTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void khongCoTransactionThiKhongDuocLuuVaKhongTinhTongTien(boolean receipt) throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        InvHeaderCustomRepo headerRepo = mock(InvHeaderCustomRepo.class);
        BaseTransactionHandler<?> handler = handler(receipt, dataSource, null);
        ReflectionTestUtils.setField(handler, "invHeaderCustomRepo", headerRepo);

        assertThatThrownBy(() -> persist(handler)).isInstanceOfSatisfying(BusinessException.class, failure ->
                assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_transaction_required.getCode()));
        verifyNoInteractions(headerRepo);
        verify(connection, never()).commit();
        verify(connection).close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void loiChiTietKhongDuocTinhTongTienVaPhaiGiuNguyenValidation(boolean receipt) throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        InvHeaderCustomRepo headerRepo = mock(InvHeaderCustomRepo.class);
        BusinessException original = new BusinessException(
                ValidationCode.gr_prod_validate_unit_mismatch, "PRO-001", "CAI", "KG");
        BaseTransactionHandler<?> handler = handler(receipt, dataSource, original);
        ReflectionTestUtils.setField(handler, "invHeaderCustomRepo", headerRepo);
        // Neu finally van tinh tong, loi nay se che mat loi validation ban dau.
        doThrow(new IllegalStateException("Loi tinh tong sau loi chi tiet"))
                .when(headerRepo).calculateAmount(any(), any(), any());
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> persist(handler)))
                .isSameAs(original);
        verifyNoInteractions(headerRepo);
        verify(connection).rollback();
        verify(connection, never()).commit();
        verify(connection).close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void loiTinhTongTienPhaiRollbackCungChiTiet(boolean receipt) throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        InvHeaderCustomRepo headerRepo = mock(InvHeaderCustomRepo.class);
        BaseTransactionHandler<?> handler = handler(receipt, dataSource, null);
        ReflectionTestUtils.setField(handler, "invHeaderCustomRepo", headerRepo);
        BusinessException original = new BusinessException(ValidationCode.inv_header_validate_update_failed);
        doThrow(original).when(headerRepo).calculateAmount(any(), any(), any());
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> persist(handler)))
                .isSameAs(original);
        verify(connection).rollback();
        verify(connection, never()).commit();
        verify(connection).close();
    }

    private void persist(BaseTransactionHandler<?> handler) {
        handler.persistAll(RequestContext.of(137L, "test"), InvHeader.builder().id(1L).build(),
                new RefTransactionResponse(), Set.of());
    }

    private BaseTransactionHandler<?> handler(boolean receipt, DataSource dataSource, RuntimeException failure) {
        if (receipt) {
            return new BaseGRTransactionHandler() {
                @Override public java.util.List<String> getTypes() { return java.util.List.of("GR"); }
                @Override protected BusinessHandler<com.xdp.scm_inv.sdk.dto.InvTransactionDTO> getBusinessHandler() { return null; }
                @Override public DataSource getDataSource(RequestContext context) { return dataSource; }
                @Override protected void postPersist(RequestContext context, Connection connection,
                        RefTransactionResponse response) { if (failure != null) throw failure; }
            };
        }
        return new BaseGITransactionHandler() {
            @Override public java.util.List<String> getTypes() { return java.util.List.of("GI"); }
            @Override protected BusinessHandler<com.xdp.scm_inv.sdk.dto.InvTransactionDTO> getBusinessHandler() { return null; }
            @Override public DataSource getDataSource(RequestContext context) { return dataSource; }
            @Override protected void postPersist(RequestContext context, Connection connection,
                    RefTransactionResponse response) { if (failure != null) throw failure; }
        };
    }
}
