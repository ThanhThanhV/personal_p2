/*
package com.xdp.inv.event;

import com.xdp.inv.observer.disruptor.DisruptorService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Slf4j
public abstract class AbstractTaskEvent implements RequestEvent {
    @Value("${nspace.notice:notice}")
    public String noticeTopic;

    @Autowired
    private DisruptorService disruptorService;

    protected void saveHistory(Map<String, Object> payload) {
        try {

        } catch (Exception ex) {
            log.error("save history error", ex);
        }
    }

}
*/
