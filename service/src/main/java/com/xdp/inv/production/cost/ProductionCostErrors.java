package com.xdp.inv.production.cost;

import com.xdp.inv.production.cost.ProductionCostRepository.Header;
import com.xdp.inv.production.cost.ProductionCostRepository.Line;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.dto.request.ProductionTransactionCostRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;

import java.math.BigDecimal;

/**
 * Chỉ dựng thông báo từ snapshot đã đọc: không query danh mục/API trong vòng validate hoặc xử lý lỗi.
 * Tên/mã hàng lấy từ dữ liệu cùng tenant trên server, không tin nhãn gửi lên từ client.
 */
final class ProductionCostErrors {

    private ProductionCostErrors() {
    }

    static String message(String suffix, Object... arguments) {
        return MessageContext.getMessage("production_cost." + suffix, arguments);
    }

    static String value(Object value) {
        if (value == null || value.toString().isBlank()) {
            return message("not_provided");
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.stripTrailingZeros().toPlainString();
        }
        return value.toString();
    }

    static String selector(int requestIndex, ProductionCostUpdateRequest request) {
        if (request == null) {
            return message("request_position", requestIndex + 1);
        }
        return message("selector_context", requestIndex + 1, value(request.getInvHeaderCode()),
                value(request.getProductionOrderCode()), value(request.getProductionOrderId()));
    }

    static String entry(int lineIndex, ProductionTransactionCostRequest cost) {
        if (cost == null) {
            return message("entry_position", lineIndex + 1);
        }
        return message("entry_context", lineIndex + 1, value(cost.getRefType()), value(cost.getRefId()),
                value(cost.getPrdOrdCode()), value(cost.getPrdOrdId()), value(cost.getUnitCost()));
    }

    static String line(Header header, Line line) {
        String orderCode = line.prdOrdCode() == null ? header.productionOrderCode() : line.prdOrdCode();
        return message("line_context", header.code(), value(line.itemCode()), value(line.itemName()),
                value(line.refType()), value(line.refId()), value(orderCode));
    }

    static BusinessException invalid(String location, String reason) {
        return new BusinessException(ProductionCostValidation.INVALID_REQUEST, location, reason);
    }

    static String headerReason(Header header) {
        if (header.canceled()) {
            return message("header_canceled");
        }
        if (header.cancellationExists()) {
            return message("header_cancellation_exists");
        }
        if (ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.refType())) {
            return message("header_is_reversal");
        }
        return message("header_state", value(header.transaction()), value(header.transType()), status(header.status()));
    }

    private static String status(Integer status) {
        if (status == null) {
            return message("not_provided");
        }
        // Tái sử dụng nhãn trạng thái có sẵn; giữ giá trị số nếu dữ liệu legacy chưa có nhãn.
        String label = ApplicationConstants.CommonStatus.toText(status);
        return label == null || label.isBlank() ? status.toString() : label + " (" + status + ")";
    }
}
