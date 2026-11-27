package com.xdp.inv.service;

import org.mockito.Mockito;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.dto.projection.ItemLockIdentity;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.ItemCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ItemCopyCreationTest {
    private final ItemRepo items = mock(ItemRepo.class);
    private final ItemExchangeRepo exchanges = mock(ItemExchangeRepo.class);
    private final ItemExchangeHistoryRepo histories = mock(ItemExchangeHistoryRepo.class);
    private final UnitSharedService units = mock(UnitSharedService.class);
    private final RedisLockService locks = mock(RedisLockService.class);
    private final CategoryService categories = mock(CategoryService.class);
    private final ItemExchangeService exchangeService = new ItemExchangeService(
            exchanges, histories, items, units, locks, new ScmProperties(), Mockito.mock(MdInventoryCatalog.class));
    private final ItemService service = new ItemService(items, mock(ItemStandardCostHistoryRepo.class),
            mock(CommonSyncErrorLogRepo.class), exchanges, categories, mock(CategoryRepo.class),
            mock(CategoryInfoService.class), mock(ItemAttributeService.class),
            exchanges, mock(ItemWarehouseRepo.class), exchangeService, mock(SupportService.class),
            mock(EntityReferenceResolver.class), units, mock(ItemCustomRepo.class),
            mock(ItemSiteCustomRepo.class), locks, mock(ItemAttributeRepo.class),
            mock(ApplicationEventPublisher.class), mock(ItemMutationPolicy.class), mock(ItemExpiryPolicyService.class), mock(MdInventoryCatalog.class));
    private final RequestContext context = RequestContext.of(10L, "copy-user");
    private final ItemLockIdentity identity = mock(ItemLockIdentity.class);

    @BeforeEach
    void setup() {
        TransactionSynchronizationManager.initSynchronization();
        when(units.getUnitByCompany(10L)).thenReturn(Map.of(
                "EA", mock(UnitInfo.class), "BOX", mock(UnitInfo.class),
                "LON", mock(UnitInfo.class), "CHAI", mock(UnitInfo.class)));
        when(identity.getId()).thenReturn(200L);
        when(identity.getCode()).thenReturn("SOURCE_CLONE");
        when(exchanges.findItemLockIdentities(10L, Set.of(200L))).thenReturn(List.of(identity));
        when(items.save(any(Item.class))).thenAnswer(call -> {
            Item item = call.getArgument(0);
            item.setId(200L);
            return item;
        });
        when(exchanges.saveAll(anyCollection())).thenAnswer(call -> new ArrayList<>(call.getArgument(0)));
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void copiedRulesCreateNewConfigurationAndHistoryWithoutReassigningSource(boolean serial) {
        ItemExchangeRequest sourceBase = sourceRule("EA", "EA", BigDecimal.ONE, serial, true);
        ItemExchangeRequest sourceBox = sourceRule("BOX", "EA", BigDecimal.TEN, serial, false);
        ItemRequest request = request();
        request.setId(100L);
        request.setSerialRequired(serial);
        request.setSerialSupplierRequired(serial);
        request.setExchanges(List.of(sourceBase, sourceBox));

        Item saved = service.create(context, request);

        assertThat(saved.getId()).isEqualTo(200L);
        assertThat(saved.getCode()).isEqualTo("SOURCE_CLONE");
        assertThat(saved.getSerialRequired()).isEqualTo(serial);
        ArgumentCaptor<Collection<ItemExchange>> written = ArgumentCaptor.forClass(Collection.class);
        verify(exchanges).saveAll(written.capture());
        assertThat(written.getValue()).hasSize(2).allSatisfy(row -> {
            assertThat(row.getItemId()).isEqualTo(200L);
            assertThat(row.getCompanyId()).isEqualTo(10L);
        });
        assertThat(written.getValue()).anySatisfy(row -> {
            assertThat(row.getFromUnit()).isEqualTo("BOX");
            assertThat(row.getRate()).isEqualByComparingTo(BigDecimal.TEN);
            assertThat(row.getWholeQuantityOnly()).isEqualTo(serial);
        });
        ArgumentCaptor<Collection<ItemExchangeHistory>> history = ArgumentCaptor.forClass(Collection.class);
        verify(histories).saveAll(history.capture());
        assertThat(history.getValue()).hasSize(2).allSatisfy(row -> assertThat(row.getItemId()).isEqualTo(200L));
        assertThat(sourceBase.getItemId()).isEqualTo(100L);
        assertThat(sourceBox.getItemId()).isEqualTo(100L);
        assertThat(sourceBox.getItemCode()).isEqualTo("SOURCE");
        verify(exchanges).findConfigurationBatch(10L, Set.of(200L));
        verify(exchanges, never()).removeConfigurationByIds(any(), any(), any());
    }

    @Test
    void createWithoutCopiedRulesStillCreatesTheBaseIdentity() {
        service.create(context, request());
        ArgumentCaptor<Collection<ItemExchange>> written = ArgumentCaptor.forClass(Collection.class);
        verify(exchanges).saveAll(written.capture());
        assertThat(written.getValue()).singleElement().satisfies(row -> {
            assertThat(row.getItemId()).isEqualTo(200L);
            assertThat(row.getFromUnit()).isEqualTo("EA");
            assertThat(row.getToUnit()).isEqualTo("EA");
            assertThat(row.getRate()).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(row.getLock()).isTrue();
            assertThat(row.getWholeQuantityOnly()).isFalse();
        });
    }

    @ParameterizedTest
    @CsvSource({"false,true", "true,false", "false,false", "true,true", "false,", "true,"})
    void createDerivesEveryExchangePolicyFromSerialInsteadOfCopiedPayload(boolean serial, Boolean payloadPolicy) {
        ItemRequest request = request();
        request.setSerialRequired(serial);
        request.setExchanges(List.of(
                ItemExchangeRequest.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE)
                        .wholeQuantityOnly(payloadPolicy).lock(true).build(),
                ItemExchangeRequest.builder().fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN)
                        .wholeQuantityOnly(payloadPolicy).build()));

        service.create(context, request);

        ArgumentCaptor<Collection<ItemExchange>> written = ArgumentCaptor.forClass(Collection.class);
        verify(exchanges).saveAll(written.capture());
        assertThat(written.getValue()).hasSize(2).allSatisfy(row -> {
            assertThat(row.getItemId()).isEqualTo(200L);
            assertThat(row.getWholeQuantityOnly()).isEqualTo(serial);
        });
        ArgumentCaptor<Collection<ItemExchangeHistory>> snapshots = ArgumentCaptor.forClass(Collection.class);
        verify(histories).saveAll(snapshots.capture());
        assertThat(snapshots.getValue()).hasSize(2).allSatisfy(row ->
                assertThat(row.getWholeQuantityOnly()).isEqualTo(serial));
    }

    @Test
    void itemUpdateCanExplicitlyConfigureWholeQuantitiesForNonSerialItems() {
        Item item = Item.builder().id(200L).companyId(10L).code("SOURCE_CLONE").unit("EA")
                .name("Copy").pricingMethod("FIFO").status(1).serialRequired(false).build();
        when(items.findLockIdentityByCompanyIdAndId(10L, 200L)).thenReturn(Optional.of(identity));
        when(items.findByCompanyIdAndId(10L, 200L)).thenReturn(Optional.of(item));
        ItemRequest request = request();
        request.setExchanges(List.of(
                ItemExchangeRequest.builder().fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE)
                        .wholeQuantityOnly(true).lock(true).build(),
                ItemExchangeRequest.builder().fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN)
                        .wholeQuantityOnly(true).build()));

        service.update(context, 200L, request);

        ArgumentCaptor<Collection<ItemExchange>> written = ArgumentCaptor.forClass(Collection.class);
        verify(exchanges).saveAll(written.capture());
        assertThat(written.getValue()).hasSize(2).allSatisfy(row ->
                assertThat(row.getWholeQuantityOnly()).isTrue());
    }

    @Test
    void duplicateTargetCodeIsRejectedBeforeSavingAnyConfiguration() {
        when(items.findByCompanyIdAndCode(10L, "SOURCE_CLONE"))
                .thenReturn(Optional.of(Item.builder().id(300L).code("SOURCE_CLONE").build()));
        assertThatThrownBy(() -> service.create(context, request())).isInstanceOf(BusinessException.class);
        verify(items, never()).save(any());
        verifyNoInteractions(exchanges, histories);
    }

    @Test
    void updateStillRejectsRulesBelongingToAnotherItem() {
        Item item = Item.builder().id(200L).companyId(10L).code("SOURCE_CLONE").unit("EA")
                .name("Copy").pricingMethod("FIFO").status(1).build();
        when(items.findLockIdentityByCompanyIdAndId(10L, 200L))
                .thenReturn(Optional.of(identity));
        when(items.findByCompanyIdAndId(10L, 200L)).thenReturn(Optional.of(item));
        ItemRequest request = request();
        request.setExchanges(List.of(sourceRule("BOX", "EA", BigDecimal.TEN, false, false)));
        assertThatThrownBy(() -> service.update(context, 200L, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getCode()).isEqualTo("6520"));
        verify(exchanges, never()).saveAll(anyCollection());
        verifyNoInteractions(histories);
    }

    @Test
    void company137ClonePayloadDropsOnlyTheUnusedOldBaseIdentity() {
        ItemRequest request = new JsonObject("""
                {
                  "_id": "694744977167104", "id": null, "companyId": 137,
                  "code": "TPS-000394_clone", "name": "Trà xanh (Sao chép)", "unit": "LON",
                  "pricingMethod": "AVERAGE_PERIOD", "standardCost": null,
                  "goodsGroupId": 666913493999616, "goodsTypeId": 581875689856256,
                  "goodsOriginId": 657657423158016,
                  "lotManaged": true, "useManualLot": false, "stock": true,
                  "serialRequired": false, "serialSupplierRequired": false,
                  "supplierSerialRequired": false, "expiryManaged": false,
                  "expiryCalculationMethod": null, "expiryDays": null,
                  "status": 1, "version": 0, "isNew": false, "new": false,
                  "pickingMethod": "RANDOM",
                  "exchanges": [
                    {"itemId": null, "fromUnit": "LON", "toUnit": "LON", "rate": 1,
                     "wholeQuantityOnly": true, "lock": true},
                    {"id": null, "itemId": null, "fromUnit": "CHAI", "toUnit": "CHAI", "rate": 1,
                     "wholeQuantityOnly": true, "lock": true}
                  ]
                }
                """).mapTo(ItemRequest.class);
        RequestContext company137 = RequestContext.of(137L, "copy-user");
        when(units.getUnitByCompany(137L)).thenReturn(Map.of(
                "LON", mock(UnitInfo.class), "CHAI", mock(UnitInfo.class)));
        when(categories.loadMdCategoriesByIds(company137, Set.of(666913493999616L, 581875689856256L, 657657423158016L)))
                .thenReturn(List.of(
                        CategoryDetailsDTO.builder().id(666913493999616L).type("goods-group").code("20005002").build(),
                        CategoryDetailsDTO.builder().id(581875689856256L).type("goods-type").info(CategoryInfoDTO.builder().itemType("item").build()).build(),
                        CategoryDetailsDTO.builder().id(657657423158016L).type("goods-origin").build()));
        when(identity.getCode()).thenReturn("TPS-000394_CLONE");
        when(exchanges.findItemLockIdentities(137L, Set.of(200L))).thenReturn(List.of(identity));

        Item saved = service.create(company137, request);

        assertThat(saved.getCompanyId()).isEqualTo(137L);
        assertThat(saved.getCode()).isEqualTo("TPS-000394_CLONE");
        assertThat(saved.getUnit()).isEqualTo("LON");
        assertThat(saved.getPricingMethod()).isEqualTo("AVERAGE_PERIOD");
        ArgumentCaptor<Collection<ItemExchange>> written = ArgumentCaptor.forClass(Collection.class);
        verify(exchanges).saveAll(written.capture());
        assertThat(written.getValue()).singleElement().satisfies(row -> {
            assertThat(row.getCompanyId()).isEqualTo(137L);
            assertThat(row.getItemId()).isEqualTo(200L);
            assertThat(row.getFromUnit()).isEqualTo("LON");
            assertThat(row.getToUnit()).isEqualTo("LON");
            assertThat(row.getRate()).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(row.getWholeQuantityOnly()).isFalse();
            assertThat(row.getLock()).isTrue();
        });
        verify(exchanges).findConfigurationBatch(137L, Set.of(200L));
    }

    @Test
    void anIdentityReferencedByAnActualConversionIsPreserved() {
        ItemRequest request = request();
        request.setUnit("LON");
        request.setExchanges(List.of(
                sourceRule("CHAI", "CHAI", BigDecimal.ONE, true, true),
                sourceRule("CHAI", "LON", BigDecimal.TEN, true, false)));

        service.create(context, request);

        ArgumentCaptor<Collection<ItemExchange>> written = ArgumentCaptor.forClass(Collection.class);
        verify(exchanges).saveAll(written.capture());
        assertThat(written.getValue()).hasSize(3).anySatisfy(row -> {
            assertThat(row.getFromUnit()).isEqualTo("CHAI");
            assertThat(row.getToUnit()).isEqualTo("CHAI");
        });
    }

    @Test
    void aDisconnectedConversionStillRequiresAnExplicitRateToTheNewBase() {
        ItemRequest request = request();
        request.setUnit("LON");
        request.setExchanges(List.of(
                sourceRule("CHAI", "CHAI", BigDecimal.ONE, true, true),
                sourceRule("BOX", "CHAI", BigDecimal.TEN, true, false)));
        assertThatThrownBy(() -> service.create(context, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getCode()).isEqualTo("6528"));
        verify(exchanges, never()).saveAll(anyCollection());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invalidOrUnlockedNonBaseIdentitiesAreNotSilentlyRemoved(boolean locked) {
        ItemRequest request = request();
        request.setExchanges(List.of(sourceRule("BOX", "BOX", locked ? BigDecimal.TEN : BigDecimal.ONE, true, locked)));
        assertThatThrownBy(() -> service.create(context, request)).isInstanceOf(BusinessException.class);
        verify(exchanges, never()).saveAll(anyCollection());
    }

    @Test
    void updateStillRejectsAnUnusedNonBaseIdentity() {
        Item item = Item.builder().id(200L).companyId(10L).code("SOURCE_CLONE").unit("EA")
                .name("Copy").pricingMethod("FIFO").status(1).build();
        when(items.findLockIdentityByCompanyIdAndId(10L, 200L)).thenReturn(Optional.of(identity));
        when(items.findByCompanyIdAndId(10L, 200L)).thenReturn(Optional.of(item));
        ItemExchangeRequest stale = sourceRule("BOX", "BOX", BigDecimal.ONE, true, true);
        stale.setItemId(null);
        ItemRequest request = request();
        request.setExchanges(List.of(stale));
        assertThatThrownBy(() -> service.update(context, 200L, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getCode()).isEqualTo("6528"));
        verify(exchanges, never()).saveAll(anyCollection());
    }

    private static ItemRequest request() {
        return ItemRequest.builder().code("SOURCE_CLONE").name("Copy").unit("EA").pricingMethod("FIFO").build();
    }

    private static ItemExchangeRequest sourceRule(String from, String to, BigDecimal rate, boolean whole, boolean locked) {
        return ItemExchangeRequest.builder().itemId(100L).itemCode("SOURCE")
                .fromUnit(from).toUnit(to).rate(rate).wholeQuantityOnly(whole).lock(locked).build();
    }
}
