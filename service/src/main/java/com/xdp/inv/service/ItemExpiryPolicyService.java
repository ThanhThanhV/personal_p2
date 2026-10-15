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

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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

    private static final long BASELINE_VERSION = 1L;

    private static final int VERSION_READ_BATCH_SIZE = 1000;

    private final ItemExpiryPolicyHistoryRepo historyRepo;

    /**
     * Kiểm tra cấu hình hiệu lực; riêng phiên bản null của Item cũ được hiểu là 1.
     * Không biến flag null hoặc cấu hình sai thành cấu hình tắt.
     * Hàm chỉ kiểm tra bộ nhớ, dùng chung cho API, import, MD và nhập kho.
     */
    public static void validateEffective(Item item) {
        validateEffective(item.getExpiryManaged(), item.getExpiryCalculationMethod(),
                item.getExpiryDays(), item.getExpiryPolicyVersion(), item.getCode());
    }

    public static void validateEffective(Boolean managed, String method, Integer days, Long version, String code) {
        boolean valid = managed != null && effectiveVersion(version) > 0;
        if (valid && managed) {
            valid = ExpiryCalculationMethod.isSupported(method)
                    && (ExpiryCalculationMethod.isFormula(method) ? days != null && days > 0 : days == null);
        } else if (valid) {
            valid = method == null && days == null;
        }
        if (!valid) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_invalid, code);
        }
    }

    /** Phiên bản đọc mặc định cho dữ liệu cũ; không sửa entity trong luồng chỉ đọc/duyệt GR. */
    public static long effectiveVersion(Long version) {
        return version == null ? BASELINE_VERSION : version;
    }

    /**
     * Chuẩn hóa Item thiếu phiên bản sau khi caller đã khóa mutation theo company.
     * Nạp history cuối theo chunk trước vòng tính, không query/save theo từng Item.
     * Có lịch sử thì tiếp nối để tránh trùng unique; cấu hình khác lịch sử cuối
     * được cấp số kế tiếp, không sửa lịch sử hay cấu hình hiện có.
     *
     * @return ID cần ghi history cùng lần lưu Item cuối transaction
     */
    public Set<Long> restoreMissingVersions(RequestContext context, Collection<Item> items) {
        List<Item> missing = items.stream().filter(item -> item.getExpiryPolicyVersion() == null).toList();
        if (missing.isEmpty()) {
            return Set.of();
        }
        missing.forEach(ItemExpiryPolicyService::validateEffective);
        List<Long> ids = missing.stream().map(Item::getId).distinct().sorted().toList();
        Map<Long, ItemExpiryPolicyHistory> latest = new HashMap<>();
        for (int offset = 0; offset < ids.size(); offset += VERSION_READ_BATCH_SIZE) {
            Set<Long> chunk = Set.copyOf(ids.subList(offset, Math.min(offset + VERSION_READ_BATCH_SIZE, ids.size())));
            for (ItemExpiryPolicyHistory policy : historyRepo.findLatestPolicies(context.getCompanyId(), chunk)) {
                latest.put(policy.getItemId(), policy);
            }
        }
        Map<Long, Long> versions = new HashMap<>();
        Set<Long> needsHistory = new HashSet<>();
        for (Item item : missing) {
            ItemExpiryPolicyHistory policy = latest.get(item.getId());
            long version = BASELINE_VERSION;
            if (policy != null) {
                validateEffective(policy.getExpiryManaged(), policy.getExpiryCalculationMethod(),
                        policy.getExpiryDays(), policy.getPolicyVersion(), item.getCode());
                boolean matches = Objects.equals(item.getExpiryManaged(), policy.getExpiryManaged())
                        && Objects.equals(item.getExpiryCalculationMethod(), policy.getExpiryCalculationMethod())
                        && Objects.equals(item.getExpiryDays(), policy.getExpiryDays());
                version = matches ? effectiveVersion(policy.getPolicyVersion())
                        : incrementVersion(effectiveVersion(policy.getPolicyVersion()), item.getCode());
                if (!matches) {
                    needsHistory.add(item.getId());
                }
            } else {
                needsHistory.add(item.getId());
            }
            versions.put(item.getId(), version);
        }
        // Kiểm tra xong toàn tập mới sửa managed entity; ghi Item/history do caller gom cuối.
        missing.forEach(item -> item.setExpiryPolicyVersion(versions.get(item.getId())));
        return needsHistory;
    }

    /**
     * Bỏ cả bộ field trên update giữ nguyên cấu hình, phù hợp MD không sở hữu HSD.
     * Tắt quản lý xóa method/days; MANUAL không dùng days.
     *
     * @return cần ghi history khi tạo mới hoặc cấu hình thực sự thay đổi
     */
    public boolean apply(Item item, ItemRequest request, boolean creating) {
        if (!creating) {
            validateEffective(item);
        }
        if (!creating && request.getExpiryManaged() == null
                && request.getExpiryCalculationMethod() == null && request.getExpiryDays() == null) {
            item.setExpiryPolicyVersion(effectiveVersion(item.getExpiryPolicyVersion()));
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
        long nextVersion = BASELINE_VERSION;
        if (!creating) {
            long version = effectiveVersion(item.getExpiryPolicyVersion());
            nextVersion = changed ? incrementVersion(version, item.getCode()) : version;
        }
        item.setExpiryManaged(managed);
        item.setExpiryCalculationMethod(method);
        item.setExpiryDays(days);
        item.setExpiryPolicyVersion(nextVersion);
        return creating || changed;
    }

    private static long incrementVersion(long version, String code) {
        try {
            return Math.addExact(version, 1L);
        } catch (ArithmeticException exception) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_invalid, code);
        }
    }

    /**
     * Thêm bản cấu hình bất biến cùng transaction Item; không cung cấp thao tác sửa/xóa history.
     */
    public void record(RequestContext context, Item item, String source) {
        historyRepo.save(snapshot(context, item, source));
    }

    /** Tạo bản cấu hình bất biến trong bộ nhớ; import gom đủ rồi mới ghi cuối transaction. */
    public ItemExpiryPolicyHistory snapshot(RequestContext context, Item item, String source) {
        validateEffective(item);
        return ItemExpiryPolicyHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemId(item.getId())
                .policyVersion(effectiveVersion(item.getExpiryPolicyVersion()))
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
