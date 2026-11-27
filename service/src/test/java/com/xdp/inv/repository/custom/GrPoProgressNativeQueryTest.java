package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.dto.response.GrPoLineResponse.ProgressLine;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GrPoProgressNativeQueryTest {
    @Test
    void batchApprovedProgressGroupsBySourceCodeLineAndUnitAndDoesNotLock() throws Exception {
        RequestContext context = RequestContext.of(137L, "tester");
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet rows = mock(ResultSet.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, true, false);
        when(rows.getString("ref_header_code")).thenReturn("GR-1", "GR-2");
        when(rows.getLong("ref_id")).thenReturn(10L, 11L);
        when(rows.getString("unit")).thenReturn("KG");
        when(rows.getBigDecimal("quantity")).thenReturn(new BigDecimal("50"), new BigDecimal("70"));
        InvTransactionCustomRepo repo = spy(new InvTransactionCustomRepo());
        doReturn(source).when(repo).getDataSource(context);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_test");
        Map<String, List<ProgressLine>> result = repo.grPoApprovedProgress(context, Set.of("GR-1", "GR-2"));
        assertEquals(new BigDecimal("50"), result.get("GR-1").getFirst().quantity());
        assertEquals(new BigDecimal("70"), result.get("GR-2").getFirst().quantity());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(connection, times(1)).prepareStatement(sql.capture());
        assertTrue(sql.getValue().contains("t.company_id=?"));
        assertTrue(sql.getValue().contains("h.status=? AND t.status=h.status"));
        assertTrue(sql.getValue().contains("COALESCE(h.canceled, false)=false"));
        assertTrue(sql.getValue().contains("GROUP BY t.ref_header_code, t.ref_id, t.unit"));
        assertFalse(sql.getValue().toUpperCase().contains("FOR UPDATE"));
    }

    @Test
    void approvedQuantityUsesExactSourceAndTenantExcludesOwnPendingCanceledAndReversal() throws Exception {
        RequestContext context = RequestContext.of(137L, "tester");
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet rows = mock(ResultSet.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, false);
        when(rows.getLong("ref_id")).thenReturn(10L);
        when(rows.getString("unit")).thenReturn("KG");
        when(rows.getBigDecimal("quantity")).thenReturn(new BigDecimal("60"));
        InvTransactionCustomRepo repo = spy(new InvTransactionCustomRepo());
        doReturn(source).when(repo).getDataSource(context);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_test");

        List<ProgressLine> result = repo.grPoApprovedQuantities(context, 200L, Map.of(10L, "GR-1"));
        assertEquals(new BigDecimal("60"), result.getFirst().quantity());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(connection).prepareStatement(sql.capture());
        assertTrue(sql.getValue().contains("t.company_id=?"));
        assertTrue(sql.getValue().contains("(t.ref_id, t.ref_header_code) IN ((?, ?))"));
        assertTrue(sql.getValue().contains("h.id<>?"));
        assertTrue(sql.getValue().contains("h.status=? AND t.status=h.status"));
        assertTrue(sql.getValue().contains("COALESCE(h.canceled, false)=false"));
        assertTrue(sql.getValue().contains("COALESCE(h.ref_type, '')<>?"));
        assertFalse(sql.getValue().toUpperCase().contains("FOR UPDATE"));
        verify(statement).setObject(1, 137L);
        verify(statement).setObject(2, 10L);
        verify(statement).setString(3, "GR-1");
        verify(statement).setObject(4, 200L);
        verify(statement).setObject(6, 1);
    }

    @Test
    void emptySourceDoesNotAcquireConnection() {
        InvTransactionCustomRepo repo = spy(new InvTransactionCustomRepo());
        assertTrue(repo.grPoApprovedQuantities(RequestContext.of(137L, "tester"), null, Map.of()).isEmpty());
        verify(repo, never()).getDataSource(any());
    }

    @Test
    void nativeSnapshotBindsSourceAndTenantAndRequiresMatchingActiveStatuses() throws Exception {
        RequestContext context = RequestContext.of(137L, "tester");
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet rows = mock(ResultSet.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, false);
        when(rows.getLong("ref_id")).thenReturn(10L);
        when(rows.getString("unit")).thenReturn("EA");
        when(rows.getInt("status")).thenReturn(1);
        when(rows.getBigDecimal("quantity")).thenReturn(BigDecimal.TEN);
        InvTransactionCustomRepo repo = spy(new InvTransactionCustomRepo());
        doReturn(source).when(repo).getDataSource(context);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_test");
        List<ProgressLine> result = repo.grPoProgress(context, "GR-1");
        assertEquals(BigDecimal.TEN, result.getFirst().quantity());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(connection).prepareStatement(sql.capture());
        assertTrue(sql.getValue().contains("t.company_id=? AND t.ref_header_code=?"));
        assertTrue(sql.getValue().contains("t.status=h.status"));
        assertTrue(sql.getValue().contains("GROUP BY t.ref_id, t.unit, h.status"));
        assertFalse(sql.getValue().toUpperCase().contains("FOR UPDATE"));
    }
}
