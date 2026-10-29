package com.xdp.inv.service;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoReservationMessageContractTest {
    private static final Map<String, Integer> ARGUMENTS = Map.ofEntries(
            Map.entry("so_reservation.site_inactive", 7),
            Map.entry("so_reservation.scope_invalid", 9),
            Map.entry("so_reservation.line_invalid", 8),
            Map.entry("so_reservation.duplicate", 9),
            Map.entry("so_reservation.stock_missing", 11),
            Map.entry("so_reservation.stock_insufficient", 13),
            Map.entry("so_reservation.balance_invalid", 12),
            Map.entry("so_reservation.unit_invalid", 7));

    @Test
    void everyReservationErrorHasMatchingParametersAndRealTranslations() throws Exception {
        Properties english = load("message.properties");
        for (String bundle : new String[]{"message.properties", "message_vi.properties", "message_lo.properties"}) {
            Properties messages = load(bundle);
            for (Map.Entry<String, Integer> entry : ARGUMENTS.entrySet()) {
                String template = messages.getProperty(entry.getKey());
                assertNotNull(template, bundle + ": " + entry.getKey());
                assertFalse(template.isBlank());
                if (entry.getKey().endsWith("stock_missing") || entry.getKey().endsWith("stock_insufficient")) {
                    assertFalse(template.toLowerCase(Locale.ROOT).contains("location"));
                    assertFalse(template.contains("vị trí"));
                    assertFalse(template.contains("ຕຳແໜ່ງ"));
                }
                Set<Integer> indices = Pattern.compile("\\{(\\d+)}").matcher(template).results()
                        .map(match -> Integer.parseInt(match.group(1))).collect(Collectors.toSet());
                assertEquals(IntStream.range(0, entry.getValue()).boxed().collect(Collectors.toSet()), indices,
                        bundle + ": " + entry.getKey());
                Object[] arguments = new Object[entry.getValue()];
                Arrays.fill(arguments, "sample");
                String rendered = new MessageFormat(template, Locale.ROOT).format(arguments);
                assertFalse(Pattern.compile("\\{\\d+}").matcher(rendered).find(), rendered);
                if (!bundle.equals("message.properties")) {
                    assertNotEquals(english.getProperty(entry.getKey()), template);
                }
                if (bundle.equals("message_lo.properties")) {
                    assertTrue(Pattern.compile("[\\u0E80-\\u0EFF]").matcher(template).find(), entry.getKey());
                }
            }
        }
    }

    private Properties load(String bundle) throws Exception {
        Properties messages = new Properties();
        try (InputStream stream = getClass().getResourceAsStream("/language/" + bundle)) {
            assertNotNull(stream);
            messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return messages;
    }
}
