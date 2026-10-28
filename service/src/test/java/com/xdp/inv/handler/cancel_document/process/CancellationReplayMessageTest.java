package com.xdp.inv.handler.cancel_document.process;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class CancellationReplayMessageTest {
    private static final Map<ValidationCode, String> CHECKED_SOURCES = Map.of(
            ValidationCode.inv_header_cancel_negative_warehouse, "item_warehouse_history → item_warehouse",
            ValidationCode.inv_header_cancel_reserved_warehouse, "item_warehouse: on_hand, allocated, available",
            ValidationCode.inv_header_cancel_negative_lot, "lot_history → lot_master",
            ValidationCode.inv_header_cancel_negative_lot_value, "lot_history → lot_master",
            ValidationCode.inv_header_cancel_receipt_quantity_mismatch, "lot_master.quantity",
            ValidationCode.inv_header_cancel_missing_standard_cost, "item.standard_cost → item_site",
            ValidationCode.inv_header_cancel_invalid_site_value, "item_site_history → item_site / WAC");

    @ParameterizedTest
    @ValueSource(strings = {"message.properties", "message_vi.properties", "message_lo.properties"})
    void replayErrorsIncludeTheItemAndResolveAllPlaceholders(String bundle) throws Exception {
        Properties messages = new Properties();
        try (InputStream stream = getClass().getResourceAsStream("/language/" + bundle)) {
            assertThat(stream).isNotNull();
            messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        int checked = 0;
        for (ValidationCode code : ValidationCode.values()) {
            if (!code.name().startsWith("inv_header_cancel_")) {
                continue;
            }
            BusinessException failure = new BusinessException(code, "TPS-TEST - Vật tư kiểm thử",
                    "KHO-TEST", "GI-USED", "28/10/2026", "0", "0.000001", "-0.000001", "100", "-50", "KG");
            String pattern = messages.getProperty(failure.getMessage());
            assertThat(pattern).as(bundle + ": " + code.name()).isNotBlank();
            String rendered = new MessageFormat(pattern, Locale.ROOT).format(failure.getArgs());
            assertThat(rendered).startsWith("[" + CHECKED_SOURCES.get(code) + "] ")
                    .contains("TPS-TEST - Vật tư kiểm thử")
                    .doesNotContainPattern("\\{\\d+}")
                    .doesNotContain("headerId=", "historyId=", "itemSiteId=", "itemWarehouseId=");
            checked++;
        }
        assertThat(checked).isEqualTo(7);
    }
}
