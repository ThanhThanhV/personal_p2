package com.xdp.inv.service.support;

import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.MdServiceShare;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.request.TransactionTypeRequest;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.hibernate.type.descriptor.DateTimeUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class SupportService {

    @Value("${nspace.service.application:scm-inv-service}")
    public String application;

    final MdServiceShare mdServiceShare;
    final MasterDataService masterDataService;
    final TransactionTypeSharedService transactionTypeSharedService;

    public Map<String, TransactionTypeDTO> getTransactionTypeMap(
            RequestContext context,
            Set<String> transCodes
    ) {
        if (ObjectUtils.isEmpty(transCodes)) {
            return Map.of();
        }

        TransactionTypeRequest request = TransactionTypeRequest.builder()
                .transactionTypeCodes(transCodes)
                .build();

        List<TransactionTypeDTO> list = transactionTypeSharedService.getByCodes(
                context.getCompanyId(),
                context.getRequester(),
                request
        );

        if (ObjectUtils.isEmpty(list)) {
            return Map.of();
        }

        return list.stream()
                .filter(dto -> ObjectUtils.isNotEmpty(dto.getCode()))
                .collect(Collectors.toMap(
                        TransactionTypeDTO::getCode,
                        Function.identity(),
                        (a, b) -> a
                ));
    }

    public void checkIsOpenPeriod(RequestContext context, ApplicationConstants.MODULE_ID moduleId, Instant checkDate) {
        masterDataService.checkPeriodIsOpen(context, ApplicationConstants.MODULE_ID.ALL.name(), checkDate, true);
        masterDataService.checkPeriodIsOpen(context, moduleId.name(), checkDate, true);
    }

    public String generateCode(
            RequestContext context,
            ApplicationConstants.EntityType entityType,
            String type,
            Map<String, Object> dataReplace
    ) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("application", this.application);
        payload.put("refType", "autoCode");

        String refId = entityType.getValue();
        if (ObjectUtils.isNotEmpty(type)) {
            refId = refId + ApplicationConstants.Symbol.DOT.getValue() + type;
        }
        payload.put("refId", refId);

        if (MapUtils.isNotEmpty(dataReplace)) {
            payload.put("dataReplace", dataReplace);
        }

        String code;
        try {
            code = mdServiceShare.genCodeByRef(context.getCompanyId(), context.getRequester(), payload, true);
            if (StringUtils.isBlank(code)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.not_found_config_generate_code);
            }
        } catch (Exception e) {
            log.error("---> SupportService.generateCode() ---> Error generating code for entityType [{}]: {}", entityType, e.getMessage(), e);
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.data_error_when_call_service,
                    "[MD-Service]",
                    e.getMessage()
            );
        }
        return validateGeneratedCode(entityType.getValue(), code);
    }

    public String generateCodeDate(
            RequestContext context,
            ApplicationConstants.EntityType entityType,
            String type,
            Map<String, Object> dataReplace,
            Instant date
    ) {
        if (date == null) {
            date = Instant.now();
        }
        String dateStr = DateUtils.formatDate(date, "yyyy-MM-dd'T'HH:mm:ssZ");
        Map<String, Object> payload = new HashMap<>();
        payload.put("application", this.application);
        payload.put("refType", "autoCode");

        String refId = entityType.getValue();
        if (ObjectUtils.isNotEmpty(type)) {
            refId = refId + ApplicationConstants.Symbol.DOT.getValue() + type;
        }
        payload.put("refId", refId);

        if (MapUtils.isNotEmpty(dataReplace)) {
            payload.put("dataReplace", dataReplace);
        }
        payload.put("date", dateStr);
        String code;
        try {
            code = mdServiceShare.genCodeByRef(context.getCompanyId(), context.getRequester(), payload, true);
            if (StringUtils.isBlank(code)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.not_found_config_generate_code);
            }
        } catch (Exception e) {
            log.error("---> SupportService.generateCode() ---> Error generating code for entityType [{}]: {}", entityType, e.getMessage(), e);
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.data_error_when_call_service,
                    "[MD-Service]",
                    e.getMessage()
            );
        }
        return validateGeneratedCode(entityType.getValue(), code);
    }

    public Map<Integer, String> generateCodeByMap(
            RequestContext context,
            ApplicationConstants.EntityType entityType,
            Integer count
    ) {
        return generateCodeByMap(context, entityType, Collections.emptyMap(), count);
    }

    public Map<Integer, String> generateCodeByMap(
            RequestContext context,
            ApplicationConstants.EntityType entityType,
            Map<String, Object> dataReplace,
            Integer count
    ) {
        List<String> codes = generateCodes(context, entityType, dataReplace, count);

        if (codes.size() != count) {
            log.warn("---> Generated codes size [{}] not equal requested count [{}]", codes.size(), count);
        }

        return mapIndexByCode(codes);
    }

    public List<String> generateCodes(
            RequestContext context,
            ApplicationConstants.EntityType entityType,
            Map<String, Object> dataReplace,
            Integer count
    ) {
        return generateCodes(context, entityType.getValue(), dataReplace, count);
    }

    /**
     * Sinh nhieu ma theo refId cau hinh MD GenCode.
     * Dung overload nay khi refId khong phai ten entity persistence.
     */
    public List<String> generateCodes(
            RequestContext context,
            String refId,
            Map<String, Object> dataReplace,
            Integer count
    ) {
        validateCount(count);

        List<String> codes;
        try {
            codes = mdServiceShare.genCodesByRef(
                    context.getCompanyId(), context.getRequester(),
                    this.application, "autoCode", refId, count,
                    new HashMap<>(), dataReplace, true
            );
            if (ObjectUtils.isEmpty(codes)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.not_found_config_generate_code);
            }
        } catch (Exception e) {
            log.error("---> SupportService.generateCodes() ---> Error generating code for refId [{}]: {}", refId, e.getMessage(), e);
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.data_error_when_call_service,
                    "[MD-Service]",
                    e.getMessage()
            );
        }
        return codes.stream().map(code -> validateGeneratedCode(refId, code)).toList();
    }

    private static String validateGeneratedCode(String refId, String code) {
        if (!ApplicationConstants.EntityType.lot.getValue().equalsIgnoreCase(refId)) {
            return code;
        }
        return CodeValidator.normalizeCode(CodeValidator.validateAndNormalize(code));
    }

    private void validateCount(Integer count) {
        if (count == null || count <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
    }

    public Map<Integer, String> mapIndexByCode(List<String> codes) {
        return IntStream.range(0, codes.size())
                .boxed()
                .collect(Collectors.toMap(
                        i -> i + 1,
                        codes::get,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));
    }

}
