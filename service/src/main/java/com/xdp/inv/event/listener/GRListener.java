package com.xdp.inv.event.listener;

import com.xdp.inv.event.handler.GrHandler;
import com.xdp.kafka.handler.Handler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class GRListener extends BaseListener {

    @Value("${nspace.sync-handler.topic-sync.inventory.gr:scm-inv-service-sync-gr}")
    private String topic;

    @Override
    protected String getTopic() {
        return topic;
    }

    @Override
    protected Handler<?> createHandler() {
        return new GrHandler();
    }

}
