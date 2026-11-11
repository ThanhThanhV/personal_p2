package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;

class InventoryWacPublicationPlanTest {
    @Test
    void planSurvivesJsonbKeyReorderingAndRejectsAnyModifiedMoneyPatch() {
        RevalueRows snapshot = RevalueFixture.company();
        ObjectNode before = snapshot.get("inv_transaction", 101).deepCopy();
        RevalueRows.Change change = new RevalueRows.Change("inv_transaction", 101L, 0L, before,
                RevalueRows.JSON.createObjectNode().put("unit_cost", 120).put("total_amount", 12000));
        ObjectNode plan = InventoryWacPublicationPlan.create(137L, Set.of(20L), List.of(change), snapshot,
                Map.of("movements", 7));
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ObjectNode reordered = RevalueRows.JSON.createObjectNode();
        plan.properties().stream().sorted(Map.Entry.<String, JsonNode>comparingByKey().reversed())
                .forEach(entry -> reordered.set(entry.getKey(), entry.getValue()));
        when(jdbc.queryForList(contains("inventoryWacPublicationPlan"), anyMap(), eq(String.class)))
                .thenReturn(List.of(reordered.toString()));
        assertThat(InventoryWacPublicationPlan.load(jdbc, 137L, Set.of(20L)).path("planDigest").asText())
                .isEqualTo(plan.path("planDigest").asText());

        ((ObjectNode) reordered.path("changes").get(0).path("fields")).put("unit_cost", 999);
        when(jdbc.queryForList(contains("inventoryWacPublicationPlan"), anyMap(), eq(String.class)))
                .thenReturn(List.of(reordered.toString()));
        assertThatThrownBy(() -> InventoryWacPublicationPlan.load(jdbc, 137L, Set.of(20L)))
                .hasMessageContaining("Kế hoạch WAC thiếu, sai phạm vi hoặc bị thay đổi");
    }

    @Test
    void planMetadataDoesNotChangeTheWorkspaceDigestButARealCostChangeDoes() {
        RevalueRows snapshot = RevalueFixture.company();
        String before = InventoryWacPublicationPlan.fingerprint(snapshot, Map.of());
        ObjectNode history = snapshot.get("lot_history", 2001);
        ObjectNode old = RevalueRows.object(history.get("old_data"));
        old.set(InventoryWacPublicationPlan.KEY, RevalueRows.JSON.createObjectNode().put("state", "PREPARED"));
        history.put("old_data", old.toString());
        assertThat(InventoryWacPublicationPlan.fingerprint(snapshot, Map.of())).isEqualTo(before);
        snapshot.get("lot_master", 501).put("unit_cost", 999);
        assertThat(InventoryWacPublicationPlan.fingerprint(snapshot, Map.of())).isNotEqualTo(before);
    }

    @Test
    void checkAndPrepareMergeReadThePublishedPlanWithoutConstructingACalculator() {
        RevalueRows snapshot = RevalueFixture.company();
        ObjectNode plan = InventoryWacPublicationPlan.create(137L, Set.of(20L), List.of(), snapshot,
                Map.of("movements", 7, "periodicPricing", Map.of("status", "NOT_APPLICABLE")));
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.getJdbcTemplate()).thenReturn(new JdbcTemplate(mock(DataSource.class)));
        when(jdbc.queryForList(contains("inventoryWacPublicationPlan"), anyMap(), eq(String.class)))
                .thenReturn(List.of(plan.toString()));
        try (MockedConstruction<InventoryRevalueCalculator> calculator = mockConstruction(InventoryRevalueCalculator.class);
             MockedConstruction<InventoryRevalueRepository> repository = mockConstruction(InventoryRevalueRepository.class,
                     (mock, context) -> {
                         when(mock.auditReady()).thenReturn(true);
                         when(mock.workspaceSnapshot(anyLong(), any(), eq(true))).thenReturn(snapshot);
                         when(mock.publishedWorkspaceProof(anyLong(), any())).thenReturn(snapshot);
                     })) {
            InventoryWorkspaceValuation valuation = new InventoryWorkspaceValuation(jdbc,
                    mock(InvHeaderWriter.class), null);
            assertThat(valuation.prepareApply(RequestContext.of(137L, "system"), List.of(20L)))
                    .isEqualTo(plan.path("planDigest").asText());
            assertThat(valuation.inspect(RequestContext.of(137L, "system"), List.of(20L)))
                    .containsEntry("recalculatedAtMerge", false).containsEntry("readyToMerge", true);
            assertThat(valuation.apply(RequestContext.of(137L, "system"), List.of(20L), plan.path("planDigest").asText()))
                    .containsEntry("recalculatedAtMerge", false).containsEntry("applied", true);
            assertThat(calculator.constructed()).isEmpty();
            assertThat(repository.constructed()).isNotEmpty();
        }
    }

    @Test
    void equivalentTransactionInstantsWithDifferentOffsetsHaveTheSameProof() {
        RevalueRows snapshot = RevalueFixture.company();
        String before = InventoryWacPublicationPlan.fingerprint(snapshot, Map.of());
        snapshot.get("inv_header", 1).put("trans_date", "2026-06-09T17:00:00Z");
        assertThat(InventoryWacPublicationPlan.fingerprint(snapshot, Map.of())).isEqualTo(before);
        snapshot.get("inv_header", 1).put("trans_date", "2026-06-09T18:00:00Z");
        assertThat(InventoryWacPublicationPlan.fingerprint(snapshot, Map.of())).isNotEqualTo(before);
    }
}
