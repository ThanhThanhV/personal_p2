package com.xdp.inv.serial.support;

import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialGenCodeType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Cap va kiem tra ma serial he thong tu cau hinh MD GenCode {@code SERIAL}. */
@Component
@RequiredArgsConstructor
public class SerialCodeGenerationSupport {

    private final SupportService supportService;
    private final SerialRepo serialRepository;

    public List<String> generate(RequestContext context, int quantity) {
        if (quantity <= 0) {
            return List.of();
        }

        List<String> generatedCodes;
        try {
            // Quantity=100 chi goi MD mot lan de cap nguyen dai ma.
            generatedCodes = supportService.generateCodes(
                    context, SerialGenCodeType.SERIAL.getValue(), Map.of(), quantity);
        } catch (Exception exception) {
            throw new BusinessException(ValidationCode.serial_validate_generate_failed);
        }

        int actual = generatedCodes == null ? 0 : generatedCodes.size();
        if (actual != quantity) {
            throw new BusinessException(
                    ValidationCode.serial_validate_generate_quantity_mismatch,
                    quantity,
                    actual);
        }

        List<String> normalizedCodes = new ArrayList<>(quantity);
        Set<String> uniqueCodes = new HashSet<>(quantity);
        for (String generatedCode : generatedCodes) {
            String normalizedCode = CodeValidator.normalizeCode(generatedCode);
            if (!CodeValidator.isValidCode(normalizedCode)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_generate_code_invalid,
                        generatedCode);
            }
            if (!uniqueCodes.add(normalizedCode)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_generate_code_duplicate,
                        normalizedCode);
            }
            normalizedCodes.add(normalizedCode);
        }

        // Kiem tra ca hai namespace trong mot query. Rang buoc unique trong database
        // la hang rao cuoi neu mot request supplier chen trung dung luc nay.
        List<com.xdp.inv.model.Serial> existing = serialRepository
                .findByCompanyIdAndNormalizedAnySerialCodeIn(
                        context.getCompanyId(), uniqueCodes);
        if (!existing.isEmpty()) {
            String conflictCode = uniqueCodes.stream().filter(code -> existing.stream()
                    .anyMatch(serial -> code.equals(CodeValidator.normalizeCode(
                            serial.getSerialCode()))
                            || code.equals(CodeValidator.normalizeCode(
                            serial.getSupplierSerialCode()))))
                    .findFirst().orElse("");
            throw new BusinessException(
                    ValidationCode.serial_validate_namespace_ambiguous,
                    conflictCode);
        }

        // Neu transaction local rollback, dai ma MD da cap co the co khoang trong.
        // Khong tai su dung ma da cap de tranh hai request sinh trung dinh danh.
        return List.copyOf(normalizedCodes);
    }
}
