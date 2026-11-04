package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chặn tạo tồn nguồn giả từ chính quantity của phiếu xuất/điều chỉnh giảm. */
class CalculationBusinessMissingSiteTest {

    private static final String KEY = new CalculationBusiness.ItemSiteKey("EA", 20L, 0L).toKey();
    private final RequestContext context = RequestContext.of(137L, "missing-site-test");
    private final InvHeaderDTO header = new InvHeaderDTO();
    private final List<ItemSiteHistoryDTO> histories = new ArrayList<>();
    private final InvTransactionDTO transaction = transaction();

    @Test
    void issueCannotCreateItsOwnSourceItemSite() {
        assertThatThrownBy(() -> CalculationBusiness.processItemSiteForGI(context, KEY, header,
                new HashMap<>(), Map.of(KEY, BigDecimal.TEN), Map.of(), Map.of(KEY, transaction),
                List.of(transaction), histories, InvTransactionDTO::getQuantity, InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getStandardCost, InvTransactionDTO::getId))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.item_site_validate_not_found.getCode()));
        assertThat(histories).isEmpty();
    }

    @Test
    void adjustmentOutCannotCreateItsOwnSourceItemSite() {
        assertThatThrownBy(() -> adjust(false)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.item_site_validate_not_found.getCode()));
        assertThat(histories).isEmpty();
    }

    @Test
    void firstAdjustmentInStartsFromZeroAndAddsTheQuantityOnlyOnce() {
        ItemSiteDTO created = adjust(true);
        assertThat(created.getSiteId()).isZero();
        assertThat(created.getAvailable()).isEqualByComparingTo("10");
        assertThat(histories).singleElement().satisfies(history ->
                assertThat(history.getAvailable()).isEqualByComparingTo("10"));
    }

    @Test
    void firstStandardCostAdjustmentInKeepsSnapshotAndActualWacOnSeparatePrices() {
        header.setType("DIRECT");
        transaction.setPricingMethod("STANDARD_COST");
        transaction.setStandardCost(new BigDecimal("80"));

        // Tồn mới mở từ 0 nhưng vẫn chạy nguyên nhánh giá chuẩn và WAC thực tế của ADJ-IN.
        ItemSiteDTO created = CalculationBusiness.processItemSiteForAdjust(context, header, KEY, new HashMap<>(),
                Map.of(KEY, BigDecimal.TEN), Map.of(KEY, "STANDARD_COST"), Map.of(KEY, transaction),
                List.of(transaction), histories, true, InvTransactionDTO::getQuantity,
                InvTransactionDTO::getUnitCost, InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getTotalAmount, InvTransactionDTO::getStandardCost, InvTransactionDTO::getId);

        assertThat(created.getAvailable()).isEqualByComparingTo("10");
        assertThat(created.getAverageCost()).isEqualByComparingTo("1");
        assertThat(created.getLastCost()).isEqualByComparingTo("1");
        assertThat(created.getStandardCost()).isEqualByComparingTo("80");
        assertThat(histories).singleElement().satisfies(history -> {
            assertThat(history.getAvailable()).isEqualByComparingTo("10");
            assertThat(history.getStandardCost()).isEqualByComparingTo("80");
        });
    }

    private ItemSiteDTO adjust(boolean increase) {
        header.setType("DIRECT");
        return CalculationBusiness.processItemSiteForAdjust(context, header, KEY, new HashMap<>(),
                Map.of(KEY, BigDecimal.TEN), Map.of(), Map.of(KEY, transaction), List.of(transaction), histories,
                increase, InvTransactionDTO::getQuantity, InvTransactionDTO::getUnitCost,
                InvTransactionDTO::getUnitCost, InvTransactionDTO::getTotalAmount,
                InvTransactionDTO::getStandardCost, InvTransactionDTO::getId);
    }

    private static InvTransactionDTO transaction() {
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(101L);
        transaction.setItemId(20L);
        transaction.setSiteId(30L);
        transaction.setQuantity(BigDecimal.TEN);
        transaction.setUnitCost(BigDecimal.ONE);
        transaction.setTotalAmount(BigDecimal.TEN);
        transaction.setUnit("EA");
        return transaction;
    }
}
