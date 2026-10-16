package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.response.InvTransactionResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.PreparedStatement;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class InvTransactionPickingReferenceTest {

    private final InvTransactionCustomRepo repository = new InvTransactionCustomRepo() {
        @Override
        public String getDBSchema() {
            return "scm_inv_service";
        }
    };

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {694494440468992L, Long.MAX_VALUE})
    void bindsNullableExecutionColumnWithoutChangingOtherMetadata(Long executionId) throws Exception {
        RequestContext context = RequestContext.of(137L, "tester");
        InvTransactionDTO input = InvTransactionDTO.builder()
                .id(101L)
                .refId(11L)
                .refCode("REQ-LINE-11")
                .refHeaderCode("TSK-PICKING-01")
                .pickingExecutionId(executionId)
                .build();
        InvTransactionDTO created = InvTransactionDTO.create(context, "GI", input);
        InvTransactionDTO updated = InvTransactionDTO.builder().id(101L).build();
        updated.update(context, "GI", input);
        PreparedStatement insert = mock(PreparedStatement.class);
        PreparedStatement update = mock(PreparedStatement.class);

        repository.insertPrePared(insert, context, created);
        repository.updatePrePared(update, context, updated);

        String insertSql = repository.getInsertSql().toString();
        String updateSql = repository.getUpdateSql().toString();
        List<String> columns = Arrays.stream(insertSql.substring(
                        insertSql.indexOf('(') + 1, insertSql.indexOf(')')).split(","))
                .map(String::trim)
                .toList();
        int insertParameters = parameterCount(insertSql);
        int updateParameters = parameterCount(updateSql);
        assertThat(insertParameters).isEqualTo(columns.size());
        verify(insert).setObject(columns.indexOf("picking_execution_id") + 1, executionId);
        verify(insert).setObject(insertParameters, executionId);
        verify(update).setObject(updateParameters - 2, executionId);
        verify(update).setObject(updateParameters - 1, 137L);
        verify(update).setObject(updateParameters, 101L);
        assertThat(insertSql).doesNotContain("data");
        assertThat(updateSql).contains("picking_execution_id = COALESCE(?, picking_execution_id)")
                .doesNotContain("data =");
        assertThat(created.getPickingExecutionId()).isEqualTo(executionId);
        assertThat(updated.getPickingExecutionId()).isEqualTo(executionId);
        if (executionId != null) {
            assertThat(updated.getRefId()).isEqualTo(input.getRefId());
            assertThat(updated.getRefCode()).isEqualTo(input.getRefCode());
            assertThat(updated.getRefHeaderCode()).isEqualTo(input.getRefHeaderCode());
        }
    }

    @Test
    void mapsColumnToResponseAndPreservesSerialSnapshotOnEntityUpdate() {
        Map<String, Object> metadata = Map.of(
                "pickingExecutionId", 29L,
                "serialPolicy", Map.of("required", true));
        InvTransaction entity = InvTransaction.builder()
                .pickingExecutionId(30L)
                .data(metadata)
                .build();

        InvTransactionResponse response = InvTransactionResponse.of(
                entity, null, null, null, null, List.of(), List.of());
        assertThat(response.getPickingExecutionId()).isEqualTo(30L);

        entity.update(RequestContext.of(137L, "tester"),
                InvTransactionDTO.builder().pickingExecutionId(31L).build());

        assertThat(entity.getPickingExecutionId()).isEqualTo(31L);
        assertThat(entity.getData()).isEqualTo(metadata);

        entity.update(RequestContext.of(137L, "tester"), InvTransactionDTO.builder().build());

        assertThat(entity.getPickingExecutionId()).isEqualTo(31L);
        assertThat(entity.getData()).isEqualTo(metadata);
    }

    @Test
    void transactionWithoutPickingHasNullReferenceAndKeepsLegacyRequestFields() {
        InvTransaction legacy = InvTransaction.builder().build();
        assertThat(InvTransactionResponse.of(
                legacy, null, null, null, null, List.of(), List.of()).getPickingExecutionId())
                .isNull();
        InvTransactionDTO dto = InvTransactionDTO.builder()
                .refId(11L).refCode("REQ-LINE-11").refHeaderCode("REQ-GI-01").build();

        dto.update(RequestContext.of(137L, "tester"), "GI", InvTransactionDTO.builder().build());

        assertThat(dto.getPickingExecutionId()).isNull();
        assertThat(dto.getRefId()).isEqualTo(11L);
        assertThat(dto.getRefCode()).isEqualTo("REQ-LINE-11");
        assertThat(dto.getRefHeaderCode()).isEqualTo("REQ-GI-01");
    }

    private int parameterCount(String sql) {
        return (int) sql.chars().filter(character -> character == '?').count();
    }
}
