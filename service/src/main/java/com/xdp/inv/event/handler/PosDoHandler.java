package com.xdp.inv.event.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.scm_inv.sdk.dto.pos.DoHeaderDTO;
import com.xdp.scm_inv.sdk.dto.pos.PosEventConstants;
import com.xdp.scm_inv.sdk.dto.pos.PosEventMessage;
import com.xdp.inv.service.pos.PosInvService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;

/**
 * Handler xử lý POS DO events từ Kafka topic "erp.pos.do.event".
 * <p>
 * Phân nhánh theo event:
 * - CREATE → handleCreate() — hỗ trợ cả single payload (retry) và list payloads (approve batch)
 * - CANCEL → processCancel()
 * <p>
 * Với list payloads: xử lý từng item độc lập — item lỗi được log + skip,
 * status ERROR đã được PosStatusUpdateService publish trước khi rethrow.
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
        return "PosDoEvent";
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        if (record == null) return null;

        Long cid = record.getCompanyId();
        try {
            setTenant(cid);

            Map<String, Object> payload = record.getPayload();
            if (payload == null) {
                log.warn("---> PosDoHandler.process() ---> payload is null, skip");
                return null;
            }

            PosEventMessage message = getObjectMapper().convertValue(payload, PosEventMessage.class);
            String event = message.getEvent();

            int count = message.getPayloads() != null ? message.getPayloads().size() : 0;
            log.info("---> PosDoHandler.process() ---> event={}, traceId={}, count={}", event, message.getTraceId(), count);

            if (PosEventConstants.EVENT_CREATE.equals(event)) {
                handleCreate(message);
            } else if (PosEventConstants.EVENT_CANCEL.equals(event)) {
                getPosInvService().processCancel(message);
                // Hủy phiếu BOM (chạy độc lập)
                if (!message.getPayloads().isEmpty()) {
                    DoHeaderDTO cancelDto = message.getPayloads().get(0);
                    try {
                        getPosInvService().processBomCancel(message.getCompanyId(), message.getUserId(), cancelDto.getBillId());
                    } catch (Exception e) {
                        log.error("---> PosDoHandler.process() ---> [bom cancel] billId={} failed: {}", cancelDto.getBillId(), e.getMessage());
                    }
                }
            } else {
                log.warn("---> PosDoHandler.process() ---> Unknown event type: {}", event);
            }

        } catch (TenantNotFoundException e) {
            log.error("---> PosDoHandler.process() ---> Tenant not found cid={}: {}", cid, e.getMessage(), e);
        } catch (Exception e) {
            log.error("---> PosDoHandler.process() ---> Error: {}", e.getMessage(), e);
        }

        return null;
    }

    /**
     * Xử lý CREATE event.
     * - payloads != null → approve batch: iterate từng item, lỗi item nào thì skip tiếp tục
     * - payload đơn (list 1 phần tử) → retry single: xử lý như cũ
     */
    private void handleCreate(PosEventMessage message) {
        List<DoHeaderDTO> list = message.getPayloads();
        if (list == null || list.isEmpty()) {
            log.warn("---> PosDoHandler.handleCreate() ---> payloads null/rỗng, skip. traceId={}", message.getTraceId());
            return;
        }

        int success = 0, failed = 0;
        for (DoHeaderDTO dto : list) {
            // Luồng kho thường
            if (!PosEventConstants.INTEGRATION_STATUS_SUCCESS.equals(dto.getWarehouseStatus())) {
                try {
                    getPosInvService().processCreate(message.getCompanyId(), message.getUserId(), dto);
                    success++;
                } catch (Exception e) {
                    log.error("---> PosDoHandler.handleCreate() ---> [warehouse] billId={} failed: {}", dto.getBillId(), e.getMessage());
                    failed++;
                }
            }

            // Luồng BOM (chạy độc lập — warehouse lỗi không ngăn BOM)
            if (!PosEventConstants.INTEGRATION_STATUS_SUCCESS.equals(dto.getBomStatus())) {
                try {
                    getPosInvService().processBomCreate(message.getCompanyId(), message.getUserId(), dto);
                } catch (Exception e) {
                    log.error("---> PosDoHandler.handleCreate() ---> [bom] billId={} failed: {}", dto.getBillId(), e.getMessage());
                }
            }
        }
        if (list.size() > 1) {
            log.info("---> PosDoHandler.handleCreate() ---> batch done: success={}, failed={}, traceId={}", success, failed, message.getTraceId());
        }
    }

    private void setTenant(Long cid) throws TenantNotFoundException {
        StaticContextAccessor.getBean(TenantManager.class).setCurrentTenant(String.valueOf(cid));
    }
}
