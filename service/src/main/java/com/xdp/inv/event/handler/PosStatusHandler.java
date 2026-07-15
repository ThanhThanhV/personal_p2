package com.xdp.inv.event.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.scm_inv.sdk.dto.pos.PosEventConstants;
import com.xdp.scm_inv.sdk.dto.pos.PosStatusMessage;
import com.xdp.inv.service.pos.PosStatusUpdateService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

/**
 * Kafka handler nhận status update từ các service khác (invoice, payment, bom).
 * Routing: EventRequest.event = "PosStatusUpdate" → handler này.
 */
@Slf4j
public class PosStatusHandler extends AbstractHandler<Map<String, Object>> {

    @Override
    public String getType() {
        return PosEventConstants.STATUS_UPDATE_EVENT;
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        if (record == null) return null;

        Long cid = record.getCompanyId();
        try {
            StaticContextAccessor.getBean(TenantManager.class).setCurrentTenant(String.valueOf(cid));

            Map<String, Object> payload = record.getPayload();
            if (payload == null) {
                log.warn("---> PosStatusHandler.process() ---> payload null, skip");
                return null;
            }

            PosStatusMessage msg = StaticContextAccessor.getBean(ObjectMapper.class)
                    .convertValue(payload, PosStatusMessage.class);

            log.info("---> PosStatusHandler.process() ---> billId={}, field={}, status={}",
                    msg.getBillId(), msg.getField(), msg.getStatus());

            StaticContextAccessor.getBean(PosStatusUpdateService.class)
                    .update(msg.getCompanyId(), msg.getBillId(), msg.getField(), msg.getStatus(), msg.getErrorMessage());

        } catch (TenantNotFoundException e) {
            log.error("---> PosStatusHandler.process() ---> Tenant not found cid={}: {}", cid, e.getMessage());
        } catch (Exception e) {
            log.error("---> PosStatusHandler.process() ---> Error: {}", e.getMessage(), e);
        }
        return null;
    }
}
