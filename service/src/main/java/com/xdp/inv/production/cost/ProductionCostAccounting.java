package com.xdp.inv.production.cost;

import com.xdp.inv.production.cost.ProductionCostRepository.Accounting;
import com.xdp.inv.production.cost.ProductionCostRepository.AccountingChange;
import com.xdp.inv.production.cost.ProductionCostRepository.Header;
import com.xdp.inv.production.cost.ProductionCostRepository.Line;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AccountType;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Lập kế hoạch tiền Nợ/Có từ dữ liệu đã khóa; chỉ validate/tính trong RAM, không truy cập DB/API. */
final class ProductionCostAccounting {

    record Plan(List<AccountingChange> snapshots, List<AccountingChange> updates) {
    }

    private ProductionCostAccounting() {
    }

    static Plan plan(Map<Long, BigDecimal> amounts, Map<Long, Line> lines, Map<Long, Header> headers,
                     List<Accounting> accountings) {
        Map<Long, List<Accounting>> byTransaction = accountings.stream()
                .collect(Collectors.groupingBy(Accounting::transactionId));
        List<AccountingChange> snapshots = new ArrayList<>();
        List<AccountingChange> updates = new ArrayList<>();
        ProductionCostProblems problems = new ProductionCostProblems();
        for (Map.Entry<Long, BigDecimal> target : amounts.entrySet()) {
            problems.check(() -> planLine(target, lines, headers, byTransaction, snapshots, updates));
        }
        problems.throwIfAny();
        return new Plan(List.copyOf(snapshots), List.copyOf(updates));
    }

    /** Các kế hoạch tạm chỉ được sử dụng khi mọi dòng đều hợp lệ; một lỗi cũng chặn toàn bộ pha ghi. */
    private static void planLine(Map.Entry<Long, BigDecimal> target, Map<Long, Line> lines, Map<Long, Header> headers,
                                 Map<Long, List<Accounting>> byTransaction, List<AccountingChange> snapshots,
                                 List<AccountingChange> updates) {
        Line line = lines.get(target.getKey());
        String location = ProductionCostErrors.line(headers.get(line.headerId()), line);
        List<Accounting> pair = byTransaction.getOrDefault(line.id(), List.of());
        long debits = pair.stream().filter(row -> AccountType.DEBIT.name().equalsIgnoreCase(row.type())).count();
        long credits = pair.stream().filter(row -> AccountType.CREDIT.name().equalsIgnoreCase(row.type())).count();
        // GR actual hiện ghi một cặp theo inv_transaction. Nhiều vế hoặc row gắn lô cần phân bổ riêng,
        // không được nhân toàn bộ thành tiền dòng vào mọi row và làm tăng tổng Nợ/Có.
        if (pair.size() != 2 || debits != 1 || credits != 1) {
            throw invalid(location, "accounting_pair", debits, credits, pair.size());
        }
        for (Accounting row : pair) {
            if (row.lotTransactionId() != null || row.account() == null || row.account().isBlank()) {
                throw invalid(location, "accounting_structure", ProductionCostErrors.value(row.type()),
                        ProductionCostErrors.value(row.account()));
            }
            boolean sameAmount = row.amount() != null && row.amount().compareTo(target.getValue()) == 0;
            // Cho phép retry bản API cũ để bổ sung accounting lần đầu. Đã chụp/cập nhật kế toán rồi mà
            // tiền lại khác thì phải đối soát, giữ cùng nguyên tắc không ghi đè giá đã chốt của bước 1.
            if (row.snapshotCaptured() && !sameAmount) {
                throw invalid(location, "accounting_conflict", row.type(), row.account(),
                        ProductionCostErrors.value(row.amount()), ProductionCostErrors.value(target.getValue()));
            }
            AccountingChange change = new AccountingChange(row.id(), row.transactionId(),
                    row.version() == null ? 0L : row.version(), target.getValue());
            if (!row.snapshotCaptured()) {
                snapshots.add(change);
            }
            if (!sameAmount) {
                updates.add(change);
            }
        }
    }

    private static BusinessException invalid(String location, String reason, Object... arguments) {
        return new BusinessException(ProductionCostValidation.ACCOUNTING_INVALID, location,
                ProductionCostErrors.message(reason, arguments));
    }
}
