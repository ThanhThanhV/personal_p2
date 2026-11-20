package com.xdp.inv.service;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Locale;
import java.util.ResourceBundle;

import static org.assertj.core.api.Assertions.assertThat;

class LotQuantityMessageContractTest {
    @Test
    void quantityErrorHasItsOwnUniqueCodeAndMessagesInEveryLocale() {
        ValidationCode quantity = ValidationCode.lot_transaction_validate_quantity_invalid;
        assertThat(quantity.getCode()).isEqualTo("4207");
        assertThat(Arrays.stream(ValidationCode.values())
                .filter(code -> quantity.getCode().equals(code.getCode())).count()).isEqualTo(1L);
        for (String language : new String[]{"en", "vi", "lo"}) {
            ResourceBundle messages = ResourceBundle.getBundle("language.message", Locale.forLanguageTag(language));
            assertThat(messages.getString(quantity.getMsg())).isNotBlank().isNotEqualTo(quantity.getMsg());
        }
        assertThat(ResourceBundle.getBundle("language.message", Locale.forLanguageTag("vi"))
                .getString(quantity.getMsg())).contains("Xuất kho", "điều chuyển", "điều chỉnh giá", "bằng 0");
    }
}
