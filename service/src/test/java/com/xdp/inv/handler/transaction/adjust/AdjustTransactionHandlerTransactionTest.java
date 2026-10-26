package com.xdp.inv.handler.transaction.adjust;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class AdjustTransactionHandlerTransactionTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void loiSerialSauKhiLuuPhaiRollbackCaTaoMoiVaCapNhat(boolean daCoPhieu) {
        try (Fixture f = new Fixture()) {
            if (daCoPhieu) {
                f.jdbc.update("INSERT INTO test_header VALUES (1, 5)");
                f.jdbc.update("INSERT INTO test_detail VALUES (1, 5)");
            }
            assertThatThrownBy(() -> f.tx.executeWithoutResult(status -> {
                f.jdbc.update("MERGE INTO test_header KEY(id) VALUES (1, 10)");
                f.handler.luu();
                throw new IllegalStateException("Loi serial sau khi luu chi tiet");
            })).isInstanceOf(IllegalStateException.class);
            if (daCoPhieu) {
                assertThat(f.jdbc.queryForObject("SELECT amount FROM test_header", Integer.class)).isEqualTo(5);
                assertThat(f.jdbc.queryForObject("SELECT quantity FROM test_detail", Integer.class)).isEqualTo(5);
            } else {
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM test_header", Integer.class)).isZero();
                assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM test_detail", Integer.class)).isZero();
            }
        }
    }

    @Test
    void loiTinhTongTienPhaiRollbackChiTiet() {
        try (Fixture f = new Fixture()) {
            doThrow(new IllegalStateException("Loi tinh tong tien"))
                    .when(f.headerRepo).calculateAmount(any(), any(), any());
            assertThatThrownBy(() -> f.tx.executeWithoutResult(status -> f.handler.luu()))
                    .isInstanceOf(RuntimeException.class);
            assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM test_detail", Integer.class)).isZero();
        }
    }

    @Test
    void loiGhiChiTietKhongDuocTinhTongTienTrongFinally() {
        try (Fixture f = new Fixture()) {
            f.handler.loiChiTiet = true;
            assertThatThrownBy(() -> f.tx.executeWithoutResult(status -> f.handler.luu()))
                    .isInstanceOf(RuntimeException.class);
            verifyNoInteractions(f.headerRepo);
            assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM test_detail", Integer.class)).isZero();
        }
    }

    @Test
    void luuThanhCongChiCommitKhiTransactionBenNgoaiKetThuc() {
        try (Fixture f = new Fixture()) {
            f.tx.executeWithoutResult(status -> {
                f.handler.luu();
                // Connection khac chua duoc thay du lieu truoc khi Spring commit.
                try (Connection other = f.dataSource.getConnection();
                     var statement = other.createStatement();
                     var rows = statement.executeQuery("SELECT COUNT(*) FROM test_detail")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isZero();
                } catch (java.sql.SQLException e) {
                    throw new AssertionError(e);
                }
            });
            assertThat(f.jdbc.queryForObject("SELECT quantity FROM test_detail", Integer.class)).isEqualTo(10);
            verify(f.headerRepo).calculateAmount(any(), any(), any());
        }
    }

    @Test
    void khongCoTransactionThiKhongDuocGhiDuLieu() {
        try (Fixture f = new Fixture()) {
            assertThatThrownBy(() -> f.handler.luu())
                    .isInstanceOf(com.xdp.lib.exceptions.BusinessException.class);
            verifyNoInteractions(f.headerRepo);
            assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM test_detail", Integer.class)).isZero();
        }
    }

    private static class Fixture implements AutoCloseable {
        final HikariDataSource dataSource = new HikariDataSource();
        final JdbcTemplate jdbc;
        final TransactionTemplate tx;
        final InvHeaderCustomRepo headerRepo = mock(InvHeaderCustomRepo.class);
        final TestHandler handler;

        Fixture() {
            dataSource.setJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
            jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("CREATE TABLE test_header (id BIGINT PRIMARY KEY, amount INT)");
            jdbc.execute("CREATE TABLE test_detail (id BIGINT PRIMARY KEY, quantity INT)");
            tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
            handler = new TestHandler(dataSource, headerRepo);
        }

        @Override
        public void close() {
            dataSource.close();
        }
    }

    private static class TestHandler extends AdjustTransactionHandler {
        final DataSource dataSource;
        boolean loiChiTiet;

        TestHandler(DataSource dataSource, InvHeaderCustomRepo headerRepo) {
            this.dataSource = dataSource;
            this.invHeaderCustomRepo = headerRepo;
        }

        @Override
        public DataSource getDataSource(RequestContext context) {
            return dataSource;
        }

        @Override
        protected void postPersist(RequestContext context, Connection connection,
                                   RefTransactionResponse response) throws Exception {
            // Ghi JDBC that tren connection cua handler de kiem tra commit/rollback.
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("MERGE INTO test_detail KEY(id) VALUES (1, 10)");
            }
            if (loiChiTiet) {
                throw new IllegalStateException("Loi ghi chi tiet");
            }
        }

        void luu() {
            persistAll(RequestContext.of(137L, "test"), InvHeader.builder().id(1L).build(),
                    new RefTransactionResponse(), Set.of());
        }
    }
}
