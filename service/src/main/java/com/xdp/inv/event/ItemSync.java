package com.xdp.inv.event;

import com.xdp.inv.dto.request.ItemSyncRequest;
import com.xdp.inv.service.ItemService;
import com.xdp.lib.dto.RequestContext;
import io.vertx.core.json.JsonObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class ItemSync implements MDSync {

    @Autowired
    ItemService itemService;

    @Override
    public String getEntity() {
        return "item";
    }

    @Override
    public void process(JsonObject payload) {
        JsonObject data = payload.getJsonObject("data");
        if (data == null || data.isEmpty())
            return;
        ItemSyncRequest itemSyncRequest = data.mapTo(ItemSyncRequest.class);
        RequestContext context = RequestContext.of(itemSyncRequest.getCompanyId(), itemSyncRequest.getUpdateBy());
        itemService.syncMdItem(context, itemSyncRequest);
    }
}