package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.apache.commons.lang3.ObjectUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Bộ quy tắc nhận diện chứng từ và điều kiện dùng chung giữa CRUD, workflow và execution.
 * <p>Gồm phân biệt nguồn WMS, Transfer, các loại phiếu sản xuất, chặn command TRN legacy,
 * kiểm trường bắt buộc và quyết định có cần hoàn tài nguyên khi hủy hay không.</p>
 * <p>Các hàm không query DB hoặc gọi service ngoài. Một số hàm có sửa đối tượng trong RAM:
 * markExecutionState sao chép metadata vào DTO; shouldProcessBusinessCancel có thể resetRef
 * của phiếu đảo. Không coi mọi hàm trong class là predicate không có tác dụng phụ.</p>
 * <p>Thay đổi trong RAM được caller gom với trạng thái/tổng tiền để writer ghi cuối;
 * class này không tự lưu header hoặc mở transaction.</p>
 */
public final class InvHeaderWorkflowRules {

    private InvHeaderWorkflowRules() {
    }

    public static boolean isTransfer(InvHeader header) {
        return header != null
                && TransactionType.TRANSFER.getValue().equals(header.getTransaction());
    }

    public static boolean isWmsRequestTransfer(InvHeader header) {
        return isTransfer(header)
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType());
    }

    public static boolean isWmsRequestGI(InvHeader header) {
        return Objects.equals(header.getTransaction(), TransactionType.GI.getValue())
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType());
    }

    public static boolean isWmsRequestGR(InvHeader header) {
        return Objects.equals(header.getTransaction(), TransactionType.GR.getValue())
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                .equals(header.getRefType());
    }

    public static boolean isGiMaterial(InvHeader header) {
        return header != null && isGiMaterial(header.getTransType());
    }

    public static boolean isGiMaterial(InvHeaderDTO header) {
        return header != null && isGiMaterial(header.getTransType());
    }

    public static boolean isGiMaterial(String transType) {
        return ApplicationConstants.TransactionType.GI_MATERIAL.getValue()
                .equalsIgnoreCase(transType);
    }

    public static boolean isGrMaterial(InvHeader header) {
        return header != null && isGrMaterial(header.getTransType());
    }

    public static boolean isGrMaterial(InvHeaderDTO header) {
        return header != null && isGrMaterial(header.getTransType());
    }

    public static boolean isGrMaterial(String transType) {
        return ApplicationConstants.TransactionType.GR_MATERIAL.getValue().equalsIgnoreCase(transType);
    }

    public static boolean isProductionMaterial(InvHeader header) {
        return isGiMaterial(header) || isGrMaterial(header);
    }

    public static boolean isGrProd(InvHeader header) {
        return header != null && isGrProd(header.getTransType());
    }

    public static boolean isGrProd(InvHeaderDTO header) {
        return header != null && isGrProd(header.getTransType());
    }

    public static boolean isGrProd(String transType) {
        return ApplicationConstants.TransactionType.GR_PROD.getValue().equalsIgnoreCase(transType);
    }

    public static boolean isProductionLinked(InvHeader header) {
        return isProductionMaterial(header) || isGrProd(header);
    }

    public static void rejectLegacyTransfer(String transaction) {
        if (TransactionType.TRN.getValue().equalsIgnoreCase(transaction)) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_legacy_transfer_not_supported);
        }
    }

    /**
     * Quyết định hoàn nguồn cho NEW/PENDING có dòng; phiếu đảo được resetRef trong RAM và không hoàn reservation như GI thường.
     */
    public static boolean shouldProcessBusinessCancel(
            InvHeader entity,
            Integer currentStatus,
            List<InvTransaction> transactions
    ) {
        if (!Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING)
                .contains(currentStatus)) {
            return false;
        }

        if (ObjectUtils.isEmpty(transactions)) {
            return false;
        }

        boolean isCancelDocument = ValidateUtils.isCancelDocument(entity.getTransaction(), entity.getRefType());
        if (isCancelDocument) {
            entity.resetRef();
        }

        return !isCancelDocument;
    }

    public static void markExecutionState(InvHeaderDTO header, String key, String value) {
        Map<String, Object> data =
                header.getData() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(header.getData());
        data.put(key, value);
        header.setData(data);
    }

    /**
     * Dùng chung CRUD và gửi duyệt để giữ một bộ quy tắc trường bắt buộc.
     */
    public static void validateRequired(RequestContext context, Object transCode, Object transDate, Object documentDate,
                                        Object currency, Object period, Object invoiceNo) {
        if (ObjectUtils.isEmpty(transCode)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_trans_code);
        }

        if (ObjectUtils.isEmpty(transDate)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_trans_date);
        }
        if (ObjectUtils.isEmpty(documentDate)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_document_date);
        }
        if (ObjectUtils.isEmpty(currency)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_currency);
        }
        if (ObjectUtils.isEmpty(period)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_period);
        }
        if (ObjectUtils.isNotEmpty(invoiceNo) && invoiceNo.toString().length() > 255) {
            throw new BusinessException(ValidationCode.inv_header_validate_max_length_invoice_no);
        }
    }
}
