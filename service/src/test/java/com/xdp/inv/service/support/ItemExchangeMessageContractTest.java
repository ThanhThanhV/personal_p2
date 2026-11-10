package com.xdp.inv.service.support;

import java.util.ArrayList;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ItemExchangeMessageContractTest {
    @Test void conversionErrorsHaveSpecificCodesAndResolvableMessagesInAllSupportedLocales() throws Exception {
        var graph = ItemExchangeBidirectionalGraph.compile(item("3"));
        var wholeQuantity = assertThrows(BusinessException.class, () -> graph.convert("BOX", "EA", new BigDecimal("0.5")));
        var repeating = assertThrows(BusinessException.class, () -> graph.convert("EA", "BOX", BigDecimal.ONE));
        var precision = assertThrows(BusinessException.class, () -> ItemExchangeBidirectionalGraph.compile(item("0.0000000000001")));
        assertThat(wholeQuantity.getCode()).isEqualTo("6522");
        assertThat(wholeQuantity.getArgs()).containsExactly("0.5");
        assertThat(repeating.getCode()).isEqualTo("6523");
        assertThat(repeating.getArgs()).containsExactly("1", "EA", "BOX");
        assertThat(precision.getCode()).isEqualTo("6524");
        assertThat(precision.getArgs()).containsExactly("0.0000000000001");
        for (String language : List.of("message.properties", "message_vi.properties", "message_lo.properties")) {
            var messages = messages(language);
            assertResolved(messages, "item_exchange.validate.whole_quantity.required", wholeQuantity);
            assertResolved(messages, "item_exchange.validate.result.non_terminating", repeating);
            assertResolved(messages, "item_exchange.validate.precision.exceeded", precision);
            assertThat(new MessageFormat(messages.getProperty("item_exchange.validate.precision.exceeded"), Locale.ROOT)
                    .format(precision.getArgs())).contains("0.0000000000001");
            assertResolved(messages, "item_exchange.validate.paging.invalid", new BusinessException(ValidationCode.item_exchange_paging_invalid));
            assertResolved(messages, "item_exchange.validate.sort.invalid", new BusinessException(ValidationCode.item_exchange_sort_invalid));
        }
        var directed = assertThrows(BusinessException.class, () -> ItemExchangeConversionEngine.convert(
                10L, "BOX", "EA", new BigDecimal("0.5"), item("3")));
        assertThat(directed.getCode()).isEqualTo("6522");
        assertThat(directed.getArgs()).containsExactly("0.5");
    }

    @Test void everyExchangeMessageIsCompleteInEnglishVietnameseAndLao() throws Exception {
        // Convention của service: bundle mặc định là English; vi và lo là hai locale riêng.
        var english = messages("message.properties");
        var vietnamese = messages("message_vi.properties");
        var lao = messages("message_lo.properties");
        var englishKeys = exchangeKeys(english);
        assertThat(exchangeKeys(vietnamese)).containsExactlyInAnyOrderElementsOf(englishKeys);
        assertThat(exchangeKeys(lao)).containsExactlyInAnyOrderElementsOf(englishKeys);
        for (String key : englishKeys) {
            String englishText = english.getProperty(key);
            String vietnameseText = vietnamese.getProperty(key);
            String laoText = lao.getProperty(key);
            assertThat(englishText).isNotBlank();
            assertThat(vietnameseText).isNotBlank();
            assertThat(laoText).isNotBlank().isNotEqualTo(englishText);
            assertThat(placeholders(vietnameseText)).as("Vietnamese placeholders of " + key)
                    .containsExactlyInAnyOrderElementsOf(placeholders(englishText));
            assertThat(placeholders(laoText)).as("Lao placeholders of " + key)
                    .containsExactlyInAnyOrderElementsOf(placeholders(englishText));
        }
    }

    @Test void allMessageBundlesHaveUniqueKeysAndTheSameContract() throws Exception {
        var files = List.of("message.properties", "message_vi.properties", "message_lo.properties");
        var keysByFile = new java.util.LinkedHashMap<String, List<String>>();
        for (String file : files) {
            var keys = rawKeys(file);
            var duplicates = keys.stream()
                    .collect(Collectors.groupingBy(key -> key,
                            java.util.LinkedHashMap::new, Collectors.counting()))
                    .entrySet().stream()
                    .filter(entry -> entry.getValue() > 1)
                    .map(java.util.Map.Entry::getKey)
                    .toList();
            assertThat(duplicates).as("Duplicate message keys in " + file).isEmpty();
            keysByFile.put(file, keys);
        }

        var englishKeys = keysByFile.get("message.properties");
        assertThat(keysByFile.get("message_vi.properties"))
                .containsExactlyInAnyOrderElementsOf(englishKeys);
        assertThat(keysByFile.get("message_lo.properties"))
                .containsExactlyInAnyOrderElementsOf(englishKeys);

        var english = messages("message.properties");
        for (String file : List.of("message_vi.properties", "message_lo.properties")) {
            var localized = messages(file);
            for (String key : englishKeys) {
                assertThat(placeholders(localized.getProperty(key)))
                        .as(file + " placeholders of " + key)
                        .containsExactlyInAnyOrderElementsOf(placeholders(english.getProperty(key)));
            }
        }
    }
    private static List<String> exchangeKeys(Properties messages) {
        return messages.stringPropertyNames().stream()
                .filter(key -> key.startsWith("item_exchange."))
                .toList();
    }

    private static List<String> placeholders(String template) {
        return java.util.regex.Pattern.compile("\\{\\d+}")
                .matcher(template)
                .results()
                .map(java.util.regex.MatchResult::group)
                .distinct()
                .toList();
    }

    private static void assertResolved(Properties messages, String key, BusinessException exception) {
        var template = messages.getProperty(key);
        assertThat(template).isNotBlank();
        var formatted = new MessageFormat(template, Locale.ROOT).format(exception.getArgs());
        assertThat(formatted).doesNotContain("{0}", "{1}", "{2}");
    }
    private static List<String> rawKeys(String file) throws Exception {
        var keys = new ArrayList<String>();
        var pattern = java.util.regex.Pattern.compile("^\\s*([^#!:=\\s]+)\\s*[:=]");
        try (var stream = ItemExchangeMessageContractTest.class.getResourceAsStream("/language/" + file)) {
            assertThat(stream).isNotNull();
            try (var reader = new java.io.BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    var matcher = pattern.matcher(line);
                    if (matcher.find()) {
                        keys.add(matcher.group(1));
                    }
                }
            }
        }
        return keys;
    }
    private static Properties messages(String file) throws Exception {
        var properties = new Properties();
        try (var stream = ItemExchangeMessageContractTest.class.getResourceAsStream("/language/" + file)) {
            assertThat(stream).isNotNull();
            properties.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return properties;
    }
    private static ItemDTO item(String rate) {
        return ItemDTO.builder().id(10L).unit("EA").serialRequired(false).exchanges(List.of(
                ItemExchangeDTO.builder().fromUnit("BOX").toUnit("EA").rate(new BigDecimal(rate))
                        .wholeQuantityOnly(true).status(1).build())).build();
    }
}
