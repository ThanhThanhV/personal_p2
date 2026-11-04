package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
import org.junit.jupiter.api.Test;
import com.xdp.lib.exceptions.BusinessException;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CalculationBusinessWacTest {

    private static final String KEY = new CalculationBusiness.ItemSiteKey("KG", 500L, 100L).toKey();
    private final RequestContext context = RequestContext.of(10L, "test-user");
    private final InvHeaderDTO header = adjustmentHeader();

    @Test
    void receiptUsesExactWeightedAverageWithoutRounding() {
        ItemSiteDTO site = site("10", "100");
        InvTransactionDTO receipt = transaction(1L, "10", "300", "3000");

        CalculationBusiness.processItemSiteForGR(context, header, KEY,
                new HashMap<>(Map.of(KEY, site)), Map.of(), Map.of(), Map.of(KEY, receipt),
                List.of(receipt), new ArrayList<>());

        assertThat(site.getAvailable()).isEqualByComparingTo("20");
        assertThat(site.getAverageCost()).isEqualByComparingTo("200");
    }

    @Test
    void noCostReceiptStillMaintainsRealtimeAverageCost() {
        ItemSiteDTO site = site("10", "100");
        InvTransactionDTO receipt = transaction(11L, "10", "300", "3000");

        CalculationBusiness.processItemSiteForGR(context, header, KEY,
                new HashMap<>(Map.of(KEY, site)), Map.of(), Map.of(KEY, "NO_COST"),
                Map.of(KEY, receipt), List.of(receipt), new ArrayList<>());

        assertThat(site.getAvailable()).isEqualByComparingTo("20");
        assertThat(site.getAverageCost()).isEqualByComparingTo("200");
        assertThat(site.getStandardCost()).isEqualByComparingTo("0");
    }

    @Test
    void standardCostReceiptMaintainsWacButKeepsConfiguredStandardCost() {
        ItemSiteDTO site = site("10", "100");
        InvTransactionDTO receipt = transaction(13L, "10", "300", "3000");
        receipt.setStandardCost(new BigDecimal("80"));

        CalculationBusiness.processItemSiteForGR(context, header, KEY,
                new HashMap<>(Map.of(KEY, site)), Map.of(), Map.of(KEY, "STANDARD_COST"),
                Map.of(KEY, receipt), List.of(receipt), new ArrayList<>());

        assertThat(site.getAvailable()).isEqualByComparingTo("20");
        assertThat(site.getAverageCost()).isEqualByComparingTo("200");
        assertThat(site.getStandardCost()).isEqualByComparingTo("80");
    }

    @Test
    void normalIssueKeepsAverageCostAndOnlyReducesQuantity() {
        ItemSiteDTO site = site("20", "200");
        InvTransactionDTO issue = transaction(2L, "5", "200", "1000");

        CalculationBusiness.processItemSiteForGI(context, KEY, header,
                new HashMap<>(Map.of(KEY, site)), Map.of(), Map.of(), Map.of(KEY, issue),
                List.of(issue), new ArrayList<>(), InvTransactionDTO::getQuantity,
                InvTransactionDTO::getUnitCost, InvTransactionDTO::getStandardCost,
                InvTransactionDTO::getId);

        assertThat(site.getAvailable()).isEqualByComparingTo("15");
        assertThat(site.getAverageCost()).isEqualByComparingTo("200");
    }

    @Test
    void standardCostIssuePreservesExistingSitePriceAndTransactionSnapshot() {
        ItemSiteDTO site = site("20", "200");
        site.setStandardCost(new BigDecimal("80"));
        InvTransactionDTO issue = transaction(23L, "5", "200", "1000");
        issue.setPricingMethod("STANDARD_COST");
        issue.setStandardCost(new BigDecimal("70"));
        List<ItemSiteHistoryDTO> histories = new ArrayList<>();

        // Giá chuẩn của layer xuất có thể khác giá chuẩn tại site; GI không được ghi đè hai đường giá.
        ItemSiteDTO result = CalculationBusiness.processItemSiteForGI(context, KEY, header,
                new HashMap<>(Map.of(KEY, site)), Map.of(), Map.of(KEY, "STANDARD_COST"), Map.of(KEY, issue),
                List.of(issue), histories, InvTransactionDTO::getQuantity, InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getStandardCost, InvTransactionDTO::getId);

        assertThat(result).isSameAs(site);
        assertThat(site.getAvailable()).isEqualByComparingTo("15");
        assertThat(site.getAverageCost()).isEqualByComparingTo("200");
        assertThat(site.getStandardCost()).isEqualByComparingTo("80");
        assertThat(site.getLastCost()).isEqualByComparingTo("200");
        assertThat(issue.getStandardCost()).isEqualByComparingTo("70");
        assertThat(issue.getUnitCost()).isEqualByComparingTo("200");
        assertThat(issue.getTotalAmount()).isEqualByComparingTo("1000");
        assertThat(histories).singleElement().satisfies(history -> {
            assertThat(history.getAvailable()).isEqualByComparingTo("15");
            assertThat(history.getStandardCost()).isEqualByComparingTo("80");
            assertThat(history.getTransactionIds()).containsExactly(23L);
        });
    }

    @Test
    void issueCannotWriteNegativeItemSiteOrHistory() {
        ItemSiteDTO site = site("2", "200");
        InvTransactionDTO issue = transaction(22L, "3", "200", "600");

        assertThatThrownBy(() -> CalculationBusiness.processItemSiteForGI(context, KEY, header,
                new HashMap<>(Map.of(KEY, site)), Map.of(), Map.of(), Map.of(KEY, issue),
                List.of(issue), new ArrayList<>(), InvTransactionDTO::getQuantity,
                InvTransactionDTO::getUnitCost, InvTransactionDTO::getStandardCost,
                InvTransactionDTO::getId))
                .isInstanceOf(BusinessException.class);

        assertThat(site.getAvailable()).isEqualByComparingTo("2");
    }

    @Test
    void quantityAndCostAdjustmentUsesExactInventoryValue() {
        ItemSiteDTO site = site("20", "200");
        InvTransactionDTO increase = transaction(3L, "5", "400", "2000");
        Map<String, ItemSiteDTO> sites = new HashMap<>(Map.of(KEY, site));

        CalculationBusiness.processItemSiteForAdjust(context, header, KEY, sites, Map.of(), Map.of(),
                Map.of(KEY, increase), List.of(increase), new ArrayList<>(), true,
                InvTransactionDTO::getQuantity, InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getTotalAmount, InvTransactionDTO::getStandardCost,
                InvTransactionDTO::getId);

        assertThat(site.getAvailable()).isEqualByComparingTo("25");
        assertThat(site.getAverageCost()).isEqualByComparingTo("240");

        InvTransactionDTO decrease = transaction(4L, "5", "240", "1200");
        CalculationBusiness.processItemSiteForAdjust(context, header, KEY, sites, Map.of(), Map.of(),
                Map.of(KEY, decrease), List.of(decrease), new ArrayList<>(), false,
                InvTransactionDTO::getQuantity, InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getTotalAmount, InvTransactionDTO::getStandardCost,
                InvTransactionDTO::getId);

        assertThat(site.getAvailable()).isEqualByComparingTo("20");
        assertThat(site.getAverageCost()).isEqualByComparingTo("240");
    }

    @Test
    void noCostAdjustmentStillMaintainsRealtimeAverageCost() {
        ItemSiteDTO site = site("20", "200");
        InvTransactionDTO increase = transaction(12L, "5", "400", "2000");

        CalculationBusiness.processItemSiteForAdjust(
                context, header, KEY, new HashMap<>(Map.of(KEY, site)), Map.of(),
                Map.of(KEY, "NO_COST"), Map.of(KEY, increase), List.of(increase),
                new ArrayList<>(), true, InvTransactionDTO::getQuantity,
                InvTransactionDTO::getUnitCost, InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getTotalAmount,
                InvTransactionDTO::getStandardCost, InvTransactionDTO::getId
        );

        assertThat(site.getAvailable()).isEqualByComparingTo("25");
        assertThat(site.getAverageCost()).isEqualByComparingTo("240");
        assertThat(site.getStandardCost()).isEqualByComparingTo("0");
    }

    @Test
    void standardCostAdjustmentOutUsesActualLotCostForWacAndKeepsStandardCost() {
        ItemSiteDTO site = site("20", "200");
        site.setStandardCost(new BigDecimal("80"));
        InvTransactionDTO decrease = transaction(14L, "5", "200", "1000");
        decrease.setStandardCost(new BigDecimal("80"));

        CalculationBusiness.processItemSiteForAdjust(
                context, header, KEY, new HashMap<>(Map.of(KEY, site)), Map.of(),
                Map.of(KEY, "STANDARD_COST"), Map.of(KEY, decrease), List.of(decrease),
                new ArrayList<>(), false, InvTransactionDTO::getQuantity,
                InvTransactionDTO::getUnitCost, ignored -> new BigDecimal("200"),
                InvTransactionDTO::getTotalAmount, InvTransactionDTO::getStandardCost,
                InvTransactionDTO::getId
        );

        assertThat(site.getAvailable()).isEqualByComparingTo("15");
        assertThat(site.getAverageCost()).isEqualByComparingTo("200");
        assertThat(site.getStandardCost()).isEqualByComparingTo("80");
    }

    @Test
    void standardCostAdjustmentInUsesActualCostForWacButStandardCostForValuation() {
        ItemSiteDTO site = site("20", "200");
        site.setStandardCost(new BigDecimal("80"));
        InvTransactionDTO increase = transaction(15L, "5", "400", "2000");
        increase.setPricingMethod("STANDARD_COST");
        increase.setStandardCost(new BigDecimal("80"));

        CalculationBusiness.processItemSiteForAdjust(
                context, header, KEY, new HashMap<>(Map.of(KEY, site)), Map.of(),
                Map.of(KEY, "STANDARD_COST"), Map.of(KEY, increase), List.of(increase),
                new ArrayList<>(), true, InvTransactionDTO::getQuantity,
                InvTransactionDTO::getUnitCost, ignored -> new BigDecimal("400"),
                InvTransactionDTO::getTotalAmount, InvTransactionDTO::getStandardCost,
                InvTransactionDTO::getId
        );

        assertThat(site.getAvailable()).isEqualByComparingTo("25");
        assertThat(site.getAverageCost()).isEqualByComparingTo("240");
        assertThat(site.getLastCost()).isEqualByComparingTo("400");
        assertThat(site.getStandardCost()).isEqualByComparingTo("80");
    }

    @Test
    void manualSpecificCostAdjustmentOutReducesWacByOriginalLotCost() {
        ItemSiteDTO site = site("20", "200");
        InvTransactionDTO decrease = transaction(17L, "5", "500", "2500");
        decrease.setPricingMethod("MANUAL_SPECIFIC_COST");

        CalculationBusiness.processItemSiteForAdjust(
                context, header, KEY, new HashMap<>(Map.of(KEY, site)), Map.of(),
                Map.of(KEY, "MANUAL_SPECIFIC_COST"), Map.of(KEY, decrease), List.of(decrease),
                new ArrayList<>(), false, InvTransactionDTO::getQuantity,
                InvTransactionDTO::getUnitCost, ignored -> new BigDecimal("200"),
                InvTransactionDTO::getTotalAmount, InvTransactionDTO::getStandardCost,
                InvTransactionDTO::getId
        );

        assertThat(site.getAvailable()).isEqualByComparingTo("15");
        assertThat(site.getAverageCost()).isEqualByComparingTo("200");
    }

    @Test
    void manualSpecificCostAdjustmentInStillUsesActualReceiptCost() {
        ItemSiteDTO site = site("20", "200");
        InvTransactionDTO increase = transaction(18L, "5", "500", "2500");
        increase.setPricingMethod("MANUAL_SPECIFIC_COST");

        CalculationBusiness.processItemSiteForAdjust(
                context, header, KEY, new HashMap<>(Map.of(KEY, site)), Map.of(),
                Map.of(KEY, "MANUAL_SPECIFIC_COST"), Map.of(KEY, increase), List.of(increase),
                new ArrayList<>(), true, InvTransactionDTO::getQuantity,
                InvTransactionDTO::getUnitCost, ignored -> new BigDecimal("200"),
                InvTransactionDTO::getTotalAmount, InvTransactionDTO::getStandardCost,
                InvTransactionDTO::getId
        );

        assertThat(site.getAvailable()).isEqualByComparingTo("25");
        assertThat(site.getAverageCost()).isEqualByComparingTo("260");
        assertThat(site.getLastCost()).isEqualByComparingTo("500");
    }

    @Test
    void validatingStandardCostSnapshotDoesNotOverwriteActualCost() {
        InvTransactionDTO transaction = transaction(16L, "2", "1000", "2000");
        transaction.setBaseQuantity(new BigDecimal("20"));
        transaction.setPricingMethod("STANDARD_COST");
        transaction.setStandardCost(new BigDecimal("80"));

        CalculationBusiness.validateStandardCostSnapshot(transaction);

        assertThat(transaction.getUnitCost()).isEqualByComparingTo("1000");
        assertThat(transaction.getTotalAmount()).isEqualByComparingTo("2000");
    }

    @Test
    void standardCostTransferMaintainsTargetWacAndKeepsConfiguredStandardCost() {
        String targetKey = new CalculationBusiness.ItemSiteKey("KG", 500L, 200L).toKey();
        ItemSiteDTO source = site("10", "100");
        source.setStandardCost(new BigDecimal("80"));
        ItemSiteDTO target = site("10", "200");
        target.setSiteId(200L);
        target.setStandardCost(new BigDecimal("80"));
        Map<String, ItemSiteDTO> sites = new HashMap<>(Map.of(KEY, source, targetKey, target));
        List<ItemSiteHistoryDTO> histories = new ArrayList<>();

        CalculationBusiness.processItemSiteForTransfer(
                context, KEY, targetKey, header,
                Map.of(KEY, new BigDecimal("5")),
                Map.of(targetKey, new BigDecimal("5")),
                sites, histories, new BigDecimal("100"),
                "STANDARD_COST", new BigDecimal("80"), 16L
        );

        assertThat(source.getAvailable()).isEqualByComparingTo("5");
        assertThat(source.getStandardCost()).isEqualByComparingTo("80");
        assertThat(target.getAvailable()).isEqualByComparingTo("15");
        assertThat(target.getAverageCost())
                .isEqualByComparingTo("166.6666666666666666666666666666667");
        assertThat(target.getStandardCost()).isEqualByComparingTo("80");
        assertThat(histories).allSatisfy(history ->
                assertThat(history.getTransactionIds()).containsExactly(16L));
    }

    @Test
    void transferRejectsNegativeSourceItemSite() {
        String targetKey = new CalculationBusiness.ItemSiteKey("KG", 500L, 200L).toKey();
        ItemSiteDTO source = site("2", "100");
        ItemSiteDTO target = site("0", "100");
        target.setSiteId(200L);
        Map<String, ItemSiteDTO> sites = new HashMap<>(Map.of(KEY, source, targetKey, target));

        assertThatThrownBy(() -> CalculationBusiness.processItemSiteForTransfer(
                context, KEY, targetKey, header,
                Map.of(KEY, new BigDecimal("5")),
                Map.of(targetKey, new BigDecimal("5")),
                sites, new ArrayList<>(), new BigDecimal("100"),
                "MOVING_AVERAGE", null, 18L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void manualSpecificCostTransferMovesInventoryAtOriginalLotCost() {
        String targetKey = new CalculationBusiness.ItemSiteKey("KG", 500L, 200L).toKey();
        ItemSiteDTO source = site("10", "100");
        ItemSiteDTO target = site("10", "200");
        target.setSiteId(200L);
        Map<String, ItemSiteDTO> sites = new HashMap<>(Map.of(KEY, source, targetKey, target));

        // Giá thủ công có thể là 500 nhưng lớp tồn phải được chuyển theo giá gốc 100.
        CalculationBusiness.processItemSiteForTransfer(
                context, KEY, targetKey, header,
                Map.of(KEY, new BigDecimal("5")),
                Map.of(targetKey, new BigDecimal("5")),
                sites, new ArrayList<>(), new BigDecimal("100"),
                "MANUAL_SPECIFIC_COST", null, 17L
        );

        assertThat(source.getAvailable()).isEqualByComparingTo("5");
        assertThat(source.getAverageCost()).isEqualByComparingTo("100");
        assertThat(target.getAvailable()).isEqualByComparingTo("15");
        assertThat(target.getAverageCost())
                .isEqualByComparingTo("166.6666666666666666666666666666667");
    }

    private ItemSiteDTO site(String available, String averageCost) {
        ItemSiteDTO site = new ItemSiteDTO();
        site.setId(20L); site.setItemId(500L); site.setSiteId(100L); site.setUnit("KG");
        site.setAvailable(new BigDecimal(available)); site.setAverageCost(new BigDecimal(averageCost));
        site.setStandardCost(new BigDecimal(averageCost));
        return site;
    }

    private InvHeaderDTO adjustmentHeader() {
        InvHeaderDTO value = new InvHeaderDTO();
        value.setType("DIRECT");
        return value;
    }

    private InvTransactionDTO transaction(Long id, String quantity, String unitCost, String totalAmount) {
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(id); transaction.setItemId(500L); transaction.setSiteId(100L); transaction.setUnit("KG");
        transaction.setQuantity(new BigDecimal(quantity)); transaction.setUnitCost(new BigDecimal(unitCost));
        transaction.setStandardCost(new BigDecimal(unitCost)); transaction.setTotalAmount(new BigDecimal(totalAmount));
        return transaction;
    }
}
