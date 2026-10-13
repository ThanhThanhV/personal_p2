package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemUnitUsageRepository;
import com.xdp.inv.repository.ItemUnitUsageRepository.Source;
import com.xdp.inv.repository.ItemUnitUsageRepository.Usage;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ItemUsageServiceTest {
    private final ItemRepo items = mock(ItemRepo.class);
    private final ItemUnitUsageRepository usages = mock(ItemUnitUsageRepository.class);
    private final ItemExchangeService exchanges = mock(ItemExchangeService.class);
    private final ItemUsageService service = new ItemUsageService(items, usages, exchanges);
    private final RequestContext context = RequestContext.of(137L, "md");
    private final Item item = Item.builder().id(1L).companyId(137L).code("TPS-01")
            .unit("EA").pricingMethod("FIFO").status(0).build();

    @BeforeEach
    void setup() {
        when(items.findByCompanyIdAndCodeIn(137L, Set.of("TPS-01"))).thenReturn(List.of(item));
        when(usages.findUsage(137L, Set.of(1L), Set.of())).thenReturn(Map.of(1L, new Usage(null, null, List.of())));
        when(usages.findUsage(137L, Set.of(1L), Set.of(1L))).thenReturn(Map.of(1L, new Usage(null, null, List.of())));
    }

    @Test
    void priceOnlyReadsTenantDbIncludingInactiveWithoutStorageOrCache() {
        var result = service.check(context, "TPS-01", false, null);
        assertThat(result.found()).isTrue();
        assertThat(result.unit()).isEqualTo("EA");
        assertThat(result.pricingMethod()).isEqualTo("FIFO");
        assertThat(result.storageChecked()).isFalse();
        assertThat(result.unitChangeValid()).isNull();
        verify(usages).findUsage(137L, Set.of(1L), Set.of());
        verifyNoInteractions(exchanges);
    }

    @Test
    void missingItemHasExplicitFoundFalseAndNoUsageQuery() {
        when(items.findByCompanyIdAndCodeIn(137L, Set.of("NEW"))).thenReturn(List.of());
        var result = service.check(context, "NEW", true, "BOX");
        assertThat(result.found()).isFalse();
        assertThat(result.storageSources()).isEmpty();
        assertThat(result.unitChangeValid()).isTrue();
        verifyNoInteractions(usages, exchanges);
    }

    @Test
    void storageAndDocumentDataArePreservedAndSkipConversionPreview() {
        when(usages.findUsage(137L, Set.of(1L), Set.of(1L))).thenReturn(Map.of(1L,
                new Usage("INV-1", 2, List.of(Source.LOT_HISTORY, Source.ITEM_WAREHOUSE))));
        var result = service.check(context, "TPS-01", true, "BOX");
        assertThat(result.documentCode()).isEqualTo("INV-1");
        assertThat(result.documentStatus()).isEqualTo(2);
        assertThat(result.storageSources()).containsExactly("LOT_HISTORY", "ITEM_WAREHOUSE");
        assertThat(result.unitChangeValid()).isFalse();
        verifyNoInteractions(exchanges);
    }

    @Test
    void unusedUnitChangePreviewsTheRealPlannerWithoutWriting() {
        var result = service.check(context, "TPS-01", true, " box ");
        assertThat(result.targetUnit()).isEqualTo("BOX");
        assertThat(result.unitChangeValid()).isTrue();
        verify(exchanges).previewSyncedBaseUnitChange(context, item, "BOX", false);
        verifyNoMoreInteractions(exchanges);
    }

    @Test
    void invalidConversionReturnsDetailWithoutDeclaringUnusedSafe() {
        when(exchanges.previewSyncedBaseUnitChange(context, item, "BOX", false))
                .thenThrow(new BusinessException("conversion-invalid", "Cannot convert EA to BOX"));
        var result = service.check(context, "TPS-01", true, "BOX");
        assertThat(result.unitChangeValid()).isFalse();
        assertThat(result.unitChangeMessage()).isEqualTo("Cannot convert EA to BOX");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void invalidCodeHasNumericError(String code) {
        assertThatThrownBy(() -> service.check(context, code, false, null))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo("6414"));
        verifyNoInteractions(items, usages, exchanges);
    }

    @Test
    void deactivationPreflightReturnsStockDetailsAndDoesNotLoadHistoricalStorageOrConversions() {
        when(usages.findBlockingStock(137L, Set.of(1L))).thenReturn(Map.of(1L,
                new ItemUnitUsageRepository.StockBalance("WH", java.math.BigDecimal.ZERO,
                        java.math.BigDecimal.ONE, null, null)));
        try (var messages = mockStatic(com.xdp.lib.utils.MessageContext.class)) {
            messages.when(() -> com.xdp.lib.utils.MessageContext.getMessage(
                    eq(com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.item_validate_inactive_stock.getMsg()),
                    any(Object[].class))).thenReturn("Warehouse stock 0, held 1; lot stock 0");
            var result = service.check(context, "TPS-01", false, null, true);
            assertThat(result.inactiveChecked()).isTrue();
            assertThat(result.inactiveMessage()).contains("held 1");
            verify(usages).findUsage(137L, Set.of(1L), Set.of());
            verify(usages).findBlockingStock(137L, Set.of(1L));
            verifyNoInteractions(exchanges);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 5})
    void deactivationPreflightRetainsDocumentStatusIncludingDraft(int status) {
        when(usages.findUsage(137L, Set.of(1L), Set.of()))
                .thenReturn(Map.of(1L, new Usage("DRAFT", status, List.of())));
        var result = service.check(context, "TPS-01", false, null, true);
        assertThat(result.documentStatus()).isEqualTo(status);
        assertThat(result.inactiveChecked()).isTrue();
        assertThat(result.inactiveMessage()).isNull();
    }

    @Test
    void missingUsageIsNotSuccessfulFalse() {
        when(usages.findUsage(137L, Set.of(1L), Set.of())).thenReturn(Map.of());
        assertThatThrownBy(() -> service.check(context, "TPS-01", false, null))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo("6415"));
    }

    @Test
    void databaseFailureReturnsNumericErrorWithOriginalCause() {
        RuntimeException cause = new IllegalStateException("database unavailable");
        when(items.findByCompanyIdAndCodeIn(137L, Set.of("TPS-01"))).thenThrow(cause);
        assertThatThrownBy(() -> service.check(context, "TPS-01", true, null))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getCode()).isEqualTo("6415");
                    assertThat(error.getSuppressed()).contains(cause);
                });
    }
}
