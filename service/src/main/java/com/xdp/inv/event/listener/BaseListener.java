package com.xdp.inv.event.listener;

import com.xdp.kafka.KafkaDisruptor;
import com.xdp.kafka.handler.Handler;
import com.xdp.kafka.handler.HandlerFactory;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;

@Slf4j
public abstract class BaseListener {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Value("${nspace.application}")
    private String group;

    protected abstract String getTopic();

    protected abstract Handler<?> createHandler();

    @PostConstruct
    public void load() {
        try {
            String topic = getTopic();
            HandlerFactory factory = new HandlerFactory();
            factory.addHandlers(createHandler());
            KafkaDisruptor.build(topic, bootstrapServers, group, factory);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }
    }

}