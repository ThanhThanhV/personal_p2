package com.xdp.inv.event.handler;

import com.xdp.inv.service.SyncInvoiceService;
import com.xdp.inv.service.SyncTransactionService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_invoice.sdk.dto.InventoryAdjustmentRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class InvoiceAdjustHandler extends AbstractHandler<List<InventoryAdjustmentRequest>> {

    private SyncInvoiceService getSyncInvoiceService() {
        return StaticContextAccessor.getBean(SyncInvoiceService.class);
    }

    // Event su kien
    @Override
    public String getType() {
        return ApplicationConstants.EventHandler.InvoiceAdjustDiff.name();
    }

    @Override
    public Object process(EventRequest<List<InventoryAdjustmentRequest>> record) {
        if (ObjectUtils.isEmpty(record)) {
            return null;
        }
        Long cid = record.getCompanyId();
        try {
            setTenant(cid);
            List<InventoryAdjustmentRequest> payload = record.getPayload();
            if (ObjectUtils.isNotEmpty(payload)) {
                log.info("---> InvoiceAdjustHandler.process() ---> Processing...");
                return getSyncInvoiceService().processSync(record, false);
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
