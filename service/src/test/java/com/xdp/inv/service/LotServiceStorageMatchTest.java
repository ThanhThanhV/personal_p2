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
                LotService.getPriceForNormal(lot, site, "SC"))
                .isEqualByComparingTo(BigDecimal.ZERO);
        org.assertj.core.api.Assertions.assertThat(lot.getUnitCost())
                .isEqualByComparingTo("125");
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
