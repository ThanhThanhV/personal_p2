package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CalculationBusinessAverageCostTest {

    private static final String UNIT = "KG";
    private static final Long ITEM_ID = 572976677949696L;
    private static final Long SITE_ID = 656148975712000L;

    @Test
    void calculatesWacFromOnHandInsteadOfAllocatedAvailable() {
        String key = CalculationBusiness.buildKeyItemSite(false, transaction("0", "0"));
        ItemSiteDTO itemSite = ItemSiteDTO.builder()
                .itemId(ITEM_ID)
                .siteId(SITE_ID)
                .unit(UNIT)
                // 0.005 is allocated, but the physical opening stock remains 0.100.
                .available(new BigDecimal("0.095"))
                .averageCost(new BigDecimal("45000"))
                .standardCost(new BigDecimal("45000"))
                .build();

        Map<String, ItemSiteDTO> itemSites = new HashMap<>(Map.of(key, itemSite));
        Map<String, String> pricingMethods = Map.of(key, ApplicationConstants.PricingMethod.AVERAGE.name());
        BigDecimal onHand = new BigDecimal("0.100");

        onHand = receive(key, itemSites, pricingMethods, onHand, "0.100", "70000");
        assertThat(itemSite.getAverageCost()).isEqualByComparingTo("57500");

        onHand = receive(key, itemSites, pricingMethods, onHand, "0.100", "70000");
        onHand = receive(key, itemSites, pricingMethods, onHand, "0.100", "55000");
        onHand = receive(key, itemSites, pricingMethods, onHand, "0.100", "55000");
        onHand = receive(key, itemSites, pricingMethods, onHand, "0.200", "55000");

        assertThat(onHand).isEqualByComparingTo("0.700");
        // The existing 0.005 allocation remains reserved; receipts increase both balances.
        assertThat(itemSite.getAvailable()).isEqualByComparingTo("0.695");
        assertThat(itemSite.getAverageCost())
                .isEqualByComparingTo("57857.14285714285714285714285714286");
        assertThat(itemSite.getAverageCost().multiply(onHand)).isEqualByComparingTo("40500.000000000000000000000000000002");
    }

    private BigDecimal receive(
            String key,
            Map<String, ItemSiteDTO> itemSites,
            Map<String, String> pricingMethods,
            BigDecimal oldOnHand,
            String quantity,
            String unitCost
    ) {
        InvTransactionDTO transaction = transaction(quantity, unitCost);
        BigDecimal newOnHand = oldOnHand.add(transaction.getQuantity());
        BigDecimal newAvailable = itemSites.get(key).getAvailable().add(transaction.getQuantity());

        CalculationBusiness.processItemSiteForGR(
                null,
                InvHeaderDTO.builder().transaction("GR").type("GR-PO").build(),
                key,
                itemSites,
                Map.of(key, newAvailable),
                Map.of(key, newOnHand),
                pricingMethods,
                Map.of(key, transaction),
                List.of(transaction),
                new ArrayList<>()
        );
        return newOnHand;
    }

    private static InvTransactionDTO transaction(String quantity, String unitCost) {
        BigDecimal qty = new BigDecimal(quantity);
        BigDecimal cost = new BigDecimal(unitCost);
        return InvTransactionDTO.builder()
                .id(1L)
                .itemId(ITEM_ID)
                .siteId(SITE_ID)
                .unit(UNIT)
                .quantity(qty)
                .unitCost(cost)
                .standardCost(cost)
                .totalAmount(qty.multiply(cost))
                .build();
    }
}
