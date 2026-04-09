package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;

public class CodeValidator {

    // Chi cho phep: A-Z, a-z, 0-9, _, -, .
    private static final String CODE_REGEX = "^[A-Za-z0-9._-]+$";

    public static String validateAndNormalize(String code) {
        if (code == null || code.trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_blank_code);
        }

        code = code.trim();

        // Check tieng viet co dau (unicode ngoai ASCII)
        if (!isAscii(code)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_code_utf_8);
        }

        // Check format
        if (!code.matches(CODE_REGEX)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_code_special);
        }

        return code;
    }

    public static String checkValidate(String code) {
        if (code == null) {
            return MessageContext.getMessage(ApplicationConstants.ValidationCode.not_blank_code.getMsg());
        }

        String normalized = code.trim();

        if (normalized.isEmpty()) {
            return MessageContext.getMessage(ApplicationConstants.ValidationCode.not_blank_code.getMsg());
        }

        // Kiem tra tieng viet co dau (non-ASCII)
        if (!isAscii(normalized)) {
            return MessageContext.getMessage(ApplicationConstants.ValidationCode.invalid_code_utf_8.getMsg());
        }

        // Kiem tra ky tu dac biet
        if (!normalized.matches(CODE_REGEX)) {
            return MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.invalid_code_special.getMsg()
            );
        }

        return null;
    }

    private static boolean isAscii(String s) {
        for (char c : s.toCharArray()) {
            if (c > 127) {
                return false;
            }
        }
        return true;
    }

}
