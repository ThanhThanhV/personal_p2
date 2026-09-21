package com.xdp.inv.service.support;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ItemExchangeGraphValidatorTest {

    @Test
    void acceptsBaseOnlyDirectAndMultiStepPaths() {
        assertThatCode(() -> ItemExchangeGraphValidator.validate(item(
                rule("KG", "KG", "1")), false)).doesNotThrowAnyException();
        assertThatCode(() -> ItemExchangeGraphValidator.validate(item(
                rule("KG", "KG", "1"),
                rule("CAI", "KG", "10")), false)).doesNotThrowAnyException();
        assertThatCode(() -> ItemExchangeGraphValidator.validate(item(
                rule("KG", "KG", "1"),
                rule("CAI", "KH", "2"),
                rule("KH", "KG", "5")), false)).doesNotThrowAnyException();
    }

    @Test
    void rejectsDisconnectedComponentWithStableBusinessCode() {
        assertThatThrownBy(() -> ItemExchangeGraphValidator.validate(item(
                rule("KG", "KG", "1"),
                rule("CAI", "KH", "2")), false))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo("6528"));
    }

    @Test
    void oneWayRequiresPathTowardBaseButBidirectionalMayInferReverse() {
        ItemDTO item = item(
                rule("KG", "KG", "1"),
                rule("KG", "KH", "5"),
                rule("KH", "CAI", "2"));

        assertThatThrownBy(() -> ItemExchangeGraphValidator.validate(item, false))
                .isInstanceOf(BusinessException.class);
        assertThatCode(() -> ItemExchangeGraphValidator.validate(item, true))
                .doesNotThrowAnyException();
    }

    @Test
    void ignoresInactiveDisconnectedRulesAndRequiresBaseIdentity() {
        ItemExchangeDTO inactive = rule("CAI", "KH", "2");
        inactive.setStatus(0);
        assertThatCode(() -> ItemExchangeGraphValidator.validate(item(
                rule("KG", "KG", "1"), inactive), false)).doesNotThrowAnyException();

        assertThatThrownBy(() -> ItemExchangeGraphValidator.validate(item(
                rule("CAI", "KG", "10")), false))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo("6518"));
    }

    private static ItemDTO item(ItemExchangeDTO... rules) {
        return ItemDTO.builder()
                .id(10L).code("ITEM-10").unit("KG")
                .serialRequired(false).exchanges(List.of(rules)).build();
    }

    private static ItemExchangeDTO rule(String from, String to, String rate) {
        return ItemExchangeDTO.builder()
                .id((long) (from + to).hashCode())
                .fromUnit(from).toUnit(to).rate(new BigDecimal(rate))
                .quantityStep(BigDecimal.ONE).status(1).build();
    }
}
