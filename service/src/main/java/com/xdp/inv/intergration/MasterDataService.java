package com.xdp.inv.intergration;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.md.TransactionTypeDto;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.utils.HttpUtils;
import io.vertx.core.json.JsonObject;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@Slf4j
public class MasterDataService {
    @Value("${nspace.service.md.url}")
    public String uri;
    @Value("${nspace.service.md.headers}")
    public String headers;

    Map<Long, Map<String, TransactionTypeDto>> transactionTypeMap = new HashMap<>();

    @Getter
    public enum ContextPath {
        TRANSACTION_TYPE("/transaction-type/list?status=1");
        final String path;

        ContextPath(String path) {
            this.path = path;
        }
    }

    public TransactionTypeDto getTransactionType(RequestContext context, String code) {
        Map<String, TransactionTypeDto> result = new ConcurrentHashMap<>();
        if (transactionTypeMap.containsKey(context.getCompanyId())) {
            result = transactionTypeMap.get(context.getCompanyId());
        } else {
            result = fetchTransactionType(context);
        }
        if (result != null && result.containsKey(code)) {
            return result.get(code);
        }
        return null;
    }




    private Map<String, TransactionTypeDto> fetchTransactionType(RequestContext requestContext) {
        try {
            Map<String, TransactionTypeDto> results = new ConcurrentHashMap<>();
            String url = this.uri + ContextPath.TRANSACTION_TYPE.getPath();
            JsonObject headerRequest = new JsonObject(headers);
            headerRequest.put("cid", requestContext.getCompanyId());
            headerRequest.put("uid", requestContext.getRequester());
            BaseResponse<?> baseResponse = HttpUtils.internalGetRequest(url, headerRequest, List.class);
            if (baseResponse.isSuccess()) {
                List<Map<String, Object>> data = (List) baseResponse.getData();
                if (data != null && !data.isEmpty()) {
                    List<TransactionTypeDto> transactionTypes = TransactionTypeDto.of(data);
                    results = transactionTypes.stream().collect(Collectors.toMap(TransactionTypeDto::getCode, item -> item));
                    transactionTypeMap.put(requestContext.getCompanyId(), results);
                    return results;
                }
                return null;
            } else {
                throw new Exception(baseResponse.getMessage());
            }
        } catch (Exception ex) {
            log.error("Error when get from master data: {}", ex.getMessage());
        }
        return null;
    }

}
