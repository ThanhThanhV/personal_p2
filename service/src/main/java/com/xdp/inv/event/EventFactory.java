package com.xdp.inv.event;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class EventFactory {

    private final Map<String, RequestEvent> events;

    @Autowired
    public EventFactory(List<RequestEvent> taskEventList) {
        this.events = taskEventList.stream().collect(Collectors.toMap(RequestEvent::getType, g -> g));
    }


}
