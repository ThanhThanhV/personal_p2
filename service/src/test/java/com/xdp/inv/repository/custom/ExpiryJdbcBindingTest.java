package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExpiryJdbcBindingTest {
    final RequestContext context = RequestContext.of(137L, "expiry-test");
    final Instant manufacture = Instant.parse("2026-10-01T00:00:00Z");
    final Instant expiry = Instant.parse("2026-10-31T17:00:00Z");

    InvTransactionCustomRepo transactions() {
        return new InvTransactionCustomRepo() {
            @Override
            public String getDBSchema() {
                return "scm_inv_test";
            }
        };
    }

    LotMasterCustomRepo lots() {
        return new LotMasterCustomRepo() {
            @Override
            public String getDBSchema() {
                return "scm_inv_test";
            }
        };
    }

    Map<Integer, Object> capture(PreparedStatement statement) throws Exception {
        Map<Integer, Object> bindings = new HashMap<>();
        doAnswer(call -> {
            bindings.put(call.getArgument(0), call.getArgument(1));
            return null;
        })
                .when(statement).setObject(anyInt(), any());
        doAnswer(call -> {
            bindings.put(call.getArgument(0), call.getArgument(1));
            return null;
        })
                .when(statement).setObject(anyInt(), any(), anyInt());
        return bindings;
    }

    void checkSql(String sql, Map<Integer, Object> bindings) {
        int count = (int) sql.chars().filter(c -> c == '?').count();
        assertThat(bindings.keySet())
                .containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, count).boxed().toList());
    }

    @Test
    void receiptInsertAndUpdateBindDateAndSnapshotWithTenantInCorrectOrder() throws Exception {
        InvTransactionCustomRepo repo = transactions();
        PreparedStatement statement = mock(PreparedStatement.class);
        Map<Integer, Object> params = capture(statement);
        InvTransactionDTO row = InvTransactionDTO.builder().id(11L).manufacturedAt(manufacture).expiredAt(expiry)
                .data(Map.of("expiryPolicy", Map.of("policyVersion", 1), "serialPolicy", Map.of("required", false)))
                .build();
        repo.insertPrePared(statement, context, row);
        String insert = repo.getInsertSql().toString();
        checkSql(insert, params);
        List<String> columns = List.of(insert.substring(insert.indexOf('(') + 1, insert.indexOf(')')).split(",\\s*"));
        assertThat(params.get(columns.indexOf("manufactured_at") + 1)).isEqualTo(Timestamp.from(manufacture));
        assertThat(params.get(columns.indexOf("expired_at") + 1)).isEqualTo(Timestamp.from(expiry));
        assertThat(params.get(columns.indexOf("data") + 1).toString()).contains("expiryPolicy", "serialPolicy");
        params.clear();
        repo.updatePrePared(statement, context, row);
        checkSql(repo.getUpdateSql().toString(), params);
        int size = params.size();
        assertThat(params.get(size - 1)).isEqualTo(137L);
        assertThat(params.get(size)).isEqualTo(11L);
        assertThat(params.values()).contains(Timestamp.from(manufacture), Timestamp.from(expiry));
        params.clear();
        repo.updateLotPrePared(statement, context, row);
        checkSql(repo.getUpdateSqlByLot().toString(), params);
        assertThat(repo.getUpdateSqlByLot().toString()).doesNotContain("data =");
    }

    @Test
    void lotInsertBindsManufactureWhileOrdinaryUpdatesCannotOverwriteDates() throws Exception {
        LotMasterCustomRepo repo = lots();
        PreparedStatement statement = mock(PreparedStatement.class);
        Map<Integer, Object> params = capture(statement);
        LotMasterDTO row = LotMasterDTO.builder().id(12L).manufacturedAt(manufacture).expiredDate(expiry).build();
        repo.insertPrePared(statement, context, row);
        String insert = repo.getInsertSql().toString();
        checkSql(insert, params);
        List<String> columns = List.of(insert.substring(insert.indexOf('(') + 1, insert.indexOf(')')).split(",\\s*"));
        assertThat(params.get(columns.indexOf("manufactured_at") + 1)).isEqualTo(Timestamp.from(manufacture));
        assertThat(params.get(columns.indexOf("expired_date") + 1)).isEqualTo(Timestamp.from(expiry));
        params.clear();
        repo.updatePrePared(statement, context, row);
        checkSql(repo.getUpdateSql().toString(), params);
        assertThat(repo.getUpdateSql().toString()).doesNotContain("expired_date =", "manufactured_at =",
                "receiver_date =");
    }
}
