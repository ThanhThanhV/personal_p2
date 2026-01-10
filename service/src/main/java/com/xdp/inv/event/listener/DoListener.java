package com.xdp.inv.event.listener;

import com.xdp.inv.event.handler.DoHandler;
import com.xdp.kafka.handler.Handler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class DoListener extends BaseListener {

    @Value("${nspace.sync-handler.topic-sync.inventory.so:scm-inv-service-sync-so}")
    private String topic;

    @Override
    protected String getTopic() {
        return topic;
    }

    @Override
    protected Handler<?> createHandler() {
        return new DoHandler();
    }

}
