package com.xdp.inv.event.listener;

import com.xdp.inv.event.handler.ErpGLHandler;
import com.xdp.kafka.handler.Handler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ErpGLListener extends BaseListener {

    @Value("${nspace.sync-handler.topic-sync.inventory.gl:scm-inv-service-sync-gl}")
    private String topic;

    @Override
    protected String getTopic() {
        return topic;
    }

    @Override
    protected Handler<?> createHandler() {
        return new ErpGLHandler();
    }

}
