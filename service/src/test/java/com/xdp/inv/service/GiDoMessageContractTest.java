package com.xdp.inv.service;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class GiDoMessageContractTest {
    @Test
    void salesIssueMessagesRemainInsideTheInventoryTransactionClusterInEveryLocale() throws Exception {
        for (String file : List.of("message.properties", "message_vi.properties", "message_lo.properties")) {
            String source;
            try (InputStream stream = getClass().getResourceAsStream("/language/" + file)) {
                assertThat(stream).isNotNull();
                source = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
            int transactionGroup = source.indexOf("# Inv Transaction ");
            int sourceGroup = source.indexOf("# GI-DO - Nguon va pham vi", transactionGroup);
            int nextGroup = source.indexOf("# Warehouse Location ", sourceGroup);
            assertThat(sourceGroup).isGreaterThan(transactionGroup);
            assertThat(nextGroup).isGreaterThan(sourceGroup);
            for (String key : salesKeys(load(file))) {
                assertThat(source.indexOf(key + "=")).as(file + ": " + key)
                        .isBetween(sourceGroup, nextGroup);
            }
        }
    }

    @Test
    void salesIssueMessagesHaveRealLaoTranslationsAndMatchingParameters() throws Exception {
        Properties english = load("message.properties");
        Set<String> keys = salesKeys(english);
        for (String bundle : List.of("message_vi.properties", "message_lo.properties")) {
            Properties localized = load(bundle);
            assertThat(salesKeys(localized)).containsExactlyInAnyOrderElementsOf(keys);
            for (String key : keys) {
                String template = localized.getProperty(key);
                assertThat(template).as(bundle + ": " + key).isNotBlank().isNotEqualTo(english.getProperty(key));
                assertThat(parameters(template)).as(bundle + ": " + key)
                        .containsExactlyInAnyOrderElementsOf(parameters(english.getProperty(key)));
                String rendered = new MessageFormat(template, Locale.ROOT).format(new Object[]{
                        "HH-001", "Thép tấm", "DO-001", "SITE-A", "WH-A", "SO-001",
                        "10", "20", "GI", "30", "PCS", "SO-OTHER"});
                assertThat(rendered).doesNotContainPattern("\\{\\d+}");
                if (bundle.equals("message_lo.properties")) {
                    assertThat(template).containsPattern("[\\u0E80-\\u0EFF]");
                }
            }
        }
    }

    private static Set<String> salesKeys(Properties messages) {
        return messages.stringPropertyNames().stream().filter(key -> key.startsWith("gi_so."))
                .collect(Collectors.toSet());
    }

    private static Set<String> parameters(String message) {
        return Pattern.compile("\\{\\d+}").matcher(message).results().map(MatchResult::group)
                .collect(Collectors.toSet());
    }

    private static Properties load(String file) throws Exception {
        Properties messages = new Properties();
        try (InputStream stream = GiDoMessageContractTest.class.getResourceAsStream("/language/" + file)) {
            assertThat(stream).isNotNull();
            messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return messages;
    }
}
