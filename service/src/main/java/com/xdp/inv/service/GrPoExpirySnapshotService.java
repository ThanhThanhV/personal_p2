package com.xdp.inv.service;

import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.inv.repository.ItemExpiryPolicyHistoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ReceiptExpiryRules;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Xác minh snapshot đóng băng của PO bằng Item/history do Inventory sở hữu.
 * Không tin cấu hình/marker legacy từ Kafka. GR đang chờ duyệt vẫn dùng được
 * phiên bản đã chốt khi Item thay đổi; thiếu history đúng phiên bản thì chặn rõ.
 * Caller giữ khóa Item và transaction sync; mỗi chunk chỉ đọc history một lần.
 */
@Service
@RequiredArgsConstructor
public class GrPoExpirySnapshotService {

    private static final int BATCH_SIZE = 200;

    private final ItemExpiryPolicyHistoryRepo itemExpiryPolicyHistoryRepo;

    public Set<Long> verify(RequestContext context, List<InvTransactionDTO> lines,
                            Map<Long, ItemDTO> items, Instant transDate) {
        return verify(context, lines, items, transDate, transDate);
    }

    public Set<Long> verify(RequestContext context, List<InvTransactionDTO> lines,
                            Map<Long, ItemDTO> items, Instant transDate, Instant documentDate) {
        Set<Long> accepted = new HashSet<>();
        List<InvTransactionDTO> historical = new ArrayList<>();
        for (InvTransactionDTO line : lines) {
            // Dòng thiếu snapshot chưa được công nhận; GrSyncHandler sẽ chụp cấu hình server.
            if (line.getData() == null || !line.getData().containsKey(ReceiptExpiryPolicy.KEY)) {
                continue;
            }
            // Kiểm tra frozen/ngày/công thức; PO không được gửi marker miễn kiểm tra của cutover.
            ReceiptExpiryPolicy.validatePurchaseReceipt(line, transDate, documentDate);
            Map<?, ?> policy = ReceiptExpiryPolicy.snapshot(line);
            if (ReceiptExpiryPolicy.LEGACY_PRESERVED.equals(policy.get("kind"))) {
                throw invalid(line);
            }
            // Item đã nạp dưới khóa mà khớp cấu hình/phiên bản thì không cần đọc history.
            if (ReceiptExpiryRules.matchesPolicy(policy, items.get(line.getItemId()))) {
                accepted.add(line.getId());
            } else {
                historical.add(line);
            }
        }
        // Chỉ nạp history cho các dòng khác cấu hình hiện hành, theo chunk và đúng company.
        for (int from = 0; from < historical.size(); from += BATCH_SIZE) {
            List<InvTransactionDTO> chunk = historical.subList(from, Math.min(from + BATCH_SIZE, historical.size()));
            Set<Long> ids = chunk.stream().map(InvTransactionDTO::getItemId).collect(Collectors.toSet());
            Set<Long> versions = chunk.stream().map(GrPoExpirySnapshotService::version).collect(Collectors.toSet());
            Map<PolicyKey, ItemExpiryPolicyHistory> policies = new HashMap<>();
            for (ItemExpiryPolicyHistory policy : itemExpiryPolicyHistoryRepo.findPolicies(context.getCompanyId(), ids, versions)) {
                policies.put(new PolicyKey(policy.getItemId(), policy.getPolicyVersion()), policy);
            }
            for (InvTransactionDTO line : chunk) {
                // Query có thể trả nhiều cặp Item/version; phải tra đúng cặp của từng dòng.
                ItemExpiryPolicyHistory history = policies.get(new PolicyKey(line.getItemId(), version(line)));
                ItemDTO recorded = history == null ? null : ItemDTO.builder()
                        .id(history.getItemId()).expiryManaged(history.getExpiryManaged())
                        .expiryCalculationMethod(history.getExpiryCalculationMethod()).expiryDays(history.getExpiryDays())
                        .expiryPolicyVersion(history.getPolicyVersion()).build();
                if (recorded == null || !ReceiptExpiryRules.matchesPolicy(ReceiptExpiryPolicy.snapshot(line), recorded)) {
                    throw invalid(line);
                }
                accepted.add(line.getId());
            }
        }
        return accepted;
    }

    private static long version(InvTransactionDTO line) {
        // validateStored đã kiểm tra miền số nguyên trước khi đọc giá trị này.
        return ((Number) ReceiptExpiryRules.snapshotValue(ReceiptExpiryPolicy.snapshot(line),
                ReceiptExpiryRules.EXPIRY_POLICY_VERSION)).longValue();
    }

    private static BusinessException invalid(InvTransactionDTO line) {
        return new BusinessException(ValidationCode.lot_master_expiry_snapshot_invalid, line.getItemCode());
    }

    // Khóa tra cứu trong một company; không ghép nhầm cấu hình của hai Item cùng phiên bản.
    private record PolicyKey(Long itemId, Long version) {
    }
}
