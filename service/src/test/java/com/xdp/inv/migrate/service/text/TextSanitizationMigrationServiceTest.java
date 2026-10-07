package com.xdp.inv.migrate.service.text;

import com.xdp.inv.migrate.dto.text.TextSanitizationCleanResponse;
import com.xdp.inv.migrate.dto.text.TextSanitizationRequest;
import com.xdp.inv.migrate.dto.text.TextSanitizationScanResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TextSanitizationMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private ItemClient itemClient;
    private SiteClient siteClient;
    private WarehouseClient warehouseClient;
    private CategoryClient categoryClient;
    private TextSanitizationMigrationService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        itemClient = mock(ItemClient.class);
        siteClient = mock(SiteClient.class);
        warehouseClient = mock(WarehouseClient.class);
        categoryClient = mock(CategoryClient.class);
        service = new TextSanitizationMigrationService(
                jdbcTemplate,
                itemClient,
                siteClient,
                warehouseClient,
                categoryClient,
                "scm_inv_service");
    }

    @Test
    void sanitizeRemovesOnlyUnsafeControlCharacters() {
        String input = "Tên\u0000 hàng\u0001\tgiữ\nnguyên dấu: Đỏ-XL!";

        assertThat(TextSanitizationMigrationService.hasInvalidCharacters(input)).isTrue();
        assertThat(TextSanitizationMigrationService.sanitize(input))
                .isEqualTo("Tên hàng\tgiữ\nnguyên dấu: Đỏ-XL!");
    }

    @Test
    void scanReturnsSafePreviewAndKeepsTenantFilter() {
        stubMetadata("name", "description");
        when(jdbcTemplate.queryForList(
                argThat(sql -> sql.startsWith("SELECT \"id\"")),
                any(SqlParameterSource.class)))
                .thenReturn(List.of(Map.of(
                        "id", 101L,
                        "name", "Sản\u0000 phẩm\u0001 A",
                        "description", "Hợp lệ")));

        TextSanitizationScanResponse response = service.scan(
                RequestContext.of(137L, "tester"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name", "description"))
                        .limit(50)
                        .build());

        assertThat(response.getScannedRows()).isEqualTo(1);
        assertThat(response.getMatchedRows()).isEqualTo(1);
        assertThat(response.getMatchedCells()).isEqualTo(1);
        assertThat(response.getIssues()).singleElement().satisfies(issue -> {
            assertThat(issue.getId()).isEqualTo(101L);
            assertThat(issue.getInvalidCodePoints()).containsExactly("U+0000", "U+0001");
            assertThat(issue.getOriginalValueEscaped()).isEqualTo("Sản\\u0000 phẩm\\u0001 A");
            assertThat(issue.getSanitizedValue()).isEqualTo("Sản phẩm A");
            assertThat(issue.getInvalidCharacters()).hasSize(2);
            assertThat(issue.getInvalidCharacters().get(0).getType()).isEqualTo("NULL_BYTE");
            assertThat(issue.getInvalidCharacters().get(0).getPossibleCause()).contains("ETL");
            assertThat(issue.getInvalidCharacters().get(1).getType()).isEqualTo("C0_CONTROL");
            assertThat(issue.getReason()).contains("Unicode control code");
        });
        assertThat(response.getScanMode()).isEqualTo("KEYSET_PAGE");
        assertThat(response.isCompleted()).isTrue();
        verify(jdbcTemplate).queryForList(
                argThat(sql -> sql.contains("WHERE \"company_id\" = :companyId")
                        && sql.contains("ORDER BY \"id\" LIMIT :rowLimit")),
                ArgumentMatchers.<SqlParameterSource>argThat(
                        parameters -> Long.valueOf(137L).equals(parameters.getValue("companyId"))));
    }

    @Test
    void cleanUsesOptimisticOriginalValuesAndEvictsItemCache() {
        stubMetadata("name");
        when(jdbcTemplate.queryForList(
                argThat(sql -> sql.startsWith("SELECT \"id\"")),
                any(SqlParameterSource.class)))
                .thenReturn(List.of(Map.of("id", 101L, "name", "Sản\u0000 phẩm")));
        when(jdbcTemplate.batchUpdate(anyString(), any(SqlParameterSource[].class))).thenReturn(new int[]{1});

        TextSanitizationCleanResponse response = service.clean(
                RequestContext.of(137L, "tester"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .ids(Set.of(101L, 102L))
                        .build());

        assertThat(response.getUpdatedRows()).isEqualTo(1);
        assertThat(response.getUpdatedCells()).isEqualTo(1);
        assertThat(response.getUpdatedIds()).containsExactly(101L);
        assertThat(response.getUnchangedIds()).containsExactly(102L);
        assertThat(response.getCacheInvalidation()).isEqualTo("COMPLETED");
        verify(jdbcTemplate).batchUpdate(
                argThat(sql -> sql.contains("\"name\" = :new_name")
                        && sql.contains("\"company_id\" = :companyId")
                        && sql.contains("\"name\" IS NOT DISTINCT FROM :old_name")),
                ArgumentMatchers.<SqlParameterSource[]>argThat(parameters -> {
                    MapSqlParameterSource row = (MapSqlParameterSource) parameters[0];
                    return "Sản phẩm".equals(row.getValue("new_name"))
                            && "Sản\u0000 phẩm".equals(row.getValue("old_name"));
                }));
        verify(itemClient).removeCache(any(RequestContext.class), argThat(ids -> ids.equals(Set.of(101L))));
    }

    @Test
    void rejectsUnknownOrInjectedIdentifiersBeforeDataQuery() {
        stubMetadata("name");
        TextSanitizationRequest unknownColumn = TextSanitizationRequest.builder()
                .tableName("item")
                .columns(List.of("missing_column"))
                .build();

        assertThatThrownBy(() -> service.scan(RequestContext.of(137L, "tester"), unknownColumn))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cột không tồn tại");
        assertThatThrownBy(() -> service.scan(
                RequestContext.of(137L, "tester"),
                TextSanitizationRequest.builder()
                        .tableName("item; drop table item")
                        .columns(List.of("name"))
                        .build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tableName không hợp lệ");
    }

    @Test
    void cleanEvictsSiteWarehouseAndCategoryCaches() {
        stubMetadata("name");
        when(jdbcTemplate.queryForList(
                argThat(sql -> sql.startsWith("SELECT \"id\"")),
                any(SqlParameterSource.class)))
                .thenReturn(List.of(Map.of("id", 101L, "name", "Tên\u0001 lỗi")));
        when(jdbcTemplate.batchUpdate(anyString(), any(SqlParameterSource[].class))).thenReturn(new int[]{1});
        TextSanitizationRequest request = TextSanitizationRequest.builder()
                .tableName("site")
                .columns(List.of("name"))
                .ids(Set.of(101L))
                .build();

        service.clean(RequestContext.of(137L, "tester"), request);
        request.setTableName("warehouse");
        service.clean(RequestContext.of(137L, "tester"), request);
        request.setTableName("category");
        service.clean(RequestContext.of(137L, "tester"), request);

        verify(siteClient).removeCache(any(RequestContext.class), argThat(ids -> ids.equals(Set.of(101L))));
        verify(warehouseClient).removeCache(any(RequestContext.class), argThat(ids -> ids.equals(Set.of(101L))));
        verify(categoryClient).removeCache(any(RequestContext.class), argThat(ids -> ids.equals(Set.of(101L))));
    }

    @Test
    void cleanSkipsConcurrentRowsAndReturnsConflictIds() {
        stubMetadata("name");
        when(jdbcTemplate.queryForList(
                argThat(sql -> sql.startsWith("SELECT \"id\"")),
                any(SqlParameterSource.class)))
                .thenReturn(List.of(
                        Map.of("id", 101L, "name", "Tên\u0001 cũ"),
                        Map.of("id", 102L, "name", "Tên\u0002 lỗi")));
        when(jdbcTemplate.batchUpdate(anyString(), any(SqlParameterSource[].class)))
                .thenReturn(new int[]{0, 1});

        TextSanitizationCleanResponse response = service.clean(
                RequestContext.of(137L, "tester"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .ids(Set.of(101L, 102L))
                        .build());

        assertThat(response.getUpdatedIds()).containsExactly(102L);
        assertThat(response.getConflictIds()).containsExactly(101L);
        assertThat(response.getConflictedRows()).isEqualTo(1);
        assertThat(response.getUpdatedCells()).isEqualTo(1);
        assertThat(response.getUnchangedIds()).isEmpty();
        assertThat(response.getConcurrencyHandling()).contains("không bị ghi đè");
        verify(itemClient).removeCache(any(RequestContext.class), argThat(ids -> ids.equals(Set.of(102L))));
    }

    @Test
    void scanUsesKeysetPaginationInsteadOfLoadingWholeTable() {
        stubMetadata("name");
        when(jdbcTemplate.queryForList(
                argThat(sql -> sql.startsWith("SELECT \"id\"")),
                any(SqlParameterSource.class)))
                .thenReturn(List.of(
                        Map.of("id", 201L, "name", "Bình thường"),
                        Map.of("id", 202L, "name", "Trang sau")));

        TextSanitizationScanResponse response = service.scan(
                RequestContext.of(137L, "tester"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .afterId(200L)
                        .limit(1)
                        .build());

        assertThat(response.getScannedRows()).isEqualTo(1);
        assertThat(response.getNextAfterId()).isEqualTo(201L);
        assertThat(response.isHasMore()).isTrue();
        assertThat(response.isCompleted()).isFalse();
        assertThat(response.getContinuation()).contains("afterId=nextAfterId");
        verify(jdbcTemplate).queryForList(
                argThat(sql -> sql.contains("\"id\" > :afterId") && sql.contains("LIMIT :rowLimit")),
                ArgumentMatchers.<SqlParameterSource>argThat(parameters ->
                        Long.valueOf(200L).equals(parameters.getValue("afterId"))
                                && Integer.valueOf(2).equals(parameters.getValue("rowLimit"))));
    }

    @Test
    void rejectsOversizedScanPageAndTooManyColumns() {
        stubMetadata("name");
        assertThatThrownBy(() -> service.scan(
                RequestContext.of(137L, "tester"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .limit(201)
                        .build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limit phải từ 1 đến 200");

        List<String> columns = java.util.stream.IntStream.rangeClosed(1, 21)
                .mapToObj(index -> "column_" + index)
                .toList();
        assertThatThrownBy(() -> service.scan(
                RequestContext.of(137L, "tester"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(columns)
                        .build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tối đa 20 cột");
    }

    @Test
    void rejectsMissingTenantAndAppliesBoundedTransactionTimeouts() throws NoSuchMethodException {
        TextSanitizationRequest request = TextSanitizationRequest.builder()
                .tableName("item")
                .columns(List.of("name"))
                .build();

        assertThatThrownBy(() -> service.scan(RequestContext.of(0L, "tester"), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cid phải là ID công ty dương");

        Method scan = TextSanitizationMigrationService.class.getMethod(
                "scan", RequestContext.class, TextSanitizationRequest.class);
        Method clean = TextSanitizationMigrationService.class.getMethod(
                "clean", RequestContext.class, TextSanitizationRequest.class);
        assertThat(scan.getAnnotation(Transactional.class).timeout())
                .isEqualTo(TextSanitizationMigrationService.TRANSACTION_TIMEOUT_SECONDS);
        assertThat(scan.getAnnotation(Transactional.class).readOnly()).isTrue();
        assertThat(clean.getAnnotation(Transactional.class).timeout())
                .isEqualTo(TextSanitizationMigrationService.TRANSACTION_TIMEOUT_SECONDS);
    }

    @Test
    void rejectsUnsafeMultiRowUpdateResult() {
        stubMetadata("name");
        when(jdbcTemplate.queryForList(
                argThat(sql -> sql.startsWith("SELECT \"id\"")),
                any(SqlParameterSource.class)))
                .thenReturn(List.of(Map.of("id", 101L, "name", "Tên\u0001 lỗi")));
        when(jdbcTemplate.batchUpdate(anyString(), any(SqlParameterSource[].class))).thenReturn(new int[]{2});

        assertThatThrownBy(() -> service.clean(
                RequestContext.of(137L, "tester"),
                TextSanitizationRequest.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .ids(Set.of(101L))
                        .build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ID không duy nhất");
    }

    private void stubMetadata(String... textColumns) {
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        rows.add(metadata("id", "bigint", "int8"));
        rows.add(metadata("company_id", "bigint", "int8"));
        for (String column : textColumns) {
            rows.add(metadata(column, "character varying", "varchar"));
        }
        when(jdbcTemplate.queryForList(contains("information_schema.columns"), any(SqlParameterSource.class)))
                .thenReturn(rows);
    }

    private Map<String, Object> metadata(String name, String dataType, String udtName) {
        return Map.of(
                "column_name", name,
                "data_type", dataType,
                "udt_name", udtName,
                "table_type", "BASE TABLE");
    }
}
