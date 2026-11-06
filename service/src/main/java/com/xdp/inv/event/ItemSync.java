package com.xdp.inv.event;

import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.inv.service.ItemService;
import com.xdp.lib.dto.RequestContext;
import io.vertx.core.json.JsonObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

@Component
@Deprecated(forRemoval = true)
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
        Set<String> providedFields = new HashSet<>(data.fieldNames());
        ItemSyncRequest itemSyncRequest = data.mapTo(ItemSyncRequest.class);
        RequestContext context = RequestContext.of(itemSyncRequest.getCompanyId(),
                Objects.toString(itemSyncRequest.getUpdateBy(), payload.getString("uid", "system")));
        String snapshot = payload.getString("catalogSnapshot");
        ItemService.receiveMasterData(snapshot != null,
                () -> itemService.syncMdItem(context, itemSyncRequest, providedFields, snapshot));
    }
}
