package com.xdp.inv.service.external;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Service
public class ExecuteErpMdService {

    @Value("${nspace.service.md.URL:nothing}")
    public String MdServiceURL;

    @Value("${nspace.service.md.headers:nothing}")
    public String MdServiceHeaders;

    @Value("${nspace.service.md.key:nothing}")
    public String MdServiceKey;

    protected HttpHeaders createHeader(RequestContext context) {
        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(context.getCompanyId()));
        headers.set("uid", context.getRequester());
        headers.set("key", MdServiceKey);
        return headers;
    }

    public Map<String, Object> getTransByCode(RequestContext context, String transCode) {
        String URI = this.MdServiceURL + "/erp/trans-coa/list-trans-by-code/" + transCode;
        try {
            Map<String, Object> payload = new HashMap<>();


            HttpHeaders headers = createHeader(context);
            HttpEntity<?> request = new HttpEntity<>(payload, headers);

            RestTemplate restTemplate = new RestTemplate();
            ParameterizedTypeReference<BaseResponse<Map<String, Object>>> responseType = new ParameterizedTypeReference<>() {
            };
            var response = restTemplate.exchange(URI, HttpMethod.GET, request, responseType);

            if (ObjectUtils.isEmpty(response.getBody())) {
                return Collections.emptyMap();
            }

            return response.getBody().getData();
        } catch (Exception e) {
            log.error("---> MD-Service ---> Call API: [{}], Message Error: [{}]", URI, e.getMessage());
            throw new BusinessException(e.getMessage(), e);
        }
    }

}
