package com.xdp.inv.service.external;

import com.xdp.lib.dto.RequestContext;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

@Slf4j
@Service
public class ExecuteWorkflowService extends AbstractExternalService {

    @Value("${nspace.service.workflow.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.workflow.key:nothing}")
    private String serviceKey;

    public ExecuteWorkflowService(RedissonClient redissonClient) {
        super(redissonClient);
    }

    @Override
    protected String serviceName() {
        return "WORKFLOW-SERVICE";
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
    public enum WorkflowContextPath {
        PROCESS_INSTANCE_INFO("PROCESS_INSTANCE_INFO", "/process-instance/info/");

        private final String key;
        private final String path;

        WorkflowContextPath(String key, String path) {
            this.key = key;
            this.path = path;
        }

    }

//    public Map<String, Object> getWorkflowProcessInstanceDTO(
//            RequestContext context,
//            Long processInstanceId
//    ) {
//        String url = UriComponentsBuilder
//                .fromUriString(serviceBaseUrl())
//                .path(WorkflowContextPath.PROCESS_INSTANCE_INFO.getPath())
//                .pathSegment(String.valueOf(processInstanceId))
//                .toUriString();
//
//        // fetch
//        return fetch(context, url, HttpMethod.GET, null,
//                new ParameterizedTypeReference<>() {
//                }
//        );
//    }

}