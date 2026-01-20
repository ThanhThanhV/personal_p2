package com.xdp.inv.integration;

import com.xdp.inv.dto.md.AccountDto;
import com.xdp.inv.dto.md.CurrencyDto;
import com.xdp.inv.dto.md.TransactionTypeDetailDto;
import com.xdp.inv.dto.md.TransactionTypeDto;
import com.xdp.scm_inv.sdk.dto.erp.ManagementAccountDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.HttpUtils;
import io.vertx.core.json.JsonObject;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
@Slf4j
public class MasterDataService {

    @Value("${nspace.service.md.url}")
    public String uri;

    @Value("${nspace.service.md.headers}")
    public String headers;

    Map<Long, Map<String, TransactionTypeDto>> transactionTypeMap = new HashMap<>();
    Map<Long, Map<String, CurrencyDto>> currencyMap = new HashMap<>();
    Map<Long, Map<String, AccountDto>> accountingMap = new HashMap<>();
    Map<Long, Map<String, TransactionTypeDetailDto>> transactionTypeDetailMap = new HashMap<>();

    @Getter
    public enum ContextPath {
        TRANSACTION_TYPE("/erp/transaction-type/list?status=1"),
        TRANSACTION_COA("/erp/trans-coa/list-trans-by-code/"),
        CURRENCY("/unit/list?type=currency&status=1"),
        ACCOUNTING("/erp/account/list?status=1"),
        PERIOD_IS_OPEN("/erp/period/check-period-is-open"),
        PERIOD_BY_DATE("/erp/period/get-period-by-date"),
        MANAGEMENT_ACCOUNTING("/erp/management-accounting/list?status=1");

        final String path;

        ContextPath(String path) {
            this.path = path;
        }
    }

    public Boolean checkPeriodIsOpen(RequestContext context, String module, Date date, boolean isThrow) {
        try {
            ApplicationConstants.MODULE_ID moduleType = ApplicationConstants.MODULE_ID.valueOf(module);

            String url = String.format(
                    "%s%s?moduleId=%d&date=%s",
                    this.uri,
                    ContextPath.PERIOD_IS_OPEN.getPath(),
                    moduleType.getValue(),
                    DateUtils.format(date, DateUtils.PATTERN_DATE_FORMAT_DMY)
            );

            JsonObject headersJson = new JsonObject(headers)
                    .put("cid", context.getCompanyId())
                    .put("uid", context.getRequester());

            BaseResponse<Boolean> response = HttpUtils.internalGetRequest(url, headersJson, Boolean.class);

            // false = đóng kỳ hoặc API trả null/false
            boolean result = Boolean.TRUE.equals(response.getData());

            if (isThrow && !result) {
                throw new BusinessException(ApplicationConstants.ValidationCode.data_has_closed_period);
            }

            return result;

        } catch (Exception e) {
            log.error("---> Error while checking period open: {}", e.getMessage(), e);

            if (isThrow) {
                // Lỗi API cũng coi là đóng kỳ
                throw new BusinessException(ApplicationConstants.ValidationCode.data_has_closed_period);
            }

            return false; // không throw thì trả đóng kỳ
        }
    }

    public TransactionTypeDto getTransactionType(RequestContext context, String code) {
        return getByCode(context, transactionTypeMap, ContextPath.TRANSACTION_TYPE.getPath(), code, TransactionTypeDto.class);
    }

    public CurrencyDto getCurrency(RequestContext context, String code) {
        return getByCode(context, currencyMap, ContextPath.CURRENCY.getPath(), code, CurrencyDto.class);
    }

    public AccountDto getAccounting(RequestContext context, String code) {
        return getByCode(context, accountingMap, ContextPath.ACCOUNTING.getPath(), code, AccountDto.class);
    }

    public TransactionTypeDetailDto getCOA(RequestContext context, String code) throws Exception {
        if (!transactionTypeDetailMap.containsKey(context.getCompanyId())) {
            transactionTypeDetailMap.put(context.getCompanyId(), fetchCoa(context, code));
        }
        Map<String, TransactionTypeDetailDto> result = transactionTypeDetailMap.get(context.getCompanyId());
        if (result == null || !result.containsKey(code)) {
            transactionTypeDetailMap.put(context.getCompanyId(), fetchCoa(context, code));
        }
        if (result != null && result.containsKey(code)) {
            return result.get(code);
        }
        return null;
    }

