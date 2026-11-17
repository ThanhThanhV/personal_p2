package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import java.util.Set;
import java.util.Objects;
import java.util.Map;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.dto.config.PricingConfigData;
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
 * Pricing) da co san trong scm-inv-service: {@code PricingConfig}, {@code PricingRun},
 * {@code PricingRunError}, {@code PricingPeriodBalance}.
 */
@Service
@RequiredArgsConstructor
public class MaterialCostingIntegrationService {

    private static final String LEVEL_COMPANY = "COMPANY";
    private static final String RUN_STATE_SUCCESS = "SUCCESS";
    private static final String RUN_STATE_RUNNING = "RUNNING";

    private final PricingConfigService pricingConfigService;
    private final PricingRunRepo pricingRunRepo;
    private final PricingRunErrorRepo pricingRunErrorRepo;
    private final MdInventoryCatalog mdCatalog;
    private final PricingPeriodBalanceRepo pricingPeriodBalanceRepo;

    @Transactional(readOnly = true)
    public MaterialCostingStatusDTO getMaterialCostingStatus(RequestContext context, MaterialCostingStatusSearch search) {
        YearMonth period = toPeriod(search.getFromDate());
        String avgMethod = resolveAvgMethod(context, period);

        if (!ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue().equals(avgMethod)) {
            // Phuong phap khac binh quan gia quyen thang -> gate B3.1 tu dat, khong can xet tiep.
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

    private String resolveAvgMethod(RequestContext context, YearMonth period) {
       /* List<PricingConfigData> configs = pricingConfigService.getEffectiveConfigs(context, period.toString());
        return configs.stream()
                .map(PricingConfigData::getAvgMethod)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);*/
        // Phương pháp tính giá đang đi theo item, không config trên toàn bộ item
        return null;
    }

    private YearMonth toPeriod(Instant fromDate) {
        return YearMonth.from(fromDate.atZone(DateUtils.DEFAULT_ZONE_ID));
    }
}
