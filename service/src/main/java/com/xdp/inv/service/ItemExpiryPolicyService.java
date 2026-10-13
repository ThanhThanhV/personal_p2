package com.xdp.inv.service;

import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.inv.repository.ItemExpiryPolicyHistoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * Chuẩn hóa cấu hình HSD và ghi lịch sử phiên bản của Item cho API/import/sync.
 *
 * <p>
 * ItemService giữ khóa mutation và transaction bao trùm cập nhật Item/history.
 * Chỉ tăng expiryPolicyVersion khi cấu hình HSD đổi thật; không dùng version JPA
 * hoặc shelfLife để suy luận cấu hình. Service không sửa ngày phiếu/lô đã có.
 * </p>
 */
@Service
@RequiredArgsConstructor
public class ItemExpiryPolicyService {

    private final ItemExpiryPolicyHistoryRepo historyRepo;

    /**
     * Bỏ cả bộ field trên update giữ nguyên cấu hình, phù hợp MD không sở hữu HSD.
     * Tắt quản lý xóa method/days; MANUAL không dùng days.
     *
     * @return cần ghi history khi tạo mới hoặc cấu hình thực sự thay đổi
     */
    public boolean apply(Item item, ItemRequest request, boolean creating) {
        if (!creating && request.getExpiryManaged() == null
                && request.getExpiryCalculationMethod() == null && request.getExpiryDays() == null) {
            return false;
        }
        boolean managed = request.getExpiryManaged() == null
                ? Boolean.TRUE.equals(item.getExpiryManaged())
                : request.getExpiryManaged();
        // Caller nội bộ/import có thể tạo DTO trực tiếp, nên không chỉ dựa vào JSON deserializer.
        String requestedMethod = ExpiryCalculationMethod.canonicalValue(request.getExpiryCalculationMethod());
        if (requestedMethod != null && !ExpiryCalculationMethod.isSupported(requestedMethod)) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_invalid, item.getCode());
        }
        String method = managed ? requestedMethod : null;
        Integer days = managed && ExpiryCalculationMethod.isFormula(method) ? request.getExpiryDays() : null;
        if (managed && (!ExpiryCalculationMethod.isSupported(method)
                || (ExpiryCalculationMethod.isFormula(method) && (days == null || days <= 0)))) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_invalid, item.getCode());
        }

        boolean changed = !Objects.equals(Boolean.TRUE.equals(item.getExpiryManaged()), managed)
                || !Objects.equals(item.getExpiryCalculationMethod(), method)
                || !Objects.equals(item.getExpiryDays(), days);
        item.setExpiryManaged(managed);
        item.setExpiryCalculationMethod(method);
        item.setExpiryDays(days);
        if (creating) {
            item.setExpiryPolicyVersion(1L);
        } else if (changed) {
            item.setExpiryPolicyVersion(Math.addExact(item.getExpiryPolicyVersion(), 1L));
        }
        return creating || changed;
    }

    /**
     * Thêm bản cấu hình bất biến cùng transaction Item; không cung cấp thao tác sửa/xóa history.
     */
    public void record(RequestContext context, Item item, String source) {
        historyRepo.save(snapshot(context, item, source));
    }

    /** Tạo bản cấu hình bất biến trong bộ nhớ; import gom đủ rồi mới ghi cuối transaction. */
    public ItemExpiryPolicyHistory snapshot(RequestContext context, Item item, String source) {
        return ItemExpiryPolicyHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemId(item.getId())
                .policyVersion(item.getExpiryPolicyVersion())
                .expiryManaged(item.getExpiryManaged())
                .expiryCalculationMethod(item.getExpiryCalculationMethod())
                .expiryDays(item.getExpiryDays())
                .source(source)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .isNew(true)
                .build();
    }

    /** Item và history cùng transaction caller; lỗi ghi lịch sử phải rollback toàn import. */
    public void recordAll(List<ItemExpiryPolicyHistory> histories) {
        if (!histories.isEmpty()) {
            historyRepo.saveAll(histories);
        }
    }
}
