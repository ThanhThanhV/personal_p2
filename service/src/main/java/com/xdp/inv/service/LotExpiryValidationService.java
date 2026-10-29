package com.xdp.inv.service;

import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Guard HSD của lô thực tế trước Picking/Transfer execution, GI claim hoặc dispatch.
 *
 * <p>
 * Khóa theo company/lot theo thứ tự ổn định, rồi query projection mới theo batch.
 * Không tin hạn trong planned task/cache vì lô scan hoặc amendment có thể đã đổi.
 * Guard chỉ kiểm tra eligibility, không tính lại HSD hoặc tự giải phóng tồn/reservation.
 * </p>
 */
@Service
@RequiredArgsConstructor
public class LotExpiryValidationService {
    private final LotMasterRepo lots;
    private final RedisLockService locks;

    /**
     * Lô thiếu/sai tenant hoặc đã hết hạn làm command fail trong cùng transaction movement.
     */
    @Transactional
    public void requireUsable(RequestContext context, Set<Long> ids) {
        prepare(context, ids).requireUsable(ids);
    }

    /**
     * Khóa và đọc các lô ứng viên một lần trước vòng claim. Chỉ kiểm tra lô thực sự
     * được chọn ở bước sau, không chặn phiếu vì một ứng viên hết hạn chưa được dùng.
     */
    @Transactional
    public ExpiryBatch prepare(RequestContext context, Set<Long> ids) {
        Instant operationTime = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        if (ids.isEmpty()) {
            return new ExpiryBatch(Map.of(), operationTime);
        }
        locks.acquireItemLocksUntilTransactionCompletion(ids.stream()
                .map(id -> RedisLockService.LockKeyBuilder.lot(context.getCompanyId(), id))
                .sorted()
                .toList());
        Map<Long, LotMasterDTO> found = new HashMap<>();
        List<Long> orderedIds = ids.stream().sorted().toList();
        for (int offset = 0; offset < orderedIds.size(); offset += 1000) {
            Set<Long> chunk = Set.copyOf(orderedIds.subList(offset, Math.min(offset + 1000, orderedIds.size())));
            try (Stream<LotMasterDTO> rows = lots.getLotMasterDTOsByIds(context.getCompanyId(), chunk,
                    ApplicationConstants.STATUS_ACTIVE)) {
                rows.forEach(lot -> found.put(lot.getId(), lot));
            }
        }
        return new ExpiryBatch(Map.copyOf(found), operationTime);
    }

    /** Bộ đọc nội bộ, không query/lock/save khi validate từng tập lô được chọn. */
    public record ExpiryBatch(Map<Long, LotMasterDTO> lots, Instant operationTime) {

        public void requireUsable(Set<Long> ids) {
            for (Long id : ids) {
                LotMasterDTO lot = lots.get(id);
                if (lot == null) {
                    throw new BusinessException(ValidationCode.lot_master_validate_not_found);
                }
                if (!LotService.isNotExpired(lot.getExpiredDate(), operationTime)) {
                    throw new BusinessException(ValidationCode.lot_master_expiry_expired, lot.getCode());
                }
            }
        }
    }
}
