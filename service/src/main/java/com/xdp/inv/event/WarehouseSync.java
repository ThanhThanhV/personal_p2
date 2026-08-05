package com.xdp.inv.event;

import com.xdp.inv.service.WarehouseService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class WarehouseSync implements MDSync {

    @Autowired
    WarehouseService warehouseService;

    @Override
    public String getEntity() {
        return "warehouse";
    }

    @Override
    public void process(JsonObject payload) {
        JsonObject data = payload.getJsonObject("data");
        if (ObjectUtils.isEmpty(data)) {
            return;
        }

        Long cid = data.getLong("companyId");
        String uid = data.getString("updateBy");
        RequestContext context = RequestContext.of(cid, uid);

        WarehouseDTO warehouseDTO = data.mapTo(WarehouseDTO.class);

        log.info("---> WarehouseSync.process() ---> With Warehouse ID: {}", warehouseDTO.getId());

        warehouseService.syncFromMasterData(context, warehouseDTO);
    }

}