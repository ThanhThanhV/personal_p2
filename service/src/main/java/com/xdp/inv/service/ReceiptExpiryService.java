package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Kiểm tra HSD của toàn bộ dòng GR khi lưu đầu phiếu hoặc gửi duyệt.
 *
 * <p>
 * Đọc projection sau lượt lưu JDBC để thấy dữ liệu vừa ghi, tránh dùng entity
 * đang cached trong persistence context. Khóa Item trước khi đọc cấu hình mới;
 * chỉ khóa trong transaction hiện tại, không giữ khóa suốt thời gian chờ workflow.
 * </p>
 *
 * <p>
 * Catalog MANUAL được đọc theo chunk ID, không query theo từng dòng hoặc bucket.
 * Ngày và snapshot chỉ được ghi lại nếu thay đổi. PENDING được duyệt qua
 * ReceiptExpiryPolicy.validateStored, không quay lại chụp cấu hình Item mới.
 * </p>
 */
@Service
@RequiredArgsConstructor
public class ReceiptExpiryService {

    private static final Set<String> INTEGER_SNAPSHOT_FIELDS = Set.of(
            "schemaVersion", "itemId", "policyVersion", "days", "expiryPolicyVersion", "expiryDays");

    private final InvTransactionRepo transactions;
    private final ItemRepo items;
    private final RedisLockService locks;
    private final LotAssignmentPolicyService lotPolicy;
    private final InvTransactionCustomRepo writer;

    /**
     * Kiểm tra cả dòng không có trong payload khi đổi transDate hoặc gửi duyệt.
     *
     * @param refresh người dùng đã yêu cầu cập nhật rõ ràng cấu hình HSD trên nháp
     * @param freeze  đóng băng snapshot trước gửi duyệt; callback dùng đúng bản này
     */
    @Transactional
    public void validateDraft(RequestContext context, InvHeader header, boolean refresh, boolean freeze) {
        if (!ApplicationConstants.TransactionType.GR.getValue().equals(header.getTransaction())
                || ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType())) {
            return;
        }

        List<InvTransactionDTO> lines;
        // createV2 đã lưu dòng nhưng chưa INSERT Header; không INNER JOIN đầu phiếu làm mất lượt kiểm HSD.
        try (Stream<InvTransactionDTO> stream = transactions.findWithUnwrittenHeaders(
                context.getCompanyId(), Set.of(header.getId()), null)) {
            lines = stream.toList();
        }
        Set<Long> itemIds = lines.stream().map(InvTransactionDTO::getItemId).collect(Collectors.toSet());
        if (itemIds.isEmpty()) {
            return;
        }

        locks.acquireItemLocksUntilTransactionCompletion(itemIds.stream()
                .map(id -> RedisLockService.LockKeyBuilder.itemId(context.getCompanyId(), id))
                .sorted()
                .toList());
        Map<Long, ItemDTO> policies;
        try (Stream<ItemDTO> stream = items.findItemDTOByIds(context.getCompanyId(), itemIds)) {
            policies = stream.collect(Collectors.toMap(ItemDTO::getId, Function.identity()));
        }

        LotAssignmentPolicyService.ReceiptCatalogs catalogs = lotPolicy.prepareReceiptCatalogs(context, lines,
                header.getTransDate());
        Instant operationTime = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        List<InvTransactionDTO> changedLines = new ArrayList<>();
        for (InvTransactionDTO line : lines) {
            ItemDTO item = policies.get(line.getItemId());
            if (item == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            // Chỉ giữ các trường policy cần so sánh; không reflection-copy toàn bộ DTO mỗi dòng.
            InvTransactionDTO stored = InvTransactionDTO.builder()
                    .itemId(line.getItemId())
                    .manufacturedAt(line.getManufacturedAt())
                    .expiredAt(line.getExpiredAt())
                    .data(line.getData())
                    .build();
            line.setItemCode(item.getCode());
            line.setRefreshExpiryPolicy(refresh);
            catalogs.seedDates(line);
            ReceiptExpiryPolicy.capture(line, stored, item, header.getTransDate());
            catalogs.validateDates(line);
            ReceiptExpiryPolicy.validateDates(line, header.getTransDate(), operationTime);
            if (freeze) {
                ReceiptExpiryPolicy.freeze(line);
            }
            if (hasExpiryChanges(stored, line)) {
                changedLines.add(line);
            }
        }
        if (!changedLines.isEmpty()) {
            writer.updateExpirySnapshots(context, changedLines);
        }
    }

    private boolean hasExpiryChanges(InvTransactionDTO stored, InvTransactionDTO candidate) {
        return !Objects.equals(stored.getManufacturedAt(), candidate.getManufacturedAt())
                || !Objects.equals(stored.getExpiredAt(), candidate.getExpiredAt())
                || !sameData(stored.getData(), candidate.getData());
    }

    /**
     * JSON đọc lại số nhỏ thành Integer, còn snapshot mới dùng Long cho ID/version.
     * So sánh giá trị số nguyên để tránh UPDATE và tăng version khi dữ liệu không đổi.
     * Các khóa ngoài expiryPolicy vẫn so sánh đầy đủ; không serialize toàn data mỗi dòng.
     */
    private boolean sameData(Map<String, Object> stored, Map<String, Object> candidate) {
        if (stored == null || candidate == null) {
            return stored == candidate;
        }
        if (!stored.keySet().equals(candidate.keySet())) {
            return false;
        }
        for (Map.Entry<String, Object> entry : stored.entrySet()) {
            Object oldValue = entry.getValue();
            Object newValue = candidate.get(entry.getKey());
            if (ReceiptExpiryPolicy.KEY.equals(entry.getKey())
                    && oldValue instanceof Map<?, ?> oldPolicy && newValue instanceof Map<?, ?> newPolicy) {
                if (!sameSnapshot(oldPolicy, newPolicy)) {
                    return false;
                }
            } else if (!Objects.equals(oldValue, newValue)) {
                return false;
            }
        }
        return true;
    }

    private boolean sameSnapshot(Map<?, ?> stored, Map<?, ?> candidate) {
        if (!stored.keySet().equals(candidate.keySet())) {
            return false;
        }
        for (Map.Entry<?, ?> entry : stored.entrySet()) {
            Object oldValue = entry.getValue();
            Object newValue = candidate.get(entry.getKey());
            if (INTEGER_SNAPSHOT_FIELDS.contains(entry.getKey())
                    && (oldValue instanceof Integer || oldValue instanceof Long)
                    && (newValue instanceof Integer || newValue instanceof Long)) {
                if (((Number) oldValue).longValue() != ((Number) newValue).longValue()) {
                    return false;
                }
            } else if (!Objects.equals(oldValue, newValue)) {
                return false;
            }
        }
        return true;
    }
}
