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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GrPoProgressNativeQueryTest {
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
