package com.xdp.inv.service.pos;

import com.esotericsoftware.minlog.Log;
import com.xdp.erp.accounting.share.dto.*;
import com.xdp.erp.accounting.share.dto.AccountForwardDTO;
import com.xdp.scm_inv.sdk.dto.pos.PageResult;
import com.xdp.inv.dto.md.CurrencyDTO;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.md.sdk.dto.CurrencyDetailDTO;
import com.xdp.md.sdk.dto.UnitDTO;
import com.xdp.md.sdk.dto.crm.CustomerDTO;
import com.xdp.md.sdk.dto.erp.*;
import com.xdp.md.sdk.dto.scm.ItemDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
@Slf4j
public class ErpMdModuleService {

    @Value("${nspace.service.md.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.md.key:nothing}")
    private String serviceKey;


    protected HttpEntity<ResponseEntity> getRequest(String requestUserId, long companyId) {
        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", requestUserId);
        headers.set("cid", String.valueOf(companyId));
        headers.set("key", serviceKey);
        HttpEntity<ResponseEntity> request = new HttpEntity<>(headers);
        return request;
    }

    protected HttpHeaders createHeader(String userId, Long companyId) {
        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", userId);
        headers.set("cid", String.valueOf(companyId));
        headers.set("key", serviceKey);
        return headers;
    }

    // -------------------------------------------------Asset-------------------------------------------------
    public List<Long> listAssetIdsByAssetTypeIds(
            String uid,
            Long cid,
            List<Integer> ids
    ) {

        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }

        RestTemplate restTemplate = new RestTemplate();

        HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);
        headers.setContentType(MediaType.APPLICATION_JSON);

        Map<String, Object> body = new HashMap<>();
        body.put("types", ids);

        HttpEntity<Map<String, Object>> requestHttp =
                new HttpEntity<>(body, headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/asset/get-asset-id-by-type");

        ParameterizedTypeReference<BaseResponse<List<Long>>> responseType =
                new ParameterizedTypeReference<>() {
                };

        var response = restTemplate.exchange(
                builder.toUriString(),
                HttpMethod.POST,
                requestHttp,
                responseType
        );

        BaseResponse<List<Long>> responseBody = response.getBody();

        if (responseBody == null || responseBody.getData() == null) {
            return Collections.emptyList();
        }

        return responseBody.getData();
    }


    public List<TaxDTO> getListTaxByIds(Long cid, String uid, List<Long> ids, Integer status) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();
        map.put("ids", ids);
        map.put("status", status);

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/tax/list-by-ids");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<TaxDTO>>>() {
        };

        List<TaxDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return result;
    }

    public List<ItemGroupDTO> getListItemGroup(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);


        HttpEntity requestHttp = new HttpEntity<>(headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/item-group/list-by-status");
        builder.queryParam("status", 1);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ItemGroupDTO>>>() {
        };

        List<ItemGroupDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return result;
    }

    public Map<Long,ItemDTO> getAllItem(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", String.valueOf(uid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();


        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/item/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ItemDTO>>>() {
        };

        List<ItemDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        if (ObjectUtils.isEmpty(result)) return new HashMap<>();
        return result.stream()
                .collect(Collectors.toMap(
                        itemDTO -> itemDTO.getId(), // Key
                        itemDTO -> itemDTO          // Value
                ));
    }


    public AssetDTO putAssetDTOById(Long cid, String uid, AssetDTO asset) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        ObjectMapper oMapper = new ObjectMapper();
        Map<String, Object> map = oMapper.convertValue(asset, Map.class);

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/asset/dto/" + asset.getId());
        var responseType = new ParameterizedTypeReference<BaseResponse<AssetDTO>>() {
        };


        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.PUT, requestHttp, responseType);
        var body = response.getBody();
        var result = body != null ? body.getData() : null;
        return result;
    }

    public void updateAssetGroup(Long cid, String uid, Long id, Long groupId) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/asset/update-asset-group/" + id + "/" + groupId);
        var responseType = new ParameterizedTypeReference<>() {
        };

        restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.PUT, requestHttp, responseType);
    }


    public AssetDTO getAssetById(Long cid, String uid, Long id) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/asset/" + id);
        var responseType = new ParameterizedTypeReference<BaseResponse<AssetDTO>>() {
        };


        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        var result = body != null ? body.getData() : null;
        return result;
    }

    public AutoFieldDTO getByCodeType(Long cid, String uid, String codeType) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/auto-field/get-by-code-type?codeType=" + codeType);
        var responseType = new ParameterizedTypeReference<BaseResponse<AutoFieldDTO>>() {
        };

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        var result = body != null ? body.getData() : null;
        return result;
    }

    public SegmentDTO getSegmentByCode(Long cid, String uid, String codeType) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/segment/get-by-code/" + codeType);
        var responseType = new ParameterizedTypeReference<BaseResponse<SegmentDTO>>() {
        };

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        var result = body != null ? body.getData() : null;
        return result;
    }

    public List<SegmentDTO> getSegmentByControlling(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/segment/get-by-controlling-area");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<SegmentDTO>>>() {
        };
        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        var result = body != null ? body.getData() : null;
        return result;
    }

    public CurrencyDetailDTO getCurrencyByCode(Long cid, String uid, String code) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        HttpEntity<?> requestHttp = new HttpEntity<>(headers);
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/exchange/currency/get-by-code")
                .queryParam("code", code);

        var responseType = new ParameterizedTypeReference<BaseResponse<CurrencyDetailDTO>>() {
        };
        ResponseEntity<BaseResponse<CurrencyDetailDTO>> response =
                restTemplate.exchange(
                        builder.build(true).toUri(),
                        HttpMethod.GET,
                        requestHttp,
                        responseType
                );
        BaseResponse<CurrencyDetailDTO> body = response.getBody();
        return body != null ? body.getData() : null;
    }

    public List<AssetGroupDTO> getAllAssetGroup(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/asset-group/get-all");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<AssetGroupDTO>>>() {
        };


        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        var result = body != null ? body.getData() : null;
        return result;
    }

