package com.xdp.inv.production.cost;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Gom lỗi trong từng pha validate từ dữ liệu đã nạp; không có I/O và không cho phép ghi một phần lô. */
final class ProductionCostProblems {

    private final List<BusinessException> failures = new ArrayList<>();

    void add(BusinessException failure) {
        failures.add(failure);
    }

    void check(Runnable validation) {
        try {
            validation.run();
        } catch (BusinessException failure) {
            add(failure);
        }
    }

    void throwIfAny() {
        if (failures.size() == 1) {
            // Giữ mã lỗi cũ khi chỉ có một lỗi để SDK/consumer hiện hữu vẫn phân biệt được nguyên nhân.
            throw failures.getFirst();
        }
        if (!failures.isEmpty()) {
            // Một lỗi là một dòng, chỉ xuống dòng giữa các gạch đầu dòng; dữ liệu tên hàng cũng được làm phẳng.
            String details = failures.stream()
                    .map(failure -> MessageContext.getMessage(failure.getMessage(), failure.getArgs()))
                    .map(message -> "- " + message.replaceAll("\\R+", ", "))
                    .distinct().collect(Collectors.joining("\n"));
            throw new BusinessException(ProductionCostValidation.BATCH_INVALID, details);
        }
    }
}
