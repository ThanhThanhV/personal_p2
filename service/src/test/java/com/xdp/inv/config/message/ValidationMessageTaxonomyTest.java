package com.xdp.inv.config.message;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class ValidationMessageTaxonomyTest {

    private static final List<String> BUNDLES = List.of(
            "language/message.properties",
            "language/message_vi.properties",
            "language/message_lo.properties"
    );

    private static final List<ValidationCode> ITEM_EXCHANGE_CODES = List.of(
            ValidationCode.item_exchange_request_required,
            ValidationCode.item_exchange_rate_positive,
            ValidationCode.item_exchange_identity_rate_invalid,
            ValidationCode.item_exchange_whole_quantity_conflict,
            ValidationCode.item_exchange_locked_immutable,
            ValidationCode.item_exchange_locked_disable,
            ValidationCode.item_exchange_duplicate,
            ValidationCode.item_exchange_persisted_duplicate,
            ValidationCode.item_exchange_multiple_base,
            ValidationCode.item_exchange_base_rate_invalid,
            ValidationCode.item_exchange_item_config_missing,
            ValidationCode.item_exchange_base_unit_missing,
            ValidationCode.item_exchange_path_ambiguous,
            ValidationCode.item_exchange_item_immutable
    );

    private static final List<ValidationCode> MANUAL_LOT_CODES = List.of(
            ValidationCode.lot_master_validate_required_minimum_merge,
            ValidationCode.lot_policy_manual_catalog_required,
            ValidationCode.lot_policy_catalog_not_eligible,
            ValidationCode.lot_catalog_invalid_period,
            ValidationCode.lot_catalog_duplicate_code,
            ValidationCode.lot_catalog_invalid_state_transition,
            ValidationCode.lot_catalog_used_identity_immutable,
            ValidationCode.lot_catalog_invalid_status_filter,
            ValidationCode.lot_catalog_expiry_amendment_requires_used_lot,
            ValidationCode.lot_catalog_invalid_expiry_amendment,
            ValidationCode.lot_master_protected_date_immutable,
            ValidationCode.lot_master_expired_not_allowed
    );

    @Test
    void usesValidateNamespaceForItemExchangeAndManualLotMessages() {
        assertNamespace(ITEM_EXCHANGE_CODES, "item_exchange.validate.");
        assertNamespace(MANUAL_LOT_CODES, "lot_");
        assertThat(MANUAL_LOT_CODES)
                .allMatch(code -> code.getTitle().contains(".validate."))
                .allMatch(code -> code.getMsg().contains(".validate."));
    }

    @Test
    void providesManagedMessagesInEverySupportedBundle() throws Exception {
        List<ValidationCode> managedCodes = java.util.stream.Stream
                .concat(ITEM_EXCHANGE_CODES.stream(), MANUAL_LOT_CODES.stream())
                .toList();

        for (String resource : BUNDLES) {
            Properties properties = load(resource);
            managedCodes.forEach(code -> {
                assertMessage(properties, resource, code.getTitle());
                assertMessage(properties, resource, code.getMsg());
            });
            assertThat(properties.stringPropertyNames())
                    .as(resource)
                    .noneMatch(key -> key.startsWith("lot.master.")
                            || key.startsWith("lot.catalog.")
                            || key.startsWith("lot.policy."));
        }
    }

    private void assertNamespace(List<ValidationCode> codes, String prefix) {
        assertThat(codes)
                .allMatch(code -> code.getTitle().startsWith(prefix))
                .allMatch(code -> code.getMsg().startsWith(prefix));
    }

    private void assertMessage(Properties properties, String resource, String key) {
        assertThat(properties).as(resource).containsKey(key);
        assertThat(properties.getProperty(key))
                .as(resource + ":" + key)
                .isNotBlank()
                .isNotEqualTo(key);
    }

    private Properties load(String resource) throws Exception {
        Properties properties = new Properties();
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(input).as(resource).isNotNull();
            properties.load(input);
        }
        return properties;
    }
}
