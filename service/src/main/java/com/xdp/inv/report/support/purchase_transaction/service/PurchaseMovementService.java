package com.xdp.inv.report.support.purchase_transaction.service;

import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseMovementRequest;
import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseTransactionMovement;
import com.xdp.inv.report.support.purchase_transaction.repository.PurchaseMovementRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Cung cấp dữ liệu nguồn Kho theo batch cho báo cáo giao dịch mua hàng tại PO.
 *
 * <p>Chỉ kiểm tra bộ lọc, truy vấn movement/lô và giới hạn tập kết quả. Việc xác định
 * nhà cung cấp, phân bổ tiền, áp dấu và gom nhóm báo cáo do PO thực hiện.</p>
 */
@Service
@RequiredArgsConstructor
public class PurchaseMovementService {

    public static final int MAX_ROWS = 50_000;

    // Phạm vi nghiệp vụ của API support; dùng đúng mã từ TransactionType chung của Kho.
    // Dùng một danh sách cho cả kiểm tra bộ lọc và lấy mặc định khi caller không chọn loại.
    private static final List<String> SUPPORTED_TRANSACTIONS = List.of(
            TransactionType.GR.getValue(),
            TransactionType.ADJ_IN.getValue(),
            TransactionType.ADJ_OUT.getValue(),
            TransactionType.TRANSFER.getValue()
    );

    private final PurchaseMovementRepository repository;

    /**
     * Lấy toàn bộ phân bổ thuộc các dòng Kho có nguồn mua hàng trong kỳ chứng từ.
     * Trả kèm lô không mua cùng dòng để PO phân bổ tiền đúng trọng số trước khi lọc.
     */
    @Transactional(readOnly = true)
    public List<PurchaseTransactionMovement> find(
            RequestContext context,
            PurchaseMovementRequest request
    ) {
        validateRequest(context, request);
        PurchaseMovementRequest filter = normalize(request);

        // Đọc dư một dòng làm sentinel; vượt giới hạn thì báo lỗi thay vì trả báo cáo thiếu.
        List<PurchaseTransactionMovement> rows = repository.find(
                context.getCompanyId(),
                filter,
                MAX_ROWS + 1
        );
        if (rows.size() > MAX_ROWS) {
            throw new BusinessException(ValidationCode.support_purchase_movement_limit_exceeded);
        }

        return rows;
    }

    /**
     * Ngày lọc là ngày chứng từ, bao gồm hai mốc và luôn gắn với một công ty hợp lệ.
     */
    private void validateRequest(RequestContext context, PurchaseMovementRequest request) {
        if (context == null
                || context.getCompanyId() == null
                || context.getCompanyId() <= 0
                || request == null
                || request.getFromDate() == null
                || request.getToDate() == null
                || request.getFromDate().isAfter(request.getToDate())) {
            throw new BusinessException(ValidationCode.support_purchase_movement_invalid_request);
        }
    }

    /**
     * Tạo bộ lọc riêng để caller có thể dùng lại request ban đầu cho search/export.
     */
    private PurchaseMovementRequest normalize(PurchaseMovementRequest request) {
        List<String> transactions = request.getTransactions() == null
                ? List.of()
                : request.getTransactions().stream()
                .filter(Objects::nonNull)
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();

        if (!new HashSet<>(SUPPORTED_TRANSACTIONS).containsAll(transactions)) {
            throw new BusinessException(ValidationCode.support_purchase_movement_invalid_request);
        }

        PurchaseMovementRequest filter = new PurchaseMovementRequest();
        filter.setFromDate(request.getFromDate());
        filter.setToDate(request.getToDate());
        filter.setTransactions(transactions.isEmpty() ? SUPPORTED_TRANSACTIONS : transactions);
        filter.setItemCodes(request.getItemCodes());
        filter.setItemKeyword(request.getItemKeyword());

        return filter;
    }
}
