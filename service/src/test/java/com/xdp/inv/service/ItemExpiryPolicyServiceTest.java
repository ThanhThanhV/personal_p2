package com.xdp.inv.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.projection.ItemExpiryPolicyVersionProjection;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.inv.repository.ItemExpiryPolicyHistoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ItemExpiryPolicyServiceTest {
    private final ItemExpiryPolicyHistoryRepo history = mock(ItemExpiryPolicyHistoryRepo.class);
    private final ItemExpiryPolicyService service = new ItemExpiryPolicyService(history);

    @Test
    void legacyItemWithoutPolicyVersionAcceptsManufactureDateConfiguration() throws Exception {
        Item item = Item.builder().id(693674585352448L).companyId(137L).code("TPS-000390")
                .expiryPolicyVersion(null).version(6L).shelfLife(7).build();
        ItemRequest request = new ObjectMapper().readValue("""
                {
                  "id": 693674585352448,
                  "code": "TPS-000390",
                  "name": "Nho sấy giòn",
                  "unit": "TA",
                  "pricingMethod": "FIFO",
                  "lotManaged": true,
                  "useManualLot": false,
                  "expiryManaged": true,
                  "expiryCalculationMethod": "MANUFACTURE_DATE",
                  "expiryDays": 30,
                  "version": 6,
                  "expiryPolicyVersion": 999
                }
                """, ItemRequest.class);

        assertThat(service.apply(item, request, false)).isTrue();

        assertThat(item.getExpiryPolicyVersion()).isEqualTo(2L);
        assertThat(item.getExpiryManaged()).isTrue();
        assertThat(item.getExpiryCalculationMethod()).isEqualTo(ExpiryCalculationMethod.MANUFACTURE_DATE);
        assertThat(item.getExpiryDays()).isEqualTo(30);
        assertThat(item.getVersion()).isEqualTo(6L);
        assertThat(item.getShelfLife()).isEqualTo(7);
        ItemExpiryPolicyHistory snapshot = service.snapshot(RequestContext.of(137L, "api-user"), item, "API");
        assertThat(snapshot.getCompanyId()).isEqualTo(137L);
        assertThat(snapshot.getItemId()).isEqualTo(693674585352448L);
        assertThat(snapshot.getPolicyVersion()).isEqualTo(2L);
        verifyNoInteractions(history);
    }

    @Test
    void unchangedLegacyConfigurationRestoresBaselineWithoutIncrementOrNewHistory() {
        Item item = existingManagedItem();
        item.setExpiryPolicyVersion(null);
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(30).build();

        assertThat(service.apply(item, request, false)).isFalse();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(1L);
        assertThat(service.apply(item, request, false)).isFalse();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(1L);
        verifyNoInteractions(history);
    }

    @Test
    void omittedLegacyConfigurationRestoresVersionAndPreservesPolicy() {
        Item item = existingManagedItem();
        item.setExpiryPolicyVersion(null);

        assertThat(service.apply(item, new ItemRequest(), false)).isFalse();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(1L);
        assertThat(item.getExpiryManaged()).isTrue();
        assertThat(item.getExpiryDays()).isEqualTo(30);
        assertThat(item.getExpiryCalculationMethod()).isEqualTo(ExpiryCalculationMethod.TRANSACTION_DATE);
        verifyNoInteractions(history);
    }

    @Test
    void invalidLegacyConfigurationDoesNotMutateItemOrInitializeVersion() {
        Item item = existingManagedItem();
        item.setExpiryPolicyVersion(null);
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE).expiryDays(0).build();

        assertThatThrownBy(() -> service.apply(item, request, false)).isInstanceOf(BusinessException.class);
        assertThat(item.getExpiryPolicyVersion()).isNull();
        assertThat(item.getExpiryDays()).isEqualTo(30);
        assertThat(item.getExpiryCalculationMethod()).isEqualTo(ExpiryCalculationMethod.TRANSACTION_DATE);
        verifyNoInteractions(history);
    }

    @Test
    void restoresLastHistoryVersionBeforeIncrementAndDoesNotReuseExistingNumbers() {
        Item item = existingManagedItem();
        item.setExpiryPolicyVersion(null);
        RequestContext context = RequestContext.of(137L, "api-user");
        doReturn(List.of(policyVersion(10L, 7L))).when(history).findLatestVersions(137L, Set.of(10L));

        assertThat(service.restoreMissingVersions(context, List.of(item))).isTrue();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(7L);
        clearInvocations(history);
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(60).build();

        assertThat(service.apply(item, request, false)).isTrue();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(8L);
        assertThat(service.restoreMissingVersions(context, List.of(item))).isFalse();
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(ints = {1000, 1001, 10000})
    void restoresMissingVersionsInChunksBeforeLoopAndNeverSavesInsidePreparationOrApply(int itemCount) {
        List<Item> items = IntStream.rangeClosed(1, itemCount)
                .<Item>mapToObj(id -> Item.builder().id((long) id).companyId(137L).code("ITEM-" + id)
                        .expiryPolicyVersion(null).build()).toList();
        RequestContext context = RequestContext.of(137L, "import");
        when(history.findLatestVersions(eq(137L), anySet())).thenAnswer(call -> {
            Set<Long> ids = call.getArgument(1);
            assertThat(ids).hasSizeLessThanOrEqualTo(1000);
            return ids.stream().map(id -> policyVersion(id, 7L)).toList();
        });

        assertThat(service.restoreMissingVersions(context, items)).isTrue();
        verify(history, times((itemCount + 999) / 1000)).findLatestVersions(eq(137L), anySet());
        verify(history, never()).save(any());
        verify(history, never()).saveAll(any());
        clearInvocations(history);
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE).expiryDays(30).build();
        for (Item item : items) {
            assertThat(service.apply(item, request, false)).isTrue();
            assertThat(item.getExpiryPolicyVersion()).isEqualTo(8L);
        }
        verifyNoInteractions(history);
    }

    @Test
    void readsOnlyDistinctMissingIdsAndRestoresEveryItemInUnsortedCollection() {
        Item first = Item.builder().id(30L).expiryPolicyVersion(null).build();
        Item existing = Item.builder().id(10L).expiryPolicyVersion(5L).build();
        Item duplicate = Item.builder().id(30L).expiryPolicyVersion(null).build();
        Item withoutHistory = Item.builder().id(20L).expiryPolicyVersion(null).build();
        doReturn(List.of(policyVersion(30L, 7L)))
                .when(history).findLatestVersions(137L, Set.of(30L, 20L));

        assertThat(service.restoreMissingVersions(RequestContext.of(137L, "import"),
                List.of(first, existing, duplicate, withoutHistory))).isTrue();

        assertThat(first.getExpiryPolicyVersion()).isEqualTo(7L);
        assertThat(duplicate.getExpiryPolicyVersion()).isEqualTo(7L);
        assertThat(existing.getExpiryPolicyVersion()).isEqualTo(5L);
        assertThat(withoutHistory.getExpiryPolicyVersion()).isEqualTo(1L);
        verify(history).findLatestVersions(137L, Set.of(30L, 20L));
        verifyNoMoreInteractions(history);
    }

    @Test
    void missingHistoryUsesMigrationBaselineAndExistingVersionDoesNotQuery() {
        Item legacy = Item.builder().id(10L).expiryPolicyVersion(null).build();
        Item existing = existingManagedItem();
        existing.setId(11L);
        RequestContext context = RequestContext.of(137L, "api-user");

        assertThat(service.restoreMissingVersions(context, List.of(legacy, existing))).isTrue();
        assertThat(legacy.getExpiryPolicyVersion()).isEqualTo(1L);
        assertThat(existing.getExpiryPolicyVersion()).isEqualTo(5L);
        verify(history).findLatestVersions(137L, Set.of(10L));
        clearInvocations(history);
        assertThat(service.restoreMissingVersions(context, List.of(legacy, existing))).isFalse();
        assertThat(service.restoreMissingVersions(context, List.of())).isFalse();
        verifyNoInteractions(history);
    }

    @Test
    void invalidRecoveredVersionStopsBeforeChangingAnyItem() {
        Item first = Item.builder().id(10L).expiryPolicyVersion(null).build();
        Item second = Item.builder().id(11L).expiryPolicyVersion(null).build();
        doReturn(List.of(policyVersion(10L, 7L), policyVersion(11L, 0L)))
                .when(history).findLatestVersions(137L, Set.of(10L, 11L));

        assertThatThrownBy(() -> service.restoreMissingVersions(RequestContext.of(137L, "api-user"),
                List.of(first, second))).isInstanceOf(BusinessException.class);
        assertThat(first.getExpiryPolicyVersion()).isNull();
        assertThat(second.getExpiryPolicyVersion()).isNull();
        verify(history, never()).save(any());
        verify(history, never()).saveAll(any());
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, Long.MAX_VALUE})
    void invalidOrExhaustedVersionRejectsPolicyChangeBeforeMutation(long version) {
        Item item = existingManagedItem();
        item.setExpiryPolicyVersion(version);
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE).expiryDays(60).build();

        assertThatThrownBy(() -> service.apply(item, request, false))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_policy_invalid.getCode()));
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(version);
        assertThat(item.getExpiryCalculationMethod()).isEqualTo(ExpiryCalculationMethod.TRANSACTION_DATE);
        assertThat(item.getExpiryDays()).isEqualTo(30);
        verifyNoInteractions(history);
    }

    private ItemExpiryPolicyVersionProjection policyVersion(Long id, Long version) {
        ItemExpiryPolicyVersionProjection projection = mock(ItemExpiryPolicyVersionProjection.class);
        when(projection.getItemId()).thenReturn(id);
        when(projection.getPolicyVersion()).thenReturn(version);
        return projection;
    }

    @Test
    void versionsOnlyActualChangesAndOmittedConfigPreservesExistingPolicy() {
        Item item = Item.builder().id(10L).shelfLife(7).build();
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(30).build();
        assertThat(service.apply(item, request, true)).isTrue();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(1L);
        assertThat(service.apply(item, request, false)).isFalse();
        assertThat(service.apply(item, new ItemRequest(), false)).isFalse();
        assertThat(item.getExpiryDays()).isEqualTo(30);
        assertThat(item.getShelfLife()).isEqualTo(7);
        request.setExpiryDays(60);
        assertThat(service.apply(item, request, false)).isTrue();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(2L);
        service.record(RequestContext.of(137L, "expiry-test"), item, "API");
        verify(history).save(argThat((ItemExpiryPolicyHistory value) -> value.getCompanyId() == 137L
                && value.getPolicyVersion() == 2L && value.getExpiryDays() == 60 && "API".equals(value.getSource())));
    }

    @Test
    void validatesBeforeMutationAndNormalizesManualAndDisabled() {
        Item item = Item.builder().id(10L).build();
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE).expiryDays(0).build();
        assertThatThrownBy(() -> service.apply(item, request, false)).isInstanceOf(BusinessException.class);
        assertThat(item.getExpiryManaged()).isFalse();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(1L);
        request.setExpiryCalculationMethod(ExpiryCalculationMethod.MANUAL);
        request.setExpiryDays(99);
        service.apply(item, request, false);
        assertThat(item.getExpiryDays()).isNull();
        request.setExpiryManaged(false);
        service.apply(item, request, false);
        assertThat(item.getExpiryCalculationMethod()).isNull();
        assertThat(item.getExpiryDays()).isNull();
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(strings = { "1.5", "30.0", "\"30\"", "true", "2147483648" })
    void rejectsNonIntegerJsonInsteadOfTruncatingOrCoercing(String raw) {
        assertThatThrownBy(() -> new ObjectMapper().readValue("{\"expiryDays\":" + raw + "}", ItemRequest.class))
                .isInstanceOf(JsonProcessingException.class);
    }

    @Test
    void acceptsIntegerJsonAndDefaultIsDisabled() throws Exception {
        ItemRequest request = new ObjectMapper().readValue("{\"expiryDays\":30}", ItemRequest.class);
        assertThat(request.getExpiryDays()).isEqualTo(30);
        Item item = new Item();
        service.apply(item, new ItemRequest(), true);
        assertThat(item.getExpiryManaged()).isFalse();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(1L);
    }

    @ParameterizedTest
    @MethodSource("invalidFormulaConfigurations")
    void rejectsInvalidFormulaBeforeChangingAnyPolicyField(String method, Integer days,
            boolean creating) {
        Item item = existingManagedItem();
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(method).expiryDays(days).build();

        assertInvalidAndUnchanged(item, request, creating);
    }

    private static Stream<Arguments> invalidFormulaConfigurations() {
        return Stream.of(ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE)
                .flatMap(method -> Stream.<Integer>of(null, 0, -1)
                        .flatMap(days -> Stream.of(true, false)
                                .map(creating -> Arguments.of(method, days, creating))));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void managedPolicyRequiresMethodOnCreateAndUpdate(boolean creating) {
        assertInvalidAndUnchanged(existingManagedItem(),
                ItemRequest.builder().expiryManaged(true).expiryDays(30).build(), creating);
    }

    @Test
    void partialUpdateCannotSilentlyBorrowMissingMethodOrDaysFromPreviousPolicy() {
        assertInvalidAndUnchanged(existingManagedItem(), ItemRequest.builder().expiryManaged(true).build(), false);
        assertInvalidAndUnchanged(existingManagedItem(), ItemRequest.builder().expiryDays(60).build(), false);
        assertInvalidAndUnchanged(existingManagedItem(), ItemRequest.builder()
                .expiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE).build(), false);
    }

    @ParameterizedTest
    @MethodSource("invalidStringConfigurations")
    void directServiceCallerCannotBypassMethodWhitelist(String method, boolean managed, boolean creating) {
        ItemRequest request = ItemRequest.builder().expiryManaged(managed)
                .expiryCalculationMethod(method).expiryDays(30).build();

        assertInvalidAndUnchanged(existingManagedItem(), request, creating);
    }

    private static Stream<Arguments> invalidStringConfigurations() {
        return Stream.of("OTHER", "", "   ", "0")
                .flatMap(method -> Stream.of(true, false)
                        .flatMap(managed -> Stream.of(true, false)
                                .map(creating -> Arguments.of(method, managed, creating))));
    }

    @ParameterizedTest
    @ValueSource(strings = { ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE,
            ExpiryCalculationMethod.MANUAL })
    void directServiceCallerNormalizesStringAndSameValueDoesNotIncrementVersion(String method) {
        Item item = Item.builder().id(10L).code("ITEM-HSD").build();
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(" " + method.toLowerCase(Locale.ROOT) + " ")
                .expiryDays(30).build();

        assertThat(service.apply(item, request, true)).isTrue();
        assertThat(item.getExpiryCalculationMethod()).isEqualTo(method);
        assertThat(item.getExpiryDays()).isEqualTo(ExpiryCalculationMethod.isFormula(method) ? 30 : null);
        assertThat(service.apply(item, request, false)).isFalse();
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(1L);
        service.record(RequestContext.of(137L, "expiry-test"), item, "API");
        verify(history).save(argThat(value -> method.equals(value.getExpiryCalculationMethod())
                && value.getPolicyVersion() == 1L));
    }

    private Item existingManagedItem() {
        return Item.builder().id(10L).code("ITEM-HSD").expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE)
                .expiryDays(30).expiryPolicyVersion(5L).build();
    }

    private void assertInvalidAndUnchanged(Item item, ItemRequest request, boolean creating) {
        assertThatThrownBy(() -> service.apply(item, request, creating))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_policy_invalid.getCode()));
        assertThat(item.getExpiryManaged()).isTrue();
        assertThat(item.getExpiryCalculationMethod()).isEqualTo(ExpiryCalculationMethod.TRANSACTION_DATE);
        assertThat(item.getExpiryDays()).isEqualTo(30);
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(5L);
        verifyNoInteractions(history);
    }
}
