package com.xdp.inv.event;

import com.xdp.inv.service.WarehouseService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.WarehouseDTO;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Deprecated(forRemoval = true)
public class WarehouseSync implements MDSync {

    private final WarehouseService warehouseService;

    @Override
    public String getEntity() {
        return "warehouse";
    }

    @Override
    public void process(JsonObject payload) {
        JsonObject data = payload.getJsonObject("data");
        if (data == null || data.isEmpty()) {
            return;
        }

        WarehouseDTO warehouseDTO = data.mapTo(WarehouseDTO.class);
        RequestContext context = RequestContext.of(
                warehouseDTO.getCompanyId(),
                warehouseDTO.getUpdateBy()
        );
        warehouseService.syncFromMasterData(context, warehouseDTO);
    }
}
