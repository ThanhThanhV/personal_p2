package com.xdp.inv.service.external;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.BaseState;
import com.xdp.scm_inv.sdk.api.XDPAbstractApiClient;
import com.xdp.scm_inv.sdk.dto.request.IDTypeRequest;
import com.xdp.scm_inv.sdk.dto.request.SiteRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_so.sdk.dto.DoHeaderDTO;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import com.xdp.scm_so.sdk.dto.SoHeaderDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Đọc nguồn DO và kiểm/ghi lượng DO → GI tại service Bán hàng.
 * Mọi đầu vào là một tập/batch; caller không gọi client theo từng dòng GI.
 * Phản hồi thiếu hoặc lỗi nghiệp vụ phải dừng workflow trước commit kho, kể cả HTTP 200.
 */
@Service
public class DoInventoryReferenceClient extends XDPAbstractApiClient {
    private static final String TRANSACTION_REFERENCE_TYPE = "TRANSACTION";

    @Value("${nspace.service.scm-so.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.scm-so.key:nothing}")
    private String serviceKey;

    public DoInventoryReferenceClient(RestClient restClient) {
        super(restClient);
    }

    /**
     * Ưu tiên ID dòng DO. Chỉ gọi batch theo mã cho phần chưa lấy được từ batch ID,
     * tránh đọc lại toàn bộ DO khi GI gửi đồng thời refId và refCode.
     * Không sửa ID/mã mâu thuẫn; handler vẫn phải đối chiếu cặp tham chiếu sau khi lấy nguồn.
     */
    public List<DoTransactionDTO> getDoLinesForReference(RequestContext context, Set<Long> ids, Set<String> codes) {
        List<DoTransactionDTO> sources = new ArrayList<>(getDoLinesByIds(context, ids));
        Set<String> unresolvedCodes = new HashSet<>(codes);
        sources.stream().map(DoTransactionDTO::getCode).forEach(unresolvedCodes::remove);

        sources.addAll(getDoLinesByCodes(context, unresolvedCodes));
        return sources;
    }

    public List<DoTransactionDTO> getDoLinesByCodes(RequestContext context, Set<String> codes) {
        return codes.isEmpty() ? List.of() : post(context, "/do-transaction/get-by-codes", codes,
                new ParameterizedTypeReference<BaseResponse<List<DoTransactionDTO>>>() {});
    }

    public List<DoTransactionDTO> getDoLinesByIds(RequestContext context, Set<Long> ids) {
        return ids.isEmpty() ? List.of() : post(context, "/do-transaction/get-by-ids", ids,
                new ParameterizedTypeReference<BaseResponse<List<DoTransactionDTO>>>() {});
    }

    /** Chốt nguồn đã duyệt và còn lượng theo API kéo DO hiện hữu; quantity gốc không bị thay thế. */
    public List<DoTransactionDTO> getApprovedDoLinesForInventory(RequestContext context, Set<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }

