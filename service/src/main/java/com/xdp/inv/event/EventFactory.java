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

    @Value("${spring.application:scm-inv-service}")
    private String group;

    @Value("${nspace.sync-handler.inventory.topic-sync-gr:scm-inv-service}")
    private String grTopic;

    @Autowired
    GREvent grEvent;

    @Autowired
    MDEvent mdEvent;

    @PostConstruct
    public void init() {
        HandlerFactory grFactory = new HandlerFactory();
        grFactory.addHandlers(grEvent);
        KafkaDisruptor.build(grTopic, bootstrapServers, group, grFactory);

        HandlerFactory mastarDataFactory = new HandlerFactory();
        mastarDataFactory.addHandlers(mdEvent);
        KafkaDisruptor.build("sync-to-app.scm-inv-service", bootstrapServers, group, mastarDataFactory);
    }

}
