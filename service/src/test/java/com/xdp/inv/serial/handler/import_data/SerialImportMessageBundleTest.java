package com.xdp.inv.serial.handler.import_data;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class SerialImportMessageBundleTest {

    private static final List<String> ROW_ERROR_KEYS = List.of(
            "serial.validate.import.master.not_found",
            "serial.validate.import.item_code.required",
            "serial.validate.import.item_code.invalid",
            "serial.validate.import.serial_code.required",
            "serial.validate.import.serial_code.duplicate",
            "serial.validate.import.item.not_found",
            "serial.validate.import.item.not_required",
            "serial.validate.import.item_draft.not_found",
            "serial.validate.import.serial_code.invalid",
            "serial.validate.import.item.system",
            "serial.validate.namespace.ambiguous");

    @Test
    void rowImportMessagesExistInAllSupportedBundles() throws Exception {
        for (String resource : List.of(
                "language/message.properties",
                "language/message_vi.properties",
                "language/message_lo.properties")) {
            Properties properties = new Properties();
            try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(input).as(resource).isNotNull();
                properties.load(input);
            }
            ROW_ERROR_KEYS.forEach(key -> {
                assertThat(properties).as(resource).containsKey(key);
                assertThat(properties.getProperty(key))
                        .as(resource + ":" + key).isNotBlank().isNotEqualTo(key);
            });
        }
    }
}
