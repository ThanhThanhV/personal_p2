package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotHistoryDTO;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CancellationHistoryCreateDateWriterTest {

    @Test
    void preparesDistinctTimesThenBatchUpdatesOnlyNewCancellationHistories() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement latestStatement = mock(PreparedStatement.class);
        PreparedStatement updateStatement = mock(PreparedStatement.class);
        ResultSet latestResult = mock(ResultSet.class);
        Instant latest = Instant.now().plusSeconds(5);
        when(connection.prepareStatement(anyString())).thenReturn(latestStatement, updateStatement);
        when(latestStatement.executeQuery()).thenReturn(latestResult);
        when(latestResult.next()).thenReturn(true);
        when(latestResult.getTimestamp(1)).thenReturn(Timestamp.from(latest));

        LotHistoryDTO newest = new LotHistoryDTO();
        newest.setId(20L);
        newest.setNew(true);
        LotHistoryDTO first = new LotHistoryDTO();
        first.setId(10L);
        first.setNew(true);
        LotHistoryDTO existing = new LotHistoryDTO();
        existing.setId(5L);
        existing.setNew(false);
        DocumentResult result = new DocumentResult();
        result.setLotHistories(List.of(newest, existing, first));

        CancellationHistoryCreateDateWriter writer = new CancellationHistoryCreateDateWriter();
        RequestContext context = RequestContext.of(99L, "tester");
        writer.prepare(connection, context, result);
        writer.rewrite(connection, context, result);

        org.assertj.core.api.Assertions.assertThat(first.getCreateDate())
                .isEqualTo(latest.plusNanos(1_000));
        org.assertj.core.api.Assertions.assertThat(newest.getCreateDate())
                .isEqualTo(latest.plusNanos(2_000));
        org.assertj.core.api.Assertions.assertThat(existing.getCreateDate()).isNull();
        verify(updateStatement, times(2)).addBatch();
        verify(updateStatement).executeBatch();
        verify(connection, times(2)).prepareStatement(anyString());
    }
}
