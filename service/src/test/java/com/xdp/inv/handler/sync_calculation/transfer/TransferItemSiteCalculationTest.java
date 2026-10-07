package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TransferItemSiteCalculationTest {

    @Test
    void processesMultipleLinesSequentiallyWithoutCountingPreviousLineAgain() {
        String sourceKey = StringUtils.buildMultiKey("EA", 1L, 10L);
        String targetKey = StringUtils.buildMultiKey("EA", 1L, 20L);

        Map<String, ItemSiteDTO> itemSites = new HashMap<>();
        itemSites.put(sourceKey, itemSite(100, 4));
        itemSites.put(targetKey, itemSite(20, 2));

        Map<String, BigDecimal> sourceQuantities = new HashMap<>();
        Map<String, BigDecimal> targetQuantities = new HashMap<>();
        List<ItemSiteHistoryDTO> histories = new ArrayList<>();

        processLine(
                sourceKey,
                targetKey,
                "5",
                sourceQuantities,
                targetQuantities,
                itemSites,
                histories
        );
        processLine(
                sourceKey,
                targetKey,
                "3",
                sourceQuantities,
                targetQuantities,
                itemSites,
                histories
        );

        assertEquals(new BigDecimal("92"), itemSites.get(sourceKey).getAvailable());
        assertEquals(new BigDecimal("28"), itemSites.get(targetKey).getAvailable());
        assertEquals(4, histories.size());
    }

    private void processLine(
            String sourceKey,
            String targetKey,
            String quantity,
            Map<String, BigDecimal> sourceQuantities,
            Map<String, BigDecimal> targetQuantities,
            Map<String, ItemSiteDTO> itemSites,
            List<ItemSiteHistoryDTO> histories
    ) {
        BigDecimal transferQuantity = new BigDecimal(quantity);
        sourceQuantities.put(sourceKey, transferQuantity);
        targetQuantities.put(targetKey, transferQuantity);

        CalculationBusiness.processItemSiteForTransfer(
                RequestContext.builder().companyId(1L).build(),
                sourceKey,
                targetKey,
                InvHeaderDTO.builder().id(99L).code("TRN-99").build(),
                sourceQuantities,
                targetQuantities,
                itemSites,
                histories,
                new BigDecimal("4"),
                null,
                null,
                null
        );
    }

    private ItemSiteDTO itemSite(
            long available,
            long averageCost
    ) {
        return ItemSiteDTO.builder()
                .available(BigDecimal.valueOf(available))
                .averageCost(BigDecimal.valueOf(averageCost))
                .standardCost(BigDecimal.valueOf(averageCost))
                .build();
    }
}
