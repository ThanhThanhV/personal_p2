package com.xdp.inv.intergration;


import com.xdp.erp.accounting.share.dto.CreateGlTransHeader;
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.intergration.dto.GLHeader;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.stream.Stream;

@Service
//GeneralLedger
@Slf4j
public class GLService {

    @Autowired
    InvHeaderService invHeaderService;
    @Autowired
    InvAccountingService invAccountingService;
    @Autowired
    EventPublish eventPublish;
    @Value("${nspace.service.erp.gl.sync.topic: erp-accounting-service-v2}")
    String erpTopic;
    @Value("${nspace.service.erp.gl.sync.event: CREATE_GL_SCM}")
    String event;


    @Transactional(readOnly = true)
    public void syncErpGL(RequestContext requestContext, Long header) throws Exception {
        InvHeader invHeader = invHeaderService.findById(requestContext, header);
        Stream<AccountResponse> responseStream = invAccountingService.getInvAccountByHeader(requestContext, invHeader);
        CreateGlTransHeader glHeader = GLHeader.from(requestContext, invHeader, responseStream);
        EventRequest eventRequest = EventRequest.builder().companyId(requestContext.getCompanyId()).event(event).payload(glHeader).build();
        eventPublish.publish(erpTopic, requestContext.getCompanyId(), eventRequest);
        log.info("publish topic {} msg {}", erpTopic, JsonObject.mapFrom(glHeader).encode());
    }

}
