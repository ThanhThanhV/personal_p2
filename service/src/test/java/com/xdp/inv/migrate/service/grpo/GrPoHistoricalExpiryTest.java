package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.grpo.GrPoCheckRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncRequest;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class GrPoHistoricalExpiryTest {
    private static final Instant RECEIPT = Instant.parse("2020-01-01T05:00:00Z");
    private static final Instant NOW = Instant.parse("2026-10-27T05:00:00Z");

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = {false, true})
    void legacyWithoutSnapshotKeepsMissingDatesRegardlessOfCurrentItemPolicy(Boolean managed) {
        ItemDTO item = item(managed);
        InvTransactionDTO replay = GrPoMigrationService.prepareHistoricalReceiptExpiry(RECEIPT, Map.of(), item);

        assertThat(replay.getManufacturedAt()).isNull();
        assertThat(replay.getExpiredAt()).isNull();
        assertThat(replay.getData()).isNull();
        assertThat(item.getExpiryManaged()).isEqualTo(managed);
    }

    @Test
    void currentPolicyStillRejectsMissingRequiredDatesWhileHistoricalReplayPreservesThem() {
        RequestContext context = RequestContext.builder().companyId(137L).requestTime(NOW).build();
        assertThatThrownBy(() -> GrPoMigrationService.prepareReceiptExpiry(context, RECEIPT, Map.of(), item(true)))
                .isInstanceOf(BusinessException.class);

        InvTransactionDTO replay = GrPoMigrationService.prepareHistoricalReceiptExpiry(RECEIPT, Map.of(), item(true));
        assertThat(replay.getExpiredAt()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"serialPolicy\":{\"tracked\":true}}"})
    void legacyJsonKeepsMetadataWithoutCreatingAnExpiryPolicy(String data) {
        InvTransactionDTO replay = GrPoMigrationService.prepareHistoricalReceiptExpiry(RECEIPT,
                Map.of("data", data), item(null));

        assertThat(replay.getData()).doesNotContainKey(ReceiptExpiryPolicy.KEY);
        if (data.contains("serialPolicy")) {
            assertThat(replay.getData()).containsEntry("serialPolicy", Map.of("tracked", true));
        }
    }

    @Test
    void legacyKeepsExactDatesEvenThoughTheGoodsHaveExpiredToday() {
        Instant manufacture = Instant.parse("2019-12-01T17:00:00Z");
        Instant expiry = Instant.parse("2020-02-01T17:00:00Z");
        InvTransactionDTO replay = GrPoMigrationService.prepareHistoricalReceiptExpiry(RECEIPT,
                Map.of("manufactured_at", Date.from(manufacture), "expired_at", Date.from(expiry)), item(true));

        assertThat(replay.getManufacturedAt()).isEqualTo(manufacture);
        assertThat(replay.getExpiredAt()).isEqualTo(expiry);
        assertThat(replay.getData()).isNull();
    }

    @Test
    void frozenSnapshotIsPreservedInsteadOfRecapturedFromCurrentItem() {
        ItemDTO oldItem = ItemDTO.builder().id(10L).code("A").expiryManaged(true)
                .expiryCalculationMethod("TRANSACTION_DATE").expiryDays(30).expiryPolicyVersion(1L).build();
        InvTransactionDTO original = InvTransactionDTO.builder().itemId(10L).data(Map.of("custom", "keep")).build();
        ReceiptExpiryPolicy.capture(original, null, oldItem, RECEIPT);
        ReceiptExpiryPolicy.freeze(original);

        InvTransactionDTO replay = GrPoMigrationService.prepareHistoricalReceiptExpiry(RECEIPT,
                Map.of("expired_at", Date.from(original.getExpiredAt()), "data", original.getData()), item(true));

        assertThat(replay.getExpiredAt()).isEqualTo(original.getExpiredAt()).isBefore(NOW);
        assertThat(replay.getData()).isEqualTo(original.getData()).isNotSameAs(original.getData());
        assertThat(ReceiptExpiryPolicy.snapshot(replay).get("expiryPolicyVersion")).isEqualTo(1L);
    }

    @Test
    void existingSnapshotMustBeFrozenAndMatchTheOriginalDateAndFormula() {
        ItemDTO oldItem = ItemDTO.builder().id(10L).expiryManaged(true)
                .expiryCalculationMethod("TRANSACTION_DATE").expiryDays(30).expiryPolicyVersion(1L).build();
        InvTransactionDTO original = InvTransactionDTO.builder().itemId(10L).build();
        ReceiptExpiryPolicy.capture(original, null, oldItem, RECEIPT);
        Map<String, Object> source = Map.of("data", original.getData(), "expired_at", original.getExpiredAt());

        assertThatThrownBy(() -> GrPoMigrationService.prepareHistoricalReceiptExpiry(RECEIPT, source, item(true)))
                .isInstanceOf(BusinessException.class);
        ReceiptExpiryPolicy.freeze(original);
        Map<String, Object> frozenSource = Map.of("data", original.getData(), "expired_at", original.getExpiredAt());
        assertThatThrownBy(() -> GrPoMigrationService.prepareHistoricalReceiptExpiry(
                RECEIPT.plusSeconds(86400), frozenSource, item(true))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> GrPoMigrationService.prepareHistoricalReceiptExpiry(RECEIPT,
                Map.of("data", original.getData(), "expired_at", original.getExpiredAt().plusSeconds(3600)),
                item(true)))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"broken-json", "[]", "{\"expiryPolicy\":null}",
            "{\"expiryPolicy\":{\"kind\":\"LEGACY_PRESERVED\"}}", "{\"expiryPolicy\":false}"})
    void malformedOrForgedSnapshotIsNotTreatedAsLegacy(String data) {
        assertThatThrownBy(() -> GrPoMigrationService.prepareHistoricalReceiptExpiry(RECEIPT,
                Map.of("data", data), item(true))).isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("7608"));
    }

    @Test
    void missingHistoricalReceiptDateCannotFallBackToToday() {
        assertThatThrownBy(() -> GrPoMigrationService.prepareHistoricalReceiptExpiry(null, Map.of(), item(null)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void checkAndSyncDefaultToHistoricalReplayUnlessExplicitlyDisabled() throws Exception {
        assertThat(GrPoSyncRequest.builder().build().getPreserveHistoricalExpiry()).isTrue();
        assertThat(GrPoCheckRequest.builder().build().getPreserveHistoricalExpiry()).isTrue();
        assertThat(new GrPoSyncRequest().getPreserveHistoricalExpiry()).isTrue();
        assertThat(new GrPoCheckRequest().getPreserveHistoricalExpiry()).isTrue();
        assertThat(GrPoSyncRequest.builder().preserveHistoricalExpiry(true).build().getPreserveHistoricalExpiry())
                .isTrue();
        assertThat(GrPoCheckRequest.builder().preserveHistoricalExpiry(true).build().getPreserveHistoricalExpiry())
                .isTrue();
        ObjectMapper mapper = new ObjectMapper();
        for (String json : List.of("{}", "{\"preserveHistoricalExpiry\":true}")) {
            assertThat(mapper.readValue(json, GrPoSyncRequest.class).getPreserveHistoricalExpiry()).isTrue();
            assertThat(mapper.readValue(json, GrPoCheckRequest.class).getPreserveHistoricalExpiry()).isTrue();
        }
        String json = "{\"codes\":[\"GR-OLD\"],\"preserveHistoricalExpiry\":false}";
        assertThat(mapper.readValue(json, GrPoSyncRequest.class).getPreserveHistoricalExpiry()).isFalse();
        assertThat(mapper.readValue(json, GrPoCheckRequest.class).getPreserveHistoricalExpiry()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void preflightUsedByCheckAndSyncHonorsModeWithoutWriting(boolean historical) throws Exception {
        GrPoMigrationReferenceSupport references = mock(GrPoMigrationReferenceSupport.class);
        GrPoMigrationService service = new GrPoMigrationService(null, null, null, null, null, null, references, null, null, null, StockCatalogTestFixture.emptyCatalog());
        List<String> errors = new ArrayList<>();
        Map<Long, InvTransactionDTO> lines = ReflectionTestUtils.invokeMethod(service, "prepareSyncExpiryLines",
                RequestContext.builder().companyId(137L).requestTime(NOW).build(),
                Map.of("id", 1L, "status", 1, "document_date", Date.from(RECEIPT)),
                List.of(Map.of("id", 2L, "header_id", 1L, "item_id", 10L)), metadata(historical), errors);

        if (historical) {
            assertThat(errors).isEmpty();
            assertThat(lines).containsOnlyKeys(2L);
            assertThat(lines.get(2L).getExpiredAt()).isNull();
        } else {
            assertThat(errors).hasSize(1);
            assertThat(lines).isEmpty();
        }
        verifyNoInteractions(references);
    }

    @Test
    void historicalModeCannotBypassChecksForAnUnapprovedSource() throws Exception {
        GrPoMigrationService service = new GrPoMigrationService(null, null, null, null, null, null,
                mock(GrPoMigrationReferenceSupport.class), null, null, null, StockCatalogTestFixture.emptyCatalog());
        List<String> errors = new ArrayList<>();
        ReflectionTestUtils.invokeMethod(service, "prepareSyncExpiryLines",
                RequestContext.builder().companyId(137L).requestTime(NOW).build(),
                Map.of("id", 1L, "status", 5, "document_date", Date.from(RECEIPT)),
                List.of(Map.of("id", 2L, "header_id", 1L, "item_id", 10L)), metadata(true), errors);
        assertThat(errors).singleElement().asString().contains("đã phê duyệt");
    }

    private static ItemDTO item(Boolean managed) {
        return ItemDTO.builder().id(10L).code("A").name("Item A").expiryManaged(managed)
                .expiryCalculationMethod("MANUFACTURE_DATE").expiryDays(90).expiryPolicyVersion(9L).build();
    }

    private static Object metadata(boolean historical) throws Exception {
        Class<?> type = Class.forName(GrPoMigrationService.class.getName() + "$SyncMetadata");
        Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object metadata = constructor.newInstance();
        ReflectionTestUtils.setField(metadata, "preserveHistoricalExpiry", historical);
        Class<?> itemType = Class.forName(GrPoMigrationService.class.getName() + "$ItemMeta");
        Constructor<?> itemConstructor = itemType.getDeclaredConstructor();
        itemConstructor.setAccessible(true);
        Object item = itemConstructor.newInstance();
        ReflectionTestUtils.setField(item, "id", 10L);
        ReflectionTestUtils.setField(item, "expiryManaged", true);
        ReflectionTestUtils.setField(item, "expiryCalculationMethod", "MANUFACTURE_DATE");
        ReflectionTestUtils.setField(item, "expiryDays", 30);
        ReflectionTestUtils.setField(item, "expiryPolicyVersion", 1L);
        ReflectionTestUtils.setField(metadata, "itemMap", Map.of(10L, item));
        return metadata;
    }
}
