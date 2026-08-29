package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TransferCalculationHandlerCostTest {

    @Test
    void mergeExistingTargetLotPreservesTotalInventoryValue() {
        LotMasterDTO target = new LotMasterDTO();
        target.setAvailable(new BigDecimal("10"));
        target.setQuantity(new BigDecimal("10"));
        target.setUnitCost(new BigDecimal("200"));
        target.setTotalAmount(new BigDecimal("2000"));

        TransferCalculationHandler.mergeLot(target, new BigDecimal("10"), new BigDecimal("100"));

        assertThat(target.getAvailable()).isEqualByComparingTo("20");
        assertThat(target.getQuantity()).isEqualByComparingTo("20");
        assertThat(target.getTotalAmount()).isEqualByComparingTo("3000");
        assertThat(target.getUnitCost()).isEqualByComparingTo("150");
    }

    @Test
    void threeSourceLotsUpdateItemSitesOnceWithWeightedTransferCost() {
        String sourceKey = new CalculationBusiness.ItemSiteKey("EA", 100L, 10L).toKey();
        String targetKey = new CalculationBusiness.ItemSiteKey("EA", 100L, 20L).toKey();
        ItemSiteDTO source = itemSite(10L, "100", "250");
        ItemSiteDTO target = itemSite(20L, "20", "400");
        Map<String, ItemSiteDTO> sites = new LinkedHashMap<>();
        sites.put(sourceKey, source);
        sites.put(targetKey, target);
        List<ItemSiteHistoryDTO> histories = new ArrayList<>();

        TransferCalculationHandler.SiteTransferAccumulator transfer =
                new TransferCalculationHandler.SiteTransferAccumulator("FIFO", null);
        transfer.add(new BigDecimal("10"), new BigDecimal("100"));
        transfer.add(new BigDecimal("15"), new BigDecimal("200"));
        transfer.add(new BigDecimal("25"), new BigDecimal("300"));
        Map<TransferCalculationHandler.SiteTransferKey,
                TransferCalculationHandler.SiteTransferAccumulator> transfers = Map.of(
                new TransferCalculationHandler.SiteTransferKey(sourceKey, targetKey, 99L),
                transfer);

        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(1L);
        header.setCode("TRF-1");
        header.setTransaction("TRANSFER");
        TransferCalculationHandler.processItemSiteTransfers(
                RequestContext.of(1L, "test"), header, transfers, sites, histories);

        // 50 đơn vị, tổng giá trị 11.500 => giá điều chuyển bình quân 230.
        assertThat(transfer.quantity()).isEqualByComparingTo("50");
        assertThat(transfer.weightedUnitCost()).isEqualByComparingTo("230");
        assertThat(source.getAvailable()).isEqualByComparingTo("50");
        assertThat(source.getAverageCost()).isEqualByComparingTo("250");
        // Đích mở đầu 20 * 400, nhận 50 * 230 => WAC = 19.500 / 70.
        assertThat(target.getAvailable()).isEqualByComparingTo("70");
        assertThat(target.getAverageCost())
                .isEqualByComparingTo("278.5714285714285714285714285714286");
        assertThat(histories).hasSize(2);
        assertThat(histories).allSatisfy(history ->
                assertThat(history.getTransactionIds()).containsExactly(99L));
        assertThat(histories).extracting(ItemSiteHistoryDTO::getQuantity)
                .allSatisfy(quantity -> assertThat(quantity).isEqualByComparingTo("50"));
    }

    private ItemSiteDTO itemSite(Long siteId, String available, String averageCost) {
        ItemSiteDTO site = new ItemSiteDTO();
        site.setId(siteId + 1000L);
        site.setItemId(100L);
        site.setSiteId(siteId);
        site.setUnit("EA");
        site.setAvailable(new BigDecimal(available));
        site.setAverageCost(new BigDecimal(averageCost));
        site.setStandardCost(new BigDecimal(averageCost));
        return site;
    }
}
