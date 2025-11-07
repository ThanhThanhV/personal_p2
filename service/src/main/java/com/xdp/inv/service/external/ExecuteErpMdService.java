package com.xdp.inv.service.external;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.XDPAbstractApiClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class ExecuteErpMdService extends XDPAbstractApiClient {

    @Value("${nspace.service.erp-md.URL:nothing}")
    public String ehsErpServiceURL;

    @Value("${nspace.service.erp-md.key:nothing}")
    public String ehsErpServiceKey;

    public ExecuteErpMdService(RestTemplateBuilder builder) {
        super(builder);
    }

    @Override
    protected String getServiceName() {
        return "ERP-MD-Service";
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, ehsErpServiceKey);
    }

}
