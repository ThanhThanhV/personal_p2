package com.xdp.inv.service;

import com.xdp.inv.model.Config;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConfigServicePricingScopeTest {

    private final ConfigRepo repo = mock(ConfigRepo.class);
    private final ConfigService service = new ConfigService(repo);
    private final RequestContext context = RequestContext.of(137L, "pricing-scope-test");

    @Test
    void missingConfigurationMustNotDefaultToCompany() {
        when(repo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(137L, "item_site", 1))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.isCompany(context)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode()).isEqualTo(ValidationCode.item_site_config_required.getCode()));
        verify(repo, never()).hasIncompatibleItemSiteScope(anyLong(), anyBoolean());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "WAREHOUSE", "SITES", " COMPANY "})
    void invalidTypeMustNotBeInterpretedAsSite(String type) {
        assertThatThrownBy(() -> ConfigService.isCompany(Map.of("type", type)))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.item_site_config_required.getCode()));
    }

    @Test
    void nullAndMissingTypeAreConfigurationErrors() {
        assertThatThrownBy(() -> ConfigService.isCompany((Map<String, Object>) null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ConfigService.isCompany(Map.of())).isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"COMPANY", "SITE", "company", "site"})
    void bothLevelsAreSupportedButCannotDisagreeWithAnyStoredScope(String type) {
        boolean company = type.equalsIgnoreCase("COMPANY");
        when(repo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(137L, "item_site", 1))
                .thenReturn(Optional.of(Config.builder().config(Map.of("type", type)).build()));
        assertThat(service.isCompany(context)).isEqualTo(company);
        when(repo.hasIncompatibleItemSiteScope(137L, company)).thenReturn(true);
        assertThatThrownBy(() -> service.isCompany(context)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode()).isEqualTo(ValidationCode.item_site_config_changed.getCode()));
    }
}
