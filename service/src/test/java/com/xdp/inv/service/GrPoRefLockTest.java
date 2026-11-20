package com.xdp.inv.service;
import com.xdp.inv.repository.LogSyncDataRepo;

import com.xdp.inv.handler.sync.gr.GrSyncHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Kiem tra khoa bang transaction Spring that, JDBC gia lap; khong ghi DB dev. */
class GrPoRefLockTest {

    private final DataSource dataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final PreparedStatement statement = mock(PreparedStatement.class);
    private final GrPoRefService service = new GrPoRefService(mock(SharedGrHeaderAPI.class),
            mock(SharedGrTransactionAPI.class), mock(SharedRefUsagePoAPI.class),
            mock(InvTransactionCustomRepo.class), dataSource, mock(LogSyncDataService.class), mock(LogSyncDataRepo.class));
    private final TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

    @BeforeEach
    void setup() throws SQLException {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.prepareStatement(GrPoRefService.LOCK_SQL)).thenReturn(statement);
    }

    @ParameterizedTest
    @ValueSource(longs = {137L, 2147483647L, 2147483648L, 4294967296L, 3812515317493760L, Long.MAX_VALUE})
    void truyenNguyenCompanyIdBangLong(long companyId) throws SQLException {
        transaction.executeWithoutResult(status -> {
            service.lock(RequestContext.of(companyId, "test"));
            try {
                // Connection phai con nam trong transaction de khoa khong bi nha som.
                verify(connection, never()).close();
                verify(connection, never()).commit();
            } catch (SQLException error) {
                throw new AssertionError(error);
            }
        });

        assertThat(GrPoRefService.LOCK_SQL).isEqualTo(
                "SELECT pg_advisory_xact_lock(hashtextextended('scm-inv:gr-po:' || CAST(? AS text), 0))");
        verify(statement).setLong(1, companyId);
        verify(statement, never()).setInt(anyInt(), anyInt());
        verify(statement).execute();
        verify(statement).close();
        verify(connection).commit();
        verify(connection).close();
    }

    @Test
    void haiCompanyCung32BitThapKhongTrungKhoa() throws SQLException {
        transaction.executeWithoutResult(status -> {
            service.lock(RequestContext.of(137L, "test"));
            service.lock(RequestContext.of(137L + (1L << Integer.SIZE), "test"));
        });
        verify(statement).setLong(1, 137L);
        verify(statement).setLong(1, 137L + (1L << Integer.SIZE));
    }

    @Test
    void loiSqlRollbackVaGiuNguyenNguyenNhan() throws SQLException {
        SQLException failure = new SQLException("lock unavailable", "55P03");
        when(statement.execute()).thenThrow(failure);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status ->
                service.lock(RequestContext.of(3812515317493760L, "test"))))
                .isInstanceOf(DataAccessResourceFailureException.class).hasCause(failure);
        verify(connection).rollback();
        verify(connection, never()).commit();
        verify(statement).close();
        verify(connection).close();
    }

    @Test
    void khongCoTransactionPhaiChanTruocKhiLayConnection() {
        assertThatThrownBy(() -> service.lock(RequestContext.of(3812515317493760L, "test")))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(dataSource);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void processSyncDungKhoaThatVoiCompanyTrongPayload(boolean syncAuto) throws SQLException {
        long companyId = 3812515317493760L;
        String code = "GR-PO-2026-01-23-000020";
        InvHeaderRepo headers = mock(InvHeaderRepo.class);
        GrSyncHandler handler = new GrSyncHandler(service);
        ReflectionTestUtils.setField(handler, "invHeaderRepo", headers);
        InvHeader stored = InvHeader.builder().id(600470821239552L).companyId(companyId).code(code)
                .transType(TransactionType.GR_PO.getValue()).status(STATUS_APPROVED)
                .application(Application.scm_po_service.getValue()).build();
        when(headers.findByCompanyIdAndCode(companyId, code)).thenReturn(Optional.of(stored));
        InvHeaderDTO incoming = InvHeaderDTO.builder().id(600470821239552L).companyId(companyId)
                .code(code).transType(TransactionType.GR_PO.getValue()).syncAuto(syncAuto).build();
        JsonArray lines = new JsonArray()
                .add(new JsonObject().put("id", 694027890217475L).put("quantity", 1).put("unit", "BAU"))
                .add(new JsonObject().put("id", 694027890221569L).put("quantity", 10).put("unit", "BAU"));

        Map<String, Object> result = transaction.execute(status ->
                handler.processSync(RequestContext.of(companyId, "test"), incoming, lines));

        assertThat(result).containsEntry("status", "success");
        org.mockito.InOrder order = inOrder(statement, headers);
        order.verify(statement).execute();
        order.verify(headers).findByCompanyIdAndCode(companyId, code);
        verifyNoMoreInteractions(headers);
    }
}
