package com.xdp.inv.service.pos;

import com.esotericsoftware.minlog.Log;
import com.xdp.erp.accounting.share.dto.*;
import com.xdp.md.sdk.dto.erp.AccountForwardDTO;
import com.xdp.scm_inv.sdk.dto.pos.PageResult;
import com.xdp.inv.dto.md.CurrencyDTO;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.md.sdk.dto.UnitDTO;
import com.xdp.md.sdk.dto.crm.CustomerDTO;
import com.xdp.md.sdk.dto.erp.*;
import com.xdp.scm_inv.sdk.dto.pos.PageResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional
@Slf4j
public class ErpMdModuleService {

    @Value("${nspace.service.md.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.md.key:nothing}")
    private String serviceKey;

    public List<CustomerDTO> listCustomer(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/crm-customer/get-all");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        List<CustomerDTO> customerDTOS = new ArrayList<>();

        return mapDataForCrmCustomer(result);
    }

    public List<TaxDTO> listTax(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/tax/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<TaxDTO>>>() {
        };


        List<TaxDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }


    public List<CustomerDTO> mapDataForCrmCustomer(List<Map<String, Object>> result) {
        List<CustomerDTO> customerDTOS = new ArrayList<>();
        for (Map<String, Object> rs : result) {
            CustomerDTO customerDTO = new CustomerDTO();
            customerDTO.setAccountCode((String) rs.get("accountCode"));
            customerDTO.setAccountName((String) rs.get("accountName"));
            customerDTO.setId(Long.parseLong(rs.get("id").toString()));
            customerDTO.setTaxCode((String) rs.get("taxCode"));
            customerDTOS.add(customerDTO);
        }
        return customerDTOS;
    }


    public List<CurrencyDTO> listCurrency(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/unit/is-currency");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<CurrencyDTO>>>() {
        };


        List<CurrencyDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public List<UnitDTO> getListUnit(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        // 1. Thiết lập Headers (giống hàm listCurrency)
        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();
        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/unit/search")
                .queryParam("page", 0)
                .queryParam("size", 9999)
                .queryParam("type", "item_unit");

        var responseType = new ParameterizedTypeReference<BaseResponse<PageResult<UnitDTO>>>() {
        };

        List<UnitDTO> result = null;

        try {
            var response = restTemplate.exchange(
                    builder.build().toUri(), // Dùng .build().toUri() thay vì buildAndExpand() nếu không có đường dẫn động {}
                    HttpMethod.GET,
                    requestHttp,
                    responseType
            );

            var body = response.getBody();
            if (body != null && body.getData() != null) {
                result = body.getData().getContent();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return result;
    }

    public List<SegmentValueDTO> listSegmentValueAll(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/segment-value/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<SegmentValueDTO>>>() {
        };

        List<SegmentValueDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public List<PaymentMethodDTO> listPaymentMethods(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/payment-method/get-all");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<PaymentMethodDTO>>>() {
        };

        List<PaymentMethodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public List<TransCoaDTO> getTransCoaByCode(Long cid, String uid, String transTypeCode) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();
        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        // 1. Keep the placeholder in the URL string
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/trans-coa/list-trans-by-code/{transactionTypeCode}");

        var responseType = new ParameterizedTypeReference<BaseResponse<List<TransCoaDTO>>>() {
        };

        // 2. Pass the variable into buildAndExpand to fill the placeholder
        var response = restTemplate.exchange(
                builder.buildAndExpand(transTypeCode).toUri(),
                HttpMethod.GET,
                requestHttp,
                responseType
        );

        return response.getBody().getData();
    }

    public List<ErpAccountDTO> getAllAccount(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        // 1. Keep the placeholder in the URL string
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/account/getAllByCid");

        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };

        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }


}