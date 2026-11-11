package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.inv.repository.ItemUnitUsageRepository;
import com.xdp.inv.repository.ItemUnitUsageRepository.Source;
import com.xdp.inv.repository.ItemUnitUsageRepository.Usage;
import com.xdp.inv.repository.ItemUnitUsageRepository.StockBalance;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ItemMutationPolicyTest {

    private final ItemUnitUsageRepository repository = mock(ItemUnitUsageRepository.class);
    private final PoItemUsageClient po = mock(PoItemUsageClient.class);
    private final ItemMutationPolicy policy = new ItemMutationPolicy(repository, po, new ItemUsageService(
            mock(MdInventoryCatalog.class), repository, new ScmProperties(), mock(UnitSharedService.class)));
    private final RequestContext context = RequestContext.of(10L, "user");
    private final Item item = Item.builder().id(100L).companyId(10L).code("ITEM-01")
            .unit("EA").pricingMethod("FIFO").build();

    @BeforeEach
    void setUp() {
        when(repository.findUsage(eq(10L), anySet(), anySet())).thenReturn(Map.of(100L, unused()));
        when(po.checkUsageBatch(eq(context), anySet())).thenReturn(Map.of("ITEM-01", clearPoUsages()));
        when(po.checkUsageDetailsBatch(eq(context), anySet())).thenReturn(Map.of("ITEM-01",
                new PoItemUsageClient.UsageDetails(clearPoUsages(), null, null)));
    }

    @Test
    void unchangedNormalizedValuesDoNotQueryUsage() {
        assertThat(policy.checkChanges(context, item, " ea ", "fifo")).isEmpty();
        verifyNoInteractions(repository, po);
    }

    @ParameterizedTest
    @ValueSource(strings = {"3.250000", "-1.000000"})
    void nonzeroWarehouseStockBlocksDeactivationWithNumericCode(String quantity) {
        when(repository.findBlockingStock(10L, Set.of(100L))).thenReturn(Map.of(100L,
                new StockBalance("WH-01", new BigDecimal(quantity), null, null, null, null)));

        assertThatThrownBy(() -> policy.validateStatus(context, item, 0))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getCode()).isEqualTo(ValidationCode.item_validate_inactive_stock.getCode()));
        verify(repository).findBlockingStock(10L, Set.of(100L));
        verifyNoInteractions(po);
    }

    @Test
    void lotStockAloneBlocksDeactivationAndBatchReturnsStatusField() {
        when(repository.findBlockingStock(10L, Set.of(100L))).thenReturn(Map.of(100L,
                new StockBalance(null, null, null, "LOT-01", new BigDecimal("2"), null)));
        assertThat(policy.checkChangesBatch(context,
                List.of(new ItemMutationPolicy.Change(item, "EA", "FIFO", 0))).get(100L))
                .containsOnlyKeys("status");
        verify(repository, times(1)).findBlockingStock(10L, Set.of(100L));
        verify(repository, times(1)).findUsage(10L, Set.of(100L), Set.of());
        verifyNoInteractions(po);
    }

    @Test
    void activationAndUnchangedActiveStatusDoNotReadStock() {
        policy.validateStatus(context, item, 1);
        policy.validateStatus(context, item, null);
        verifyNoInteractions(repository, po);
    }

    @Test
    void zeroStockAllowsDeactivation() {
        when(repository.findBlockingStock(10L, Set.of(100L))).thenReturn(Map.of());
        policy.validateStatus(context, item, 0);
        verify(repository).findUsage(10L, Set.of(100L), Set.of());
        verify(po).checkUsageDetailsBatch(context, Set.of("ITEM-01"));
        verifyNoMoreInteractions(po);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0.000000", "1.250000", "-1.000000"})
    void warehouseHeldQuantityAndLotDetailsAreIncludedForSingleAndBatchValidation(String allocated) {
        StockBalance balance = new StockBalance("WH-01", new BigDecimal("3.250000"),
                allocated == null ? null : new BigDecimal(allocated),
                "LOT-01", new BigDecimal("2.000000"), null);
        when(repository.findBlockingStock(10L, Set.of(100L))).thenReturn(Map.of(100L, balance));
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(eq(ValidationCode.item_validate_inactive_stock.getMsg()),
                    any(Object[].class))).thenAnswer(invocation -> {
                        assertThat((Object[]) invocation.getArgument(1))
                                .containsExactly("ITEM-01", "WH-01", "3.250000",
                                        allocated == null ? "0" : allocated, "LOT-01", "2.000000");
                        return "stock details";
                    });
            assertThat(policy.checkChangesBatch(context,
                    List.of(new ItemMutationPolicy.Change(item, "EA", "FIFO", 0))).get(100L))
                    .containsEntry("status", "stock details");
            assertThatThrownBy(() -> policy.validateStatus(context, item, 0))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.getCode()).isEqualTo("6404");
                        assertThat(error.getMessage()).isEqualTo("stock details");
                    });
        }
        verify(repository, times(2)).findBlockingStock(10L, Set.of(100L));
        verifyNoInteractions(po);
    }

    @Test
    void pricingChangeDoesNotCheckStorageOrCallPo() {
        assertThat(policy.checkChanges(context, item, "EA", "MOVING_AVERAGE")).isEmpty();
        verify(repository).findUsage(10L, Set.of(100L), Set.of());
        verifyNoInteractions(po);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 5})
    void inventoryUsageBlocksBothFields(int status) {
        when(repository.findUsage(eq(10L), anySet(), anySet()))
                .thenReturn(Map.of(100L, new Usage("GR-001", status, List.of())));
        assertThat(policy.checkChanges(context, item, "BOX", "MOVING_AVERAGE"))
                .containsOnlyKeys("unit", "pricingMethod");
        assertThatThrownBy(() -> policy.validateChanges(context, item, "BOX", "FIFO"))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(po);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PR", "PO", "GR", "PRICE_LIST", "ITEM_PRICE_BANK", "REF_USAGE", "QUOTATION"})
    void eachPoSourceBlocksOnlyUnit(String source) {
        Map<String, Boolean> usages = clearPoUsages();
        usages.put(source, true);
        when(po.checkUsageBatch(context, Set.of("ITEM-01"))).thenReturn(Map.of("ITEM-01", usages));
        assertThat(policy.checkChanges(context, item, "BOX", "MOVING_AVERAGE")).containsOnlyKeys("unit");
    }

    @ParameterizedTest
    @EnumSource(Source.class)
    void eachStorageSourceBlocksOnlyUnitAndSkipsPo(Source source) {
        when(repository.findUsage(eq(10L), anySet(), anySet()))
                .thenReturn(Map.of(100L, new Usage(null, null, List.of(source))));
        assertThat(policy.checkChanges(context, item, "BOX", "MOVING_AVERAGE")).containsOnlyKeys("unit");
        assertThatThrownBy(() -> policy.validateChanges(context, item, "BOX", "FIFO"))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(po);
    }

    @Test
    void batchMakesOneDatabaseQueryAndOnePoRequestForAllEligibleItems() {
        Item second = Item.builder().id(101L).companyId(10L).code("ITEM-02").unit("EA").pricingMethod("FIFO").build();
        Item blocked = Item.builder().id(102L).companyId(10L).code("ITEM-03").unit("EA").pricingMethod("FIFO").build();
        when(repository.findUsage(10L, Set.of(100L, 101L, 102L), Set.of(100L, 101L, 102L)))
                .thenReturn(Map.of(100L, unused(), 101L, unused(), 102L,
                        new Usage(null, null, List.of(Source.LOT_HISTORY))));
        when(po.checkUsageBatch(context, Set.of("ITEM-01", "ITEM-02")))
                .thenReturn(Map.of("ITEM-01", clearPoUsages(), "ITEM-02", clearPoUsages()));

        Map<Long, Map<String, String>> errors = policy.checkChangesBatch(context, List.of(
                new ItemMutationPolicy.Change(item, "BOX", null),
                new ItemMutationPolicy.Change(second, "KG", null),
                new ItemMutationPolicy.Change(blocked, "BOX", null)));

        assertThat(errors.get(100L)).isEmpty();
        assertThat(errors.get(101L)).isEmpty();
        assertThat(errors.get(102L)).containsOnlyKeys("unit");
        verify(repository, times(1)).findUsage(anyLong(), anySet(), anySet());
        verify(po, times(1)).checkUsageBatch(context, Set.of("ITEM-01", "ITEM-02"));
        verify(po, never()).checkUsage(any(), anyString());
    }

    @Test
    void reportsAllStorageSourcesAndRetainsDocumentReason() {
        when(repository.findUsage(eq(10L), anySet(), anySet()))
                .thenReturn(Map.of(100L, new Usage("GR-001", 1, List.of(Source.values()))));
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(anyString())).thenAnswer(call -> call.getArgument(0));
            messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                    .thenAnswer(call -> call.getArgument(0) + " "
                            + java.util.Arrays.toString(call.getArgument(1, Object[].class)));
            Map<String, String> errors = policy.checkChanges(context, item, "BOX", "MOVING_AVERAGE");
            assertThat(errors.get("unit")).contains("ITEM-01", "GR-001", "item.validate.unit.storage_usage");
            for (Source source : Source.values()) {
                assertThat(errors.get("unit")).contains(source.getMessageKey());
                assertThat(errors.get("pricingMethod")).doesNotContain(source.getMessageKey());
            }
            verifyNoInteractions(po);
        }
    }

    @Test
    void missingInventoryResultMustNotBeTreatedAsUnused() {
        when(repository.findUsage(eq(10L), anySet(), anySet())).thenReturn(Map.of());
        assertThatThrownBy(() -> policy.checkChanges(context, item, "BOX", null)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(po);
    }

    @Test
    void storageReadFailureDoesNotPermitUnitChange() {
        when(repository.findUsage(eq(10L), anySet(), anySet())).thenThrow(new IllegalStateException("DB unavailable"));
        assertThatThrownBy(() -> policy.checkChanges(context, item, "BOX", null)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(po);
    }

    @Test
    void poFailureStopsUnitChange() {
        when(po.checkUsageBatch(context, Set.of("ITEM-01"))).thenThrow(new BusinessException("PO_UNAVAILABLE", "Unavailable"));
        assertThatThrownBy(() -> policy.checkChanges(context, item, "BOX", null)).isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 5})
    void inventoryDocumentsBlockDeactivationEvenWithoutStock(int status) {
        when(repository.findUsage(10L, Set.of(100L), Set.of()))
                .thenReturn(Map.of(100L, new Usage("INV-DRAFT", status, List.of())));
        assertThatThrownBy(() -> policy.validateStatus(context, item, 0)).isInstanceOf(BusinessException.class);
        assertThat(policy.checkChangesBatch(context,
                List.of(new ItemMutationPolicy.Change(item, "EA", "FIFO", 0))).get(100L)).containsOnlyKeys("status");
        verifyNoInteractions(po);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"1, Phê duyệt", "2, Chờ phê duyệt", "5, Nháp"})
    void deactivationUsesTranslatedDocumentStatus(int status, String label) {
        when(repository.findUsage(10L, Set.of(100L), Set.of()))
                .thenReturn(Map.of(100L, new Usage("GR-DR-20261015-000001", status, List.of())));
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage("item.validate.usage.status." + status)).thenReturn(label);
            messages.when(() -> MessageContext.getMessage(eq(ValidationCode.item_validate_inactive_inventory_usage.getMsg()),
                    any(Object[].class))).thenAnswer(call -> {
                        assertThat((Object[]) call.getArgument(1)).containsExactly("ITEM-01", "GR-DR-20261015-000001", label);
                        return "document status: " + label;
                    });
            assertThat(policy.checkChangesBatch(context, List.of(new ItemMutationPolicy.Change(item, null, null, 0)))
                    .get(100L)).containsEntry("status", "document status: " + label);
        }
        verifyNoInteractions(po);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PR", "PO", "GR", "PRICE_LIST", "ITEM_PRICE_BANK", "REF_USAGE", "QUOTATION"})
    void eachPurchaseSourceBlocksDeactivationWithoutStock(String source) {
        Map<String, Boolean> flags = clearPoUsages();
        flags.put(source, true);
        when(po.checkUsageDetailsBatch(context, Set.of("ITEM-01"))).thenReturn(Map.of("ITEM-01",
                new PoItemUsageClient.UsageDetails(flags, null, null)));
        assertThatThrownBy(() -> policy.validateStatus(context, item, 0)).isInstanceOf(BusinessException.class);
    }

    @Test
    void statusOnlyBatchLoadsUsageAndCallsPoOnceForAllItems() {
        Item second = Item.builder().id(101L).companyId(10L).code("ITEM-02").unit("EA").pricingMethod("FIFO").build();
        when(repository.findUsage(10L, Set.of(100L, 101L), Set.of()))
                .thenReturn(Map.of(100L, unused(), 101L, unused()));
        when(po.checkUsageDetailsBatch(context, Set.of("ITEM-01", "ITEM-02")))
                .thenReturn(Map.of("ITEM-01", new PoItemUsageClient.UsageDetails(clearPoUsages(), null, null),
                        "ITEM-02", new PoItemUsageClient.UsageDetails(clearPoUsages(), null, null)));
        var result = policy.checkChangesBatch(context, List.of(
                new ItemMutationPolicy.Change(item, null, null, 0),
                new ItemMutationPolicy.Change(second, null, null, 0)));
        assertThat(result.values()).allSatisfy(errors -> assertThat(errors).isEmpty());
        verify(repository).findBlockingStock(10L, Set.of(100L, 101L));
        verify(repository).findUsage(10L, Set.of(100L, 101L), Set.of());
        verify(po).checkUsageDetailsBatch(context, Set.of("ITEM-01", "ITEM-02"));
    }

    private Usage unused() {
        return new Usage(null, null, List.of());
    }

    private Map<String, Boolean> clearPoUsages() {
        Map<String, Boolean> result = new LinkedHashMap<>();
        for (String source : PoItemUsageClient.SOURCES) {
            result.put(source, false);
        }
        return result;
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"1, Phê duyệt", "2, Chờ phê duyệt", "5, Nháp"})
    void deactivationUsesPurchaseDocumentAndTranslatedStatus(int status, String label) {
        Map<String, Boolean> flags = clearPoUsages();
        flags.put("GR", true);
        when(po.checkUsageDetailsBatch(context, Set.of("ITEM-01"))).thenReturn(Map.of("ITEM-01",
                new PoItemUsageClient.UsageDetails(flags, "GR-DR-20261015-000001", status)));
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage("item.validate.usage.status." + status)).thenReturn(label);
            messages.when(() -> MessageContext.getMessage(eq(ValidationCode.item_validate_inactive_po_usage.getMsg()),
                    any(Object[].class))).thenAnswer(call -> {
                        assertThat((Object[]) call.getArgument(1)).containsExactly("ITEM-01", "GR-DR-20261015-000001", label);
                        return "purchase document: " + label;
                    });
            assertThat(policy.checkChangesBatch(context, List.of(new ItemMutationPolicy.Change(item, null, null, 0)))
                    .get(100L)).containsEntry("status", "purchase document: " + label);
        }
        verify(po).checkUsageDetailsBatch(context, Set.of("ITEM-01"));
        verifyNoMoreInteractions(po);
    }

    @Test
    void combinedUnitAndInactiveChangeUsesOneDetailedBatchForBothErrors() {
        Map<String, Boolean> flags = clearPoUsages();
        flags.put("PO", true);
        when(po.checkUsageDetailsBatch(context, Set.of("ITEM-01"))).thenReturn(Map.of("ITEM-01",
                new PoItemUsageClient.UsageDetails(flags, "PO-DRAFT", 5)));
        assertThat(policy.checkChangesBatch(context, List.of(new ItemMutationPolicy.Change(item, "BOX", null, 0)))
                .get(100L)).containsOnlyKeys("unit", "status");
        verify(po).checkUsageDetailsBatch(context, Set.of("ITEM-01"));
        verifyNoMoreInteractions(po);
    }

}
