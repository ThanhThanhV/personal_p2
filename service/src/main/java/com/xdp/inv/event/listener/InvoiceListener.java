package com.xdp.inv.event.listener;

import com.xdp.inv.event.handler.InvoiceHandler;
import com.xdp.kafka.handler.Handler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class InvoiceListener extends BaseListener {

    @Value("${nspace.sync-handler.topic-sync.inventory.invoice-allocation:scm-inv-service-sync-invoice-allocation}")
    private String topic;

    @Override
    protected String getTopic() {
        return topic;
    }

    @Override
    protected Handler<?> createHandler() {
        return new InvoiceHandler();
    }

}
