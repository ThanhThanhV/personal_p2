package com.xdp.inv.service;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** Kiểm tra mã lỗi không trùng, đủ bản dịch và placeholder HSD khi trả lỗi thực tế. */
class LotExpiryMessageContractTest {

    private static final List<ValidationCode> EXPIRY_CODES = List.of(
            ValidationCode.lot_master_expiry_policy_invalid,
            ValidationCode.lot_master_expiry_policy_stale,
            ValidationCode.lot_master_expiry_required,
            ValidationCode.lot_master_expiry_manufacture_required,
            ValidationCode.lot_master_expiry_dates_invalid,
            ValidationCode.lot_master_expiry_expired,
            ValidationCode.lot_master_expiry_dates_mismatch);

    @Test
    void expiryCodesHaveTheirOwnRangeAndCannotCollideWithOtherBusinessErrors() {
        for (int index = 0; index < EXPIRY_CODES.size(); index++) {
            ValidationCode code = EXPIRY_CODES.get(index);
            assertThat(code.getCode()).isEqualTo(Integer.toString(7600 + index));
            assertThat(code.getMsg()).startsWith("lot_master.validate.expiry.");
            assertThat(code.getTitle()).isEqualTo(code.getMsg());
            assertThat(Arrays.stream(ValidationCode.values())
                    .filter(candidate -> code.getCode().equals(candidate.getCode())).count())
                    .as("Mã lỗi %s phải có một ý nghĩa duy nhất", code.getCode()).isEqualTo(1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "_vi", "_lo" })
    void everyLocaleHasExactlyOneTranslationAndPreservesTheItemOrLotPlaceholder(String suffix) throws Exception {
        String resource = "/language/message" + suffix + ".properties";
        String content;
        try (InputStream input = getClass().getResourceAsStream(resource)) {
            assertThat(input).as(resource).isNotNull();
            content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        Properties messages = new Properties();
        messages.load(new StringReader(content));
        assertThat(messages.stringPropertyNames()).noneMatch(key -> key.startsWith("expiry."));
        for (ValidationCode code : EXPIRY_CODES) {
            String key = code.getMsg();
            assertThat(content.lines().filter(line -> line.startsWith(key + "=")).count())
                    .as("%s: %s", resource, key).isEqualTo(1);
            String pattern = messages.getProperty(key);
            assertThat(pattern).isNotBlank().contains("{0}");
            assertThat(new MessageFormat(pattern, Locale.ROOT).format(new Object[] { "VT-LOT-001" }))
                    .contains("VT-LOT-001").doesNotContain("{0}");
            if ("_lo".equals(suffix)) {
                assertThat(pattern.codePoints().anyMatch(point -> point >= 0x0E80 && point <= 0x0EFF))
                        .as("Bản LO phải có tiếng Lào: %s", key).isTrue();
            }
        }
    }

    @Test
    void messageSourceResolvesTheNewNamespaceForEnglishVietnameseAndLao() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("language/message");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setFallbackToSystemLocale(false);
        for (Locale locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("vi"), Locale.forLanguageTag("lo"))) {
            for (ValidationCode code : EXPIRY_CODES) {
                assertThat(source.getMessage(code.getMsg(), new Object[] { "VT-LOT-001" }, locale))
                        .contains("VT-LOT-001").doesNotContain(code.getMsg());
            }
        }
    }
}
