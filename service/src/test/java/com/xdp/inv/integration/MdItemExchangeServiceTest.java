package com.xdp.inv.integration;

import com.xdp.inv.config.ScmProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class MdItemExchangeServiceTest {
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    private final ScmProperties properties = new ScmProperties();
    private final MdItemExchangeService mdItemExchangeService = new MdItemExchangeService(catalog, properties);
    private final RequestContext context = RequestContext.of(137L, "tester");

    @Test
    void conversionByCodeLoadsMdConfigurationOnce() {
        ItemDTO item = item();
        when(catalog.itemsWithExchangesByCodes(context, Set.of("ITEM"))).thenReturn(Map.of("ITEM", item));

        assertThat(mdItemExchangeService.convertQuantity(context, "ITEM", "BOX", "EA", new BigDecimal("2")))
                .isEqualByComparingTo("24");
        verify(catalog).itemsWithExchangesByCodes(context, Set.of("ITEM"));
        verifyNoMoreInteractions(catalog);
    }

    @Test
    void preloadedConversionDoesNotReadMasterData() {
        assertThat(mdItemExchangeService.convertQuantity(1L, "BOX", "EA", new BigDecimal("2"), item()))
                .isEqualByComparingTo("24");
        verifyNoInteractions(catalog);
    }

    @Test
    void inverseConversionKeepsCompanyReleaseGate() {
        properties.getItemExchange().setBidirectionalEnabled(true);
        properties.getItemExchange().setUseCompanies(Set.of(137L));
        assertThat(mdItemExchangeService.convertQuantity(1L, "EA", "BOX", new BigDecimal("24"), item()))
                .isEqualByComparingTo("2");
        ItemDTO otherCompany = item();
        otherCompany.setCompanyId(138L);
        assertThatThrownBy(() -> mdItemExchangeService.convertQuantity(1L, "EA", "BOX", new BigDecimal("24"), otherCompany))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(catalog);
    }

    @Test
    void mdFailureCannotBecomeAnEmptyConfigurationOrSuccessfulConversion() {
        BusinessException unavailable = new BusinessException("MD_UNAVAILABLE", "MD unavailable");
        when(catalog.itemsWithExchangesByIds(context, Set.of(1L))).thenThrow(unavailable);
        assertThatThrownBy(() -> mdItemExchangeService.convertQuantity(context, 1L, "BOX", "EA", BigDecimal.ONE))
                .isSameAs(unavailable);
    }

    private ItemDTO item() {
        return ItemDTO.builder().id(1L).companyId(137L).code("ITEM").unit("EA")
                .exchanges(List.of(
                        ItemExchangeDTO.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE)
                                .status(1).wholeQuantityOnly(true).build(),
                        ItemExchangeDTO.builder().fromUnit("BOX").toUnit("EA").rate(new BigDecimal("12"))
                                .status(1).wholeQuantityOnly(true).build())).build();
    }
}
