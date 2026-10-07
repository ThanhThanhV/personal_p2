package com.xdp.inv.migrate.service.text;

import com.xdp.inv.migrate.dto.text.TextSanitizationRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.DriverManager;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Opt-in audit PostgreSQL thật. Mỗi page bị ép READ ONLY, statement timeout 30 giây
 * và rollback trước page kế tiếp để không giữ transaction dài khi quét nhiều dữ liệu.
 */
@EnabledIfEnvironmentVariable(named = "TEXT_SANITIZATION_DB_AUDIT", matches = "true")
class TextSanitizationPostgresReadOnlySmokeTest {

    @Test
    void scansBoundedItemNamePagesForConfiguredCompany() throws Exception {
        long companyId = Long.parseLong(required("AUDIT_CID"));
        int maxPages = optionalPositiveInt("AUDIT_MAX_PAGES", 1);
        try (var connection = DriverManager.getConnection(
                required("AUDIT_DB_URL"), required("AUDIT_DB_USER"), required("AUDIT_DB_PASSWORD"))) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);

            var jdbcTemplate = new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
            var service = new TextSanitizationMigrationService(
                    jdbcTemplate,
                    mock(ItemClient.class),
                    mock(SiteClient.class),
                    mock(WarehouseClient.class),
                    mock(CategoryClient.class),
                    "scm_inv_service");

            Long afterId = null;
            int pages = 0;
            int scannedRows = 0;
            int matchedRows = 0;
            int matchedCells = 0;
            boolean hasMore = false;
            do {
                beginReadOnlyPage(connection);
                var response = service.scan(
                        RequestContext.of(companyId, "text-sanitization-db-audit"),
                        TextSanitizationRequest.builder()
                                .tableName("item")
                                .columns(List.of("name"))
                                .afterId(afterId)
                                .limit(200)
                                .build());
                assertThat(response.getScannedRows()).isBetween(0, 200);
                assertThat(response.getIssues()).allSatisfy(issue -> {
                    assertThat(issue.getOriginalValueEscaped()).isNotNull();
                    assertThat(issue.getSanitizedValue()).isNotNull();
                    assertThat(issue.getInvalidCharacters()).isNotEmpty();
                });
                pages++;
                scannedRows += response.getScannedRows();
                matchedRows += response.getMatchedRows();
                matchedCells += response.getMatchedCells();
                afterId = response.getNextAfterId();
                hasMore = response.isHasMore();
                connection.rollback();
            } while (hasMore && pages < maxPages);

            LoggerFactory.getLogger(getClass()).info(
                    "Text audit: companyId={}, table=item, column=name, pages={}, scannedRows={}, matchedRows={}, "
                            + "matchedCells={}, nextAfterId={}, hasMore={}, pageLimitReached={}",
                    companyId, pages, scannedRows, matchedRows, matchedCells, afterId, hasMore, hasMore);
        }
    }

    private static void beginReadOnlyPage(java.sql.Connection connection) throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("SET TRANSACTION READ ONLY");
            statement.execute("SET LOCAL statement_timeout = '30s'");
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing environment variable: " + name);
        }
        return value;
    }

    private static int optionalPositiveInt(String name, int defaultValue) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        int parsed = Integer.parseInt(value);
        if (parsed <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return parsed;
    }
}
