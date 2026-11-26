package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.inv.model.StockLimitHistory;
import jakarta.persistence.Table;
import jakarta.persistence.Index;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import com.xdp.inv.dto.response.StockLimitResult.Observation;
import com.xdp.inv.dto.response.StockLimitResult.Limit;
import com.xdp.inv.dto.response.StockLimitResult.Mode;
import com.xdp.lib.dto.RequestContext;
import java.math.BigDecimal;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "EXPIRY_POSTGRES_TEST", matches = "true")
class StockLimitHistoryPostgresTest {
    @Test
    void appendPreservesPastConfigurationAndRollsBackWithDocument() throws Exception {
        String url = required("EXPIRY_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").endsWith("/scm_expiry_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, required("EXPIRY_TEST_DB_USER"), "");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement();
                ResultSet rows = sql.executeQuery("SELECT current_setting('data_directory')")) {
            assertThat(rows.next()).isTrue();
            assertThat(Path.of(rows.getString(1)).toRealPath())
                    .isEqualTo(Path.of(required("EXPIRY_TEST_DATA_DIRECTORY")).toRealPath());
        }
        JdbcTemplate jdbc = new JdbcTemplate(source);
        String schema = "limit_history_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE SCHEMA " + schema);
        try {
            String migration;
            try (InputStream input = getClass().getResourceAsStream("/db/migration/V20261118_01__stock_limit_history.sql")) {
                assertThat(input).isNotNull();
                migration = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service", schema);
            }
            jdbc.execute(migration);
            try (InputStream input = getClass().getResourceAsStream(
                    "/db/migration/V20261126_02__stock_limit_configuration_history.sql")) {
                assertThat(input).isNotNull();
                jdbc.execute(new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service", schema));
            }
            List<String> databaseIndexes = jdbc.queryForList(
                    "SELECT indexname FROM pg_indexes WHERE schemaname=? AND tablename='stock_limit_history'",
                    String.class, schema);
            for (Index index : StockLimitHistory.class.getAnnotation(Table.class).indexes()) {
                assertThat(databaseIndexes).contains(index.name());
            }
            StockLimitHistoryCustomRepo repo = new StockLimitHistoryCustomRepo(new NamedParameterJdbcTemplate(source));
            ReflectionTestUtils.setField(repo, "schema", schema);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
            RequestContext context = RequestContext.of(137L, "history-test");
            StockLimitResult first = result(100, Mode.BLOCK, false);
            transaction.executeWithoutResult(status -> repo.append(context, List.of(10L), "GI-10", StockLimitHistoryCustomRepo.SAVE, first));
            StockLimitResult changed = result(150, Mode.WARN, true);
            transaction.executeWithoutResult(status -> {
                repo.append(context, List.of(10L), "GI-10", StockLimitHistoryCustomRepo.SAVE, changed);
                status.setRollbackOnly();
            });
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".stock_limit_history", Integer.class)).isEqualTo(1);
            transaction.executeWithoutResult(status -> repo.append(context, List.of(10L), "GI-10", StockLimitHistoryCustomRepo.SUBMIT, changed));
            assertThat(jdbc.queryForList("SELECT min_on_hand FROM " + schema + ".stock_limit_history ORDER BY min_on_hand", BigDecimal.class))
                    .containsExactly(new BigDecimal("100"), new BigDecimal("150"));
            assertThat(jdbc.queryForObject("SELECT count(DISTINCT operation_id) FROM " + schema + ".stock_limit_history", Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".stock_limit_history WHERE company_id=137 AND 10=ANY(document_ids)", Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".stock_limit_history WHERE violated AND mode='WARN' AND scope='COMPANY' AND rule_version=3", Integer.class)).isEqualTo(1);
            // Validate mapping entity bằng schema do Flyway tạo, không sinh DDL từ entity.
            StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                    .applySetting("hibernate.connection.datasource", source)
                    .applySetting("hibernate.default_schema", schema)
                    .applySetting("hibernate.hbm2ddl.auto", "validate").build();
            try (SessionFactory factory = new MetadataSources(registry).addAnnotatedClass(StockLimitHistory.class)
                    .buildMetadata().buildSessionFactory(); Session session = factory.openSession()) {
                List<StockLimitHistory> rows = session.createQuery(
                                "from StockLimitHistory where companyId = :company", StockLimitHistory.class)
                        .setParameter("company", 137L).getResultList();
                assertThat(rows).hasSize(2).allSatisfy(row -> {
                    assertThat(row.getOnHand()).isNull();
                    assertThat(row.getQuantity()).isNull();
                    assertThat(row.getAfterQuantity()).isNull();
                });
                assertThat(rows.getFirst().getDocumentIds()).containsExactly(10L);
                assertThat(rows.getFirst().getCheckedAt()).isNotNull();
                assertThat(rows.getFirst().getItemCode()).isEqualTo("ITEM");
            } finally {
                StandardServiceRegistryBuilder.destroy(registry);
            }
        } finally {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    private static StockLimitResult result(int minimum, Mode mode, boolean violated) {
        StockLimitResult result = new StockLimitResult(mode, new ArrayList<>());
        result.getObservations().add(new Observation("ITEM", "EA", minimum, 500, new BigDecimal("400"),
                new BigDecimal("300"), new BigDecimal("100"), Limit.MIN, violated));
        return result;
    }

    private static String required(String name) {
        String value = System.getenv(name);
        assertThat(value).as(name).isNotBlank();
        return value;
    }
}
