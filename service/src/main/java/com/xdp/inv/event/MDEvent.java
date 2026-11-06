package com.xdp.inv.event;

import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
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
@Deprecated(forRemoval = true)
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
            JsonObject payload = new JsonObject(record.getPayload()).copy();
            String entityName = payload.getString("entity");
            JsonObject data = payload.getJsonObject("data");
            if (data != null && entityMapper.containsKey(entityName)) {
                Long companyId = data.getLong("companyId");
                if (record.getCompanyId() == null || companyId != null && !record.getCompanyId().equals(companyId)) {
                    throw new IllegalArgumentException("Catalog sync tenant mismatch");
                }
                data.put("companyId", record.getCompanyId());
            }
            if ("warehouse_location".equals(entityName)) {
                WarehouseLocationDTO row = payload.getJsonObject("data").mapTo(WarehouseLocationDTO.class);
                if (!record.getCompanyId().equals(row.getCompanyId())) throw new IllegalArgumentException("Location sync tenant mismatch");
                StaticContextAccessor.getBean(WarehouseLocationService.class).syncFromMasterData(
                        RequestContext.of(record.getCompanyId(), data.getString("updateBy", payload.getString("uid", "system"))), row);
            } else if (entityMapper.containsKey(entityName)) {
                entityMapper.get(entityName).process(payload);
            }
            return null;
        }catch (Exception ex){
            throw new IllegalStateException("Cannot synchronize master data", ex);
        }
    }
}
