package com.xdp.inv.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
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

    @Test
    void shouldTrimUppercaseAndAcceptSupportedPricingMethod() {
        assertThat(CodeValidator.validateAndNormalizePricingMethod("  fifo  ")).isEqualTo("FIFO");
        assertThat(CodeValidator.validateAndNormalizePricingMethod("no_cost")).isEqualTo("NO_COST");
        assertThat(CodeValidator.validateAndNormalizePricingMethod("month_average"))
                .isEqualTo("MONTH_AVERAGE");
        assertThat(CodeValidator.validateAndNormalizePricingMethod(" moving_average "))
                .isEqualTo("MOVING_AVERAGE");
        assertThat(CodeValidator.validateAndNormalizePricingMethod(" standard_cost "))
                .isEqualTo("STANDARD_COST");
        assertThat(com.xdp.scm_inv.sdk.utils.ApplicationConstants.PricingMethod
                .isAverage("MOVING_AVERAGE")).isTrue();
        assertThat(com.xdp.scm_inv.sdk.utils.ApplicationConstants.PricingMethod
                .isStandardCost("SC")).isTrue();
        assertThat(com.xdp.scm_inv.sdk.utils.ApplicationConstants.PricingMethod
                .isStandardCost("standard_cost")).isTrue();
    }

    @Test
    void shouldRejectInvalidPricingMethodFormat() {
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("A B"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("\u1EA4"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("FIFO!"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("FIFO-FEFO"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void shouldRejectUnknownPricingMethodAndReturnRowMessage() {
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("UNKNOWN_METHOD"))
                .isInstanceOf(BusinessException.class);

        assertThat(CodeValidator.checkValidatePricingMethod(" average ")).isNull();
        assertThat(CodeValidator.checkValidatePricingMethod("A B")).isNotBlank();
        assertThat(CodeValidator.checkValidatePricingMethod("UNKNOWN_METHOD")).isNotBlank();
        assertThat(CodeValidator.checkValidatePricingMethod("   ")).isNotBlank();
    }

    @Test
    void shouldBlockPricingMethodChangeForDirectAndRowValidation() {
        assertThatThrownBy(() ->
                CodeValidator.validatePricingMethodNotChanged("FIFO", "AVERAGE"))
                .isInstanceOf(BusinessException.class);
        assertThat(CodeValidator.checkPricingMethodNotChanged("FIFO", "AVERAGE"))
                .isNotBlank();
    }

    @Test
    void shouldAllowSameNormalizedMethodAndLegacyInitialization() {
        assertThatCode(() ->
                CodeValidator.validatePricingMethodNotChanged("FIFO", " fifo "))
                .doesNotThrowAnyException();
        assertThat(CodeValidator.checkPricingMethodNotChanged("FIFO", " fifo "))
                .isNull();
        assertThat(CodeValidator.checkPricingMethodNotChanged(null, "AVERAGE"))
                .isNull();
    }

    @Test
    void shouldAllowAverageAndMovingAverageToChangeBothWays() {
        assertThatCode(() ->
                CodeValidator.validatePricingMethodNotChanged("AVERAGE", " moving_average "))
                .doesNotThrowAnyException();
        assertThatCode(() ->
                CodeValidator.validatePricingMethodNotChanged("MOVING_AVERAGE", " average "))
                .doesNotThrowAnyException();

        assertThat(CodeValidator.checkPricingMethodNotChanged("AVERAGE", "MOVING_AVERAGE"))
                .isNull();
        assertThat(CodeValidator.checkPricingMethodNotChanged("MOVING_AVERAGE", "AVERAGE"))
                .isNull();
    }

    @Test
    void shouldAllowScAndStandardCostToChangeBothWays() {
        assertThatCode(() ->
                CodeValidator.validatePricingMethodNotChanged("SC", " standard_cost "))
                .doesNotThrowAnyException();
        assertThatCode(() ->
                CodeValidator.validatePricingMethodNotChanged("STANDARD_COST", " sc "))
                .doesNotThrowAnyException();

        assertThat(CodeValidator.checkPricingMethodNotChanged("SC", "STANDARD_COST"))
                .isNull();
        assertThat(CodeValidator.checkPricingMethodNotChanged("STANDARD_COST", "SC"))
                .isNull();
    }
}
