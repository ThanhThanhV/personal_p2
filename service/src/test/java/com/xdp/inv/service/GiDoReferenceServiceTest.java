package com.xdp.inv.service;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import com.xdp.scm_so.sdk.dto.DoHeaderDTO;
import com.xdp.inv.model.RefUsage;
import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.dto.projection.GiDoHoldDetail;
import com.xdp.inv.dto.projection.GiDoIssueLine;
import com.xdp.inv.dto.projection.GiDoUsageSummary;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.RefUsageRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.service.external.DoInventoryReferenceClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationType;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import com.xdp.scm_so.sdk.dto.SoHeaderDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GiDoReferenceServiceTest {
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    @Test
    void inactiveSiteBlocksSaveSubmitAndPostingOfAnOldApprovedSource() {
        when(catalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).code("SITE-A").name("Nhà máy A").status(0).build()));
        assertError("8695", "HH-001", "Thép tấm", "DO-001", "SITE-A", "Nhà máy A");
        assertThatThrownBy(() -> service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("8695"));
    }

    private final RequestContext context = RequestContext.of(137L, "tester");
    private final InvHeader header = InvHeader.builder().id(100L).code("GI-001").companyId(137L).transType("GI-SO")
            .transaction("GI").build();
    private final DoInventoryReferenceClient sales = mock(DoInventoryReferenceClient.class);
    private final InvTransactionRepo transactions = mock(InvTransactionRepo.class);
    private final ItemWarehouseAllocationRepo allocations = mock(ItemWarehouseAllocationRepo.class);
    private final MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
    private final ItemWarehouseService stocks = mock(ItemWarehouseService.class);
    private final RefUsageRepo refUsages = mock(RefUsageRepo.class);
    private final GiDoReferenceService service = new GiDoReferenceService(
            sales, transactions, allocations, mdItemExchangeService, stocks, catalog, refUsages,
                new StaticListableBeanFactory().getBeanProvider(WmsConfigService.class),
                new StaticListableBeanFactory().getBeanProvider(WmsTaskLineRepo.class));
    private DoTransactionDTO source;
    private ItemWarehouseDTO stock;
    private ItemWarehouseAllocation so;

    @BeforeEach
    void setUp() {
        source = DoTransactionDTO.builder().id(200L).headerId(201L).code("DO-001-1").headerCode("DO-001")
                .itemCode("HH-001").itemName("Thép tấm").siteId(999L).siteCode("SITE-A")
                .warehouseId(888L).warehouseCode("WH-A").warehouseName("Kho A").unit("PCS")
                .quantity(new BigDecimal("100")).build();
        stock = ItemWarehouseDTO.builder().id(500L).itemId(10L).siteId(20L).warehouseId(30L).unit("PCS")
                .onHand(new BigDecimal("100")).allocated(BigDecimal.ZERO).allocatedSo(BigDecimal.ZERO)
                .available(new BigDecimal("100")).build();
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(line(1L, "10")));
        when(transactions.streamOtherGiDoUsage(eq(137L), eq(100L), anySet(), anySet()))
                .thenAnswer(call -> Stream.empty());
        when(sales.getDoLinesForReference(context, Set.of(200L), Set.of("DO-001-1")))
                .thenReturn(List.of(source));
        when(sales.getApprovedDoLinesForInventory(context, Set.of(200L))).thenReturn(List.of(source));
        when(allocations.findData(eq(137L), anySet(), anySet(), any(), anySet()))
                .thenAnswer(call -> Stream.empty());
        when(allocations.streamGiDoHoldDetails(eq(137L), anySet())).thenAnswer(call -> Stream.empty());
        ItemDTO item = ItemDTO.builder().id(10L).companyId(137L).code("HH-001").name("Thép tấm")
                .unit("PCS").build();
        when(mdItemExchangeService.loadMdItemsWithExchanges(context, Set.of(10L))).thenReturn(Map.of(10L, item));
        when(mdItemExchangeService.convertQuantity(eq(10L), any(), eq("PCS"), any(), eq(item))).thenAnswer(call -> {
            BigDecimal quantity = call.getArgument(3);
            return "BOX".equals(call.getArgument(1)) ? quantity.multiply(BigDecimal.TEN) : quantity;
        });
        when(stocks.getItemWarehouseDTOByIdsMap(eq(context), anySet(), anySet(), anySet()))
                .thenReturn(Map.of("stock", stock));
        when(stocks.buildItemWarehouseKey(eq("PCS"), eq(10L), eq(20L), eq(30L), any())).thenReturn("stock");
        when(catalog.warehousesByIds(eq(context), anySet())).thenReturn(Map.of(
                30L, WarehouseDTO.builder().id(30L).siteId(20L).siteCode("SITE-A").code("WH-A").name("Kho A").build(),
                31L, WarehouseDTO.builder().id(31L).siteId(20L).siteCode("SITE-A").code("WH-B").name("Kho B").build()));
        when(catalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).code("SITE-A").status(1).build()));
    }

    @Test
    void standaloneDoUsesFreeStockAndBusinessCodesAcrossServices() {
        assertThat(service.validateDoReference(context, header).parents()).isEmpty();
        verify(sales).getApprovedDoLinesForInventory(context, Set.of(200L));
    }

    @Test
    void unapprovedDoIsRejectedWithItemAndDocumentCodes() {
        when(sales.getApprovedDoLinesForInventory(context, Set.of(200L))).thenReturn(List.of());
        assertError("8671", "HH-001", "Thép tấm", "DO-001", "DO-001-1");
    }

    @Test
    void referencedSoMustExistAndBeApproved() {
        linkSo("NONE");
        when(sales.getSoHeadersByCodes(context, Set.of("SO-001"))).thenReturn(List.of());
        assertError("8674");
    }

    @Test
    void soWithoutReservationCannotUseAnotherOrdersStock() {
        linkSo("NONE");
        stock.setAllocatedSo(new BigDecimal("95"));
        stock.setAllocated(new BigDecimal("95"));
        stock.setAvailable(new BigDecimal("5"));
        assertError("8678", "HH-001", "Thép tấm", "DO-001", "SO-001");
    }

    @Test
    void validReservationCanBeUsedWhenNoFreeStockRemains() {
        linkSo("AUTO");
        reserve("100");
        stock.setAllocatedSo(new BigDecimal("100"));
        stock.setAllocated(new BigDecimal("100"));
        stock.setAvailable(BigDecimal.ZERO);
        assertThat(service.validateDoReference(context, header).parents()).containsEntry(1L, so);
    }

    @Test
    void missingSoReservationMustNotFallBackToFreeStock() {
        linkSo("AUTO");
        assertError("8696", "GI-001", "HH-001", "Thép tấm", "DO-001", "SO-001", BigDecimal.TEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NONE", "MANUAL"})
    void savingOrSubmittingAnUnreservedSoDoesNotRequireAnSoAllocation(String policy) {
        linkSo(policy);
        GiDoReferenceService.DoIssuePlan plan = service.validateDoReference(context, header);
        assertThat(plan.parents()).isEmpty();
        assertThat(plan.quantities().get(1L)).isEqualByComparingTo("10");
        verify(refUsages).findByCompanyIdAndSourceTypeAndSourceLineIdInAndStateNot(
                eq(137L), eq("DO"), anySet(), eq("CANCELLED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"NONE", "MANUAL"})
    void approvalOfAnUnreservedSoUsesOnlyItsOwnGiClaimAndDoesNotRequireAnSoAllocation(String policy) {
        linkSo(policy);
        ItemWarehouseAllocation own = hold(800L, "GI", 1L, 100L, "10");
        stock.setAllocated(BigDecimal.TEN);
        stock.setAllocatedGi(BigDecimal.TEN);
        stock.setAvailable(new BigDecimal("90"));
        when(allocations.findData(eq(137L), anySet(), eq(Set.of(1L)), eq("GI"), anySet()))
                .thenAnswer(call -> Stream.of(own));

        GiDoReferenceService.DoIssuePlan plan = service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build());

        assertThat(plan.parents()).isEmpty();
        assertThat(plan.usages()).hasSize(1);
        assertThat(plan.quantities().get(1L)).isEqualByComparingTo("10");
    }

    @Test
    void approvalStillRejectsAnAutoSoWhoseAllocationWasLostAfterGiClaimDespiteEnoughFreeStock() {
        linkSo("AUTO");
        ItemWarehouseAllocation own = hold(800L, "GI", 1L, 100L, "10");
        own.setRefId(700L);
        stock.setAllocated(BigDecimal.TEN);
        stock.setAllocatedGi(BigDecimal.TEN);
        stock.setAvailable(new BigDecimal("90"));
        when(allocations.findData(eq(137L), anySet(), eq(Set.of(1L)), eq("GI"), anySet()))
                .thenAnswer(call -> Stream.of(own));

        assertThatThrownBy(() -> service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build()))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("8696");
                    assertThat(List.of(failure.getArgs()))
                            .contains("GI-001", "HH-001", "Thép tấm", "DO-001", "SO-001");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"9", "11"})
    void approvalRequiresTheGiClaimToEqualTheIssueQuantityRatherThanOnlyBeNonzero(String claimedQuantity) {
        linkSo("AUTO");
        reserve("90");
        so.setExecutedQuantity(BigDecimal.TEN);
        ItemWarehouseAllocation own = hold(800L, "GI", 1L, 100L, claimedQuantity);
        own.setRefId(700L);
        when(allocations.findData(eq(137L), anySet(), eq(Set.of(1L)), eq("GI"), anySet()))
                .thenAnswer(call -> Stream.of(own));

        assertThatThrownBy(() -> service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build()))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("8675");
                    assertThat(List.of(failure.getArgs())).contains(new BigDecimal(claimedQuantity), BigDecimal.TEN);
                });
    }

    @Test
    void releasedSoCannotSupplyANewGiClaim() {
        linkSo("AUTO");
        reserve("100");
        so.setState("RELEASED");
        so.setRemainingQuantity(BigDecimal.ZERO);
        assertError("8675");
    }

    @Test
    void wrongReservationBucketReportsBothWarehouseNames() {
        linkSo("AUTO");
        reserve("100");
        so.setItemWarehouseId(501L);
        so.setWarehouseId(31L);
        assertError("8675", "WH-A - Kho A", "WH-B - Kho B");
    }

    @Test
    void reservationMustPointToTheExactSoAllocation() {
        linkSo("AUTO");
        reserve("100");
        so.setHeaderId(9999L);
        assertError("8675");
    }

    @Test
    void combinedRowsCannotExceedTheDoOrIgnoreOtherIssues() {
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(line(1L, "40"), line(2L, "40")));
        when(refUsages.findByCompanyIdAndSourceTypeAndSourceLineIdInAndStateNot(
                eq(137L), eq("DO"), anySet(), eq("CANCELLED"))).thenReturn(List.of(
                RefUsage.builder().sourceLineId(200L).targetType("INV-GI").targetHeaderCode("OTHER-GI")
                        .quantity(new BigDecimal("30")).build()));
        assertError("8673", new BigDecimal("70"), new BigDecimal("80"));
    }

    @Test
    void combinedRowsCannotReuseTheSameRemainingReservation() {
        linkSo("AUTO");
        reserve("15");
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(line(1L, "10"), line(2L, "10")));
        assertError("8675", new BigDecimal("15"), new BigDecimal("20"));
    }

    @Test
    void combinedRowsCannotReuseFreeStock() {
        stock.setAvailable(new BigDecimal("15"));
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(line(1L, "10"), line(2L, "10")));
        assertError("8678");
    }

    @Test
    void convertsSourceAndIssueUnitsToBaseUnits() {
        source.setUnit("BOX");
        source.setQuantity(BigDecimal.TEN);
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(
                new GiDoIssueLine(1L, 10L, 20L, 30L, null, 200L, "DO-001-1", "DO-001", "BOX", BigDecimal.TEN)));
        assertThat(service.validateDoReference(context, header).quantities().get(1L)).isEqualByComparingTo("100");
    }

    @Test
    void ownHoldStillRequiresEnoughPhysicalStock() {
        linkSo("AUTO");
        reserve("100");
        stock.setOnHand(new BigDecimal("5"));
        assertError("8678");
    }

    @Test
    void duplicateReservationsAreRejected() {
        linkSo("AUTO");
        when(allocations.findData(eq(137L), anySet(), eq(Set.of(300L)), eq("SO"), anySet()))
                .thenAnswer(call -> Stream.of(hold(700L, "SO", 300L, 301L, "100"),
                        hold(701L, "SO", 300L, 301L, "100")));
        assertError("8679");
    }

    @Test
    void excludesCancelDocumentsAndOtherIssueTypes() {
        header.setRefType("DOCUMENT-CANCEL");
        assertThat(service.validateDoReference(context, header).parents()).isEmpty();
        verifyNoInteractions(sales);
    }

    @Test
    void stockShortageListsTheOtherSalesOrderHoldingThisBucket() {
        stock.setAvailable(BigDecimal.ZERO);
        when(allocations.streamGiDoHoldDetails(eq(137L), anySet())).thenAnswer(call ->
                Stream.of(new GiDoHoldDetail(500L, "SO", 999L, new BigDecimal("100"), null, null)));
        when(sales.getSoHeadersByIds(context, Set.of(999L))).thenReturn(List.of(
                SoHeaderDTO.builder().id(999L).code("SO-OTHER").build()));
        assertError("8678", "SO SO-OTHER: 100");
    }

    @Test
    void locationOnGiIsBlockedEvenThoughDoHasNoLocation() {
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(
                new GiDoIssueLine(1L, 10L, 20L, 30L, 40L, 200L, "DO-001-1", "DO-001", "PCS", BigDecimal.TEN)));
        assertError("8682", "HH-001", "DO-001", "SITE-A");
    }

    @Test
    void siteRequiringLocationsCannotBeSilentlyChangedToWarehouseLevel() {
        when(catalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).code("SITE-A").isLocation(true).status(1).build()));
        assertError("8683");
    }

    @Test
    void warehouseLocationConfigurationIsCheckedEvenWhenSiteUsesWarehouseLevel() {
        when(catalog.warehousesByIds(eq(context), anySet())).thenReturn(Map.of(
                30L, WarehouseDTO.builder().id(30L).siteId(20L).siteCode("SITE-A").code("WH-A")
                        .name("Kho A").maxLocationType("zone").build()));
        assertError("8683", "WH-A - Kho A", "zone");
    }

    @Test
    void wrongItemIsReportedBeforeLocationAndConfigurationErrors() {
        source.setItemCode("HH-OTHER");
        source.setLocationId(40L);
        when(catalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).code("SITE-A").isLocation(true).status(1).build()));
        assertError("8672", "HH-OTHER");
    }

    @Test
    void wrongSiteCannotBeHiddenByValidItemAndWarehouse() {
        source.setSiteCode("SITE-B");
        assertError("8672", "SITE-B", "SITE-A");
    }

    @Test
    void wrongWarehouseCannotBeHiddenByValidItemAndSite() {
        source.setWarehouseCode("WH-B");
        assertError("8672", "WH-B", "WH-A");
    }

    @Test
    void sourceDoLocationIsRejectedBeforeSiteConfiguration() {
        source.setLocationId(40L);
        when(catalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).code("SITE-A").isLocation(true).status(1).build()));
        assertError("8682", "DO");
    }

    @Test
    void sourceLocationCodeIsRejectedWithoutNeedingItsId() {
        source.setLocationCode("LOC-A");
        assertError("8682", "LOC-A");
    }

    @Test
    void matchingLocationsOnBothSidesAreStillNotPermitted() {
        source.setLocationId(40L);
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(
                new GiDoIssueLine(1L, 10L, 20L, 30L, 40L, 200L, "DO-001-1", "DO-001", "PCS", BigDecimal.TEN)));
        assertError("8682");
    }

    @Test
    void existingWarehouseCodeAliasDoesNotCountAsAPosition() {
        source.setLocationCode("WH-A");
        assertThat(service.validateDoReference(context, header).quantities()).containsEntry(1L, BigDecimal.TEN);
    }

    @Test
    void saveAndSubmitValidateThePairAgainstInventoryRefUsage() {
        service.validateDoReference(context, header);
        verify(refUsages).findByCompanyIdAndSourceTypeAndSourceLineIdInAndStateNot(
                eq(137L), eq("DO"), anySet(), eq("CANCELLED"));
    }

    @Test
    void approvalRechecksDoSoAndItsExistingGiReservation() {
        linkSo("AUTO");
        reserve("90");
        stock.setAllocatedSo(new BigDecimal("90"));
        stock.setAllocatedGi(BigDecimal.TEN);
        so.setExecutedQuantity(BigDecimal.TEN);
        ItemWarehouseAllocation own = hold(800L, "GI", 1L, 100L, "10");
        own.setRefId(700L);
        when(allocations.findData(eq(137L), anySet(), eq(Set.of(1L)), eq("GI"), anySet()))
                .thenAnswer(call -> Stream.of(own));
        GiDoReferenceService.DoIssuePlan plan = service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build());
        assertThat(plan.usages()).hasSize(1);
        assertThat(plan.parents()).containsEntry(1L, so);
    }

    @Test
    void approvalFailsWhenStockWasLostAfterSubmission() {
        linkSo("AUTO");
        reserve("90");
        so.setExecutedQuantity(BigDecimal.TEN);
        stock.setOnHand(new BigDecimal("5"));
        stock.setAllocatedSo(new BigDecimal("90"));
        stock.setAllocatedGi(BigDecimal.TEN);
        ItemWarehouseAllocation own = hold(800L, "GI", 1L, 100L, "10");
        own.setRefId(700L);
        when(allocations.findData(eq(137L), anySet(), eq(Set.of(1L)), eq("GI"), anySet()))
                .thenAnswer(call -> Stream.of(own));
        assertThatThrownBy(() -> service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("8678"));
    }

    @Test
    void fullyClaimedSoCanBePostedOnlyByTheGiThatOwnsItsReservation() {
        linkSo("AUTO");
        reserve("0");
        so.setState("RELEASED");
        so.setExecutedQuantity(BigDecimal.TEN);
        stock.setAllocatedGi(BigDecimal.TEN);
        ItemWarehouseAllocation own = hold(800L, "GI", 1L, 100L, "10");
        own.setRefId(700L);
        when(allocations.findData(eq(137L), anySet(), eq(Set.of(1L)), eq("GI"), anySet()))
                .thenAnswer(call -> Stream.of(own));

        assertThat(service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build()).parents())
                .containsEntry(1L, so);

        own.setRefId(9999L);
        assertThatThrownBy(() -> service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("8675"));
    }

    @Test
    void soReservationWithALocationCannotSupplyAWarehouseLevelIssue() {
        linkSo("AUTO");
        reserve("100");
        so.setLocationId(40L);
        assertError("8675");
    }

    @Test
    void differentDoLinesCannotReuseTheSameSoReservation() {
        linkSo("AUTO");
        reserve("15");
        DoTransactionDTO second = DoTransactionDTO.builder().id(202L).headerId(203L)
                .code("DO-002-1").headerCode("DO-002").itemCode("HH-001").siteCode("SITE-A")
                .warehouseCode("WH-A").unit("PCS").quantity(new BigDecimal("100"))
                .refId(300L).refCode("SO-001-1").refHeaderCode("SO-001").build();
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> Stream.of(line(1L, "10"),
                new GiDoIssueLine(2L, 10L, 20L, 30L, null, 202L, "DO-002-1", "DO-002", "PCS", BigDecimal.TEN)));
        when(sales.getDoLinesForReference(context, Set.of(200L, 202L), Set.of("DO-001-1", "DO-002-1")))
                .thenReturn(List.of(source, second));
        when(sales.getApprovedDoLinesForInventory(context, Set.of(200L, 202L)))
                .thenReturn(List.of(source, second));

        assertError("8675", new BigDecimal("15"), new BigDecimal("20"));
        verify(allocations).findData(eq(137L), anySet(), eq(Set.of(300L)), eq("SO"), anySet());
    }

    @Test
    void warehouseMustStillBelongToTheIssueSiteWhenSavingOrPosting() {
        when(catalog.warehousesByIds(eq(context), anySet())).thenReturn(Map.of(
                30L, WarehouseDTO.builder().id(30L).siteId(999L).siteCode("OTHER-SITE")
                        .code("WH-A").name("Kho A").build()));
        assertError("8693", "SITE-A", "OTHER-SITE", "WH-A - Kho A");
    }

    @ParameterizedTest
    @CsvSource({"4,false", "10,false", "100,false", "4,true", "10,true", "100,true"})
    void multipleOrdersAndDeliveriesKeepTheExactPartiallySelectedSources(int selected, boolean posting) {
        ManySourceFixture fixture = manySources(selected, posting);

        GiDoReferenceService.DoIssuePlan plan = posting
                ? service.validateDoReferenceForPosting(context,
                InvHeaderDTO.builder().id(100L).code("GI-001").transType("GI-SO").build())
                : service.validateDoReference(context, header);

        Set<Long> lineIds = fixture.lines().stream().map(GiDoIssueLine::id).collect(Collectors.toSet());
        Set<Long> sourceIds = fixture.sources().stream().map(DoTransactionDTO::getId).collect(Collectors.toSet());
        Set<String> sourceCodes = fixture.sources().stream()
                .map(DoTransactionDTO::getCode).collect(Collectors.toSet());
        assertThat(plan.parents()).containsExactlyInAnyOrderEntriesOf(fixture.parents());
        assertThat(plan.quantities().keySet()).containsExactlyInAnyOrderElementsOf(lineIds);
        assertThat(plan.usages()).hasSize(selected);
        Map<Long, RefUsageSoDTO> byLine = plan.usages().stream()
                .collect(Collectors.toMap(RefUsageSoDTO::getTargetTransId, Function.identity()));
        for (GiDoIssueLine line : fixture.lines()) {
            assertThat(plan.quantities().get(line.id())).isEqualByComparingTo(line.quantity());
            assertThat(byLine.get(line.id()).getSourceTransId()).isEqualTo(line.refId());
            assertThat(byLine.get(line.id()).getSourceCode()).isEqualTo(line.refHeaderCode());
            assertThat(byLine.get(line.id()).getQuantity()).isEqualByComparingTo(line.quantity());
        }
        assertThat(fixture.sources()).allSatisfy(row ->
                assertThat(row.getQuantity()).isEqualByComparingTo("10"));
        // Lưu/chốt plan chỉ kiểm; không xuất hết nguồn hoặc tự thay phần giữ còn lại trong lúc validate.
        assertThat(stock.getOnHand()).isEqualByComparingTo("1000");
        verify(sales).getDoLinesForReference(context, sourceIds, sourceCodes);
        verify(sales).getApprovedDoLinesForInventory(context, sourceIds);
    }

    @Test
    void hundredPartialBranchesStillShareTheLimitOfTheExactSoReservation() {
        ManySourceFixture fixture = manySources(100, false);
        fixture.parents().get(1L).setRemainingQuantity(new BigDecimal("55"));

        assertError("8675", new BigDecimal("55"), new BigDecimal("60"));
    }

    @Test
    void oneOverdrawnSourceInAHundredBranchIssueCannotBorrowAnotherDeliverysQuantity() {
        ManySourceFixture fixture = manySources(100, false);
        fixture.sources().getLast().setQuantity(new BigDecimal("5"));

        assertError("8673", "DO-10", new BigDecimal("5"), new BigDecimal("6"));
    }

    private record ManySourceFixture(List<GiDoIssueLine> lines, List<DoTransactionDTO> sources,
                                     Map<Long, ItemWarehouseAllocation> parents) {
    }

    /** 10 DO chia cùng 10 SO; chọn 4 dòng rời rạc, 10 dòng chéo hoặc 100 dòng, luôn lấy một phần lượng. */
    private ManySourceFixture manySources(int selected, boolean posting) {
        List<GiDoIssueLine> lines = new ArrayList<>();
        List<DoTransactionDTO> sources = new ArrayList<>();
        Map<Long, SoHeaderDTO> orders = new LinkedHashMap<>();
        Map<Long, ItemWarehouseAllocation> holds = new LinkedHashMap<>();
        Map<Long, ItemWarehouseAllocation> parents = new LinkedHashMap<>();
        List<ItemWarehouseAllocation> own = new ArrayList<>();
        Map<Long, BigDecimal> executed = new HashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        for (int index = 0; index < selected; index++) {
            int position = selected == 4 ? List.of(0, 1, 35, 90).get(index)
                    : selected == 10 ? index * 11 : index;
            int delivery = position / 10 + 1;
            int order = position % 10 + 1;
            long sourceId = 10000L + position;
            long soId = 30000L + order;
            long soHeaderId = 50000L + order;
            String doCode = "DO-" + delivery;
            String soCode = "SO-" + order;
            BigDecimal quantity = BigDecimal.valueOf(selected == 4 ? List.of(2, 3, 4, 1).get(index)
                    : selected == 100 ? 6 : order % 4 + 1);
            GiDoIssueLine line = new GiDoIssueLine(index + 1L, 10L, 20L, 30L, null,
                    sourceId, doCode + "-" + order, doCode, "PCS", quantity);
            lines.add(line);
            sources.add(DoTransactionDTO.builder().id(sourceId).headerId(20000L + delivery)
                    .code(line.refCode()).headerCode(doCode).itemCode("HH-001").siteCode("SITE-A")
                    .warehouseCode("WH-A").unit("PCS").quantity(BigDecimal.TEN)
                    .refId(soId).refCode(soCode + "-1").refHeaderCode(soCode).build());
            orders.putIfAbsent(soId, SoHeaderDTO.builder().id(soHeaderId).code(soCode).status(1)
                    .configs(Map.of("policy", "AUTO")).build());
            ItemWarehouseAllocation parent = holds.computeIfAbsent(soId,
                    id -> hold(40000L + order, "SO", id, soHeaderId, "100"));
            parents.put(line.id(), parent);
            total = total.add(quantity);
            if (posting) {
                executed.merge(soId, quantity, BigDecimal::add);
                ItemWarehouseAllocation claim = hold(60000L + index, "GI", line.id(), 100L,
                        quantity.toPlainString());
                claim.setRefId(parent.getId());
                own.add(claim);
            }
        }
        for (Map.Entry<Long, BigDecimal> entry : executed.entrySet()) {
            ItemWarehouseAllocation parent = holds.get(entry.getKey());
            parent.setExecutedQuantity(entry.getValue());
            parent.setRemainingQuantity(new BigDecimal("100").subtract(entry.getValue()));
        }
        stock.setOnHand(new BigDecimal("1000"));
        stock.setAllocatedSo(new BigDecimal("1000").subtract(posting ? total : BigDecimal.ZERO));
        stock.setAllocatedGi(posting ? total : BigDecimal.ZERO);
        stock.setAllocated(new BigDecimal("1000"));
        stock.setAvailable(BigDecimal.ZERO);
        Set<Long> ids = sources.stream().map(DoTransactionDTO::getId).collect(Collectors.toSet());
        Set<String> codes = sources.stream().map(DoTransactionDTO::getCode).collect(Collectors.toSet());
        Set<String> soCodes = orders.values().stream().map(SoHeaderDTO::getCode).collect(Collectors.toSet());
        Set<Long> lineIds = lines.stream().map(GiDoIssueLine::id).collect(Collectors.toSet());
        when(transactions.streamGiDoLines(137L, 100L)).thenAnswer(call -> lines.stream());
        when(sales.getDoLinesForReference(context, ids, codes)).thenReturn(sources);
        when(sales.getApprovedDoLinesForInventory(context, ids)).thenReturn(sources);
        when(sales.getSoHeadersByCodes(context, soCodes)).thenReturn(List.copyOf(orders.values()));
        when(allocations.findData(eq(137L), anySet(), eq(holds.keySet()), eq("SO"), anySet()))
                .thenAnswer(call -> holds.values().stream());
        when(allocations.findData(eq(137L), anySet(), eq(lineIds), eq("GI"), anySet()))
                .thenAnswer(call -> own.stream());
        when(sales.getDoHeadersByIds(eq(context), anySet())).thenAnswer(call -> {
            Set<Long> doHeaderIds = call.getArgument(1);
            return doHeaderIds.stream().map(id -> DoHeaderDTO.builder().id(id).isKeepStock(true).build()).toList();
        });
        return new ManySourceFixture(lines, sources, parents);
    }

    private void linkSo(String policy) {
        when(sales.getDoHeadersByIds(eq(context), anySet())).thenAnswer(call -> {
            Set<Long> ids = call.getArgument(1);
            return ids.stream().map(id -> DoHeaderDTO.builder().id(id)
                    .isKeepStock("AUTO".equals(policy)).build()).toList();
        });
        source.setRefId(300L);
        source.setRefCode("SO-001-1");
        source.setRefHeaderCode("SO-001");
        when(sales.getSoHeadersByCodes(context, Set.of("SO-001"))).thenReturn(List.of(
                SoHeaderDTO.builder().id(301L).code("SO-001").status(1).configs(Map.of("policy", policy)).build()));
    }

    private void reserve(String quantity) {
        so = hold(700L, "SO", 300L, 301L, quantity);
        stock.setAllocatedSo(new BigDecimal(quantity));
        stock.setAllocated(new BigDecimal(quantity));
        stock.setAvailable(BigDecimal.ZERO);
        when(allocations.findData(eq(137L), anySet(), eq(Set.of(300L)), eq(AllocationType.SO.getValue()), anySet()))
                .thenAnswer(call -> Stream.of(so));
    }

    private ItemWarehouseAllocation hold(Long id, String type, Long transactionId, Long headerId, String quantity) {
        return ItemWarehouseAllocation.builder().id(id).type(type).companyId(137L).transactionId(transactionId)
                .headerId(headerId).itemId(10L).siteId(20L).warehouseId(30L).itemWarehouseId(500L)
                .state("HOLD").status(1).reservedQuantity(new BigDecimal(quantity))
                .remainingQuantity(new BigDecimal(quantity)).executedQuantity(BigDecimal.ZERO).build();
    }

    private GiDoIssueLine line(Long id, String quantity) {
        return new GiDoIssueLine(id, 10L, 20L, 30L, null, 200L, "DO-001-1", "DO-001", "PCS", new BigDecimal(quantity));
    }

    private void assertError(String code, Object... details) {
        assertThatThrownBy(() -> service.validateDoReference(context, header))
                .isInstanceOfSatisfying(BusinessException.class,
                failure -> {
                    assertThat(failure.getCode()).isEqualTo(code);
                    if (details.length > 0) {
                        assertThat(List.of(failure.getArgs())).contains(details);
                    }
                });
    }
}
