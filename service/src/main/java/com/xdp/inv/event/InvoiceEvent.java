/*
package com.xdp.inv.event;

import com.xdp.inv.service.SyncTransactionService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class InvoiceEvent extends AbstractHandler<Map<String, Object>> {

    private SyncTransactionService getSyncTransactionService() {
        return StaticContextAccessor.getBean(SyncTransactionService.class);
    }

    @Override
    public String getType() {
        return "PurchaseAllocation";
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        log.info("---> InvoiceEvent.process() ---> Init...");
        return getSyncTransactionService().processSync(record);
    }

}
*/
