package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InventoryRollbackValidationTest {
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final InventoryResyncReplayService replay = mock(InventoryResyncReplayService.class);
    private final InventoryResyncLockService stockLocks = mock(InventoryResyncLockService.class);
    private final InventoryRollbackService service = new InventoryRollbackService(jdbc,
            mock(RedisLockService.class), stockLocks, replay, StockCatalogTestFixture.emptyCatalog());

    @ParameterizedTest
    @ValueSource(strings = {"application", "canceled", "status", "transaction", "trans_date", "trans_type", "ref_type"})
    void wrongTypeStatusApplicationCancelledAndMissingDateFailBeforeReplay(String field) {
        Map<String, Object> header = new HashMap<>(Map.of("id", 1L, "code", "GR-1", "status", 1,
                "transaction", "GR", "trans_date", Date.from(Instant.parse("2026-06-01T00:00:00Z"))));
        Object invalid = switch (field) {
            case "application" -> "scm-po-service";
            case "canceled" -> true;
            case "status" -> 5;
            case "transaction" -> "GI";
            case "trans_type" -> "GR-PO";
            case "ref_type" -> "DOCUMENT-CANCEL";
            default -> null;
        };
        header.put(field, invalid);
        when(jdbc.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap())).thenReturn(List.of(header));
        assertThatThrownBy(() -> service.rollback(context, List.of("GR-1"), InventoryRollbackService.Kind.GR,
                true, true)).isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                        assertThat(failure.getReport().toString()).contains("GR-1", "inv_header"));
        verifyNoInteractions(stockLocks, replay);
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @Test
    void anUnknownCodeBlocksTheWholeBatchInsteadOfReturningPartialSuccess() {
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(Map.of("id", 1L, "code", "FOUND")));
        assertThatThrownBy(() -> service.rollback(context, List.of("FOUND", "MISSING"),
                InventoryRollbackService.Kind.ANY_GR, false, false))
                .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                        assertThat(failure.getReport().toString()).contains("MISSING", "inv_header"));
        verifyNoInteractions(replay);
    }

    @Test
    void missingCodesDoNotAccessTheDatabase() {
        assertThatThrownBy(() -> service.rollback(context, List.of(" "), InventoryRollbackService.Kind.GR,
                true, true)).isInstanceOf(InventoryWorkspaceValidationException.class);
        verifyNoInteractions(jdbc, replay, stockLocks);
    }

    @Test
    void databaseExceptionsKeepTheCauseButNeverExposeSqlInTheResponse() {
        DataAccessResourceFailureException database = new DataAccessResourceFailureException("SELECT secret",
                new SQLException("internal server detail", "08001"));
        when(jdbc.queryForList(anyString(), anyMap())).thenThrow(database);
        assertThatThrownBy(() -> service.rollback(context, List.of("GR-1"), InventoryRollbackService.Kind.GR,
                false, false)).isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure -> {
                    assertThat(failure.getCause()).isSameAs(database);
                    assertThat(failure.getMessage()).doesNotContain("SELECT secret", "internal server detail");
                    assertThat(failure.getReport().toString()).doesNotContain("SELECT secret");
                });
    }
}
