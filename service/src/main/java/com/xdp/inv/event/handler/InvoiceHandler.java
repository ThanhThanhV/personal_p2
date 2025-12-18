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
public class InvoiceHandler extends AbstractHandler<Map<String, Object>> {

    private SyncTransactionService getSyncTransactionService() {
        return StaticContextAccessor.getBean(SyncTransactionService.class);
    }

    // Event su kien
    @Override
    public String getType() {
        return ApplicationConstants.EventHandler.PurchaseAllocation.name();
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        if (ObjectUtils.isEmpty(record)) {
            return null;
        }
        Long cid = record.getCompanyId();
        try {
            setTenant(cid);
            Map<String, Object> payload = record.getPayload();
            if (ObjectUtils.isNotEmpty(payload)) {
                log.info("---> InvoiceHandler.process() ---> Processing...");
                return getSyncTransactionService().processSync(record);
            }
        } catch (TenantNotFoundException e) {
            log.error("---> Tenant not found: {}", e.getMessage(), e);
        } catch (Exception e) {
            log.error("---> Message Error: {}", e.getMessage(), e);
        }
        return null;
    }

    private void setTenant(Long cid) throws TenantNotFoundException {
        StaticContextAccessor.getBean(TenantManager.class).setCurrentTenant(String.valueOf(cid));
    }

}
