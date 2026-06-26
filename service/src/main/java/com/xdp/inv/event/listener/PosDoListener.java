package com.xdp.inv.event.listener;

import com.xdp.inv.event.handler.PosDoHandler;
import com.xdp.kafka.handler.Handler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Kafka listener cho topic POS events (erp.pos.do.event).
 *
 * Consumer group: scm-inv — chỉ service này nhận với group này.
 * Đảm bảo scm-inv luôn nhận đủ message, kể cả sau khi restart
 * vì Kafka lưu offset theo từng consumer group.
 */
@Service
public class PosDoListener extends BaseListener {

    @Value("${nspace.sync-handler.topic-sync.pos.do:erp.pos.do.event}")
    private String topic;

    @Override
    protected String getTopic() {
        return topic;
    }

    @Override
    protected Handler<?> createHandler() {
        return new PosDoHandler();
    }
}
