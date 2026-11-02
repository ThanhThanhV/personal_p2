package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryWorkspacePayloadTest {

    @Test
    void workspacePayloadPreservesUnchangedWrittenFieldsWithoutTransportingUnrelatedBeforeImage() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.getJdbcTemplate()).thenReturn(new JdbcTemplate(mock(DataSource.class)));
        AtomicReference<Map<String, ?>> parameters = new AtomicReference<>();
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class))).thenAnswer(call -> {
            parameters.set(call.getArgument(1));
            return 1L;
        });
        ObjectNode before = RevalueRows.JSON.createObjectNode();
        before.put("id", 10).put("version", 7).put("unit_cost", 20).put("total_amount", 200)
                .put("available", 10).put("unrelated_snapshot", "x".repeat(200_000));
        before.putObject("old_data").put("required_provenance", "keep");
        ObjectNode fields = RevalueRows.JSON.createObjectNode().put("unit_cost", 30);
        RevalueRows.Change change = new RevalueRows.Change("lot_history", 10, 7, before, fields);

        InventoryRevalueRepository.recovery(jdbc, null)
                .writeWorkspace(RequestContext.of(137L, "test"), List.of(change));

        verify(jdbc).queryForObject(anyString(), anyMap(), eq(Long.class));
        String serialized = parameters.get().get("changes").toString();
        assertThat(serialized.length()).isLessThan(500);
        JsonNode row = RevalueRows.JSON.readTree(serialized).get(0);
        assertThat(row.path("id").asLong()).isEqualTo(10);
        assertThat(row.path("version").asLong()).isEqualTo(7);
        JsonNode written = row.path("fields");
        assertThat(written.path("unit_cost").asInt()).isEqualTo(30);
        assertThat(written.path("total_amount").asInt()).isEqualTo(200);
        assertThat(written.path("available").asInt()).isEqualTo(10);
        assertThat(written.path("old_data").path("required_provenance").asText()).isEqualTo("keep");
        assertThat(written.has("unrelated_snapshot")).isFalse();
        assertThat(before.path("unit_cost").asInt()).isEqualTo(20);
        assertThat(before.path("unrelated_snapshot").asText()).hasSize(200_000);
    }
}
