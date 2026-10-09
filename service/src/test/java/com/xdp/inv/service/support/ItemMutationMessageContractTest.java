package com.xdp.inv.service.support;

import com.xdp.inv.repository.ItemUnitUsageRepository.Source;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class ItemMutationMessageContractTest {

    @Test
    void mutationKeysAreGroupedLowercaseAndTranslatedWithMatchingArguments() throws Exception {
        Properties english = messages("message.properties");
        List<ValidationCode> codes = List.of(
                ValidationCode.item_unit_inventory_usage,
                ValidationCode.item_pricing_inventory_usage,
                ValidationCode.item_unit_storage_usage,
                ValidationCode.item_unit_po_usage,
                ValidationCode.item_unit_usage_check_failed,
                ValidationCode.item_unit_usage_batch_limit,
                ValidationCode.item_mutation_blocked);
        for (String file : List.of("message.properties", "message_vi.properties", "message_lo.properties")) {
            Properties localized = messages(file);
            for (ValidationCode code : codes) {
                String key = code.getMsg();
                assertThat(key).startsWith("item.validate.").isEqualTo(key.toLowerCase(Locale.ROOT));
                assertThat(localized.getProperty(key)).isNotBlank();
                assertThat(placeholders(localized.getProperty(key)))
                        .containsExactlyInAnyOrderElementsOf(placeholders(english.getProperty(key)));
                String rendered = new MessageFormat(localized.getProperty(key), Locale.ROOT)
                        .format(new Object[]{"ITEM-01", "GR-001", 5});
                assertThat(rendered).doesNotContain("{0}", "{1}", "{2}");
                if (!file.equals("message.properties") && code != ValidationCode.item_mutation_blocked) {
                    assertThat(localized.getProperty(key)).isNotEqualTo(english.getProperty(key));
                }
            }
            for (String source : PoItemUsageClient.SOURCES) {
                assertLabel(localized, english, file,
                        "item.validate.usage.source." + source.toLowerCase(Locale.ROOT));
            }
            for (Source source : Source.values()) {
                assertLabel(localized, english, file, source.getMessageKey());
            }
            assertThat(localized.stringPropertyNames()).noneMatch(key ->
                    key.startsWith("item.unit.") || key.startsWith("item.pricing.")
                            || key.startsWith("item.usage.") || key.equals("item.mutation.blocked"));
        }
    }

    private static void assertLabel(Properties localized, Properties english, String file, String key) {
        assertThat(key).startsWith("item.validate.usage.source.").isEqualTo(key.toLowerCase(Locale.ROOT));
        assertThat(localized.getProperty(key)).isNotBlank();
        if (!file.equals("message.properties")) {
            assertThat(localized.getProperty(key)).isNotEqualTo(english.getProperty(key));
        }
    }

    private static List<String> placeholders(String template) {
        return java.util.regex.Pattern.compile("\\{\\d+}").matcher(template).results()
                .map(java.util.regex.MatchResult::group).distinct().toList();
    }

    private static Properties messages(String file) throws Exception {
        Properties result = new Properties();
        try (InputStream input = ItemMutationMessageContractTest.class.getResourceAsStream("/language/" + file)) {
            assertThat(input).isNotNull();
            result.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        }
        return result;
    }
}
