package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class RevalueSourcePolicyTest {

    private final RevalueSourcePolicy policy = new RevalueSourcePolicy();
    private final RequestContext context = RequestContext.of(137L, "tester");

    @ParameterizedTest
    @ValueSource(strings = {"GR-PO", "GR-PROD"})
    void directCorrectionDoesNotRequireOrMutateExternalSource(String type) {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 1).put("trans_type", type);
        ObjectNode before = rows.get("inv_transaction", 101).deepCopy();
        ObjectNode result = policy.describe(context, RevalueFixture.request("GR-1", 101, "0"), rows);
        assertThat(result.path("externalSources").get(0).path("status").asText())
                .isEqualTo("PENDING_SOURCE_RECONCILIATION");
        assertThat(result.path("externalSources").get(0).path("source").asText())
                .isEqualTo("GR-PO".equals(type) ? "PO" : "MRP");
        assertThat(rows.get("inv_transaction", 101)).isEqualTo(before);
        assertThat(rows.changes()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR-PO", "GR-PROD"})
    void replayClearlyReportsThatCurrentInventorySnapshotIsUsed(String type) {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 1).put("trans_type", type);
        rows.get("inv_transaction", 101).put("unit_cost", 0).put("total_amount", 0);
        ObjectNode result = policy.describe(context, RevalueFixture.request("GR-1", 101, null), rows);
        assertThat(result.path("externalSources").get(0).path("status").asText()).isEqualTo("INVENTORY_SNAPSHOT_USED");
        assertThat(result.path("externalSources").get(0).path("message").asText()).contains("giá 0");
    }
}
