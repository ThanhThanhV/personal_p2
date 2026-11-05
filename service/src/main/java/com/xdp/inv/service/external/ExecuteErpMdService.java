package com.xdp.inv.service.external;

import com.xdp.inv.dto.md.AccountDTO;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.HttpUtils;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.TaxDTO;
import com.xdp.scm_inv.sdk.dto.erp.TermDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import io.vertx.core.json.JsonObject;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
public class ExecuteErpMdService extends AbstractExternalService {

    @Value("${nspace.service.md.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.md.key:nothing}")
    private String serviceKey;

    @Value("${nspace.service.md.URL}")
    public String uri;
    @Value("${nspace.service.md.headers}")
    public String headersConfig;
    private static final String ERP_ACCOUNT_PATH = "/erp/account";

    public ExecuteErpMdService(RedissonClient redissonClient) {
        super(redissonClient);
    }

    @Override
    protected String serviceName() {
        return "MD-SERVICE";
    }

    @Override
    protected String serviceBaseUrl() {
        return baseUrl;
    }

    @Override
    protected HttpHeaders buildHeaders(RequestContext context) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(context.getCompanyId()));
        headers.set("uid", context.getRequester());
        headers.set("key", serviceKey);
        return headers;
    }

    @Getter
    public enum MdContextPath {
        TRANSACTION_COA("TRANSACTION_COA", "/erp/trans-coa/list-trans-by-code/"),
        PERIOD_BY_DATES("PERIOD_BY_DATES", "/erp/period/get-period-by-dates"),
        CHECK_PERIOD_IS_OPEN_BATCH("CHECK_PERIOD_IS_OPEN_BATCH", "/erp/period/check-period-is-open/batch"),
        TERM("ERP_TERM", "/erp/term/list"),
        TAX("ERP_TAX", "/erp/tax/list"),
        ACCOUNT("ERP_ACCOUNT", "/erp/account/list"),
        LEAF_ACCOUNT("ERP_LEAF_ACCOUNT", "/erp/account/leaf-account/list");

        private final String key;
        private final String path;

        MdContextPath(String key, String path) {
            this.key = key;
            this.path = path;
        }

    }

    public TransCoaDTO getTransByCode(
            RequestContext context,
            String transCode
    ) {
        if (ObjectUtils.isEmpty(transCode)) {
            return null;
        }

        MdContextPath api = MdContextPath.TRANSACTION_COA;

        // 1. cache
        TransCoaDTO cached = getFromCache(context, api.getKey(), transCode);
        if (cached != null) {
            return cached;
        }

        // 2. build URL
        String url = UriComponentsBuilder
                .fromUriString(serviceBaseUrl())
                .path(api.getPath())
                .pathSegment(transCode)
                .build()
                .toUriString();

        // 3. fetch
        List<TransCoaDTO> list = fetch(context, url, HttpMethod.GET, null,
                new ParameterizedTypeReference<>() {
                }
        );

        if (ObjectUtils.isEmpty(list)) {
            return null;
        }

        TransCoaDTO dto = list.getFirst();
        putToCache(context, api.getKey(), transCode, dto);
        return dto;
    }

    public Map<String, PeriodDTO> getPeriodByMap(RequestContext context, List<Instant> dates) {
        MdContextPath api = MdContextPath.PERIOD_BY_DATES;

        List<String> formatDates = DateUtils.formatDates(dates);
        Map<String, PeriodDTO> result = new HashMap<>();
        List<String> missingDates = new ArrayList<>();

        for (String date : formatDates) {
            PeriodDTO cached = getFromCache(context, api.getKey(), date);

            if (cached != null) {
                result.put(date, cached);
            } else {
                missingDates.add(date);
            }
        }

        if (ObjectUtils.isNotEmpty(missingDates)) {
            String url = UriComponentsBuilder
                    .fromUriString(serviceBaseUrl())
                    .path(api.getPath())
                    .build()
                    .toUriString();

            Map<String, Object> payload = new HashMap<>();
            payload.put("dates", missingDates);

            Map<String, PeriodDTO> fetched = fetch(context, url, HttpMethod.POST, payload,
                    new ParameterizedTypeReference<>() {
                    }
            );

            if (ObjectUtils.isNotEmpty(fetched)) {
                for (var e : fetched.entrySet()) {
                    putToCache(context, api.getKey(), e.getKey(), e.getValue());
                    result.put(e.getKey(), e.getValue());
                }
            }
        }

        return result;
    }

    public Map<String, CheckPeriodDTO> getCheckPeriodByMap(
            RequestContext context,
            String module,
            List<Instant> dates
    ) {
        if (ObjectUtils.isEmpty(dates)) {
            return Map.of();
        }

        MdContextPath api = MdContextPath.CHECK_PERIOD_IS_OPEN_BATCH;
        List<String> formatDates = DateUtils.formatDates(dates);

        String url = UriComponentsBuilder
                .fromUriString(serviceBaseUrl())
                .path(api.getPath())
                .build()
                .toUriString();

        // 1. Prepare async calls
        CompletableFuture<List<CheckPeriodDTO>> allFuture =
                CompletableFuture.supplyAsync(() ->
                        fetchPeriod(context, url,
                                Math.toIntExact(ApplicationConstants.MODULE_ID.ALL.getValue()),
                                formatDates)
                );

        final ApplicationConstants.MODULE_ID resolvedModule = resolveModule(module);

        CompletableFuture<List<CheckPeriodDTO>> moduleFuture =
                Objects.equals(resolvedModule, ApplicationConstants.MODULE_ID.ALL)
                        ? CompletableFuture.completedFuture(List.of())
                        : CompletableFuture.supplyAsync(() ->
                        fetchPeriod(
                                context,
                                url,
                                Math.toIntExact(resolvedModule.getValue()),
                                formatDates
                        )
                );

        // 2. Wait & merge
        CompletableFuture.allOf(allFuture, moduleFuture).join();

        Map<String, CheckPeriodDTO> result = new HashMap<>();

        // merge ALL first
        mergePeriodResult(result, allFuture.join());

        // module override
        mergePeriodResult(result, moduleFuture.join());

        return result;
    }

    private ApplicationConstants.MODULE_ID resolveModule(String module) {
        try {
            return ApplicationConstants.MODULE_ID.valueOf(module);
        } catch (Exception e) {
            return ApplicationConstants.MODULE_ID.ALL;
        }
    }

    private List<CheckPeriodDTO> fetchPeriod(
            RequestContext context,
            String url,
            Integer moduleId,
            List<String> dates
    ) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("moduleId", moduleId);
        payload.put("dates", dates);

        return fetch(context, url, HttpMethod.POST, payload,
                new ParameterizedTypeReference<>() {
                }
        );
    }

    private void mergePeriodResult(
            Map<String, CheckPeriodDTO> target,
            List<CheckPeriodDTO> source
    ) {
        if (ObjectUtils.isEmpty(source)) {
            return;
        }

        for (CheckPeriodDTO dto : source) {
            target.put(dto.getDate(), dto);
        }
    }

    public Map<String, TermDTO> getTermByMap(RequestContext context, Set<String> codes) {
        MdContextPath api = MdContextPath.TERM;

        Map<String, TermDTO> result = new HashMap<>();
        List<String> missingCodes = new ArrayList<>();

        for (String code : codes) {
            TermDTO cached = getFromCache(context, api.getKey(), code);

            if (cached != null) {
                result.put(code, cached);
            } else {
                missingCodes.add(code);
            }
        }

        if (ObjectUtils.isNotEmpty(missingCodes)) {
            String url = UriComponentsBuilder
                    .fromUriString(serviceBaseUrl())
                    .path(api.getPath())
                    .build()
                    .toUriString();

            List<TermDTO> fetched = fetch(context, url, HttpMethod.GET, null,
                    new ParameterizedTypeReference<>() {
                    }
            );

            if (ObjectUtils.isNotEmpty(fetched)) {
                fetched.forEach(term -> {
                    String key = term.getTermCode();
                    putToCache(context, api.getKey(), key, term);
                    result.put(key, term);
                });
            }
        }

        return result;
    }

    public Map<String, TaxDTO> getTaxByMap(RequestContext context, Set<String> codes) {
        MdContextPath api = MdContextPath.TAX;

        Map<String, TaxDTO> result = new HashMap<>();
        List<String> missingCodes = new ArrayList<>();

        for (String code : codes) {
            TaxDTO cached = getFromCache(context, api.getKey(), code);

            if (cached != null) {
                result.put(code, cached);
            } else {
                missingCodes.add(code);
            }
        }

        if (ObjectUtils.isNotEmpty(missingCodes)) {
            String url = UriComponentsBuilder
                    .fromUriString(serviceBaseUrl())
                    .path(api.getPath())
                    .build()
                    .toUriString();

            List<TaxDTO> fetched = fetch(context, url, HttpMethod.GET, null,
                    new ParameterizedTypeReference<>() {
                    }
            );

            if (ObjectUtils.isNotEmpty(fetched)) {
                fetched.forEach(term -> {
                    String key = term.getTaxCode();
                    putToCache(context, api.getKey(), key, term);
                    result.put(key, term);
                });
            }
        }

        return result;
    }

    public Map<String, AccountRefDTO> getAccountByMap(RequestContext context, Set<String> codes) {
        MdContextPath api = MdContextPath.ACCOUNT;

        Map<String, AccountRefDTO> result = new HashMap<>();
        List<String> missingCodes = new ArrayList<>();

        for (String code : codes) {
            AccountRefDTO cached = getFromCache(context, api.getKey(), code);

            if (cached != null) {
                result.put(code, cached);
            } else {
                missingCodes.add(code);
            }
        }

        if (ObjectUtils.isNotEmpty(missingCodes)) {
            String url = UriComponentsBuilder
                    .fromUriString(serviceBaseUrl())
                    .path(api.getPath())
                    .build()
                    .toUriString();

            List<AccountRefDTO> fetched = fetch(context, url, HttpMethod.GET, null,
                    new ParameterizedTypeReference<>() {
                    }
            );

            if (ObjectUtils.isNotEmpty(fetched)) {
                fetched.forEach(account -> {
                    String key = account.getAccountCode();
                    putToCache(context, api.getKey(), key, account);
                    result.put(key, account);
                });
            }
        }

        return result;
    }

    /**
     * Danh sach tai khoan cap la dang hoat dong duoc phep dung de dinh khoan.
     * Khong cache de viec ngung su dung tai khoan tren MD co hieu luc ngay.
     */
    public List<AccountRefDTO> getActiveLeafAccounts(RequestContext context) {
        MdContextPath api = MdContextPath.LEAF_ACCOUNT;
        String url = UriComponentsBuilder
                .fromUriString(serviceBaseUrl())
                .path(api.getPath())
                .queryParam("status", ApplicationConstants.STATUS_ACTIVE)
                .build()
                .toUriString();

        log.info("[LEAF_ACCOUNT][MD_REQUEST] companyId={} url={}", context.getCompanyId(), url);
        List<AccountRefDTO> accounts = fetch(context, url, HttpMethod.GET, null,
                new ParameterizedTypeReference<>() {
                });
        log.info("[LEAF_ACCOUNT][MD_RESPONSE] companyId={} accountCount={}",
                context.getCompanyId(), accounts == null ? null : accounts.size());
        return accounts;
    }

    @Deprecated(forRemoval = true)
    public List<AccountDTO> getAllErpAccountByCompany(Long cid, String uid) {
        try {
            HttpHeaders headers = this.createHeader(cid, uid);
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<Void> requestEntity = new HttpEntity(headers);
            String url = UriComponentsBuilder.fromUriString(this.uri + ERP_ACCOUNT_PATH).path("/list").toUriString();
            BaseResponse<List> response = HttpUtils.internalRequest(url, HttpMethod.GET, requestEntity, List.class);
            if (!response.isSuccess()) {
                throw new BusinessException("Error get erp account. Code = " + response.getCode());
            } else {
                List data = (List) response.getData();
                if (data != null && !data.isEmpty()) {
                    List<AccountDTO> result = new ArrayList(data.size());

                    for (Object item : data) {
                        result.add((AccountDTO) MapperUtils.map(item, AccountDTO.class));
                    }

                    return result;
                } else {
                    return Collections.emptyList();
                }
            }
        } catch (Exception ex) {
            log.error("Error call getAllErpAccountByCompany cid={}", cid, ex);
            throw new BusinessException("Error get erp account", ex);
        }
    }

    protected HttpHeaders createHeader(Long cid, String userId) {
        HttpHeaders headers = new HttpHeaders();
        if (this.headersConfig != null && !this.headersConfig.isBlank()) {
            try {
                JsonObject configs = new JsonObject(this.headersConfig);
                configs.forEach((entry) -> headers.set((String) entry.getKey(), String.valueOf(entry.getValue())));
            } catch (Exception e) {
                log.error("Invalid header config JSON: {}", this.headersConfig, e);
                throw new IllegalArgumentException("Invalid header config");
            }
        }

        headers.set("uid", userId != null ? userId : "system");
        headers.set("cid", String.valueOf(cid));
        return headers;
    }
}
