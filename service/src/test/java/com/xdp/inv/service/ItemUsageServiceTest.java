package com.xdp.inv.service;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.config.ScmProperties;
import com.xdp.scm_inv.sdk.dto.ItemUsageDTO;
import com.xdp.lib.utils.MessageContext;
import org.mockito.MockedStatic;
import java.math.BigDecimal;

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
    private final MdInventoryCatalog items = mock(MdInventoryCatalog.class);
    private final ItemUnitUsageRepository usages = mock(ItemUnitUsageRepository.class);
    private final UnitSharedService exchanges = mock(UnitSharedService.class);
    private final ItemUsageService service = new ItemUsageService(items, usages, new ScmProperties(), exchanges);
    private final RequestContext context = RequestContext.of(137L, "md");
    private final ItemDTO item = ItemDTO.builder().id(1L).companyId(137L).code("TPS-01")
            .unit("EA").pricingMethod("FIFO").status(0).build();

    @BeforeEach
    void setup() {
        item.setExchanges(List.of(ItemExchangeDTO.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).status(1).build()));
        when(items.itemsWithExchangesByIds(context, Set.of(1L))).thenReturn(Map.of(1L, item));
        when(exchanges.getUnitByCompany(137L)).thenReturn(Map.of("EA", mock(UnitInfo.class), "BOX", mock(UnitInfo.class)));
        when(items.itemsByCodes(context, Set.of("TPS-01"))).thenReturn(Map.of("TPS-01", item));
        when(usages.findUsage(137L, Set.of(1L), Set.of())).thenReturn(Map.of(1L, new Usage(null, null, List.of())));
        when(usages.findUsage(137L, Set.of(1L), Set.of(1L))).thenReturn(Map.of(1L, new Usage(null, null, List.of())));
    }

    @Test
    void priceOnlyReadsMdItemIncludingInactiveAndInventoryUsageWithoutStorage() {
        ItemUsageDTO result = service.check(context, "TPS-01", false, null);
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
        when(items.itemsByCodes(context, Set.of("NEW"))).thenReturn(Map.of());
        ItemUsageDTO result = service.check(context, "NEW", true, "BOX");
        assertThat(result.found()).isFalse();
        assertThat(result.storageSources()).isEmpty();
        assertThat(result.unitChangeValid()).isTrue();
        verifyNoInteractions(usages, exchanges);
    }

    @Test
    void storageAndDocumentDataArePreservedAndSkipConversionPreview() {
        when(usages.findUsage(137L, Set.of(1L), Set.of(1L))).thenReturn(Map.of(1L,
                new Usage("INV-1", 2, List.of(Source.LOT_HISTORY, Source.ITEM_WAREHOUSE))));
        ItemUsageDTO result = service.check(context, "TPS-01", true, "BOX");
        assertThat(result.documentCode()).isEqualTo("INV-1");
        assertThat(result.documentStatus()).isEqualTo(2);
        assertThat(result.storageSources()).containsExactly("LOT_HISTORY", "ITEM_WAREHOUSE");
        assertThat(result.unitChangeValid()).isFalse();
        verifyNoInteractions(exchanges);
    }

    @Test
    void unusedUnitChangePreviewsTheRealPlannerWithoutWriting() {
        ItemUsageDTO result = service.check(context, "TPS-01", true, " box ");
        assertThat(result.targetUnit()).isEqualTo("BOX");
        assertThat(result.unitChangeValid()).isTrue();
        verify(exchanges).getUnitByCompany(137L);
        verifyNoMoreInteractions(exchanges);
    }

    @Test
    void invalidConversionReturnsDetailWithoutDeclaringUnusedSafe() {
        when(items.itemsWithExchangesByIds(context, Set.of(1L)))
                .thenThrow(new BusinessException("conversion-invalid", "Cannot convert EA to BOX"));
        ItemUsageDTO result = service.check(context, "TPS-01", true, "BOX");
        assertThat(result.unitChangeValid()).isFalse();
        assertThat(result.unitChangeMessage()).isEqualTo("Cannot convert EA to BOX");
    }

    @Test
    void inactiveExchangeCannotBlockTheCurrentBaseUnitPreview() {
        item.setExchanges(List.of(
                ItemExchangeDTO.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).status(1).build(),
                ItemExchangeDTO.builder().fromUnit("INVALID-UNIT").toUnit("BOX").status(0).build()));
        assertThat(service.check(context, "TPS-01", true, "BOX").unitChangeValid()).isTrue();
    }

    @Test
    void failedMdLookupCannotDeclareAnItemUnused() {
        BusinessException failure = new BusinessException("MD_UNAVAILABLE", "MD unavailable");
        when(items.itemsByCodes(context, Set.of("TPS-01"))).thenThrow(failure);
        assertThatThrownBy(() -> service.check(context, "TPS-01", true, "BOX")).isSameAs(failure);
        verifyNoInteractions(usages, exchanges);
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
                        java.math.BigDecimal.ONE, null, null, null)));
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> com.xdp.lib.utils.MessageContext.getMessage(
                    eq(com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.item_validate_inactive_stock.getMsg()),
                    any(Object[].class))).thenReturn("Warehouse stock 0, held 1; lot stock 0");
            ItemUsageDTO result = service.check(context, "TPS-01", false, null, true);
            assertThat(result.inactiveChecked()).isTrue();
            assertThat(result.inactiveMessage()).contains("held 1");
            verify(usages).findUsage(137L, Set.of(1L), Set.of());
            verify(usages).findBlockingStock(137L, Set.of(1L));
            verifyNoInteractions(exchanges);
        }
    }

    @Test
    void stockBatchResolvesWarehouseCodesOnceAndMissingMetadataStillBlocksDeactivation() {
        when(usages.findBlockingStock(137L, Set.of(1L, 2L, 3L))).thenReturn(Map.of(
                1L, new ItemUnitUsageRepository.StockBalance(null, new BigDecimal("-2.125"), BigDecimal.ONE, null, null, 20L),
                2L, new ItemUnitUsageRepository.StockBalance(null, BigDecimal.ZERO, BigDecimal.TEN, "LOT", BigDecimal.ONE, 20L),
                3L, new ItemUnitUsageRepository.StockBalance(null, BigDecimal.ONE, null, null, null, 21L)));
        when(items.warehousesByIds(context, Set.of(20L, 21L))).thenReturn(Map.of(
                20L, WarehouseDTO.builder().id(20L).code("WH-MD").build()));

        Map<Long, ItemUnitUsageRepository.StockBalance> result = service.findBlockingStock(context, Set.of(1L, 2L, 3L));

        assertThat(result).containsOnlyKeys(1L, 2L, 3L);
        assertThat(result.get(1L).warehouseCode()).isEqualTo("WH-MD");
        assertThat(result.get(2L).warehouseCode()).isEqualTo("WH-MD");
        assertThat(result.get(1L).onHand()).isEqualByComparingTo("-2.125");
        assertThat(result.get(2L).allocated()).isEqualByComparingTo("10");
        assertThat(result.get(3L).warehouseCode()).isNull();
        assertThat(result.get(3L).onHand()).isEqualByComparingTo("1");
        verify(items).warehousesByIds(context, Set.of(20L, 21L));
        verify(usages).findBlockingStock(137L, Set.of(1L, 2L, 3L));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 5})
    void deactivationPreflightRetainsDocumentStatusIncludingDraft(int status) {
        when(usages.findUsage(137L, Set.of(1L), Set.of()))
                .thenReturn(Map.of(1L, new Usage("DRAFT", status, List.of())));
        ItemUsageDTO result = service.check(context, "TPS-01", false, null, true);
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
        item.setExchanges(List.of(ItemExchangeDTO.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE).status(1).build()));
        when(items.itemsWithExchangesByIds(context, Set.of(1L))).thenReturn(Map.of(1L, item));
        when(exchanges.getUnitByCompany(137L)).thenReturn(Map.of("EA", mock(UnitInfo.class), "BOX", mock(UnitInfo.class)));
        when(items.itemsByCodes(context, Set.of("TPS-01"))).thenThrow(cause);
        assertThatThrownBy(() -> service.check(context, "TPS-01", true, null))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getCode()).isEqualTo("6415");
                    assertThat(error.getSuppressed()).contains(cause);
                });
    }
}
