package com.xdp.inv.service.pos;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.mrp.sdk.dto.search.BomSharedSearch;
import com.xdp.scm_inv.sdk.dto.pos.PosBomSharedDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.List;

@Service
@Transactional
@Slf4j
public class MrpService {

    @Value("${nspace.service.mrp.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.mrp.key:nothing}")
    private String serviceKey;

    public List<PosBomSharedDTO> searchBom(RequestContext context, BomSharedSearch search) {
        RestTemplate restTemplate = new RestTemplate();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("uid", context.getRequester());
        headers.set("cid", String.valueOf(context.getCompanyId()));
        headers.set("key", serviceKey);

        HttpEntity<BomSharedSearch> requestHttp = new HttpEntity<>(search, headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/bom/shared/search");

        ParameterizedTypeReference<BaseResponse<List<PosBomSharedDTO>>> responseType =
                new ParameterizedTypeReference<>() {
                };

        try {
            ResponseEntity<BaseResponse<List<PosBomSharedDTO>>> response = restTemplate.exchange(
                    builder.build().toUri(),
                    HttpMethod.POST,
                    requestHttp,
                    responseType
            );

            BaseResponse<List<PosBomSharedDTO>> body = response.getBody();
            return (body != null && body.getData() != null) ? body.getData() : new ArrayList<>();
        } catch (Exception e) {
            log.error("Lỗi khi gọi API mrp searchBom: ", e);
            return new ArrayList<>();
        }
    }
}