//    public List<Map<String, Object>> listAllAsset(Long cid, String uid) {
//        RestTemplate restTemplate = new RestTemplate();
//
//        final HttpHeaders headers = new HttpHeaders();
//        headers.set("uid", uid);
//        headers.set("cid", String.valueOf(cid));
//        headers.set("key", serviceKey);
//
//        Map<String, Object> map = new HashMap<>();
//
//        HttpEntity requestHttp = new HttpEntity<>(map, headers);
//
//        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/asset/get-all");
//        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
//        };
//
//        List<Map<String, Object>> result = null;
//
//        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
//        var body = response.getBody();
//        result = body != null ? body.getData() : new ArrayList<>();
//        return result;
//    }

    public List<TechClearingDTO> listAllTechClearing(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/tech-clearing/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<TechClearingDTO>>>() {
        };

        List<TechClearingDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public List<AssetDTO> listAssetByIds(Long cid, String uid, List<Long> ids) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        map.put("ids", ids);
        map.put("status", Constants.ENTITY_ACTIVE);

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/asset/ids");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<AssetDTO>>>() {
        };

        List<AssetDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public List<AssetDTO> listAssetForReport(Long cid, String uid, Map<String, Object> request) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = createHeader(uid, cid);

        HttpEntity requestHttp = new HttpEntity<>(request, headers);
        String url = baseUrl + "/erp/asset/accounting";
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(url);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<AssetDTO>>>() {
        };

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        return response.getBody() != null ? response.getBody().getData() : new ArrayList<>();
    }

    //-------------------------------------------------Account-------------------------------------------------

    public List<ErpAccountDTO> getAllAccountByCid(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        headers.set("uid", uid);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/getAllByCid");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };

        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public ErpAccountDTO getAccountById(String uid, Long cid, Long id) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/" + id);
        var responseType = new ParameterizedTypeReference<BaseResponse<ErpAccountDTO>>() {
        };

        ErpAccountDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<ErpAccountDTO> listAccountIds(Long cid, String uid, String accountTypeParam) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/list-account-with-type").queryParam("accountType", accountTypeParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };

        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<ErpAccountDTO> listByReconAccountType(Long cid, String uid, Integer reconAccountType) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/list-by-recon-type").queryParam("reconAccountType", reconAccountType);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };


        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public List<ErpAccountDTO> listByReconAccountTypeWithoutCid(Integer reconAccountType) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/list-by-recon-type-no-cid").queryParam("reconAccountType", reconAccountType);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };


        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public List<ErpAccountDTO> listAccountByIds(Long cid, String uid, Set<Long> accountIds) {

        var accountIdsParam = String.join(",", accountIds.stream().map(String::valueOf).toArray(String[]::new));


        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/search-by-ids").queryParam("ids", accountIdsParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };

        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<ErpAccountDTO> accountByIds(Long cid, String uid, Set<Long> accountIds) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        headers.setContentType(MediaType.APPLICATION_JSON);

        // Convert Set to List and use it as request body
        List<Long> accountIdsList = new ArrayList<>(accountIds);

        HttpEntity<List<Long>> requestHttp = new HttpEntity<>(accountIdsList, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/get-by-ids");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };

        List<ErpAccountDTO> result = null;

        try {
            var response = restTemplate.exchange(
                    builder.buildAndExpand().toUri(),
                    HttpMethod.POST, // Changed to POST to match endpoint
                    requestHttp,
                    responseType
            );
            var body = response.getBody();
            if (body != null) {
                result = body.getData();
            }
        } catch (Exception e) {
            throw e; // or handle gracefully based on your requirements
        }

        return result;
    }

    public List<ErpAccountDTO> listByAccountCode(Long cid, String uid, String accountCode) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/list-by-code").queryParam("accountCode", accountCode);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };


        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public ErpAccountDTO findByIntermediaryAccount(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/find-by-intermediaryAccount");
        var responseType = new ParameterizedTypeReference<BaseResponse<ErpAccountDTO>>() {
        };

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        return body.getData();
    }

    public TransactionTypeDTO findTransactionTypeByCode(Long cid, String uid, String code) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/transaction-type/get-by-code/" + code);
        var responseType = new ParameterizedTypeReference<BaseResponse<TransactionTypeDTO>>() {
        };

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        return body.getData();
    }


    public List<SalePersonDTO> listBySalePersons(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/sale-person/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<SalePersonDTO>>>() {
        };
        List<SalePersonDTO> result = null;
        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return result;
    }

    public List<ErpAccountDTO> listAccountBySobId(Long cid, String uid, Long sobId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account/set-of-book").queryParam("sobId", sobId);

        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };


        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public List<AccountLevelDTO> listAccountLevel(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account-level/search");

        var responseType = new ParameterizedTypeReference<BaseResponse<List<AccountLevelDTO>>>() {
        };


        List<AccountLevelDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public List<AccountLevelDTO> listAccountLevelByAccountIds(Long cid, String uid, List<Long> accountIds) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        HttpEntity requestHttp = new HttpEntity<>(accountIds, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account-level/getByAccountIds");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<AccountLevelDTO>>>() {
        };

        List<AccountLevelDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }


    //-------------------------------------------------Customer-------------------------------------------------
    public List<CustomerDTO> getAllCustomerByCid(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        headers.set("status", String.valueOf(Constants.STATE_ACTIVE));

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

    public CustomerDTO mapDataForCrmCustomer(Map<String, Object> rs) {
        CustomerDTO customerDTO = new CustomerDTO();
        customerDTO.setAccountCode((String) rs.get("accountCode"));
        customerDTO.setAccountName((String) rs.get("accountName"));
        customerDTO.setId(Long.parseLong(rs.get("id").toString()));
        customerDTO.setAccountAddress((String) rs.get("accountAddress"));
        customerDTO.setAccountPhone((String) rs.get("accountPhone"));
        customerDTO.setTaxCode((String) rs.get("taxCode"));

        return customerDTO;
    }

    public List<CustomerDTO> listCustomerByIds(Long cid, String uid, Set<Long> customerIds) {

        var customerIdsParam = String.join(",", customerIds.stream().map(String::valueOf).toArray(String[]::new));


        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/crm-customer/search-by-ids").queryParam("ids", customerIdsParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        List<CustomerDTO> customerDTOS = new ArrayList<>();

        return mapDataForCrmCustomer(result);

    }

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

    public CustomerDTO getCustomerById(Long cid, String uid, Long id) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/crm-customer/" + id.toString());
        var responseType = new ParameterizedTypeReference<BaseResponse<Map<String, Object>>>() {
        };

        Map<String, Object> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        List<CustomerDTO> customerDTOS = new ArrayList<>();

        return mapDataForCrmCustomer(result);
    }

    public CustomerDTO getCustomerByIdFromCrm(
            Long cid, String uid, Long id) {

        RestTemplate restTemplate = new RestTemplate();

        HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        HttpEntity<Void> requestHttp = new HttpEntity<>(headers);

        String url = baseUrl + "/crm-customer/" + id;

        ParameterizedTypeReference<BaseResponse<CustomerDTO>> responseType =
                new ParameterizedTypeReference<>() {
                };

        try {
            ResponseEntity<BaseResponse<CustomerDTO>> response =
                    restTemplate.exchange(url, HttpMethod.GET, requestHttp, responseType);

            BaseResponse<CustomerDTO> body = response.getBody();

            if (body == null || body.getData() == null) {
                return null;
            }

            return body.getData();

        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            return null;
        }
    }


    //-------------------------------------------------Tax-------------------------------------------------
    public List<TaxCoaDTO> listTaxCoa(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/tax-coa/get-all");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<TaxCoaDTO>>>() {
        };


        List<TaxCoaDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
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

    public List<TaxCoaDTO> listTaxCoaDTO(Long cid, String uid, List<Long> taxIds) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        HttpEntity requestHttp = new HttpEntity<>(taxIds, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/tax-coa/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<TaxCoaDTO>>>() {
        };

        List<TaxCoaDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    //-------------------------------------------------Vendor-------------------------------------------------
    public List<VendorDTO> getAllVendorByCid(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        headers.set("status", String.valueOf(Constants.STATE_ACTIVE));

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/scm/vendor/get-all");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return mapToSCMVendor(result);
    }

    public List<VendorDTO> mapToSCMVendor(List<Map<String, Object>> result) {
        List<VendorDTO> vendorDTOS = new ArrayList<>();
        for (Map<String, Object> rs : result) {
            VendorDTO vendorDTO = new VendorDTO();
            vendorDTO.setVendorCode((String) rs.get("code"));
            vendorDTO.setVendorName((String) rs.get("nameViPri"));
            vendorDTO.setId(Long.parseLong(rs.get("id").toString()));
            vendorDTO.setAddress1((String) rs.get("address1"));
            vendorDTO.setAddress2((String) rs.get("address2"));
            vendorDTO.setTaxCode((String) rs.get("taxCode"));
            vendorDTOS.add(vendorDTO);
        }
        return vendorDTOS;
    }

    public VendorDTO mapToSCMVendor(Map<String, Object> rs) {
        VendorDTO vendorDTO = new VendorDTO();
        vendorDTO.setVendorCode((String) rs.get("code"));
        vendorDTO.setVendorName((String) rs.get("nameViPri"));
        vendorDTO.setId(Long.parseLong(rs.get("id").toString()));
        vendorDTO.setAddress1((String) rs.get("address1"));
        vendorDTO.setAddress2((String) rs.get("address2"));
        vendorDTO.setTaxCode((String) rs.get("taxCode"));
        return vendorDTO;
    }

    public List<VendorDTO> listVendor(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/scm/vendor/get-all");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return mapToSCMVendor(result);
    }

    public List<VendorDTO> findByVendorIds(Long cid, String uid, Set<Long> vendorIds) {

        var vendorIdsParam = String.join(",", vendorIds.stream().map(String::valueOf).toArray(String[]::new));

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/scm/vendor/search-by-ids").queryParam("ids", vendorIdsParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return mapToSCMVendor(result);
    }


    public VendorDTO findVendorById(Long cid, String uid, Long vendorId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/scm/vendor/" + vendorId);
        var responseType = new ParameterizedTypeReference<BaseResponse<Map<String, Object>>>() {
        };

        Map<String, Object> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return mapToSCMVendor(result);
    }

    public VendorDTO saveVendor(Long cid, String uid, VendorDTO vendor) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);


        HttpEntity requestHttp = new HttpEntity<>(vendor, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/scm/vendor/");
        var responseType = new ParameterizedTypeReference<BaseResponse<Map<String, Object>>>() {
        };

        Map<String, Object> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return mapToSCMVendor(result);

    }


    //-------------------------------------------------ExchangeRate-------------------------------------------------

    public ExchangeRateDTO getBaseExchangeRate(Long cid, String uid) {
        Log.info("---->cid: " + cid + " uid: " + uid);
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/exchange-rate/get-base-exchange-rate");
        var responseType = new ParameterizedTypeReference<BaseResponse<ExchangeRateDTO>>() {
        };

        ExchangeRateDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<ExchangeRateDTO> listExchangeRateByIds(Long cid, String uid, List<Long> exchangeRateIds) {

        var exchangeRateIdsParam = String.join(",", exchangeRateIds.stream().map(String::valueOf).toArray(String[]::new));

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/exchange-rate/searchByIds").queryParam("ids", exchangeRateIdsParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ExchangeRateDTO>>>() {
        };

        List<ExchangeRateDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<ExchangeRateDTO> getExchangeRateByCurrencyIds(Long cid, String uid, List<Long> currencyIds) {

        var currencyIdsParam = String.join(",", currencyIds.stream().map(String::valueOf).toArray(String[]::new));

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/exchange-rate/get-exchange-rate-by-currency").queryParam("currencyIds", currencyIdsParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ExchangeRateDTO>>>() {
        };

        List<ExchangeRateDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<UnitDTO> getListUnitDTOByIds(Long cid, String uid, List<Long> ids) {
        RestTemplate restTemplate = new RestTemplate();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        HttpEntity<List<Long>> requestHttp = new HttpEntity<>(ids, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/unit/ids");
        ParameterizedTypeReference<BaseResponse<List<UnitDTO>>> responseType =
                new ParameterizedTypeReference<>() {
                };

        ResponseEntity<BaseResponse<List<UnitDTO>>> response =
                restTemplate.exchange(builder.build().toUri(), HttpMethod.POST, requestHttp, responseType);

        BaseResponse<List<UnitDTO>> body = response.getBody();
        return body != null ? body.getData() : Collections.emptyList();
    }


    public List<ExchangeRateDTO> getExchangeRateByDate(Long cid, String uid, Instant postingDate, HashSet<Long> currencyIdList, Long exchangeRateTypeId) {
        SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyy/MM/dd");
        String dateParam = simpleDateFormat.format(postingDate);

        String currencyIds = String.join(",", currencyIdList.stream().map(String::valueOf).toArray(String[]::new));

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/exchange-rate/get-by-date")
                .queryParam("postingDate", dateParam)
                .queryParam("currencyId", currencyIds)
                .queryParam("exchangeRateTypeId", exchangeRateTypeId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ExchangeRateDTO>>>() {
        };

        List<ExchangeRateDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public ExchangeRateDTO getExchangeRate(Long cid, String uid, Long exchangeRateId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/exchange-rate/" + exchangeRateId);
        var responseType = new ParameterizedTypeReference<BaseResponse<ExchangeRateDTO>>() {
        };


        ExchangeRateDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }


    //-------------------------------------------------Period-------------------------------------------------


    public Map<String, Integer> findPeriodNumberByIdAndCompanyIdAndStatus(String uid, Long cid, Long id) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/get-by-period-number/" + id);
        var responseType = new ParameterizedTypeReference<BaseResponse<Map<String, Integer>>>() {
        };

        Map<String, Integer> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<Map<String, Integer>> findAllPeriodNumberByIdAndCompanyIdAndStatus(
            String uid,
            Long cid,
            List<Long> ids
    ) {

        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }

        RestTemplate restTemplate = new RestTemplate();

        HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);
        headers.setContentType(MediaType.APPLICATION_JSON);

        Map<String, Object> body = new HashMap<>();
        body.put("ids", ids);

        HttpEntity<Map<String, Object>> requestHttp =
                new HttpEntity<>(body, headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/period/get-by-period-number");

        ParameterizedTypeReference<BaseResponse<List<Map<String, Integer>>>> responseType =
                new ParameterizedTypeReference<>() {
                };

        var response = restTemplate.exchange(
                builder.toUriString(),
                HttpMethod.POST,
                requestHttp,
                responseType
        );

        BaseResponse<List<Map<String, Integer>>> responseBody = response.getBody();

        if (responseBody == null || responseBody.getData() == null) {
            return Collections.emptyList();
        }

        return responseBody.getData();
    }


    public List<ExtendPeriodDTO> getPeriodByIdAndModuleId(Long cid, String uid, Long periodId, Long moduleId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/module").queryParam("periodId", periodId).queryParam("moduleId", moduleId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ExtendPeriodDTO>>>() {
        };


        List<ExtendPeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public List<ExtendPeriodDTO> getPeriodByFiscalYearId(Long cid, String uid, Long fiscalYearId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/fiscal-year/" + fiscalYearId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ExtendPeriodDTO>>>() {
        };


        List<ExtendPeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<PeriodDTO> getBeforePeriod(Long cid, String uid, Long periodId) {


        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/get-before-period").queryParam("period", periodId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<PeriodDTO>>>() {
        };

        List<PeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<PeriodDTO> getBetweenPeriod(Long cid, String uid, Instant fromDate, Instant toDate) {

        SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyy/MM/dd");

        String fromDateParam = fromDate.toString();

        String toDateParam = toDate.toString();

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/get-between-period").queryParam("fromDate", fromDateParam).queryParam("toDate", toDateParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<PeriodDTO>>>() {
        };

        List<PeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<PeriodDTO> getAfterPeriod(Long cid, String uid, Long periodId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/get-after-period").queryParam("period", periodId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<PeriodDTO>>>() {
        };

        List<PeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }


    public PeriodDTO getPeriodByDate(Long cid, String uid, Instant date) {

        SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyy/MM/dd");

        String dateParam = simpleDateFormat.format(Date.from(date));

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/get-by-date").queryParam("date", dateParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<PeriodDTO>>() {
        };

        PeriodDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<PeriodDTO> getBeforePeriodByDate(Long cid, String uid, Instant date) {
        String dateParam = date.toString();

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/get-before-period-by-date").queryParam("startDate", dateParam);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<PeriodDTO>>>() {
        };

        List<PeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<PeriodDTO> getAllPeriodDTO(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/get-all?status=1");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<PeriodDTO>>>() {
        };

        List<PeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }


    public PeriodDTO getPeriod(Long cid, String uid, Long periodId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/get-by-id/" + periodId);
        var responseType = new ParameterizedTypeReference<BaseResponse<PeriodDTO>>() {
        };


        PeriodDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public List<PeriodDTO> listPeriodByIds(Long cid, String uid, List<Long> ids) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        map.put("ids", ids);

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/period/ids");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<PeriodDTO>>>() {
        };

        List<PeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public List<FiscalYearDTO> listFiscalYearByIds(Long cid, String uid, List<Long> ids) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        map.put("ids", ids);

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/fiscal-year/ids");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<FiscalYearDTO>>>() {
        };

        List<FiscalYearDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    //-------------------------------------------------AccountRef-------------------------------------------------
    public List<AccountForwardDTO> getAccountRefBySobId(Long cid, String uid, Long sobId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account-forward/account-forward-ref/" + sobId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<AccountForwardDTO>>>() {
        };


        List<AccountForwardDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    //-------------------------------------------------SalePerson-------------------------------------------------
    public ExtendSalePersonDTO getSalePersonByUid(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();
        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        Map<String, Object> map = new HashMap<>();
        HttpEntity requestHttp = new HttpEntity<>(map, headers);
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/hcm_employee/get-by-uid");
        var responseType = new ParameterizedTypeReference<BaseResponse<ExtendSalePersonDTO>>() {
        };
        ExtendSalePersonDTO result = null;
        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return result;
    }

    public List<SalePersonDTO> getSalePersonByIds(Long cid, String uid, List<Long> ids) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/sale-person/search-by-ids").queryParam("ids", String.join(",", ids.stream().map(String::valueOf).toArray(String[]::new)));
        var responseType = new ParameterizedTypeReference<BaseResponse<List<SalePersonDTO>>>() {
        };


        List<SalePersonDTO> result = new ArrayList<>();

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    //-------------------------------------------------PaymentMethod-------------------------------------------------
    public List<PaymentMethodDTO> getAllPaymentMethod(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/payment-method/get-all");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        List<PaymentMethodDTO> paymentMethodDTOS = new ArrayList<>();
        for (var rs : result) {
            PaymentMethodDTO paymentMethodDTO = MapperUtils.map(rs, PaymentMethodDTO.class);
            paymentMethodDTOS.add(paymentMethodDTO);
        }
        return paymentMethodDTOS;
    }


    //-------------------------------------------------DocumentType-------------------------------------------------
    public DocumentTypeDTO getDocumentType(Long cid, String uid, Long documentTypeId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/document-type/" + documentTypeId.toString());
        var responseType = new ParameterizedTypeReference<BaseResponse<DocumentTypeDTO>>() {
        };


        DocumentTypeDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();


        return result;
    }

    public DocumentTypeDTO getDocumentTypeById(Long cid, String uid, Long documentTypeId) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/document-type/" + documentTypeId).queryParam("id", documentTypeId);
        var responseType = new ParameterizedTypeReference<BaseResponse<DocumentTypeDTO>>() {
        };

        DocumentTypeDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<DocumentTypeDTO> getListDocumentTypes(Long cid, String uid, Set<Long> documentTypeIds) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();
        map.put("ids", documentTypeIds);

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "//list-by-ids");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<DocumentTypeDTO>>>() {
        };

        List<DocumentTypeDTO> result;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<DocumentTypeDTO> getAllDocumentType(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/document-type/list/all");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        List<DocumentTypeDTO> documentTypeDTOS = new ArrayList<>();
        for (var rs : result) {
            DocumentTypeDTO documentTypeDTO = MapperUtils.map(rs, DocumentTypeDTO.class);
            documentTypeDTOS.add(documentTypeDTO);
        }
        return documentTypeDTOS;
    }

    //-------------------------------------------------AccountForward-------------------------------------------------

    public List<Map<String, Object>> getListAccountForward(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account-forward/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };


        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    //-------------------------------------------------InvoiceFormat-------------------------------------------------
    public InvoiceFormatLogDTO createInvoiceFormatLog(Long cid, String uid, InvoiceFormatLogDTO dto) {
        RestTemplate restTemplate = new RestTemplate();
        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        Map<String, Object> map = new HashMap<>();
        map.put("headerTransId", dto.getHeaderTransId());
        map.put("invoiceFormatId", dto.getInvoiceFormatId());
        HttpEntity requestHttp = new HttpEntity<>(map, headers);
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/invoice-format-log");
        var responseType = new ParameterizedTypeReference<BaseResponse<InvoiceFormatLogDTO>>() {
        };
        InvoiceFormatLogDTO result = null;
        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return result;

    }

    //-------------------------------------------------Report-------------------------------------------------

    public ReportDTO getReportById(Long cid, String uid, Long reportId) {
        String url = baseUrl + "/report/" + reportId;
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<ReportDTO>>() {
                    });
            if (ObjectUtils.isEmpty(response.getBody())) {
                return new ReportDTO();
            }
            return response.getBody().getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    //-------------------------------------------------ReportCriteria-------------------------------------------------
    public List<ReportCriteriaDTO> getReportCriteriaByReportId(String uid, Long cid, Long reportId) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/report-criteria/get-by-report-id/" + reportId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        List<ReportCriteriaDTO> criteriaDTOS = new ArrayList<>();
        for (Map<String, Object> rs : result) {
            ReportCriteriaDTO criteriaDTO = new ReportCriteriaDTO();
            criteriaDTO.setId(Long.parseLong(rs.get("id").toString()));
            criteriaDTO.setDisclosure((String) rs.get("disclosure"));
            criteriaDTO.setCriteriaName((String) rs.get("criteriaName"));
            criteriaDTO.setCriteriaCode((String) rs.get("criteriaCode"));
            criteriaDTO.setIsBold((Boolean) rs.get("isBold"));
            criteriaDTO.setIsItalic((Boolean) rs.get("isItalic"));
            criteriaDTO.setBsType((Integer) rs.get("bsType"));
            criteriaDTO.setPnlType((Integer) rs.get("pnlType"));
            criteriaDTO.setCompareWith((Long) rs.get("compareWith"));
            if (rs.get("parentId") != null) {
                criteriaDTO.setParentId(Long.parseLong(rs.get("parentId").toString()));
            }
            criteriaDTO.setStatus((Integer) rs.get("status"));
            criteriaDTOS.add(criteriaDTO);
        }
        return criteriaDTOS;
    }

    public List<AccountCriteriaDTO> getAccountCriteriaByCriteriaReportIds(Long cid, List<Long> reportCriteriaIds) {
        String reportCriteriaParam = String.join(",", reportCriteriaIds.stream().map(String::valueOf).toArray(String[]::new));

        RestTemplate restTemplate = new RestTemplate();
        final HttpHeaders headers = new HttpHeaders();

        headers.set("cid", String.valueOf(cid));
        headers.set("uid", "system");
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/account-criteria/getByListCriteriaId").queryParam("ids", reportCriteriaParam);

        var responseType = new ParameterizedTypeReference<BaseResponse<List<AccountCriteriaDTO>>>() {
        };

        List<AccountCriteriaDTO> result;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);

        var body = response.getBody();

        result = body.getData();

        return result;
    }

    //-------------------------------------------------SOB-------------------------------------------------
    public List<SetOfBookDTO> getAllSobByCoaIds(Long cid, String uid, Set<Long> coaIds) {
        String coaIdStr = String.join(",", coaIds.stream().map(String::valueOf).toArray(String[]::new));
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/set-of-book/get-by-coaIds").queryParam("coaIds", coaIdStr);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<SetOfBookDTO>>>() {
        };

        List<SetOfBookDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return result;
    }

    public List<ErpAccountDTO> getAccountBySobIdAndTransTypeId(Long cid, String uid, Long sobId, Long transTypeId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/account/get-by-sobId-and-trans-typeId")
                .queryParam("sobId", sobId)
                .queryParam("transTypeId", transTypeId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ErpAccountDTO>>>() {
        };

        List<ErpAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public TransCoaDTO getTransCoaBySobIdAndTransactionTypeId(Long cid, String uid, Long sobId, Long transTypeId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/trans-coa/get-by-sobId-and-transTypeId")
                .queryParam("sobId", sobId)
                .queryParam("transTypeId", transTypeId);
        var responseType = new ParameterizedTypeReference<BaseResponse<TransCoaDTO>>() {
        };

        TransCoaDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<ProcessAutoGetAccountDTO> processGetTransCoaBySobIdAndTransactionTypeId(Long cid, String uid, Long sobId, Long transTypeId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/account/process-get-by-sobId-and-trans-typeId")
                .queryParam("sobId", sobId)
                .queryParam("transTypeId", transTypeId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ProcessAutoGetAccountDTO>>>() {
        };

        List<ProcessAutoGetAccountDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<TransactionTypeDTO> getAllTransactionType(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();
        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);
        Map<String, Object> map = new HashMap<>();
        HttpEntity requestHttp = new HttpEntity<>(map, headers);
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/transaction-type/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<TransactionTypeDTO>>>() {
        };
        List<TransactionTypeDTO> result = null;
        var response = restTemplate.exchange(builder.buildAndExpand().toUri(),
                HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<TransactionTypeDTO> getTransactionTypeDTOs(Long cid, String uid) {
        String url = baseUrl + "/erp/transaction-type/list";
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);
            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<TransactionTypeDTO>>>() {
                    });
            if (ObjectUtils.isEmpty(response.getBody())) {
                return new ArrayList<>();
            }
            return response.getBody().getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<TermDTO> getTermDTOs(Long cid, String uid) {
        String url = baseUrl + "/erp/term/list";
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);
            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<TermDTO>>>() {
                    });
            if (ObjectUtils.isEmpty(response.getBody())) {
                return new ArrayList<>();
            }
            return response.getBody().getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<TaxDTO> getTaxDTOs(Long cid, String uid, Set<Long> ids) {
        String url = baseUrl + "/erp/tax/list-by-ids";
        try {
            HttpMethod method = HttpMethod.POST;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            Map<String, Object> payload = new HashMap<>();
            payload.put("ids", ids);

            var request = new HttpEntity<>(payload, headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<TaxDTO>>>() {
                    });
            if (ObjectUtils.isEmpty(response.getBody())) {
                return new ArrayList<>();
            }
            return response.getBody().getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public SetOfBookDTO getSetOfBookDTO(Long cid, String uid, Long sobId) {
        String url = baseUrl + "/erp/set-of-book/" + sobId;
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<SetOfBookDTO>>() {
                    });
            if (ObjectUtils.isEmpty(response.getBody())) {
                return new SetOfBookDTO();
            }
            return response.getBody().getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<SetOfBookDTO> getSetOfBookDTOs(Long cid, String uid) {
        String url = baseUrl + "/erp/set-of-book/search-all";
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<SetOfBookDTO>>>() {
                    });
            if (ObjectUtils.isEmpty(response.getBody())) {
                return new ArrayList<>();
            }
            return response.getBody().getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<AccountChartDTO> getAccountChartDTOs(Long cid, String uid) {
        String url = baseUrl + "/erp/account-chart/list";
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            Map<String, Object> params = new HashMap<>();
            params.put("page", 0);
            params.put("pageSize", 999);
            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<AccountChartDTO>>>() {
                    }, params);

            BaseResponse<List<AccountChartDTO>> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return new ArrayList<>();
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }


    public List<FiscalYearDTO> getFiscalYearDTOs(Long cid, String uid) {
        String url = baseUrl + "/erp/fiscal-year/list";
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<FiscalYearDTO>>>() {
                    });

            BaseResponse<List<FiscalYearDTO>> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return new ArrayList<>();
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<Object> getAllFiscalYearDTOs(Long cid, String uid) {
        String url = baseUrl + "/erp/fiscal-year/list-all";
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<Object>>>() {
                    });

            BaseResponse<List<Object>> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return new ArrayList<>();
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public FiscalYearDTO getFiscalYearDTO(Long cid, String uid, Long id) {
        String url = baseUrl + "/erp/fiscal-year/" + id;
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<FiscalYearDTO>>() {
                    });

            BaseResponse<FiscalYearDTO> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return new FiscalYearDTO();
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<BankDTO> getBankDTOs(Long cid, String uid) {
        String url = baseUrl + "/bank/list";
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<BankDTO>>>() {
                    });

            BaseResponse<List<BankDTO>> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return new ArrayList<>();
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public BankDTO findBankDTOById(Long cid, String uid, Long id) {
        String url = baseUrl + "/bank/" + id;
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<BankDTO>>() {
                    });

            BaseResponse<BankDTO> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return null;
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<HouseBankDTO> getHouseBankDTOs(Long cid, String uid) {
        String url = baseUrl + "/erp/house-bank/list-all";
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<List<HouseBankDTO>>>() {
                    });

            BaseResponse<List<HouseBankDTO>> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return new ArrayList<>();
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public HouseBankDTO findHouseBankDTOById(Long cid, String uid, Long id) {
        String url = baseUrl + "/erp/house-bank/" + id;
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<HouseBankDTO>>() {
                    });

            BaseResponse<HouseBankDTO> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return null;
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public CustomerDTO findCustomerDTOById(Long cid, String uid, Long id) {
        String url = baseUrl + "/crm-customer/" + id;
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<CustomerDTO>>() {
                    });

            BaseResponse<CustomerDTO> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return null;
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public CustomerDTO saveCustomer(
            Long cid, String uid, CustomerDTO customer) {

        RestTemplate restTemplate = new RestTemplate();

        HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        HttpEntity<CustomerDTO> requestHttp =
                new HttpEntity<>(customer, headers);

        String url = baseUrl + "/crm-customer/" + customer.getId();

        ParameterizedTypeReference<BaseResponse<CustomerDTO>> responseType =
                new ParameterizedTypeReference<>() {
                };

        try {

            ResponseEntity<BaseResponse<CustomerDTO>> response =
                    restTemplate.exchange(url, HttpMethod.PUT, requestHttp, responseType);

            BaseResponse<CustomerDTO> body = response.getBody();

            if (body == null || body.getData() == null) {
                return null;
            }

            return body.getData();

        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            throw new RuntimeException(e.getMessage());
        }
    }

    public VendorDTO findVendorDTOById(Long cid, String uid, Long id) {
        String url = baseUrl + "/scm/vendor/" + id;
        try {
            HttpMethod method = HttpMethod.GET;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);

            var request = new HttpEntity<>(headers);
            var response = restTemplate.exchange(url, method, request,
                    new ParameterizedTypeReference<BaseResponse<VendorDTO>>() {
                    });

            BaseResponse<VendorDTO> resp = response.getBody();
            if (ObjectUtils.isEmpty(resp)) {
                return null;
            }

            return resp.getData();
        } catch (Exception e) {
            log.error("---> ERP-MD-Service ---> Call API: [{}], Message Error: [{}]", url, e);
            return null;
        }
    }

    public List<ExtendPeriodDTO> getAllPeriod(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(cid));
        headers.set("uid", uid);
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/period/get-all-period");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ExtendPeriodDTO>>>() {
        };

        List<ExtendPeriodDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(),
                HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<ExtendPeriodDTO> getAllPeriod(Long cid, String uid, Long moduleId) {
        return getAllPeriod(cid, uid).stream().filter(p -> Objects.equals(p.getModuleId(), moduleId)).collect(Collectors.toList());
    }

    public PrintFormatDTO getPrintFormat(Long cid, String uid, Long printFormatId) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/print-format/" + printFormatId);
        var responseType = new ParameterizedTypeReference<BaseResponse<PrintFormatDTO>>() {
        };


        PrintFormatDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return result;
    }

    public List<UnitDTO> listUnitByIds(Long cid, String uid, List<Long> ids) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        map.put("ids", ids);

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/unit/list?type=currency");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<UnitDTO>>>() {
        };

        List<UnitDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public UnitDTO getUnitById(Long cid, String uid, Long id) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();
        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/unit/" + id);
        var responseType = new ParameterizedTypeReference<BaseResponse<UnitDTO>>() {
        };

        UnitDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new UnitDTO();
        return result;
    }

    public List<SegmentValueDTO> listSegmentValueByIds(Long cid, String uid, List<Long> ids) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        map.put("ids", ids);

        HttpEntity requestHttp = new HttpEntity<>(map, headers);
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/segment-value/ids");

        var responseType = new ParameterizedTypeReference<BaseResponse<List<SegmentValueDTO>>>() {
        };

        List<SegmentValueDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public List<SegmentValueDTO> getAllSegmentValue(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        HttpEntity requestHttp = new HttpEntity<>(headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/segment-value/list");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<SegmentValueDTO>>>() {
        };

        List<SegmentValueDTO> result;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public List<Map<String, Object>> listCompanyInfo(Long cid, String uid) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/company/get-all?status=1");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        List<Map<String, Object>> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body != null ? body.getData() : new ArrayList<>();
        return result;
    }

    public PrintFormatLogDTO createPrintFormatLog(Long cid, String uid, PrintFormatLogDTO dto) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);
        HttpEntity requestHttp = new HttpEntity<>(dto, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/print-format-log");

        var responseType = new ParameterizedTypeReference<BaseResponse<PrintFormatLogDTO>>() {
        };

        PrintFormatLogDTO result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.POST, requestHttp, responseType);

        var body = response.getBody();

        result = body.getData();

        return result;
    }

    public List<Map<String, Object>> getOrgByParents(Long cid, String uid, List<Long> ids) {
        try {
            URI uri = new URI(baseUrl + "/organization/get-by-parents");
            HttpMethod method = HttpMethod.POST;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);
            Map<String, Object> body = new HashMap<>();
            if (!ids.isEmpty()) {
                body.put("ids", ids);
            }
            HttpEntity request = new HttpEntity<>(body, headers);
            ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>> responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
            };
            ResponseEntity response = restTemplate.exchange(uri, method, request, responseType);
            BaseResponse<List<Map<String, Object>>> resp = (BaseResponse<List<Map<String, Object>>>) response.getBody();
            return resp.getData();
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<OrganizationDTO> getOrgByIds(Long cid, String uid, List<Long> ids) {
        try {
            URI uri = new URI(baseUrl + "/organization/list-by-ids");
            HttpMethod method = HttpMethod.POST;
            RestTemplate restTemplate = new RestTemplate();
            HttpHeaders headers = createHeader(uid, cid);
            Map<String, Object> body = new HashMap<>();
            if (!ids.isEmpty()) {
                body.put("ids", ids);
            }
            HttpEntity request = new HttpEntity<>(body, headers);
            ParameterizedTypeReference<BaseResponse<List<OrganizationDTO>>> responseType = new ParameterizedTypeReference<BaseResponse<List<OrganizationDTO>>>() {
            };
            ResponseEntity response = restTemplate.exchange(uri, method, request, responseType);
            BaseResponse<List<OrganizationDTO>> resp = (BaseResponse<List<OrganizationDTO>>) response.getBody();
            return resp.getData();
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage());
        }
    }

    public List<AutoFieldDTO> getAutoFieldByModuleIdAndFuncType(Long cid, String uid, Long moduleId, Integer funcType) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        headers.setContentType(MediaType.APPLICATION_JSON);

        HttpEntity requestEntity = new HttpEntity<>(headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/auto-field/list").queryParam("moduleId", moduleId)
                .queryParam("funcType", funcType);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<AutoFieldDTO>>>() {
        };


        List<AutoFieldDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(),
                HttpMethod.GET, requestEntity, responseType);
        var body = response.getBody();
        result = body.getData();
        return result;
    }

    public List<Map<String, Object>> getParentAndChildAccountReportForTrialBalance(Long cid, String uid, Long reportId) {
        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = createHeader(uid, cid);

        headers.setContentType(MediaType.APPLICATION_JSON);

        HttpEntity requestEntity = new HttpEntity<>(headers);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + "/erp/report/list-trial-balance/" + reportId);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {
        };

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(),
                HttpMethod.GET, requestEntity, responseType);
        var body = response.getBody();
        return body.getData();
    }


    //-------------------------------------------------Currency-------------------------------------------------
    public List<UnitDTO> getAllUnitCurrencyByCid(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/unit/list?type=currency");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<UnitDTO>>>() {
        };

        List<UnitDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return MapperUtils.map(result, UnitDTO.class);
    }

    public List<CompanyCodeDTO> getListCompanyCode(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/company/get-all?status=1");
        var responseType = new ParameterizedTypeReference<BaseResponse<List<CompanyCodeDTO>>>() {
        };

        List<CompanyCodeDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return MapperUtils.map(result, CompanyCodeDTO.class);
    }

    public Map<String, Object> getCompanyById(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/company/get-by-currencyId");
        var responseType = new ParameterizedTypeReference<BaseResponse<Map<String, Object>>>() {
        };

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        Map<String, Object> result = body.getData();

        return result;
    }

    public List<ExchangeRateDTO> getListExchangeRateByIds(Long cid, String uid, String ids) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/exchange-rate/searchByIds?ids=" + ids);
        var responseType = new ParameterizedTypeReference<BaseResponse<List<ExchangeRateDTO>>>() {
        };

        List<ExchangeRateDTO> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();

        return MapperUtils.map(result, ExchangeRateDTO.class);
    }


    public VendorDTO processAutoCreate(Long cid, String uid, VendorDTO dto) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);


        HttpEntity requestHttp = new HttpEntity<>(dto, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/scm/vendor/auto-create");

        var responseType = new ParameterizedTypeReference<BaseResponse<Map<String, Object>>>() {
        };

        Map<String, Object> result = null;

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        result = body.getData();
        return mapToSCMVendor(result);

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
                .queryParam("size", 50)
                .queryParam("type", "item_unit");

        var responseType = new ParameterizedTypeReference<BaseResponse<PageResult<UnitDTO>>>() {};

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
}