        List<IDTypeRequest> requests = ids.stream().sorted()
                .map(DoInventoryReferenceClient::doTransactionRequest).toList();
        return post(context, "/do-transaction/list-by/for-inv", SiteRequest.builder().requests(requests).build(),
                new ParameterizedTypeReference<BaseResponse<List<DoTransactionDTO>>>() {});
    }

    public List<SoHeaderDTO> getSoHeadersByCodes(RequestContext context, Set<String> codes) {
        return codes.isEmpty() ? List.of() : post(context, "/so-header/get-by-codes", codes,
                new ParameterizedTypeReference<BaseResponse<List<SoHeaderDTO>>>() {});
    }

    public List<SoHeaderDTO> getSoHeadersByIds(RequestContext context, Set<Long> ids) {
        return ids.isEmpty() ? List.of() : post(context, "/so-header/get-by-ids", ids,
                new ParameterizedTypeReference<BaseResponse<List<SoHeaderDTO>>>() {});
    }

    public List<DoHeaderDTO> getDoHeadersByIds(RequestContext context, Set<Long> ids) {
        return ids.isEmpty() ? List.of() : post(context, "/do-header/get-by-ids", ids,
                new ParameterizedTypeReference<BaseResponse<List<DoHeaderDTO>>>() {});
    }

    public List<RefUsageSoDTO> validateDoGiUsages(RequestContext context, List<RefUsageSoDTO> requests) {
        return post(context, "/ref-usage/inventory/validate", requests,
                new ParameterizedTypeReference<BaseResponse<List<RefUsageSoDTO>>>() {});
    }

    /** SO ghi lượng tuyệt đối theo business key, cho phép retry đúng snapshot mà không cộng hai lần. */
    public void recordDoGiUsages(RequestContext context, List<RefUsageSoDTO> requests) {
        command(context, HttpMethod.POST, "/ref-usage/inventory/record", requests);
    }

    /** Bù đúng lượng của GI đã rollback; không dùng endpoint này để hoàn một giao dịch UNKNOWN. */
    public void releaseDoGiUsages(RequestContext context, List<RefUsageSoDTO> requests) {
        command(context, HttpMethod.PUT, "/ref-usage/inventory/release", requests);
    }

    private static IDTypeRequest doTransactionRequest(Long id) {
        return IDTypeRequest.builder().id(id).type(TRANSACTION_REFERENCE_TYPE).build();
    }

    private void command(RequestContext context, HttpMethod method, String path, List<RefUsageSoDTO> requests) {
        try {
            String url = UriComponentsBuilder.fromUriString(baseUrl).path(path).toUriString();
            BaseResponse<Object> response = restClient.method(method).uri(url)
                    .headers(headers -> headers.addAll(createDefaultHeaders(context, serviceKey)))
                    .body(requests).retrieve().body(new ParameterizedTypeReference<BaseResponse<Object>>() {});
            requireSuccess(response);
        } catch (RestClientResponseException exception) {
            throw remoteFailure(exception);
        } catch (RestClientException exception) {
            throw unavailable(exception);
        }
    }

    private <T> List<T> post(RequestContext context, String path, Object body,
                             ParameterizedTypeReference<BaseResponse<List<T>>> responseType) {
        try {
            String url = UriComponentsBuilder.fromUriString(baseUrl).path(path).toUriString();
            BaseResponse<List<T>> response = restClient.post().uri(url)
                    .headers(headers -> headers.addAll(createDefaultHeaders(context, serviceKey)))
                    .body(body).retrieve().body(responseType);
            requireSuccess(response);
            if (response.getData() == null) {
                throw new BusinessException(ValidationCode.gi_so_source_unavailable);
            }
            return response.getData();
        } catch (RestClientResponseException exception) {
            throw remoteFailure(exception);
        } catch (RestClientException exception) {
            throw unavailable(exception);
        }
    }

    private void requireSuccess(BaseResponse<?> response) {
        if (response == null || response.getCode() == null) {
            throw new BusinessException(ValidationCode.gi_so_source_unavailable);
        }
        if (!BaseState.ResponseCode.SUCCESS.getCode().equals(response.getCode())) {
            throw new BusinessException(ValidationCode.gi_so_usage_rejected, response.getMessage());
        }
    }

    private BusinessException remoteFailure(RestClientResponseException exception) {
        if (exception.getStatusCode().is4xxClientError()) {
            try {
                BaseResponse<?> response = exception.getResponseBodyAs(BaseResponse.class);
                if (response != null && response.getMessage() != null && !response.getMessage().isBlank()) {
                    return new BusinessException(ValidationCode.gi_so_usage_rejected, response.getMessage());
                }
            } catch (RestClientException ignored) {
                // Proxy có thể trả HTML; chỉ thông báo lỗi kết nối, không đưa body/stack trace tới người dùng.
            }
        }
        return unavailable(exception);
    }

    private BusinessException unavailable(RestClientException exception) {
        BusinessException failure = new BusinessException(ValidationCode.gi_so_source_unavailable);
        failure.initCause(exception);
        return failure;
    }
}
