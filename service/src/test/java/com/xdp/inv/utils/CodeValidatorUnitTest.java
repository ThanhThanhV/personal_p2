package com.xdp.inv.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.service.CategoryService;
import com.xdp.inv.integration.MdInventoryCatalog;

import static org.mockito.Mockito.mock;

import java.util.Set;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodeValidatorUnitTest {

    @Test
    void catalogCreatesAreStrictAndLegacyUpdatesMustKeepTheStoredCode() {
        for (String code : new String[]{"A.B", "A-B", "001.A_B-1"}) {
            assertThat(CodeValidator.isValidCatalogCode(code, null)).isFalse();
            assertThatCode(() -> CodeValidator.validateCatalogCode(code, code)).doesNotThrowAnyException();
            assertThatThrownBy(() -> CodeValidator.validateCatalogCode(code, "OTHER"))
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(CodeValidator.isValidCatalogCode("A_001", null)).isTrue();
        assertThat(CodeValidator.isValidCatalogCode("A\nB", "A\nB")).isFalse();
    }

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
        assertThat(CodeValidator.validateAndNormalizePricingMethod(" average_period "))
                .isEqualTo("AVERAGE_PERIOD");
        assertThat(CodeValidator.validateAndNormalizePricingMethod(" moving_average "))
                .isEqualTo("MOVING_AVERAGE");
        assertThat(CodeValidator.validateAndNormalizePricingMethod(" standard_cost "))
                .isEqualTo("STANDARD_COST");
        assertThat(CodeValidator.validateAndNormalizePricingMethod(" manual_specific_cost "))
                .isEqualTo("MANUAL_SPECIFIC_COST");
        assertThat(com.xdp.scm_inv.sdk.utils.ApplicationConstants.PricingMethod
                .isAverage("MOVING_AVERAGE")).isTrue();
        assertThat(com.xdp.scm_inv.sdk.utils.ApplicationConstants.PricingMethod
                .isStandardCost("STANDARD_COST")).isTrue();
        assertThat(com.xdp.scm_inv.sdk.utils.ApplicationConstants.PricingMethod
                .isStandardCost("standard_cost")).isTrue();
        assertThat(com.xdp.scm_inv.sdk.utils.ApplicationConstants.PricingMethod.values())
                .extracting(Enum::name)
                .doesNotContain("SC", "AVERAGE", "AVG")
                .contains("STANDARD_COST", "MOVING_AVERAGE", "MANUAL_SPECIFIC_COST");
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
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("AVERAGE"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("AVG"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("SC"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CodeValidator.validateAndNormalizePricingMethod("MONTHLY_AVERAGE"))
                .isInstanceOf(BusinessException.class);

        assertThat(CodeValidator.checkValidatePricingMethod(" moving_average ")).isNull();
        assertThat(CodeValidator.checkValidatePricingMethod(" average ")).isNotBlank();
        assertThat(CodeValidator.checkValidatePricingMethod("A B")).isNotBlank();
        assertThat(CodeValidator.checkValidatePricingMethod("UNKNOWN_METHOD")).isNotBlank();
        assertThat(CodeValidator.checkValidatePricingMethod("   ")).isNotBlank();
    }

    @Test
    void shouldBlockPricingMethodChangeForDirectAndRowValidation() {
        assertThatThrownBy(() ->
                CodeValidator.validatePricingMethodNotChanged("FIFO", "MOVING_AVERAGE"))
                .isInstanceOf(BusinessException.class);
        assertThat(CodeValidator.checkPricingMethodNotChanged("FIFO", "MOVING_AVERAGE"))
                .isNotBlank();
    }

    @Test
    void shouldAllowSameNormalizedMethodAndLegacyInitialization() {
        assertThatCode(() ->
                CodeValidator.validatePricingMethodNotChanged("FIFO", " fifo "))
                .doesNotThrowAnyException();
        assertThat(CodeValidator.checkPricingMethodNotChanged("FIFO", " fifo "))
                .isNull();
        assertThat(CodeValidator.checkPricingMethodNotChanged(null, "MOVING_AVERAGE"))
                .isNull();
    }

    @Test
    void shouldAllowSameMovingAverageMethod() {
        assertThatCode(() ->
                CodeValidator.validatePricingMethodNotChanged("MOVING_AVERAGE", " moving_average "))
                .doesNotThrowAnyException();
        assertThat(CodeValidator.checkPricingMethodNotChanged("MOVING_AVERAGE", "MOVING_AVERAGE"))
                .isNull();
    }

    @Test
    void shouldAllowSameStandardCostMethod() {
        assertThatCode(() ->
                CodeValidator.validatePricingMethodNotChanged("STANDARD_COST", " standard_cost "))
                .doesNotThrowAnyException();
        assertThat(CodeValidator.checkPricingMethodNotChanged("STANDARD_COST", "STANDARD_COST"))
                .isNull();
    }

    @Test
    void legacyCatalogKeepsDottedCodesUnchanged() {
        assertThat(CodeValidator.validateAndNormalize(" 11.BOTMIA.TM01 ")).isEqualTo("11.BOTMIA.TM01");
        assertThat(CodeValidator.isValidCode("000.A_B.01")).isTrue();
        assertThat(CodeValidator.checkValidate("000.A_B.01")).isNull();
    }

    @Test
    void categoryImportRequiresAnExistingCodeForTheLegacyException() {
        CategoryService service = new CategoryService(mock(MdInventoryCatalog.class));
        for (String code : new String[]{"A.B", "A-B"}) {
            CategoryRequest row = CategoryRequest.builder().id(8L).code(code).type("goods-group").name("Name").build();
            Map<String, Object> newErrors = service.valid(null, true, row, Set.of());
            assertThat(newErrors).containsKey("code");
            assertThat(service.valid(null, true, row, Set.of(code))).isNull();
            assertThat(service.valid(null, false, row, Set.of(code))).containsKey("code");
        }
    }
}
