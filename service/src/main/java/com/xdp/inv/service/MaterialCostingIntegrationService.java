package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import java.util.Set;
import java.util.Objects;
import java.util.Map;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.model.PricingPeriodBalance;
import com.xdp.inv.model.PricingRun;
import com.xdp.inv.repository.PricingPeriodBalanceRepo;
import com.xdp.inv.repository.PricingRunErrorRepo;
import com.xdp.inv.repository.PricingRunRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.MaterialCostingStatusDTO;
import com.xdp.scm_inv.sdk.dto.search.ActualUnitCostSearch;
import com.xdp.scm_inv.sdk.dto.search.MaterialCostingStatusSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/**
 * Bien gioi cho cum Gia thanh mrp-service (MaterialCostingGateway - gate B3.1 + 621 KH), lo qua
 * {@code SharedPricingAPI}. Doc lai (KHONG tinh lai) trang thai "Tinh gia xuat kho theo ky" (Periodic
 * Pricing) da co san trong scm-inv-service: {@code PricingRun}, {@code PricingRunError},
 * {@code PricingPeriodBalance}.
 * <p>
 * Phuong phap gia von gio cau hinh THEO TUNG NVL (Item.pricingMethod), KHONG con 1
 * {@code PricingConfig} chung cho ca company/ky nua (xem PeriodicPricingService ben job) - nen
 * {@link #resolveAvgMethod} khong con doc PricingConfig ma xet TRUC TIEP tren Item: cong ty co it
 * nhat 1 NVL dang dung AVERAGE_PERIOD thi coi nhu "co ap dung" va di tiep buoc kiem tra PricingRun -
 * PeriodicPricingService da tu loc cac giao dich GR/GI/ADJ-OUT/transfer theo dung NVL dang dung
 * AVERAGE_PERIOD truoc khi tinh, nen danh sach missingUnitCostItemCodes tra ve von da dung pham vi.
 */
@Service
@RequiredArgsConstructor
public class MaterialCostingIntegrationService {

    private static final String RUN_STATE_SUCCESS = "SUCCESS";
    private static final String RUN_STATE_RUNNING = "RUNNING";
    private static final String LEVEL_COMPANY = "COMPANY";

    private final PricingRunRepo pricingRunRepo;
    private final PricingRunErrorRepo pricingRunErrorRepo;
    private final MdInventoryCatalog mdCatalog;
    private final PricingPeriodBalanceRepo pricingPeriodBalanceRepo;

    @Transactional(readOnly = true)
    public MaterialCostingStatusDTO getMaterialCostingStatus(RequestContext context, MaterialCostingStatusSearch search) {
        YearMonth period = toPeriod(search.getFromDate());
        String avgMethod = resolveAvgMethod(context);

        if (!ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue().equals(avgMethod)) {
            // Cong ty khong co NVL nao dung binh quan gia quyen thang -> gate B3.1 tu dat, khong can xet tiep.
            return MaterialCostingStatusDTO.builder()
                    .pricingMethod(avgMethod)
                    .missingUnitCostItemCodes(List.of())
                    .build();
        }

        Optional<PricingRun> run = pricingRunRepo.findTopByPeriodAndCompanyId(period.toString(), context.getCompanyId());
        List<String> missing;
        if (run.isEmpty() || RUN_STATE_RUNNING.equals(run.get().getState())) {
            // Chua chay lan nao (hoac dang chay do) cho ky nay - khong biet cu the NVL nao thieu gia,
            // nhung van phai CHAN (an toan hon la coi nhu da xong) - xem javadoc NO_RUN_SENTINEL.
            missing = List.of(MaterialCostingStatusDTO.NO_RUN_SENTINEL);
        } else if (RUN_STATE_SUCCESS.equals(run.get().getState())) {
            missing = List.of();
        } else {
            List<Long> itemIds = pricingRunErrorRepo.findDistinctItemIdsByPricingRunIdAndCompanyId(
                    run.get().getId(), context.getCompanyId());
            Map<Long, ItemDTO> items = mdCatalog.itemsByIds(context, Set.copyOf(itemIds));
            if (!items.keySet().containsAll(itemIds)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            missing = items.values().stream()
                    .map(ItemDTO::getCode).filter(Objects::nonNull).distinct().toList();
        }

        return MaterialCostingStatusDTO.builder()
                .pricingMethod(avgMethod)
                .missingUnitCostItemCodes(missing)
                .build();
    }

    @Transactional(readOnly = true)
    public BigDecimal getActualUnitCost(RequestContext context, ActualUnitCostSearch search) {
        YearMonth period = toPeriod(search.getFromDate());
        return pricingPeriodBalanceRepo
                .findFirstByCompanyIdAndItemIdAndPeriodAndLevel(
                        context.getCompanyId(), search.getItemId(), period.toString(), LEVEL_COMPANY)
                .map(PricingPeriodBalance::getAverageCost)
                .orElse(null);
    }

    /**
     * Cong ty co dang ap dung "binh quan gia quyen thang" (AVERAGE_PERIOD) khong - xet THEO TUNG
     * NVL (Item.pricingMethod, khong con 1 PricingConfig chung cho ca company). Chi can >=1 NVL
     * dang dung (stock=true, active) la coi nhu ky nay "co ap dung", vi PeriodicPricingService da tu
     * loc dung cac NVL nay khi tinh - danh sach missingUnitCostItemCodes o buoc sau khong bi anh
     * huong boi cac NVL dung phuong phap khac.
     */
    private String resolveAvgMethod(RequestContext context) {
        boolean hasAveragePeriodItem = mdCatalog.hasActiveStockItemsWithPricingMethod(context,
                ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue());
        return hasAveragePeriodItem ? ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue() : null;
    }

    private YearMonth toPeriod(Instant fromDate) {
        return YearMonth.from(fromDate.atZone(DateUtils.DEFAULT_ZONE_ID));
    }
}
