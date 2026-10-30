package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.utils.MessageContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

class InventoryResyncErrorsTest {
    @ParameterizedTest
    @CsvSource({"message.properties,gr_po.resync", "message_vi.properties,gr_po.resync",
            "message_lo.properties,gr_po.resync", "message.properties,inventory_migrate.rollback",
            "message_vi.properties,inventory_migrate.rollback", "message_lo.properties,inventory_migrate.rollback",
            "message.properties,inventory_migrate.replace_item", "message_vi.properties,inventory_migrate.replace_item",
            "message_lo.properties,inventory_migrate.replace_item"})
    void firstErrorIsReadableWithoutOpeningTheReportAndKeepsAllDetailedIssues(String bundle, String prefix)
            throws Exception {
        Properties messages = new Properties();
        try (InputStream input = getClass().getResourceAsStream("/language/" + bundle)) {
            assertThat(input).isNotNull();
            messages.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("header_code", "GI-TEST");
        detail.put("item_code", "TPS-TEST");
        detail.put("item_name", "Vật tư kiểm thử");
        detail.put("lot_code", "LOT-TEST");
        detail.put("site_code", "NM-TEST");
        detail.put("warehouse_code", "KHO-TEST");
        detail.put("location_code", "VITRI-TEST");
        detail.put("trans_date", Date.from(Instant.parse("2026-10-28T18:30:00Z")));
        detail.put("balance_before", "0");
        detail.put("quantity", "0.000001");
        detail.put("balance_after", "-0.000001");
        detail.put("unit", "EA");
        Map<String, Object> report = Map.of("totalErrors", 2, "readyToMerge", false,
                "issues", List.of(Map.of("table", "migrate_item_warehouse_history", "totalRows", 2,
                        "details", List.of(detail, Map.of("header_code", "GI-NEXT")))));
        try (MockedStatic<MessageContext> context = mockStatic(MessageContext.class)) {
            context.when(() -> MessageContext.getMessage(anyString(), any(Object[].class))).thenAnswer(call -> {
                String key = call.getArgument(0);
                assertThat(messages.getProperty(key)).as(bundle + ": " + key).isNotBlank();
                return new MessageFormat(messages.getProperty(key), Locale.ROOT).format(call.getArgument(1));
            });
            InventoryWorkspaceValidationException failure = InventoryResyncErrors.from(report, prefix);
            assertThat(failure.getMessage()).contains("migrate_item_warehouse_history → item_warehouse_history",
                    "GI-TEST", "TPS-TEST - Vật tư kiểm thử", "NM-TEST", "KHO-TEST", "VITRI-TEST",
                    "29/10/2026 01:30:00 GMT+7", "-0.000001")
                    .doesNotContainPattern("\\{\\d+}");
            if (prefix.equals("inventory_migrate.rollback")) {
                assertThat(failure.getMessage()).contains("LOT-TEST");
            }
            assertThat(failure.getReport()).containsEntry("totalErrors", 2)
                    .containsEntry("issues", report.get("issues"));
        }
    }
}
