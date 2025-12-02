package com.xdp.inv.event;

import com.xdp.kafka.KafkaDisruptor;
import com.xdp.kafka.handler.HandlerFactory;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class EventFactory {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Value("${nspace.application:scm-inv-service}")
    private String group;

    @Autowired
    MDEvent mdEvent;

    @PostConstruct
    public void init() {
        HandlerFactory mastarDataFactory = new HandlerFactory();
        mastarDataFactory.addHandlers(mdEvent);
        KafkaDisruptor.build("sync-to-app.scm-inv-service", bootstrapServers, group, mastarDataFactory);
    }

}
