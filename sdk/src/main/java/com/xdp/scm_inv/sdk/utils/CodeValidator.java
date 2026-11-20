package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

public class CodeValidator {

    // Chi cho phep: A-Z, a-z, 0-9, _, -, .
    private static final String CODE_REGEX = "^[A-Za-z0-9._-]+$";

    // Don vi tinh duoc luu dang ma ASCII viet hoa, viet lien. Vi du: KG, EA, M2.
    private static final String UNIT_REGEX = "^[A-Z0-9]+$";

    // Ma phuong phap tinh gia co the dung dau gach duoi. Vi du: NO_COST.
    private static final String PRICING_METHOD_REGEX = "^[A-Z][A-Z0-9_]*$";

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

    /**
     * Mã danh mục nhập mới chỉ nhận ASCII/số/_; cập nhật chỉ giữ ngoại lệ từ mã đã lưu.
     */
    public static boolean isValidCatalogCode(String code, String existingCode) {
        return code != null && !code.isBlank() && code.codePoints().noneMatch(Character::isISOControl)
                && (Objects.equals(code, existingCode) || code.matches("[A-Za-z0-9_]+"));
    }

    public static void validateCatalogCode(String code, String existingCode) {
        if (!isValidCatalogCode(code, existingCode)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_catalog_code);
        }
    }

    /**
     * Chuan hoa ma de luu va so sanh nhat quan.
     * Chi loai bo khoang trang hai dau va chuyen sang chu hoa, khong tu y
     * xoa ky tu sai vi co the lam hai ma khac nhau thanh cung mot ma.
     */
    public static String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Kiem tra ma chi gom chu cai khong dau, chu so, dau cham, gach duoi va gach ngang.
     */
    public static boolean isValidCode(String code) {
        return code != null && code.matches(CODE_REGEX);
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

    /**
     * Validate va chuan hoa ma phuong phap tinh gia cho luong xu ly truc tiep.
     * Khoang trang hai dau duoc loai bo va ky tu thuong duoc chuyen thanh ky tu hoa.
     */
    public static String validateAndNormalizePricingMethod(String pricingMethod) {
        String normalized = normalizePricingMethod(pricingMethod);

        if (normalized == null || normalized.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_blank_pricing_method);
        }

        if (!normalized.matches(PRICING_METHOD_REGEX)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_pricing_method_format);
        }

        if (!isSupportedPricingMethod(normalized)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.unsupported_pricing_method);
        }

        return normalized;
    }

    /**
     * Validate ma phuong phap tinh gia cho import/batch can tra message theo row.
     *
     * @return message da translate neu co loi; {@code null} neu hop le
     */
    public static String checkValidatePricingMethod(String pricingMethod) {
        String normalized = normalizePricingMethod(pricingMethod);

        if (normalized == null || normalized.isEmpty()) {
            return MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.not_blank_pricing_method.getMsg()
            );
        }

        if (!normalized.matches(PRICING_METHOD_REGEX)) {
            return MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.invalid_pricing_method_format.getMsg()
            );
        }

        if (!isSupportedPricingMethod(normalized)) {
            return MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.unsupported_pricing_method.getMsg()
            );
        }

        return null;
    }

    public static String normalizePricingMethod(String pricingMethod) {
        return ApplicationConstants.PricingMethod.canonicalValue(pricingMethod);
    }

    /**
     * Chặn đổi phương pháp tính giá trong luồng trực tiếp (API, sync).
     * Luồng chốt tồn kho chuyên biệt sau này sẽ quản lý quyền thay đổi riêng.
     */
    public static void validatePricingMethodNotChanged(
            String currentMethod,
            String requestedMethod
    ) {
        if (hasPricingMethodChanged(currentMethod, requestedMethod)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_validate_not_change_pricing_method
            );
        }
    }

    /**
     * Kiểm tra đổi phương pháp tính giá cho import/batch cần trả message theo từng row.
     *
     * @return message đã translate nếu bị chặn; {@code null} nếu không thay đổi
     */
    public static String checkPricingMethodNotChanged(
            String currentMethod,
            String requestedMethod
    ) {
        if (!hasPricingMethodChanged(currentMethod, requestedMethod)) {
            return null;
        }

        return MessageContext.getMessage(
                ApplicationConstants.ValidationCode.item_validate_not_change_pricing_method.getMsg()
        );
    }

    private static boolean hasPricingMethodChanged(
            String currentMethod,
            String requestedMethod
    ) {
        // Cho phép khởi tạo Item cũ chưa có phương pháp; đây chưa được xem là thay đổi.
        if (currentMethod == null || currentMethod.trim().isEmpty()) {
            return false;
        }

        String normalizedCurrent = normalizePricingMethod(currentMethod);
        String normalizedRequested = normalizePricingMethod(requestedMethod);

        return !Objects.equals(normalizedCurrent, normalizedRequested);
    }

    private static boolean isSupportedPricingMethod(String pricingMethod) {
        return ApplicationConstants.PricingMethod.isSupported(pricingMethod);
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
