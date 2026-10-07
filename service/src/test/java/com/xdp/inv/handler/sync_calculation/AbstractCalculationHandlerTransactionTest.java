package com.xdp.inv.handler.sync_calculation;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteHistoryCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotMasterCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class AbstractCalculationHandlerTransactionTest {

    private JdbcTemplate jdbcTemplate;
    private TestCalculationHandler handler;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.h2.Driver");
        dataSource.setUrl("jdbc:h2:mem:calculation-tx;DB_CLOSE_DELAY=-1");
        dataSource.setUsername("sa");
        dataSource.setPassword("");

        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("DROP TABLE IF EXISTS calculation_tx_probe");
        jdbcTemplate.execute("CREATE TABLE calculation_tx_probe (id BIGINT PRIMARY KEY)");

        handler = new TestCalculationHandler(dataSource);
        handler.itemSiteCustomRepo = mock(ItemSiteCustomRepo.class);
        handler.itemSiteHistoryCustomRepo = mock(ItemSiteHistoryCustomRepo.class);
        handler.itemWarehouseHistoryCustomRepo = mock(ItemWarehouseHistoryCustomRepo.class);
        handler.lotMasterCustomRepo = mock(LotMasterCustomRepo.class);
        handler.lotHistoryCustomRepo = mock(LotHistoryCustomRepo.class);
    }

    @Test
    void khongChoGhiBatchNgoaiSpringTransaction() {
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> handler.save(emptyResult())
        );

        assertEquals(
                ApplicationConstants.ValidationCode.inv_header_validate_transaction_required.getCode(),
                exception.getCode()
        );
        assertThat(countProbeRows()).isZero();
        verifyNoInteractions(
                handler.itemSiteCustomRepo,
                handler.itemSiteHistoryCustomRepo,
                handler.itemWarehouseHistoryCustomRepo,
                handler.lotMasterCustomRepo,
                handler.lotHistoryCustomRepo
        );
    }

    @Test
    void loiSauKhiGhiBatchPhaiRollbackDuLieuDaGhi() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(
                new DataSourceTransactionManager(handler.dataSource)
        );
        IllegalStateException serialFailure = new IllegalStateException(
                "serial persistence failed"
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> transactionTemplate.executeWithoutResult(status -> {
                    handler.save(emptyResult());
                    throw serialFailure;
                })
        );

        assertThat(exception).isSameAs(serialFailure);
        assertThat(countProbeRows()).isZero();
    }

    private CalculationResult emptyResult() {
        return CalculationResult.builder().build();
    }

    private int countProbeRows() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM calculation_tx_probe",
                Integer.class
        );
        return count == null ? 0 : count;
    }

    private static final class TestCalculationHandler extends AbstractCalculationHandler {
        private final DataSource dataSource;

        private TestCalculationHandler(DataSource dataSource) {
            this.dataSource = dataSource;
        }

        @Override
        public DataSource getDataSource(RequestContext context) {
            return dataSource;
        }

        private void save(CalculationResult result) {
            saveBatchAll(
                    RequestContext.of(137L, "tester"),
                    InvHeaderDTO.builder().id(1L).build(),
                    result,
                    false
            );
        }

        @Override
        protected void saveBatchOptionAll(
                Connection connection,
                RequestContext context,
                InvHeaderDTO invHeaderDTO,
                CalculationResult result,
                boolean isSourceOther
        ) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO calculation_tx_probe(id) VALUES (?)"
            )) {
                int parameter = 1;
                statement.setLong(parameter++, 1L);
                statement.executeUpdate();
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }
    }
}
