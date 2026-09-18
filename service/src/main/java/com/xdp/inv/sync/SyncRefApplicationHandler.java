/*
package com.xdp.inv.sync;

import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.tenant.TenantManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class SyncRefApplicationHandler extends AbstractHandler<Map<String, Object>> {
    private static final String type = "sync-ref";

    @Autowired
    private TenantManager tenantManager;


    @Override
    public String getType() {
        return type;
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        return null;
    }
}
*/
