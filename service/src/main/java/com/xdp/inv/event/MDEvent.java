package com.xdp.inv.event;

import com.xdp.inv.model.Item;
import com.xdp.inv.service.ItemService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.tenant.TenantManager;
import io.vertx.core.json.JsonObject;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Slf4j
public class MDEvent extends AbstractHandler<Map<String, Object>> {

    @Autowired
    List<MDSync> processors;

    private Map<String, MDSync> entityMapper = new ConcurrentHashMap<>();

    @Override
    public String getType() {
        return "sync-to-app";
    }

    @PostConstruct
    public void init() {
        processors.forEach(process->{
            entityMapper.put(process.getEntity(), process);
        });

    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        try {
            JsonObject payload = new JsonObject(record.getPayload());
            String entityName = payload.getString("entity");
            if (entityMapper.containsKey(entityName)) {
                entityMapper.get(entityName).process(payload);
            }
            return null;
        }catch (Exception ex){
            log.error("MDEvent process error", ex);
        }
        return null;
    }
}
