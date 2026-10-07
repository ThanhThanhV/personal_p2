package com.xdp.inv.migrate.service.text;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.migrate.dto.text.TextSanitizationCleanResponse;
import com.xdp.inv.migrate.dto.text.TextSanitizationRequest;
import com.xdp.inv.migrate.dto.text.TextSanitizationScanResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Chạy SQL thật trên DB local in-memory cho đúng ví dụ company 137 / item / name. */
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class TextSanitizationMigrationDatabaseTest {

    private SingleConnectionDataSource dataSource;
    private NamedParameterJdbcTemplate jdbcTemplate;
    private ItemClient itemClient;
    private TextSanitizationMigrationService service;

    @BeforeEach
    void setUp() {
        dataSource = new SingleConnectionDataSource();
        dataSource.setSuppressClose(true);
        dataSource.setDriverClassName("org.h2.Driver");
        // A fresh RAM database per test avoids destructive SQL to reset shared tables.
        dataSource.setUrl("jdbc:h2:mem:text_sanitization_" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE");
        dataSource.setUsername("sa");
        jdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
        jdbcTemplate.getJdbcTemplate().execute("CREATE SCHEMA scm_inv_service");
        jdbcTemplate.getJdbcTemplate().execute("""
                CREATE TABLE scm_inv_service.item (
                    id BIGINT PRIMARY KEY,
                    company_id BIGINT NOT NULL,
                    name VARCHAR(255),
                    description TEXT
                )
                """);
        jdbcTemplate.getJdbcTemplate().execute("""
                CREATE TABLE scm_inv_service.custom_note (
                    id BIGINT PRIMARY KEY,
                    company_id BIGINT NOT NULL,
                    title VARCHAR(255),
                    body TEXT
                )
                """);
        itemClient = mock(ItemClient.class);
        service = new TextSanitizationMigrationService(
                jdbcTemplate,
                itemClient,
                mock(SiteClient.class),
                mock(WarehouseClient.class),
                mock(CategoryClient.class),
                "scm_inv_service");
    }

    @AfterEach
    void closeDatabase() {
        if (dataSource != null) {
            dataSource.destroy();
        }
    }

    @Test
    void listsOnlyDeployedRegisteredTenantTablesAndExcludesAuditColumns() {
        jdbcTemplate.getJdbcTemplate().execute("ALTER TABLE scm_inv_service.item ADD create_by VARCHAR(255)");
        jdbcTemplate.getJdbcTemplate().execute("ALTER TABLE scm_inv_service.item ADD update_by VARCHAR(255)");
        jdbcTemplate.getJdbcTemplate().execute("ALTER TABLE scm_inv_service.item ADD create_date TIMESTAMP");
        jdbcTemplate.getJdbcTemplate().execute("ALTER TABLE scm_inv_service.item ADD modified_date TIMESTAMP");
        jdbcTemplate.getJdbcTemplate().execute("ALTER TABLE scm_inv_service.item ADD quantity NUMERIC");
        jdbcTemplate.getJdbcTemplate().execute("CREATE TABLE scm_inv_service.site (id BIGINT, name VARCHAR(255))");
        jdbcTemplate.getJdbcTemplate().execute("CREATE VIEW scm_inv_service.warehouse AS SELECT * FROM scm_inv_service.item");
        RequestContext context = RequestContext.of(137L, "metadata-test");

        assertThat(service.tables(context)).containsExactly("item");
        var result = service.columns(context, List.of(" ITEM ", "custom_note", "item"));

        assertThat(result).extracting("tableName").containsExactly("item", "custom_note");
        assertThat(result.getFirst().getColumns()).containsExactly("name", "description");
        assertThat(result.getLast().getColumns()).containsExactly("title", "body");
        verifyNoInteractions(itemClient);
        assertThatThrownBy(() -> service.columns(context, List.of("site")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("company_id");
        assertThatThrownBy(() -> service.columns(context, List.of("warehouse")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Bảng không tồn tại");
        assertThatThrownBy(() -> service.columns(context, List.of("missing")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.columns(context, List.of("item; drop table item")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.columns(RequestContext.of(0L, "test"), List.of("item")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.columns(context, List.of()))
                .isInstanceOf(com.xdp.lib.exceptions.BusinessException.class);
        assertThatThrownBy(() -> service.columns(context, java.util.Collections.nCopies(101, "item")))
                .isInstanceOf(com.xdp.lib.exceptions.BusinessException.class);
    }

    @Test
    void scansAndCleansItemNameForCompany137WithoutTouchingAnotherTenant() {
        insert(1001L, 137L, "Sản\u0000 phẩm\u0081 lỗi");
        insert(1002L, 137L, "Sản phẩm hợp lệ");
        insert(2001L, 999L, "Tenant khác\u0001 không được sửa");
        RequestContext context = RequestContext.of(137L, "local-dev-test");
        TextSanitizationRequest scanRequest = TextSanitizationRequest.builder()
                .tableName("item")
                .columns(List.of("name"))
                .limit(100)
                .build();

        TextSanitizationScanResponse before = service.scan(context, scanRequest);

        assertThat(before.getScannedRows()).isEqualTo(2);
        assertThat(before.getMatchedRows()).isEqualTo(1);
        assertThat(before.getIssues()).singleElement().satisfies(issue -> {
            assertThat(issue.getId()).isEqualTo(1001L);
            assertThat(issue.getOriginalValueEscaped()).isEqualTo("Sản\\u0000 phẩm\\u0081 lỗi");
            assertThat(issue.getSanitizedValue()).isEqualTo("Sản phẩm lỗi");
            assertThat(issue.getInvalidCharacters())
                    .extracting("type")
                    .containsExactly("NULL_BYTE", "C1_CONTROL");
        });

        TextSanitizationCleanResponse clean = service.clean(context,
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .ids(Set.of(1001L))
                        .build());

        assertThat(clean.getUpdatedIds()).containsExactly(1001L);
        assertThat(clean.getConflictIds()).isEmpty();
        assertThat(readName(1001L, 137L)).isEqualTo("Sản phẩm lỗi");
        assertThat(readName(2001L, 999L)).isEqualTo("Tenant khác\u0001 không được sửa");
        assertThat(service.scan(context, scanRequest).getIssues()).isEmpty();
        verify(itemClient).removeCache(any(RequestContext.class), argThat(ids -> ids.equals(Set.of(1001L))));
    }

    @Test
    void cleansOneOrManyRequestedTextColumnsWithTheSameGenericFlow() {
        insert(3001L, 137L, "Tên\u0001 lỗi");
        jdbcTemplate.update("""
                UPDATE scm_inv_service.item SET description = :description
                WHERE id = :id AND company_id = :companyId
                """, new MapSqlParameterSource()
                .addValue("description", "Mô tả\u007F lỗi")
                .addValue("id", 3001L)
                .addValue("companyId", 137L));

        TextSanitizationCleanResponse response = service.clean(
                RequestContext.of(137L, "local-dev-test"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name", "description"))
                        .ids(Set.of(3001L))
                        .build());

        assertThat(response.getUpdatedRows()).isEqualTo(1);
        assertThat(response.getUpdatedCells()).isEqualTo(2);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("id", 3001L)
                .addValue("companyId", 137L);
        assertThat(jdbcTemplate.queryForMap("""
                SELECT name, description FROM scm_inv_service.item
                WHERE id = :id AND company_id = :companyId
                """, parameters))
                .containsEntry("name", "Tên lỗi")
                .containsEntry("description", "Mô tả lỗi");
    }

    @Test
    void scansAndCleansAnArbitraryTableWithMultipleSelectedColumns() {
        jdbcTemplate.update("""
                INSERT INTO scm_inv_service.custom_note (id, company_id, title, body)
                VALUES (:id, :companyId, :title, :body)
                """, new MapSqlParameterSource()
                .addValue("id", 7001L)
                .addValue("companyId", 137L)
                .addValue("title", "Tiêu đề\u0001 lỗi")
                .addValue("body", "Nội dung\u0081 lỗi"));
        TextSanitizationRequest request = TextSanitizationRequest.builder()
                .tableName("custom_note")
                .columns(List.of("title", "body"))
                .ids(Set.of(7001L))
                .build();

        TextSanitizationScanResponse scan = service.scan(
                RequestContext.of(137L, "generic-table-test"), request);
        TextSanitizationCleanResponse clean = service.clean(
                RequestContext.of(137L, "generic-table-test"), request);

        assertThat(scan.getIssues()).extracting("column").containsExactly("title", "body");
        assertThat(clean.getUpdatedRows()).isEqualTo(1);
        assertThat(clean.getUpdatedCells()).isEqualTo(2);
        assertThat(clean.getCacheInvalidation()).isEqualTo("NOT_APPLICABLE");
        assertThat(jdbcTemplate.queryForMap("""
                SELECT title, body FROM scm_inv_service.custom_note
                WHERE id = :id AND company_id = :companyId
                """, new MapSqlParameterSource()
                .addValue("id", 7001L)
                .addValue("companyId", 137L)))
                .containsEntry("title", "Tiêu đề lỗi")
                .containsEntry("body", "Nội dung lỗi");
    }

    @Test
    void scansLargeTenantIncrementallyWithoutDuplicateOrCrossTenantRows() {
        int expectedRows = 451;
        int expectedIssues = 0;
        for (int index = 1; index <= expectedRows; index++) {
            boolean invalid = index % 10 == 0;
            insert(10_000L + index, 137L, invalid ? "Tên\u0001 lỗi " + index : "Tên hợp lệ " + index);
            if (invalid) {
                expectedIssues++;
            }
        }
        insert(99_999L, 999L, "Tenant khác\u0001 không được quét");

        int pages = 0;
        int scannedRows = 0;
        Long afterId = null;
        Set<Long> issueIds = new LinkedHashSet<>();
        boolean hasMore;
        do {
            TextSanitizationScanResponse page = service.scan(
                    RequestContext.of(137L, "local-pagination-test"),
                    TextSanitizationRequest.builder()
                            .tableName("item")
                            .columns(List.of("name"))
                            .afterId(afterId)
                            .limit(200)
                            .build());
            pages++;
            scannedRows += page.getScannedRows();
            page.getIssues().forEach(issue -> issueIds.add(issue.getId()));
            afterId = page.getNextAfterId();
            hasMore = page.isHasMore();
        } while (hasMore);

        assertThat(pages).isEqualTo(3);
        assertThat(scannedRows).isEqualTo(expectedRows);
        assertThat(issueIds).hasSize(expectedIssues).doesNotContain(99_999L);
        assertThat(afterId).isEqualTo(10_000L + expectedRows);
    }

    @Test
    void concurrentChangeToSelectedColumnIsNeverOverwritten() {
        insert(4001L, 137L, "Tên\u0001 lỗi ban đầu");
        ItemClient raceItemClient = mock(ItemClient.class);
        TextSanitizationMigrationService racingService = serviceWithBeforeBatchUpdate(() ->
                jdbcTemplate.update("""
                        UPDATE scm_inv_service.item SET name = :name
                        WHERE id = :id AND company_id = :companyId
                        """, new MapSqlParameterSource()
                        .addValue("name", "Tên do writer khác cập nhật")
                        .addValue("id", 4001L)
                        .addValue("companyId", 137L)), raceItemClient);

        TextSanitizationCleanResponse response = racingService.clean(
                RequestContext.of(137L, "local-race-test"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .ids(Set.of(4001L))
                        .build());

        assertThat(response.getUpdatedIds()).isEmpty();
        assertThat(response.getConflictIds()).containsExactly(4001L);
        assertThat(readName(4001L, 137L)).isEqualTo("Tên do writer khác cập nhật");
        verifyNoInteractions(raceItemClient);
    }

    @Test
    void concurrentChangeToUnselectedColumnIsPreservedWhileSelectedColumnIsCleaned() {
        insert(4002L, 137L, "Tên\u0001 lỗi ban đầu");
        ItemClient raceItemClient = mock(ItemClient.class);
        TextSanitizationMigrationService racingService = serviceWithBeforeBatchUpdate(() ->
                jdbcTemplate.update("""
                        UPDATE scm_inv_service.item SET description = :description
                        WHERE id = :id AND company_id = :companyId
                        """, new MapSqlParameterSource()
                        .addValue("description", "Mô tả do writer khác cập nhật")
                        .addValue("id", 4002L)
                        .addValue("companyId", 137L)), raceItemClient);

        TextSanitizationCleanResponse response = racingService.clean(
                RequestContext.of(137L, "local-race-test"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .ids(Set.of(4002L))
                        .build());

        assertThat(response.getUpdatedIds()).containsExactly(4002L);
        assertThat(response.getConflictIds()).isEmpty();
        assertThat(readName(4002L, 137L)).isEqualTo("Tên lỗi ban đầu");
        assertThat(readDescription(4002L, 137L)).isEqualTo("Mô tả do writer khác cập nhật");
        verify(raceItemClient).removeCache(any(RequestContext.class), argThat(ids -> ids.equals(Set.of(4002L))));
    }

    private TextSanitizationMigrationService serviceWithBeforeBatchUpdate(Runnable beforeBatchUpdate,
                                                                           ItemClient cacheClient) {
        AtomicBoolean invoked = new AtomicBoolean();
        NamedParameterJdbcTemplate racingTemplate = new NamedParameterJdbcTemplate(dataSource) {
            @Override
            public int[] batchUpdate(String sql, SqlParameterSource[] batchArgs) {
                if (invoked.compareAndSet(false, true)) {
                    beforeBatchUpdate.run();
                }
                return super.batchUpdate(sql, batchArgs);
            }
        };
        return new TextSanitizationMigrationService(
                racingTemplate,
                cacheClient,
                mock(SiteClient.class),
                mock(WarehouseClient.class),
                mock(CategoryClient.class),
                "scm_inv_service");
    }

    private void insert(Long id, Long companyId, String name) {
        jdbcTemplate.update("""
                INSERT INTO scm_inv_service.item (id, company_id, name)
                VALUES (:id, :companyId, :name)
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("companyId", companyId)
                .addValue("name", name));
    }

    private String readName(Long id, Long companyId) {
        return jdbcTemplate.queryForObject("""
                SELECT name FROM scm_inv_service.item
                WHERE id = :id AND company_id = :companyId
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("companyId", companyId), String.class);
    }

    private String readDescription(Long id, Long companyId) {
        return jdbcTemplate.queryForObject("""
                SELECT description FROM scm_inv_service.item
                WHERE id = :id AND company_id = :companyId
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("companyId", companyId), String.class);
    }
}
