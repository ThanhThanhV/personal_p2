package com.xdp.inv.wms.validation;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;

/** Quy tac ma dung chung cho dau yeu cau va tac vu WMS. */
public final class WmsDocumentCodeValidator {

    public static final int MAX_CODE_LENGTH = 50;

    private WmsDocumentCodeValidator() {
    }

    public static String normalize(String value) {
        String code = CodeValidator.normalizeCode(CodeValidator.validateAndNormalize(value));
        if (code.length() > MAX_CODE_LENGTH) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_code_format, MAX_CODE_LENGTH);
        }
        return code;
    }

    /** Khong am tham doi ma cu vi cac dong va chung tu khac dang tham chieu ma nay. */
    public static void validateStored(String code) {
        if (!normalize(code).equals(code)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_code_format, MAX_CODE_LENGTH);
        }
    }

    public static void validateUnchanged(String storedCode, String requestedCode) {
        validateStored(storedCode);
        if (requestedCode != null && !storedCode.equals(normalize(requestedCode))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_document_code);
        }
    }
}
