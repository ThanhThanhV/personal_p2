package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemPricingMethodHistory;
import com.xdp.inv.repository.ItemPricingMethodHistoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ItemPricingMethodHistoryService {

    public static final String ITEM_CREATE = "ITEM_CREATE";
    public static final String ITEM_UPDATE = "ITEM_UPDATE";
    public static final String ITEM_SYNC = "ITEM_SYNC";
    public static final String ITEM_IMPORT_CREATE = "ITEM_IMPORT_CREATE";
    public static final String ITEM_IMPORT_UPDATE = "ITEM_IMPORT_UPDATE";

    private final ItemPricingMethodHistoryRepo historyRepo;

    /**
     * Ghi ngầm phương pháp hiện hành của hàng hóa trong cùng transaction với luồng gọi.
     * Mỗi ngày chỉ có một phương pháp hiệu lực; effectiveTo là mốc loại trừ để các khoảng không chồng nhau.
     */
    @Transactional
    public ItemPricingMethodHistory recordCurrentMethod(RequestContext context, Item item, String reason) {
        Objects.requireNonNull(context, "context is required");
        Objects.requireNonNull(item, "item is required");
        Objects.requireNonNull(item.getId(), "item id is required");

        String method = CodeValidator.validateAndNormalizePricingMethod(item.getPricingMethod());
        LocalDate effectiveDate = effectiveDate(context.getRequestTime());

        historyRepo.acquireHistoryLock(historyLockKey(context.getCompanyId(), item.getId()));
        Optional<ItemPricingMethodHistory> currentOptional =
                historyRepo.findFirstByCompanyIdAndItemIdAndEffectiveToIsNullOrderByEffectiveFromDesc(
                        context.getCompanyId(), item.getId());

        if (currentOptional.isEmpty()) {
            return historyRepo.save(ItemPricingMethodHistory.of(
                    context, item.getId(), method, effectiveDate, reason));
        }

        ItemPricingMethodHistory current = currentOptional.get();
        if (current.getEffectiveFrom().isAfter(effectiveDate)) {
            throw new IllegalStateException("Ngày hiệu lực mới không được trước phương pháp hiện hành");
        }

        // Nhiều lần đổi trong cùng ngày chỉ cập nhật bản ghi của ngày đó.
        if (current.getEffectiveFrom().equals(effectiveDate)) {
            if (!Objects.equals(current.getPricingMethod(), method)) {
                current.setPricingMethod(method);
                current.setReason(reason);
                touchAudit(context, current);
                return historyRepo.save(current);
            }
            return current;
        }

        if (Objects.equals(current.getPricingMethod(), method)) {
            return current;
        }

        current.setEffectiveTo(effectiveDate);
        touchAudit(context, current);
        historyRepo.save(current);

        return historyRepo.save(ItemPricingMethodHistory.of(
                context, item.getId(), method, effectiveDate, reason));
    }

    @Transactional(readOnly = true)
    public Optional<ItemPricingMethodHistory> findEffective(
            Long companyId,
            Long itemId,
            LocalDate effectiveDate
    ) {
        return historyRepo.findEffective(companyId, itemId, effectiveDate);
    }

    private void touchAudit(
            RequestContext context,
            ItemPricingMethodHistory history
    ) {
        history.setUpdateBy(context.getRequester());
        history.setModifiedDate(context.getRequestTime());
    }

    private LocalDate effectiveDate(Instant requestTime) {
        Instant time = requestTime == null ? Instant.now() : requestTime;
        return time.atZone(DateUtils.DEFAULT_ZONE_ID).toLocalDate();
    }

    private String historyLockKey(Long companyId, Long itemId) {
        return "item-pricing-method-history:" + companyId + ":" + itemId;
    }
}
