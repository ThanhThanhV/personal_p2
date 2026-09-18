package com.xdp.inv.service;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LotServiceStorageMatchTest {

    @Test
    void expiryBoundaryIsExclusiveAndNullMeansNoExpiry() {
        Instant businessTime = Instant.parse("2026-09-16T08:00:00Z");

        assertTrue(LotService.isNotExpired(null, businessTime));
        assertTrue(LotService.isNotExpired(
                Instant.parse("2026-09-16T08:00:01Z"), businessTime));
        assertFalse(LotService.isNotExpired(businessTime, businessTime));
        assertFalse(LotService.isNotExpired(
                Instant.parse("2026-09-16T07:59:59Z"), businessTime));
    }

    @Test
    void expiryIsEnforcedOnlyForOutboundAndTransfer() {
        assertTrue(LotService.requiresUnexpiredLot("GI"));
        assertTrue(LotService.requiresUnexpiredLot("GI-SO"));
        assertTrue(LotService.requiresUnexpiredLot("TRANSFER"));
        assertFalse(LotService.requiresUnexpiredLot("GR"));
        assertFalse(LotService.requiresUnexpiredLot("GI-RET"));
        assertFalse(LotService.requiresUnexpiredLot("ADJ-OUT"));
    }

    @Test
    void selectedLocationOnlyMatchesLotAtThatExactLocation() {
        InvTransactionDTO transaction = transaction(10L);

        assertTrue(LotService.matchesStorage(lot(10L), transaction));
        assertFalse(LotService.matchesStorage(lot(20L), transaction));
        assertFalse(LotService.matchesStorage(lot(null), transaction));
    }

    @Test
    void warehouseLevelTransactionDoesNotMatchLocatedLot() {
        InvTransactionDTO transaction = transaction(null);

        assertTrue(LotService.matchesStorage(lot(null), transaction));
        assertFalse(LotService.matchesStorage(lot(10L), transaction));
    }

    @Test
    void sameLocationIsNotEnoughWhenWarehouseDiffers() {
        InvTransactionDTO transaction = transaction(10L);
        LotMasterDTO lot = lot(10L);
        lot.setWarehouseId(999L);

        assertFalse(LotService.matchesStorage(lot, transaction));
    }

    @Test
    void selectedLotMustMatchBothIdAndCodeWhenProvided() {
        InvTransactionDTO transaction = transaction(10L);
        transaction.setLotId(100L);
        transaction.setLotCode("LOT-A");

        LotMasterDTO selected = lot(10L);
        selected.setId(100L);
        selected.setCode("lot-a");
        LotMasterDTO wrongId = lot(10L);
        wrongId.setId(200L);
        wrongId.setCode("LOT-A");
        LotMasterDTO wrongCode = lot(10L);
        wrongCode.setId(100L);
        wrongCode.setCode("LOT-B");

        assertTrue(LotService.matchesSelectedLot(selected, transaction));
        assertFalse(LotService.matchesSelectedLot(wrongId, transaction));
        assertFalse(LotService.matchesSelectedLot(wrongCode, transaction));
        assertTrue(LotService.restrictToSelectedLot("LOT"));
        assertTrue(LotService.restrictToSelectedLot("MANUAL_SPECIFIC_COST"));
        assertFalse(LotService.restrictToSelectedLot("FIFO"));
        assertFalse(LotService.restrictToSelectedLot("LIFO"));
        assertFalse(LotService.restrictToSelectedLot("FEFO"));
    }

    @Test
    void manualSpecificCostUsesCustomCostAndFallsBackToLotCostWhenOmitted() {
        InvTransactionDTO transaction = transaction(10L);
        transaction.setUnitCost(new BigDecimal("99.50"));
        LotMasterDTO lot = lot(10L);
        lot.setUnitCost(new BigDecimal("15"));

        org.assertj.core.api.Assertions.assertThat(LotService.resolveIssueCost(
                        transaction, lot, "MANUAL_SPECIFIC_COST", lot.getUnitCost()))
                .isEqualByComparingTo("99.50");

        transaction.setUnitCost(null);
        org.assertj.core.api.Assertions.assertThat(LotService.resolveIssueCost(
                        transaction, lot, "MANUAL_SPECIFIC_COST", lot.getUnitCost()))
                .isEqualByComparingTo("15");

        org.assertj.core.api.Assertions.assertThat(LotService.resolveSelectedLotIssueCost(
                        "MANUAL_SPECIFIC_COST", new BigDecimal("88"), lot.getUnitCost()))
                .isEqualByComparingTo("88");
        org.assertj.core.api.Assertions.assertThat(LotService.resolveSelectedLotIssueCost(
                        "MANUAL_SPECIFIC_COST", null, lot.getUnitCost()))
                .isEqualByComparingTo("15");
        org.assertj.core.api.Assertions.assertThat(LotService.resolveSelectedLotIssueCost(
                        "MANUAL_SPECIFIC_COST", BigDecimal.ZERO, lot.getUnitCost()))
                .isEqualByComparingTo("15");

        transaction.setUnitCost(null);
        LotService.updateManualSpecificCostRollup(
                transaction, "MANUAL_SPECIFIC_COST",
                new BigDecimal("120"), new BigDecimal("20"), new BigDecimal("2"));
        org.assertj.core.api.Assertions.assertThat(transaction.getUnitCost()).isEqualByComparingTo("60");
        org.assertj.core.api.Assertions.assertThat(transaction.getTotalAmount()).isEqualByComparingTo("120");
        org.assertj.core.api.Assertions.assertThat(transaction.getCostVarianceAmount()).isEqualByComparingTo("100");
    }

    @Test
    void noCostAndZeroStandardCostNeverFallBackToLotCost() {
        LotMasterDTO lot = lot(10L);
        lot.setUnitCost(new BigDecimal("125"));
        ItemSiteDTO site = new ItemSiteDTO();
        site.setAverageCost(new BigDecimal("110"));
        site.setStandardCost(BigDecimal.ZERO);

        org.assertj.core.api.Assertions.assertThat(
                LotService.getPriceForNormal(lot, site, "NO_COST"))
                .isEqualByComparingTo(BigDecimal.ZERO);
        org.assertj.core.api.Assertions.assertThat(
                LotService.getPriceForNormal(lot, site, "STANDARD_COST"))
                .isEqualByComparingTo(BigDecimal.ZERO);
        org.assertj.core.api.Assertions.assertThat(
                LotService.getPriceForNormal(lot, site, "STANDARD_COST"))
                .isEqualByComparingTo(BigDecimal.ZERO);
        org.assertj.core.api.Assertions.assertThat(lot.getUnitCost())
                .isEqualByComparingTo("125");
    }

    @Test
    void averageUsesSiteCostForNormalIssueAndOriginalLotCostForReturn() {
        LotMasterDTO lot = lot(10L);
        lot.setUnitCost(new BigDecimal("15.25"));
        ItemSiteDTO site = new ItemSiteDTO();
        site.setAverageCost(new BigDecimal("12.50"));

        org.assertj.core.api.Assertions.assertThat(
                LotService.getPriceForNormal(lot, site, "MOVING_AVERAGE"))
                .isEqualByComparingTo("12.50");
        org.assertj.core.api.Assertions.assertThat(
                LotService.getPriceForReturn(lot, site, "MOVING_AVERAGE"))
                .isEqualByComparingTo("15.25");
        org.assertj.core.api.Assertions.assertThat(
                LotService.getPriceForNormal(lot, site, "MOVING_AVERAGE"))
                .isEqualByComparingTo("12.50");
        org.assertj.core.api.Assertions.assertThat(
                LotService.getPriceForReturn(lot, site, "MOVING_AVERAGE"))
                .isEqualByComparingTo("15.25");
        assertTrue(LotService.usesOriginalLotCost("GI-RET"));
        assertFalse(LotService.usesOriginalLotCost("GI-SO"));
        assertFalse(LotService.usesOriginalLotCost("SI"));
    }

    @Test
    void normalIssueUsesTheConfiguredCostSourceForEveryOldMethod() {
        LotMasterDTO lot = lot(10L);
        lot.setUnitCost(new BigDecimal("15"));
        ItemSiteDTO site = new ItemSiteDTO();
        site.setAverageCost(new BigDecimal("12"));
        site.setStandardCost(new BigDecimal("20"));

        org.assertj.core.api.Assertions.assertThat(LotService.getPriceForNormal(lot, site, "MOVING_AVERAGE"))
                .isEqualByComparingTo("12");
        org.assertj.core.api.Assertions.assertThat(LotService.getPriceForNormal(lot, site, "STANDARD_COST"))
                .isEqualByComparingTo("20");
        org.assertj.core.api.Assertions.assertThat(LotService.getPriceForNormal(lot, site, "STANDARD_COST"))
                .isEqualByComparingTo("20");
        org.assertj.core.api.Assertions.assertThat(LotService.getPriceForReturn(lot, site, "STANDARD_COST"))
                .isEqualByComparingTo("20");
        org.assertj.core.api.Assertions.assertThat(LotService.getPriceForReturn(lot, site, "STANDARD_COST"))
                .isEqualByComparingTo("20");
        org.assertj.core.api.Assertions.assertThat(LotService.getPriceForNormal(lot, site, "NO_COST"))
                .isEqualByComparingTo("0");
        for (String method : List.of("FIFO", "LIFO", "FEFO", "LOT")) {
            org.assertj.core.api.Assertions.assertThat(LotService.getPriceForNormal(lot, site, method))
                    .as(method)
                    .isEqualByComparingTo("15");
        }
    }

    @Test
    void issueComparatorsAreStableAndUseBusinessDates() {
        Instant first = Instant.parse("2026-08-01T00:00:00Z");
        Instant second = Instant.parse("2026-08-02T00:00:00Z");
        LotMasterDTO older = datedLot(1L, first, first, second);
        LotMasterDTO newerEarlierExpiry = datedLot(2L, second, second, first);

        List<LotMasterDTO> fifo = new ArrayList<>(List.of(newerEarlierExpiry, older));
        fifo.sort(LotService.issueComparator("FIFO"));
        org.assertj.core.api.Assertions.assertThat(fifo).extracting(LotMasterDTO::getId)
                .containsExactly(1L, 2L);

        List<LotMasterDTO> lifo = new ArrayList<>(List.of(older, newerEarlierExpiry));
        lifo.sort(LotService.issueComparator("LIFO"));
        org.assertj.core.api.Assertions.assertThat(lifo).extracting(LotMasterDTO::getId)
                .containsExactly(2L, 1L);

        List<LotMasterDTO> fefo = new ArrayList<>(List.of(older, newerEarlierExpiry));
        fefo.sort(LotService.issueComparator("FEFO"));
        org.assertj.core.api.Assertions.assertThat(fefo).extracting(LotMasterDTO::getId)
                .containsExactly(2L, 1L);

        List<LotMasterDTO> standardCost = new ArrayList<>(List.of(newerEarlierExpiry, older));
        standardCost.sort(LotService.issueComparator(" standard_cost "));
        org.assertj.core.api.Assertions.assertThat(standardCost).extracting(LotMasterDTO::getId)
                .containsExactly(1L, 2L);
    }

    @Test
    void specifiedLotResolutionPrefersIdAndOnlyFallsBackToCodeForLegacyPayload() {
        LotMasterDTO current = lot(10L);
        current.setId(101L);
        current.setCode("LOT-01");

        LotMasterDTO sameIdDifferentCode = new LotMasterDTO();
        sameIdDifferentCode.setId(101L);
        sameIdDifferentCode.setCode("OLD-CODE");
        org.assertj.core.api.Assertions.assertThat(
                LotService.matchesInputLot(current, sameIdDifferentCode)).isTrue();

        LotMasterDTO differentIdSameCode = new LotMasterDTO();
        differentIdSameCode.setId(202L);
        differentIdSameCode.setCode("LOT-01");
        org.assertj.core.api.Assertions.assertThat(
                LotService.matchesInputLot(current, differentIdSameCode)).isFalse();

        LotMasterDTO legacyByCode = new LotMasterDTO();
        legacyByCode.setCode("lot-01");
        org.assertj.core.api.Assertions.assertThat(
                LotService.matchesInputLot(current, legacyByCode)).isTrue();
    }

    @Test
    void specifiedLotsMustCoverTheWholeTransactionQuantity() {
        org.assertj.core.api.Assertions.assertThat(
                LotService.isSelectedLotQuantityInsufficient(
                        new BigDecimal("7"), new BigDecimal("10"))).isTrue();
        org.assertj.core.api.Assertions.assertThat(
                LotService.isSelectedLotQuantityInsufficient(
                        new BigDecimal("10"), new BigDecimal("10"))).isFalse();
    }

    private InvTransactionDTO transaction(Long locationId) {
        return InvTransactionDTO.builder()
                .itemId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(locationId)
                .build();
    }

    private LotMasterDTO lot(Long locationId) {
        return LotMasterDTO.builder()
                .itemId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(locationId)
                .build();
    }

    private LotMasterDTO datedLot(Long id, Instant receiverDate, Instant createDate, Instant expiredDate) {
        LotMasterDTO lot = lot(10L);
        lot.setId(id);
        lot.setReceiverDate(receiverDate);
        lot.setCreateDate(createDate);
        lot.setExpiredDate(expiredDate);
        return lot;
    }
}
