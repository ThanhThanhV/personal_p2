package com.xdp.inv.service.support;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.Item;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ItemBaseUnitChangePlannerTest {

    private final Item item = Item.builder()
            .id(10L).companyId(7L).code("ITEM10").unit("EA").build();

    @Test
    void missingReplacementMustNotReuseOrInferOldConversions() {
        assertThatThrownBy(() -> ItemBaseUnitChangePlanner.prepare(item, "BOX", null))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo(
                                ValidationCode.item_exchange_base_change_config_required.getCode()));
        assertThat(item.getUnit()).isEqualTo("EA");
    }

    @Test
    void explicitEmptyConfigurationRemovesAllOldRules() {
        assertThat(ItemBaseUnitChangePlanner.prepare(item, "KG", List.of())).isEmpty();
    }

    @Test
    void replacementPreservesSubmittedRateAndDoesNotModifyCallerObjects() {
        ItemExchangeRequest replacement = ItemExchangeRequest.builder()
                .fromUnit(" box ")
                .toUnit(" kg ")
                .rate(new BigDecimal("2.5"))
                .wholeQuantityOnly(false)
                .lock(false)
                .build();
        List<ItemExchangeRequest> planned = ItemBaseUnitChangePlanner.prepare(
                item, "KG", List.of(replacement));

        assertThat(planned).hasSize(1);
        assertThat(planned.getFirst()).isNotSameAs(replacement);
        assertThat(planned.getFirst().getRate()).isEqualByComparingTo("2.5");
        assertThat(planned.getFirst().getFromUnit()).isEqualTo("BOX");
        assertThat(planned.getFirst().getToUnit()).isEqualTo("KG");
        assertThat(replacement.getFromUnit()).isEqualTo(" box ");
        assertThat(replacement.getToUnit()).isEqualTo(" kg ");
    }

    @Test
    void oldIdentityBecomesNewBaseWithoutMutatingCaller() {
        ItemExchangeRequest previousIdentity = ItemExchangeRequest.builder()
                .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).lock(true).build();
        List<ItemExchangeRequest> planned = ItemBaseUnitChangePlanner.prepare(item, "BOX", List.of(previousIdentity));

        assertThat(planned.getFirst().getFromUnit()).isEqualTo("BOX");
        assertThat(planned.getFirst().getToUnit()).isEqualTo("BOX");
        assertThat(previousIdentity.getLock()).isTrue();
        assertThat(previousIdentity.getFromUnit()).isEqualTo("EA");
    }

    @Test
    void renamingUnusedBasePreservesMultiStepRatesAndPolicies() {
        List<ItemExchangeRequest> planned = ItemBaseUnitChangePlanner.prepare(item, "KG", List.of(
                rule("EA", "EA", "1"), rule("BOX", "EA", "10"), rule("PACK", "BOX", "2")));
        assertThat(planned).extracting(ItemExchangeRequest::getToUnit).containsExactly("KG", "KG", "BOX");
        assertThat(planned).extracting(ItemExchangeRequest::getRate)
                .containsExactly(BigDecimal.ONE, BigDecimal.TEN, new BigDecimal("2"));
    }

    @Test
    void existingNewUnitGetsExactBridgeForMultiStepConversion() {
        List<ItemExchangeRequest> planned = ItemBaseUnitChangePlanner.prepare(item, "BOX", List.of(
                rule("EA", "EA", "1"), rule("BOX", "PACK", "2"), rule("PACK", "EA", "5")));
        assertThat(planned).hasSize(4);
        assertThat(planned.getLast().getFromUnit()).isEqualTo("EA");
        assertThat(planned.getLast().getToUnit()).isEqualTo("BOX");
        assertThat(planned.getLast().getRate()).isEqualByComparingTo("0.1");
        assertThat(planned.getFirst().getLock()).isFalse();
    }

    @Test
    void alreadySubmittedNewIdentityRemovesObsoleteUnreferencedIdentity() {
        List<ItemExchangeRequest> planned = ItemBaseUnitChangePlanner.prepare(item, "BOX", List.of(
                rule("EA", "EA", "1"), rule("BOX", "BOX", "1")));
        assertThat(planned).hasSize(1);
        assertThat(planned.getFirst().getFromUnit()).isEqualTo("BOX");
    }

    @Test
    void cannotSilentlyRoundReciprocalOrChooseConflictingPath() {
        assertThatThrownBy(() -> ItemBaseUnitChangePlanner.prepare(item, "BOX", List.of(
                rule("EA", "EA", "1"), rule("BOX", "EA", "3"))))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo("6523"));
        assertThatThrownBy(() -> ItemBaseUnitChangePlanner.prepare(item, "BOX", List.of(
                rule("EA", "EA", "1"), rule("BOX", "EA", "10"),
                rule("BOX", "PACK", "2"), rule("PACK", "EA", "4"))))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo("6519"));
    }

    private static ItemExchangeRequest rule(String from, String to, String rate) {
        return ItemExchangeRequest.builder().fromUnit(from).toUnit(to).rate(new BigDecimal(rate))
                .wholeQuantityOnly(false).lock(from.equals(to)).build();
    }

    @Test
    void nullRuleIsRejectedBeforeAnyMutation() {
        assertThatThrownBy(() -> ItemBaseUnitChangePlanner.prepare(item, "KG", Arrays.asList((ItemExchangeRequest) null)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo(ValidationCode.item_exchange_request_required.getCode()));
        assertThat(item.getUnit()).isEqualTo("EA");
    }
}
