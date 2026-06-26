package com.xdp.inv.event.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.pos.PosEventConstants;
import com.xdp.inv.dto.pos.PosEventMessage;
import com.xdp.inv.service.pos.PosInvService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

/**
 * Handler xử lý POS DO events từ Kafka topic "erp.pos.do.event".
 *
 * Phân nhánh theo event:
 *   - CREATE → PosInvService.processCreate() → tạo phiếu GI + approved ngay
 *   - CANCEL → PosInvService.processCancel() → reverse tồn kho
 */
@Slf4j
public class PosDoHandler extends AbstractHandler<Map<String, Object>> {

    private PosInvService getPosInvService() {
        return StaticContextAccessor.getBean(PosInvService.class);
    }

    private ObjectMapper getObjectMapper() {
        return StaticContextAccessor.getBean(ObjectMapper.class);
    }

    @Override
    public String getType() {
        // Type này phải khớp với key trong EventRequest để framework route đúng
        return "PosDoEvent";
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        if (record == null) {
            return null;
        }

        Long cid = record.getCompanyId();
        try {
            setTenant(cid);

            Map<String, Object> payload = record.getPayload();
            if (payload == null) {
                log.warn("---> PosDoHandler.process() ---> payload is null, skip");
                return null;
            }

            // Deserialize payload thành PosEventMessage
            PosEventMessage message = getObjectMapper().convertValue(payload, PosEventMessage.class);

            log.info("---> PosDoHandler.process() ---> event={}, traceId={}, billId={}",
                    message.getEvent(),
                    message.getTraceId(),
                    message.getPayload() != null ? message.getPayload().getBillId() : "N/A"
            );

            String event = message.getEvent();

            if (PosEventConstants.EVENT_CREATE.equals(event)) {
                return getPosInvService().processCreate(message);
            } else if (PosEventConstants.EVENT_CANCEL.equals(event)) {
                getPosInvService().processCancel(message);
                return null;
            } else {
                log.warn("---> PosDoHandler.process() ---> Unknown event type: {}", event);
            }

        } catch (TenantNotFoundException e) {
            log.error("---> PosDoHandler.process() ---> Tenant not found for cid={}: {}", cid, e.getMessage(), e);
        } catch (Exception e) {
            log.error("---> PosDoHandler.process() ---> Error processing message: {}", e.getMessage(), e);
        }

        return null;
    }

    private void setTenant(Long cid) throws TenantNotFoundException {
        StaticContextAccessor.getBean(TenantManager.class).setCurrentTenant(String.valueOf(cid));
    }
}
