package com.xdp.inv.repository.custom;

import com.xdp.inv.model.LotCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// Kiểm tra query/mapping/batch bằng JDBC mock; không kết nối DB runtime hoặc H2.
class ManualLotReceiptCustomRepoTest {

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);

    private final Connection connection = mock(Connection.class);

    private final PreparedStatement statement = mock(PreparedStatement.class);

    private final RequestContext context = RequestContext.of(137L, "tester");

    private ManualLotReceiptCustomRepo repo;

    @BeforeEach
    void setUp() {
        repo = new ManualLotReceiptCustomRepo(jdbc) {
            @Override
            public String getDBSchema() {
                return "scm_inv_service";
            }

            @Override
            public int getBatchSize() {
                return 2;
            }
        };
    }

    @Test
    void receiptCatalogQueryChunksIdsAndKeepsInactiveBindingAsUsed() throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getObject("id", Long.class)).thenReturn(50L);
        when(row.getObject("company_id", Long.class)).thenReturn(137L);
        when(row.getObject("binding_id", Long.class)).thenReturn(60L);
        when(row.getString("binding_state")).thenReturn("INACTIVE");
        when(row.getObject("binding_status", Integer.class)).thenReturn(0);
        when(row.getObject("binding_version", Long.class)).thenReturn(7L);
        when(row.getObject("lot_id", Long.class)).thenReturn(70L);
        Instant expiry = Instant.parse("2026-10-31T17:00:00Z");
        when(row.getTimestamp("expired_at")).thenReturn(Timestamp.from(expiry));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    MapSqlParameterSource parameters = invocation.getArgument(1);
                    assertThat(sql).contains("c.company_id = :companyId", "c.id IN (:ids)",
                            "b.company_id = c.company_id", "lm.company_id = c.company_id")
                            .doesNotContain("b.status = 1", "b.state = 'ACTIVE'");
                    assertThat(parameters.getValue("companyId")).isEqualTo(137L);
                    assertThat((List<?>) parameters.getValue("ids")).hasSizeLessThanOrEqualTo(2);
                    RowMapper<ManualLotReceiptCustomRepo.ReceiptCatalog> mapper = invocation.getArgument(2);
                    return List.of(mapper.mapRow(row, 0));
                });

        List<ManualLotReceiptCustomRepo.ReceiptCatalog> selected = repo.findReceiptCatalogs(context, Set.of(50L, 51L, 52L));

        assertThat(selected).hasSize(2).allSatisfy(value -> {
            assertThat(value.catalog().getExpiredAt()).isEqualTo(expiry);
            assertThat(value.binding().getState()).isEqualTo("INACTIVE");
            assertThat(value.binding().getVersion()).isEqualTo(7L);
            assertThat(value.lotId()).isEqualTo(70L);
        });
        verify(jdbc, times(2)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    void masterQueryPreservesNullDatesAmountsAndVersion() throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getObject("id", Long.class)).thenReturn(70L);
        when(row.getObject("lot_catalog_id", Long.class)).thenReturn(50L);
        when(row.getObject("lot_binding_id", Long.class)).thenReturn(60L);
        when(row.getObject("version", Long.class)).thenReturn(9L);
        when(row.getBigDecimal("available")).thenReturn(new BigDecimal("12.5"));
        when(row.getString("trans_code")).thenReturn("GR-PO");
        when(row.getString("description")).thenReturn("Giữ nguyên ghi chú lô");
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    assertThat((String) invocation.getArgument(0)).contains("company_id = :companyId", "id IN (:ids)");
                    RowMapper<?> mapper = invocation.getArgument(2);
                    return List.of(mapper.mapRow(row, 0));
                });

        assertThat(repo.findReceiptMasters(context, Set.of(70L))).singleElement().satisfies(master -> {
            assertThat(master.getCompanyId()).isEqualTo(137L);
            assertThat(master.getLotBindingId()).isEqualTo(60L);
            assertThat(master.getVersion()).isEqualTo(9L);
            assertThat(master.getAvailable()).isEqualByComparingTo("12.5");
            assertThat(master.getManufacturedAt()).isNull();
            assertThat(master.getExpiredDate()).isNull();
            assertThat(master.getTransCode()).isEqualTo("GR-PO");
            assertThat(master.getDescription()).isEqualTo("Giữ nguyên ghi chú lô");
            assertThat(master.isNew()).isFalse();
        });
    }

    @Test
    void receiptCodesAreBoundWithCompanyAndChunkedWithoutInterpolation() {
        Set<String> codes = Set.of("LOT-A", "LOT-B", "UNTRUSTED'CODE");
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(call -> {
                    String sql = call.getArgument(0);
                    MapSqlParameterSource parameters = call.getArgument(1);
                    assertThat(sql).contains("c.company_id = :companyId", "c.normalized_code IN (:ids)")
                            .doesNotContain("LOT-A", "UNTRUSTED'CODE");
                    assertThat(parameters.getValue("companyId")).isEqualTo(137L);
                    assertThat((List<?>) parameters.getValue("ids")).hasSizeLessThanOrEqualTo(2);
                    return List.of();
                });

        assertThat(repo.findReceiptCatalogsByCodes(context, codes)).isEmpty();
        verify(jdbc, times(2)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    void dateUpdatesUseCallerConnectionAndFlushOnlyAtBatchBoundary() throws Exception {
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeBatch()).thenReturn(new int[] {1, 1}, new int[] {1});

        repo.processUpdateReceiptDates(connection, context, List.of(catalog(50L), catalog(51L), catalog(52L)));

        verify(connection).prepareStatement(argThat(sql -> sql.contains("COALESCE(c.manufactured_at, ?)")
                && sql.contains("c.company_id = ?") && sql.contains("c.version = ?") && sql.contains("NOT EXISTS")));
        verify(statement, times(3)).addBatch();
        verify(statement, times(2)).executeBatch();
        verify(statement).clearBatch();
        verify(statement, times(3)).setObject(5, 137L);
        verify(statement, times(3)).setObject(7, 4L);
        verify(connection, never()).commit();
        verify(connection, never()).rollback();
        verify(connection, never()).close();
    }

    @Test
    void staleVersionOrAlreadyUsedCatalogStopsTheWritePipeline() throws Exception {
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeBatch()).thenReturn(new int[] {0});

        assertThatThrownBy(() -> repo.processUpdateReceiptDates(connection, context, List.of(catalog(50L))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode()));
        verify(connection, never()).commit();
    }

    @Test
    void sqlFailureRetainsCauseForTransactionRollback() throws Exception {
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        SQLException error = new SQLException("batch failed");
        when(statement.executeBatch()).thenThrow(error);

        assertThatThrownBy(() -> repo.processUpdateReceiptDates(connection, context, List.of(catalog(50L))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_persistence_failed.getCode());
                    assertThat(failure.getCause()).isSameAs(error);
                });
        verify(connection, never()).commit();
    }

    @Test
    void newCatalogsUseFinalBatchConnectionWithoutCommittingOrClosingIt() throws Exception {
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeBatch()).thenReturn(new int[] {1, 1}, new int[] {1});
        repo.processInsertCatalogs(connection, context, List.of(catalog(50L), catalog(51L), catalog(52L)));
        verify(connection).prepareStatement(argThat(sql -> sql.contains("INSERT INTO scm_inv_service.lot_catalog")));
        verify(statement, times(3)).addBatch();
        verify(statement, times(2)).executeBatch();
        verify(connection, never()).commit();
        verify(connection, never()).close();
    }

    @Test
    void emptyInputsDoNotQueryOrCreateStatements() {
        assertThat(repo.findReceiptCatalogs(context, Set.of())).isEmpty();
        assertThat(repo.findReceiptMasters(context, Set.of())).isEmpty();
        repo.processUpdateReceiptDates(connection, context, List.of());

        verifyNoInteractions(jdbc, connection);
    }

    @Test
    void wrongCompanyIsRejectedBeforeAddingBatch() throws Exception {
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        LotCatalog catalog = catalog(50L);
        catalog.setCompanyId(138L);

        assertThatThrownBy(() -> repo.processUpdateReceiptDates(connection, context, List.of(catalog)))
                .isInstanceOf(BusinessException.class);

        verify(statement, never()).addBatch();
        verify(statement, never()).executeBatch();
    }

    private static LotCatalog catalog(Long id) {
        return LotCatalog.builder().id(id).companyId(137L).version(4L)
                .expiredAt(Instant.parse("2026-10-31T17:00:00Z"))
                .modifiedDate(Instant.parse("2026-10-10T05:00:00Z")).build();
    }
}
