package com.xdp.inv.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodeValidatorUnitTest {

    @Test
    void shouldTrimAndUppercaseValidUnit() {
        assertThat(CodeValidator.validateAndNormalizeUnit("  kg  ")).isEqualTo("KG");
        assertThat(CodeValidator.validateAndNormalizeUnit("m2")).isEqualTo("M2");
    }

    @Test
    void shouldRejectWhitespaceInsideUnit() {
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizeUnit("A B"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void shouldRejectAccentsAndSpecialCharacters() {
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizeUnit("H\u1ED8P"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizeUnit("KG-M"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void shouldReturnMessageForRowValidation() {
        assertThat(CodeValidator.checkValidateUnit(" ea ")).isNull();
        assertThat(CodeValidator.checkValidateUnit("A B")).isNotBlank();
        assertThat(CodeValidator.checkValidateUnit("   ")).isNotBlank();
    }
}
