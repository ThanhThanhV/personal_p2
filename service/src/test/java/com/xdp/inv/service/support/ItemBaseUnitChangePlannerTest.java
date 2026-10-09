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
    void retainedOldIdentityLosesBaseLockWithoutMutatingCaller() {
        ItemExchangeRequest previousIdentity = ItemExchangeRequest.builder()
                .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).lock(true).build();
        List<ItemExchangeRequest> planned = ItemBaseUnitChangePlanner.prepare(item, "BOX", List.of(previousIdentity));

        assertThat(planned.getFirst().getLock()).isFalse();
        assertThat(previousIdentity.getLock()).isTrue();
    }

    @Test
    void nullRuleIsRejectedBeforeAnyMutation() {
        assertThatThrownBy(() -> ItemBaseUnitChangePlanner.prepare(item, "KG", Arrays.asList((ItemExchangeRequest) null)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo(ValidationCode.item_exchange_request_required.getCode()));
        assertThat(item.getUnit()).isEqualTo("EA");
    }
}
