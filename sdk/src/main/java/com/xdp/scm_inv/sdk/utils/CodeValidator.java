package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;

import java.util.Locale;

public class CodeValidator {

    // Chi cho phep: A-Z, a-z, 0-9, _, -, .
    private static final String CODE_REGEX = "^[A-Za-z0-9._-]+$";

    // Don vi tinh duoc luu dang ma ASCII viet hoa, viet lien. Vi du: KG, EA, M2.
    private static final String UNIT_REGEX = "^[A-Z0-9]+$";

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

    /**
     * Validate va chuan hoa ma don vi tinh cho luong xu ly truc tiep.
     *
     * <p>Khoang trang o hai dau duoc loai bo, ky tu thuong duoc chuyen thanh
     * ky tu hoa. Khoang trang ben trong, ky tu co dau va ky tu dac biet khong
     * hop le.</p>
     *
     * @param unit ma don vi tinh can validate
     * @return ma don vi tinh da trim va viet hoa
     * @throws BusinessException neu ma rong hoac sai dinh dang
     */
    public static String validateAndNormalizeUnit(String unit) {
        String normalized = normalizeUnit(unit);

        if (normalized == null || normalized.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_blank_unit);
        }

        if (!normalized.matches(UNIT_REGEX)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_unit_format);
        }

        return normalized;
    }

    /**
     * Validate ma don vi tinh cho luong import/batch can tra message theo row.
     *
     * @return message da translate neu co loi; {@code null} neu hop le
     */
    public static String checkValidateUnit(String unit) {
        String normalized = normalizeUnit(unit);

        if (normalized == null || normalized.isEmpty()) {
            return MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.not_blank_unit.getMsg()
            );
        }

        if (!normalized.matches(UNIT_REGEX)) {
            return MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.invalid_unit_format.getMsg()
            );
        }

        return null;
    }

    /**
     * Chuan hoa ma don vi tinh sau khi luong tra message da validate thanh cong.
     */
    public static String normalizeUnit(String unit) {
        return unit == null ? null : unit.trim().toUpperCase(Locale.ROOT);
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
