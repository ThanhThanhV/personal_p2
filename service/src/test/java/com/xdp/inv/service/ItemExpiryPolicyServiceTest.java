package com.xdp.inv.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void missingPersistedVersionUsesBaselineAndOnlyIncrementsForConfigurationChange(boolean omitted) {
        Item item = existingManagedItem();
        item.setExpiryPolicyVersion(null);
        ItemRequest request = omitted ? new ItemRequest() : ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(60).build();

        assertThat(service.apply(item, request, false)).isEqualTo(!omitted);
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(omitted ? 1L : 2L);
        assertThat(item.getExpiryDays()).isEqualTo(omitted ? 30 : 60);
        verifyNoInteractions(history);
    }

    @Test
    void invalidInputDoesNotNormalizeNullVersionOrChangeConfiguration() {
        Item item = existingManagedItem();
        item.setExpiryPolicyVersion(null);
        assertThatThrownBy(() -> service.apply(item, ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(0).build(), false))
                .isInstanceOf(BusinessException.class);
        assertThat(item.getExpiryPolicyVersion()).isNull();
        assertThat(item.getExpiryDays()).isEqualTo(30);
        verifyNoInteractions(history);
    }

    @Test
    void restorationReadsOnlyNullVersionsInChunksAndDefersAllWrites() {
        List<Item> items = IntStream.rangeClosed(1, 2501)
                .<Item>mapToObj(id -> Item.builder().id((long) id).companyId(137L)
                        .expiryManaged(false).expiryPolicyVersion(null).build()).toList();
        Set<Long> restored = service.restoreMissingVersions(RequestContext.of(137L, "test"), items);
        assertThat(restored).hasSize(2501);
        assertThat(items).allSatisfy(item -> assertThat(item.getExpiryPolicyVersion()).isEqualTo(1L));
        verify(history, times(3)).findLatestPolicies(eq(137L), argThat(ids -> ids.size() <= 1000));
        verifyNoMoreInteractions(history);
        assertThat(service.restoreMissingVersions(RequestContext.of(137L, "test"), items)).isEmpty();
        verifyNoMoreInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void restorationContinuesExistingHistoryWithoutOverwritingIt(boolean matches) {
        Item item = existingManagedItem();
        item.setExpiryPolicyVersion(null);
        ItemExpiryPolicyHistory latest = ItemExpiryPolicyHistory.builder().itemId(10L).companyId(137L)
                .policyVersion(7L).expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE)
                .expiryDays(matches ? 30 : 60).build();
        when(history.findLatestPolicies(137L, Set.of(10L))).thenReturn(List.of(latest));
        Set<Long> needsHistory = service.restoreMissingVersions(RequestContext.of(137L, "test"), List.of(item));
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(matches ? 7L : 8L);
        assertThat(item.getExpiryDays()).isEqualTo(30);
        assertThat(needsHistory.contains(10L)).isEqualTo(!matches);
        assertThat(latest.getPolicyVersion()).isEqualTo(7L);
        assertThat(latest.getExpiryDays()).isEqualTo(matches ? 30 : 60);
        verify(history).findLatestPolicies(137L, Set.of(10L));
        verifyNoMoreInteractions(history);
    }

    @Test
    void restorationOverflowFailsBeforeMutatingAnyItem() {
        Item first = Item.builder().id(1L).expiryManaged(false).expiryPolicyVersion(null).build();
        Item last = existingManagedItem();
        last.setExpiryPolicyVersion(null);
        when(history.findLatestPolicies(137L, Set.of(1L, 10L))).thenReturn(List.of(
                ItemExpiryPolicyHistory.builder().itemId(10L).policyVersion(Long.MAX_VALUE)
                        .expiryManaged(false).build()));
        assertThatThrownBy(() -> service.restoreMissingVersions(RequestContext.of(137L, "test"), List.of(first, last)))
                .isInstanceOf(BusinessException.class);
        assertThat(first.getExpiryPolicyVersion()).isNull();
        assertThat(last.getExpiryPolicyVersion()).isNull();
    }

    @Test
    void validMigratedItemsNeedNoHistoryReadOrSaveDuringCalculation() {
        List<Item> items = IntStream.rangeClosed(1, 10000)
                .<Item>mapToObj(id -> Item.builder().id((long) id).expiryManaged(false).expiryPolicyVersion(7L).build())
                .toList();
        ItemRequest request = ItemRequest.builder().expiryManaged(true)
                .expiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE).expiryDays(30).build();
        for (Item item : items) {
            assertThat(service.apply(item, request, false)).isTrue();
            assertThat(item.getExpiryPolicyVersion()).isEqualTo(8L);
        }
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void omittedInputStillChecksEffectivePersistedConfiguration(boolean managed) {
        Item item = existingManagedItem();
        item.setExpiryManaged(managed ? null : false);
        assertThatThrownBy(() -> service.apply(item, new ItemRequest(), false)).isInstanceOf(BusinessException.class);
        assertThat(item.getExpiryPolicyVersion()).isEqualTo(5L);
        verifyNoInteractions(history);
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
