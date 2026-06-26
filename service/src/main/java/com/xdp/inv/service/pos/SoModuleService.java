package com.xdp.inv.service.pos;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.pos.PageResult;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.md.sdk.dto.UnitDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional
@Slf4j
public class SoModuleService {

    @Value("${nspace.service.scm-so.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.scm-so.key:nothing}")
    private String serviceKey;


    public List<Map<String, Object>> listSoType(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        // 1. Thiết lập Headers
        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        headers.setContentType(MediaType.APPLICATION_JSON);

        // 2. Thiết lập Body cho Request POST
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("page", 0);
        requestBody.put("size", 50);
        requestBody.put("status", 1);

        HttpEntity<Map<String, Object>> requestHttp = new HttpEntity<>(requestBody, headers);
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/type/search");

        // 3. Thay đổi ParameterizedTypeReference để hứng thẳng Map<String, Object>
        var responseType = new ParameterizedTypeReference<BaseResponse<PageResult<Map<String, Object>>>>() {};
        List<Map<String, Object>> result = null;

        try {
            // 4. Gọi API POST
            var response = restTemplate.exchange(
                    builder.build().toUri(),
                    HttpMethod.POST,
                    requestHttp,
                    responseType
            );

            var body = response.getBody();
            if (body != null && body.getData() != null) {
                // Lấy thẳng content dạng List<Map<String, Object>>
                result = body.getData().getContent();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return result;
    }
}