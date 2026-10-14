package com.xdp.inv.service;

import com.xdp.inv.dto.projection.ItemExpiryPolicyVersionProjection;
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
     * Phục hồi phiên bản bị thiếu sau khi caller đã khóa và đọc Item theo company.
     * Dùng số cuối trong history để tránh ghi trùng phiên bản; chưa có history dùng
     * baseline 1 theo migration. Chỉ sửa con trỏ phiên bản, không tính lại HSD/lô/phiếu.
     * Import gọi một lần trước vòng xử lý, đọc theo chunk; không save tại đây.
     *
     * @return có Item cần lưu lại phiên bản đã phục hồi
     */
    public boolean restoreMissingVersions(RequestContext context, Collection<Item> items) {
        List<Item> missing = items.stream()
                .filter(item -> item.getExpiryPolicyVersion() == null)
                .toList();
        if (missing.isEmpty()) {
            return false;
        }
        // Caller đã sắp thứ tự lấy khóa Item; query đọc history chỉ cần tập ID khử trùng.
        List<Long> ids = missing.stream().map(Item::getId).distinct().toList();
        Map<Long, Long> latestVersions = new HashMap<>();
        for (int offset = 0; offset < ids.size(); offset += VERSION_READ_BATCH_SIZE) {
            Set<Long> chunk = Set.copyOf(ids.subList(offset,
                    Math.min(offset + VERSION_READ_BATCH_SIZE, ids.size())));
            List<ItemExpiryPolicyVersionProjection> versions = historyRepo.findLatestVersions(
                    context.getCompanyId(), chunk);
            for (ItemExpiryPolicyVersionProjection version : versions) {
                latestVersions.put(version.getItemId(), version.getPolicyVersion());
            }
        }
        // Hai lượt tuyến tính trong bộ nhớ: kiểm tra đủ tập rồi mới sửa managed entity,
        // tránh phục hồi một phần nếu history ở cuối batch có phiên bản không hợp lệ.
        for (Item item : missing) {
            requireValidVersion(latestVersions.getOrDefault(item.getId(), BASELINE_VERSION), item);
        }
        for (Item item : missing) {
            item.setExpiryPolicyVersion(latestVersions.getOrDefault(item.getId(), BASELINE_VERSION));
        }
        return true;
    }

    /**
     * Bỏ cả bộ field trên update giữ nguyên cấu hình, phù hợp MD không sở hữu HSD.
     * Tắt quản lý xóa method/days; MANUAL không dùng days.
     *
     * @return cần ghi history khi tạo mới hoặc cấu hình thực sự thay đổi
     */
    public boolean apply(Item item, ItemRequest request, boolean creating) {
        if (!creating && request.getExpiryManaged() == null
                && request.getExpiryCalculationMethod() == null && request.getExpiryDays() == null) {
            item.setExpiryPolicyVersion(currentVersion(item));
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
            long version = currentVersion(item);
            try {
                nextVersion = changed ? Math.addExact(version, 1L) : version;
            } catch (ArithmeticException exception) {
                throw new BusinessException(ValidationCode.lot_master_expiry_policy_invalid, item.getCode());
            }
        }
        item.setExpiryManaged(managed);
        item.setExpiryCalculationMethod(method);
        item.setExpiryDays(days);
        item.setExpiryPolicyVersion(nextVersion);
        return creating || changed;
    }

    /** Chặn caller nội bộ ép Long null hoặc phiên bản không hợp lệ; không đọc DB trong apply. */
    private long currentVersion(Item item) {
        Long version = item.getExpiryPolicyVersion();
        return requireValidVersion(version == null ? BASELINE_VERSION : version, item);
    }

    private long requireValidVersion(Long version, Item item) {
        if (version == null || version <= 0) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_invalid, item.getCode());
        }
        return version;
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
