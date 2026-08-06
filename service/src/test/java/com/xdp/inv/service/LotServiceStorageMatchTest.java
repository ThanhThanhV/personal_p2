package com.xdp.inv.service;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;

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
}
