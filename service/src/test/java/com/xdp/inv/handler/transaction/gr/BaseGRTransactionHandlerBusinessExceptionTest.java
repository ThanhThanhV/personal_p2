package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class BaseGRTransactionHandlerBusinessExceptionTest {

    @Test
    void preservesBusinessExceptionCodeAndArgumentsFromSpecializedHandler() {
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

        TestHandler(
                DataSource dataSource,
                Connection connection,
                InvHeaderCustomRepo headerRepo
        ) {
            this.dataSource = dataSource;
            this.connection = connection;
            this.invHeaderCustomRepo = headerRepo;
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
            org.springframework.jdbc.datasource.ConnectionHolder holder =
                    new org.springframework.jdbc.datasource.ConnectionHolder(connection);
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .bindResource(dataSource, holder);
            try {
                persistAll(
                        RequestContext.of(137L, "tester"),
                        InvHeader.builder().id(1L).build(),
                        new RefTransactionResponse(),
                        Set.of());
            } finally {
                org.springframework.transaction.support.TransactionSynchronizationManager
                        .unbindResource(dataSource);
            }
        }
    }
}