    public Map<String, ManagementAccountDTO> getManagementAccounting(RequestContext context) {
        Map<String, ManagementAccountDTO> result = new HashMap<>();
        Map<Long, Map<String, ManagementAccountDTO>> data = fetch(context, ContextPath.MANAGEMENT_ACCOUNTING.getPath(), "accountCode", ManagementAccountDTO.class);
        if (data != null) {
            result.putAll(data.get(context.getCompanyId()));
        }
        return result;
    }


    private <T> T getByCode(RequestContext context, Map<Long, Map<String, T>> cached, String path, String code, Class<T> clazz) {
        if (!cached.containsKey(context.getCompanyId())) {
            cached.putAll(Objects.requireNonNull(fetch(context, path, "code", clazz)));
        }
        Map<String, T> result = cached.get(context.getCompanyId());
        if (result == null || !result.containsKey(code)) {
            cached.putAll(Objects.requireNonNull(fetch(context, path, "code", clazz)));
        }
        if (result != null && result.containsKey(code)) {
            return result.get(code);
        }
        return null;

    }

    private <T> Map<Long, Map<String, T>> fetch(RequestContext requestContext, String path, String key, Class<T> clazz) {
        try {
            Map<Long, Map<String, T>> results = new ConcurrentHashMap<>();
            String url = this.uri + path;
            JsonObject headerRequest = new JsonObject(headers);
            headerRequest.put("cid", requestContext.getCompanyId());
            headerRequest.put("uid", requestContext.getRequester());
            BaseResponse<?> baseResponse = HttpUtils.internalGetRequest(url, headerRequest, List.class);
            if (baseResponse.isSuccess()) {
                List<Map<String, Object>> raws = (List) baseResponse.getData();
                if (raws != null && !raws.isEmpty()) {
                    Map<String, T> data = new HashMap<>();
                    raws.forEach(item -> {
                        if (item.containsKey(key)) {
                            data.put(item.get(key).toString(), new JsonObject(item).mapTo(clazz));
                        }

                    });
                    results.put(requestContext.getCompanyId(), data);
                }
                return results;
            } else {
                throw new Exception(baseResponse.getMessage());
            }
        } catch (Exception ex) {
            log.error("Error when get from master data: {}", ex.getMessage());
        }
        return null;
    }

    public JsonObject fetchPeriod(RequestContext requestContext, Date date) throws Exception {
        String url = this.uri + ContextPath.PERIOD_BY_DATE.getPath();
        JsonObject headerRequest = new JsonObject(headers);
        headerRequest.put("cid", requestContext.getCompanyId());
        headerRequest.put("uid", requestContext.getRequester());
        JsonObject payload = new JsonObject();
        payload.put("periodDate", date);
        HttpEntity<?> httpEntity = HttpUtils.createRequestEntity(HttpMethod.POST, HttpUtils.of(headerRequest), payload);
        BaseResponse<?> baseResponse = HttpUtils.internalRequest(url, HttpMethod.POST, httpEntity, Map.class);
        if (baseResponse.isSuccess()) {
            return JsonObject.mapFrom(baseResponse.getData());
        }
        return null;
    }

    public Map<String, TransactionTypeDetailDto> fetchCoa(RequestContext requestContext, String code) throws Exception {
        Map<String, TransactionTypeDetailDto> mapper = transactionTypeDetailMap.getOrDefault(requestContext.getCompanyId(), new ConcurrentHashMap<>());
        String url = this.uri + ContextPath.TRANSACTION_COA.getPath() + code;
        JsonObject headerRequest = new JsonObject(headers);
        headerRequest.put("cid", requestContext.getCompanyId());
        headerRequest.put("uid", requestContext.getRequester());
        BaseResponse<?> baseResponse = HttpUtils.internalGetRequest(url, headerRequest, List.class);
        if (baseResponse.isSuccess()) {
            List<Map<String, Object>> raws = (List) baseResponse.getData();
            List<TransactionTypeDetailDto> transactionTypeDetails = TransactionTypeDetailDto.of(raws);
            if (transactionTypeDetails != null && !transactionTypeDetails.isEmpty()) {
                TransactionTypeDetailDto transactionTypeDetailDto = transactionTypeDetails.getFirst();
                mapper.put(code, transactionTypeDetailDto);
            }
            return mapper;
        }
        return null;
    }


}
