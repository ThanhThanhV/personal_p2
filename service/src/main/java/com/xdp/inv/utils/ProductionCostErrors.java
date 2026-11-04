package com.xdp.inv.utils;

import com.xdp.inv.dto.ProductionCostData.Header;
import com.xdp.inv.dto.ProductionCostData.Line;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.dto.request.ProductionTransactionCostRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Chỉ dựng thông báo từ snapshot đã đọc: không query danh mục/API trong vòng validate hoặc xử lý lỗi.
 * Tên/mã hàng lấy từ dữ liệu cùng tenant trên server, không tin nhãn gửi lên từ client.
 */
public final class ProductionCostErrors {

    private ProductionCostErrors() {
    }

    public static String message(String suffix, Object... arguments) {
        return MessageContext.getMessage("production_cost." + suffix, arguments).replaceAll("\\R+", ", ");
    }

    public static String value(Object value) {
        if (value == null || value.toString().isBlank()) {
            return message("not_provided");
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.stripTrailingZeros().toPlainString();
        }
        return value.toString();
    }

    public static String selector(int requestIndex, ProductionCostUpdateRequest request) {
        if (request == null) {
            return message("request_position", requestIndex + 1);
        }
        return message("selector_context", requestIndex + 1, value(request.getInvHeaderCode()),
                value(request.getProductionOrderCode()));
    }

    public static String entry(int lineIndex, ProductionTransactionCostRequest cost) {
        if (cost == null) {
            return message("entry_position", lineIndex + 1);
        }
        return message("entry_context", lineIndex + 1, value(cost.getPrdOrdCode()));
    }

    public static String line(Header header, Line line) {
        String code = line.itemCode();
        String name = line.itemName();
        String item = code == null || code.isBlank() ? value(name)
                : name == null || name.isBlank() ? code : code + " - " + name;
        String order = line.prdOrdCode() == null || line.prdOrdCode().isBlank()
                ? header.productionOrderCode() : line.prdOrdCode();
        // Chỉ mã phiếu, mã LSX và hàng thực tế; không đưa refType/refId hoặc ID nội bộ vào thông báo kho.
        return message("line_context", header.code(), value(order), item);
    }

    public static String requestedLine(String receiptCodes, ProductionCostUpdateRequest request, int lineIndex,
                                       ProductionTransactionCostRequest cost) {
        String order = cost.getPrdOrdCode() == null || cost.getPrdOrdCode().isBlank()
                ? request.getProductionOrderCode() : cost.getPrdOrdCode();
        return message("line_context", value(receiptCodes), value(order), message("not_provided"))
                + ", " + message("entry_position", lineIndex + 1);
    }

    public static BusinessException invalid(String location, String reason) {
        return new BusinessException(ProductionCostValidation.INVALID_REQUEST, location, reason);
    }

    public static String headerReason(Header header) {
        if (header.canceled()) {
            return message("header_canceled");
        }
        if (header.cancellationExists()) {
            return message("header_cancellation_exists");
        }
        if (ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.refType())) {
            return message("header_is_reversal");
        }
        return message("header_state", status(header.status()));
    }

    private static String status(Integer status) {
        if (status == null) {
            return message("not_provided");
        }
        // Tái sử dụng nhãn trạng thái có sẵn; giữ giá trị số nếu dữ liệu legacy chưa có nhãn.
        String label = ApplicationConstants.CommonStatus.toText(status);
        return label == null || label.isBlank() ? status.toString() : label + " (" + status + ")";
    }

    /** Gom lỗi từng pha kiểm tra; một lỗi chặn toàn bộ lô trước pha ghi. */
    public static final class Problems {

        private final List<BusinessException> failures = new ArrayList<>();

        public void add(BusinessException failure) {
            failures.add(failure);
        }

        public void check(Runnable validation) {
            try {
                validation.run();
            } catch (BusinessException failure) {
                add(failure);
            }
        }

        public void throwIfAny() {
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
}
