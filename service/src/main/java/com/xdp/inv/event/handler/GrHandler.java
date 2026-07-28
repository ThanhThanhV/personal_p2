package com.xdp.inv.event.handler;

import com.xdp.inv.service.SyncTransactionService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.util.Map;

@Slf4j
@Service
public class GrHandler extends AbstractHandler<Map<String, Object>> {

    private SyncTransactionService getSyncTransactionService() {
        return StaticContextAccessor.getBean(SyncTransactionService.class);
    }

    // Event su kien
    @Override
    public String getType() {
        return ApplicationConstants.EventHandler.GrHeader.name();
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        if (ObjectUtils.isEmpty(record)) {
            log.warn("---> [KAFKA][GR] GrHandler.process() ---> record is EMPTY, skip");
            return null;
        }
        Long cid = record.getCompanyId();

        // ══════════════════════════════════════════════════
        // [B1] NHẬN KAFKA MESSAGE TỪ PO SERVICE
        // ══════════════════════════════════════════════════
        log.info("---> [KAFKA][GR] B1 | companyId={} eventType={}",
                cid, record.getEvent());

        try {
            setTenant(cid);
            Map<String, Object> payload = record.getPayload();
            if (ObjectUtils.isNotEmpty(payload)) {
                // Log header info từ payload để biết GR_PO hay GI_RET
                log.info("---> GrHandler.process() ---> Processing...");
                return getSyncTransactionService().processSync(record);
            } else {
                log.warn("---> [KAFKA][GR] B1 | payload is EMPTY, skip");
            }
        } catch (TenantNotFoundException e) {
            log.error("---> [KAFKA][GR] B1 | Tenant not found cid={} error={}", cid, e.getMessage(), e);
        } catch (Exception e) {
            log.error("---> [KAFKA][GR] B1 | ERROR cid={} error={}", cid, e.getMessage(), e);
        }
        return null;
    }

    private void setTenant(Long cid) throws TenantNotFoundException {
        StaticContextAccessor.getBean(TenantManager.class).setCurrentTenant(String.valueOf(cid));
    }

}
