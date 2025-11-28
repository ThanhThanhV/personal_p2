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

    @Value("${nspace.sync-handler.group:scm-inv-service}")
    private String group;

    @Value("${nspace.sync-handler.inventory.topic-sync:scm-inv-service}")
    private String topic;

    @Autowired
    GREvent grEvent;

    @Autowired
    InvoiceEvent invoiceEvent;

    @Autowired
    MDEvent mdEvent;

    @PostConstruct
    public void init() {
        HandlerFactory factory = new HandlerFactory();
        factory.addHandlers(grEvent);
        factory.addHandlers(invoiceEvent);
        KafkaDisruptor.build(topic, bootstrapServers, group, factory);

        HandlerFactory mastarDataFactory = new HandlerFactory();
        mastarDataFactory.addHandlers(mdEvent);
        KafkaDisruptor.build("sync-to-app.scm-inv-service", bootstrapServers, group, mastarDataFactory);
    }

}
