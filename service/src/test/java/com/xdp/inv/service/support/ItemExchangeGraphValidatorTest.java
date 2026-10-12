package com.xdp.inv.service.support;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import java.math.BigDecimal;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;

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

    @Test
    void errorUsesItemCodeOrUnformattedIdInAllLocales() {
        for (String code : Arrays.asList("TPS-000389", null)) {
            ItemDTO item = item(rule("KG", "KG", "1"), rule("ML", "ML", "1"));
            item.setId(692382142928896L);
            item.setCode(code);
            BusinessException error = org.junit.jupiter.api.Assertions.assertThrows(BusinessException.class,
                    () -> ItemExchangeGraphValidator.validate(item, false));
            String reference = code != null ? code : "692382142928896";
            assertThat(error.getArgs()).containsExactly(reference, "ML", "KG");
            for (Locale locale : List.of(Locale.ENGLISH,
                    Locale.forLanguageTag("vi"), Locale.forLanguageTag("lo"))) {
                var messages = ResourceBundle.getBundle("language/message", locale);
                assertThat(new MessageFormat(messages.getString("item_exchange.validate.base_path.missing"), locale)
                        .format(error.getArgs())).contains(reference).doesNotContain("{0}", "{1}", "{2}");
                assertThat(messages.getString("item_exchange.validate.base_path.title")).doesNotContain("{");
            }
        }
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
                .wholeQuantityOnly(true).status(1).build();
    }
}
