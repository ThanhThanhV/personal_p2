package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;

class BaseGRTransactionHandlerBusinessExceptionTest {

    @ParameterizedTest
    @CsvSource({"GR-PO,5,1,5", "GR-PO,2,1,2", "GR-PO,5,0,0", "GR-DR,5,1,1"})
    void suaDongGrPoGiuLifecycleVaKhongAnhHuongNhapTrucTiep(
            String transType, int headerStatus, int rowStatus, int expected) throws Exception {
        TestHandler handler = new TestHandler(mock(DataSource.class), mock(Connection.class), mock(InvHeaderCustomRepo.class));
        InvTransactionDTO row = InvTransactionDTO.builder().id(10L).status(rowStatus).isNew(false).build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.getInvTransactionDTOMap().put(row.getId(), row);
        assertThatThrownBy(() -> handler.persist(InvHeader.builder().id(1L)
                .transType(transType).status(headerStatus).build(), response)).isInstanceOf(BusinessException.class);
        assertThat(row.getStatus()).isEqualTo(expected);
        if (transType.equals("GR-PO")) {
            verify(handler.transactions).processSaveAll(any(), any(), eq(List.of(row)), eq(headerStatus));
        } else {
            verify(handler.transactions).processSaveAll(any(), any(), eq(List.of(row)));
        }
        verify(handler.statement).setObject(4, expected);
    }

    @Test
    void preservesBusinessExceptionCodeAndArgumentsFromSpecializedHandler() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        InvHeaderCustomRepo headerRepo = mock(InvHeaderCustomRepo.class);
        TestHandler handler = new TestHandler(dataSource, connection, headerRepo);

        assertThatThrownBy(() -> handler.persist())
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        org.assertj.core.api.Assertions.assertThat(exception.getCode())
                                .isEqualTo(ApplicationConstants.ValidationCode
                                        .gr_prod_validate_unit_mismatch.getCode()));
    }

    private static class TestHandler extends BaseGRTransactionHandler {

        private final DataSource dataSource;
        private final Connection connection;
        private final InvTransactionCustomRepo transactions = spy(new InvTransactionCustomRepo() {
            @Override public String getDBSchema() { return "scm_inv_service_h2"; }
        });
        private final PreparedStatement statement = mock(PreparedStatement.class);

        TestHandler(
                DataSource dataSource,
                Connection connection,
                InvHeaderCustomRepo headerRepo
        ) throws Exception {
            this.dataSource = dataSource;
            this.connection = connection;
            this.invHeaderCustomRepo = headerRepo;
            this.invTransactionCustomRepo = transactions;
            when(connection.prepareStatement(anyString())).thenReturn(statement);
        }

        @Override
        public List<String> getTypes() {
            return List.of("GR-PROD");
        }

        @Override
        protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
            return null;
        }

        @Override
        public DataSource getDataSource(RequestContext context) {
            return dataSource;
        }

        @Override
        protected void validateBeforeCommit(
                RequestContext context,
                Connection currentConnection,
                InvHeader invHeader,
                RefTransactionResponse response,
                Set<Long> deleteIds
        ) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.gr_prod_validate_unit_mismatch,
                    "PRO-001", "CAI", "KG");
        }

        void persist() throws Exception {
            persist(InvHeader.builder().id(1L).build(), new RefTransactionResponse());
        }

        void persist(InvHeader header, RefTransactionResponse response) throws Exception {
            org.springframework.jdbc.datasource.ConnectionHolder holder =
                    new org.springframework.jdbc.datasource.ConnectionHolder(connection);
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .bindResource(dataSource, holder);
            try {
                persistAll(
                        RequestContext.of(137L, "tester"),
                        header,
                        response,
                        Set.of());
            } finally {
                org.springframework.transaction.support.TransactionSynchronizationManager
                        .unbindResource(dataSource);
            }
        }
    }
}
