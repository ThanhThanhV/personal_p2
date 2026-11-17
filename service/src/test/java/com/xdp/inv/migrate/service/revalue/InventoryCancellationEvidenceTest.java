package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryCancellationEvidenceTest {

    @ParameterizedTest
    @ValueSource(strings = {"VALID", "SOURCE_MISSING", "BUCKET", "QUANTITY", "DIRECTION", "AMBIGUOUS"})
    void cancellationRequiresUniqueExactHistoryAndSourceReference(String scenario) {
        ObjectNode line = RevalueFixture.row("id", 10, "ref_id", 9, "inv_header_id", 1,
                "item_id", 20, "site_id", 30, "warehouse_id", 40, "lot_id", 50);
        ObjectNode lot = RevalueFixture.row("id", 50, "item_id", 20, "site_id", 30, "warehouse_id", 40);
        ObjectNode history = line.deepCopy().put("id", 60).put("quantity", 5).put("command", "DECREASE");
        if ("SOURCE_MISSING".equals(scenario)) {
            line.remove("ref_id");
        } else if ("BUCKET".equals(scenario)) {
            history.put("warehouse_id", 41);
        } else if ("QUANTITY".equals(scenario)) {
            history.put("quantity", 4);
        } else if ("DIRECTION".equals(scenario)) {
            history.put("command", "INCREASE");
        }
        List<ObjectNode> histories = "AMBIGUOUS".equals(scenario) ? List.of(history, history.deepCopy())
                : List.of(history);

        ObjectNode movement = InventoryRecoveryEvidence.postedCancellationAllocation(line, lot, histories,
                new BigDecimal("5"), false);

        if ("VALID".equals(scenario)) {
            assertThat(movement.path("id").asLong()).isEqualTo(-10);
            assertThat(movement.path("inv_transaction_id").asLong()).isEqualTo(10);
            assertThat(line.path("id").asLong()).isEqualTo(10);
        } else {
            assertThat(movement).isNull();
        }
    }
}
