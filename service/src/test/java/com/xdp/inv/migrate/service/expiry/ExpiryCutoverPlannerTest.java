package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.migrate.service.expiry.ExpiryCutoverPlanner.Action;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverPlanner.ReceiptPlan;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.HistoryMatch;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.ItemRow;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.Policy;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.ReceiptRow;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExpiryCutoverPlannerTest {

    private final ExpiryCutoverPlanner planner = new ExpiryCutoverPlanner();

    @Test
    void normalizesOnlySupportedItemCasesAndNeverInfersDays() {
        assertThat(planner.item(new ItemRow(10, new Policy(null, null, null, null)), null))
                .satisfies(plan -> {
                    assertThat(plan.policy()).isEqualTo(new Policy(false, null, null, 1L));
                    assertThat(plan.action()).isEqualTo(Action.CREATE_CURRENT_HISTORY);
                });
        Policy latest = new Policy(true, "MANUAL", null, 8L);
        assertThat(planner.item(new ItemRow(10, new Policy(null, "MANUAL", null, null)), latest).policy()).isEqualTo(latest);
        assertThat(planner.item(new ItemRow(10, new Policy(true, null, null, null)), null).action())
                .isEqualTo(Action.BLOCK_INVALID_CONFIG);
        assertThat(planner.item(new ItemRow(10, new Policy(true, "MANUAL", null, 2L)), latest).action())
                .isEqualTo(Action.BLOCK_HISTORY_MISMATCH);
        assertThat(planner.item(new ItemRow(10, new Policy(null, null, null, 9L)), null).action())
                .isEqualTo(Action.BLOCK_UNKNOWN_LEGACY_CONFIG);
        assertThat(planner.item(new ItemRow(10, new Policy(false, "MANUAL", 30, null)), null).policy())
                .isEqualTo(new Policy(false, null, null, 1L));
        assertThat(planner.item(new ItemRow(10, new Policy(null, null, null, null)),
                new Policy(null, null, null, null)).action()).isEqualTo(Action.BLOCK_INVALID_CONFIG);
        assertThat(planner.item(new ItemRow(10, new Policy(false, null, null, null)),
                new Policy(false, null, null, null)).action()).isEqualTo(Action.BLOCK_HISTORY_MISMATCH);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-json", "{\"expiryPolicy\":null,\"expiryPolicy\":{}}", "{} {}", "{\"x\":NaN}"})
    void malformedJsonIsReportedPerRowInsteadOfBreakingTheBatchQuery(String data) {
        assertThat(planner.receipt(row(data)).action()).isEqualTo(Action.BLOCK_INVALID_JSON);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "null", "123", "\"text\""})
    void rejectsDataRootsOtherThanObjects(String data) {
        assertThat(planner.receipt(row(data)).action()).isEqualTo(Action.BLOCK_INVALID_DATA_ROOT);
    }

    @Test
    void markerIsOnlyForMissingSnapshotsAndHasNoInferredPolicyFields() {
        ReceiptPlan legacy = planner.receipt(row("{\"serialPolicy\":{\"required\":true}}"));
        assertThat(legacy.action()).isEqualTo(Action.LEGACY_SNAPSHOT);
        assertThat(legacy.policy()).containsEntry("migrationId", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID)
                .doesNotContainKeys("managed", "method", "days", "policyVersion");
        assertThat(planner.receipt(row("{\"expiryPolicy\":{}}" )).action())
                .isEqualTo(Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
        assertThat(planner.receipt(row(planner.json(java.util.Map.of("expiryPolicy", legacy.policy())))).action())
                .isEqualTo(Action.KEEP);
    }

    @Test
    void preservesApprovedAndDraftWithoutParsingTheirDataOrConsultingCurrentPolicy() {
        assertThat(planner.receipt(new ReceiptRow(100, null, 200L, false, false, "GR", 1,
                null, "not-json", null, null, null)).action()).isEqualTo(Action.SKIP_OUT_OF_SCOPE);
        assertThat(planner.receipt(new ReceiptRow(100, 10L, 200L, false, true, "GR", 5,
                null, "not-json", null, null, null)).action()).isEqualTo(Action.SKIP_DRAFT_CURRENT_POLICY);
        assertThat(planner.receipt(new ReceiptRow(100, 10L, 200L, false, false, "GR", 5,
                null, "not-json", null, null, null)).action()).isEqualTo(Action.BLOCK_MISSING_ITEM);
    }

    @Test
    void restoresMissingVersionOnlyAfterValidatingSnapshotAndUniqueHistoricalMatch() {
        ReceiptPlan plan = planner.receipt(row(snapshot("null", "30", "2026-10-10T05:00:00Z")));
        assertThat(plan.action()).isEqualTo(Action.RESTORE_SNAPSHOT_VERSION);
        assertThat(planner.restore(plan, new HistoryMatch(1, 7L)).policy()).containsEntry("policyVersion", 7L);
        assertThat(planner.restore(plan, new HistoryMatch(2, 7L)).action())
                .isEqualTo(Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
        assertThat(planner.restore(plan, new HistoryMatch(0, null)).action())
                .isEqualTo(Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
        assertThat(planner.receipt(row(snapshot("7", "30", "2026-10-10T05:00:00Z"))).action()).isEqualTo(Action.KEEP);
    }

    @Test
    void restoresCanonicalVersionWithoutAddingLegacyFieldsOrChangingMatchingPayload() {
        String data = canonicalSnapshot("null", "30");
        ReceiptPlan plan = planner.receipt(row(data));
        assertThat(plan.action()).isEqualTo(Action.RESTORE_SNAPSHOT_VERSION);
        assertThat(plan.matchPayload()).containsEntry("managed", true)
                .containsEntry("method", "TRANSACTION_DATE").containsEntry("days", 30);

        ReceiptPlan restored = planner.restore(plan, new HistoryMatch(1, 7L));
        assertThat(restored.policy()).containsEntry("expiryPolicyVersion", 7L)
                .containsEntry("expiryManaged", true).doesNotContainKeys("policyVersion", "managed", "method", "days");
        assertThat(restored.payload().get("policy")).isEqualTo(Map.of("expiryPolicyVersion", 7L,
                "versionMigrationId", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID));
        assertThat(planner.receipt(row(canonicalSnapshot("7", "30"))).action()).isEqualTo(Action.KEEP);
        assertThat(planner.restore(plan, new HistoryMatch(2, 7L)).action())
                .isEqualTo(Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "2147483648", "\"30\"", "30.0", "null"})
    void canonicalDaysStillUseStrictRuntimeValidation(String days) {
        assertThat(planner.receipt(row(canonicalSnapshot("7", days))).action())
                .isEqualTo(Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
    }

    private static String canonicalSnapshot(String version, String days) {
        return snapshot(version, days, "2026-10-10T05:00:00Z").replace("\"schemaVersion\":2", "\"schemaVersion\":3")
                .replace("\"policyVersion\"", "\"expiryPolicyVersion\"").replace("\"managed\"", "\"expiryManaged\"")
                .replace("\"method\"", "\"expiryCalculationMethod\"").replace("\"days\"", "\"expiryDays\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "9223372036854775808", "\"7\"", "7.5", "true"})
    void rejectsInvalidPolicyVersions(String version) {
        assertThat(planner.receipt(row(snapshot(version, "30", "2026-10-10T05:00:00Z"))).action())
                .isEqualTo(Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "2147483648", "\"30\"", "30.0", "null"})
    void rejectsInvalidDays(String days) {
        assertThat(planner.receipt(row(snapshot("7", days, "2026-10-10T05:00:00Z"))).action())
                .isEqualTo(Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-02-30T05:00:00Z", "infinity", "2026-10-11T05:00:00Z", "2026-10-10"})
    void rejectsInvalidOrMismatchedTransactionDates(String date) {
        assertThat(planner.receipt(row(snapshot("7", "30", date))).action())
                .isEqualTo(Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
    }

    private static String snapshot(String version, String days, String date) {
        return "{\"expiryPolicy\":{\"schemaVersion\":2,\"kind\":\"ITEM_POLICY\",\"itemId\":10,"
                + "\"managed\":true,\"method\":\"TRANSACTION_DATE\",\"policyVersion\":" + version
                + ",\"days\":" + days + ",\"frozen\":true,\"timezone\":\"Asia/Ho_Chi_Minh\","
                + "\"transactionDate\":\"" + date + "\"}}";
    }

    private static ReceiptRow row(String data) {
        return new ReceiptRow(100, 10L, 200L, false, true, "GR", 2, null, data,
                Instant.parse("2026-10-10T05:00:00Z"), null, Instant.parse("2026-11-09T17:00:00Z"));
    }
}
