package com.xdp.inv.event;

import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.service.CategoryService;
import com.xdp.inv.service.ItemService;
import com.xdp.lib.dto.RequestContext;
import io.vertx.core.json.JsonObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
@Deprecated(forRemoval = true)
public class CategorySync implements MDSync {

    @Autowired
    CategoryService categoryService;

    @Override
    public String getEntity() {
        return "scm_category";
    }

    @Override
    public void process(JsonObject payload) {
        JsonObject data = payload.getJsonObject("data");
        if (data == null || data.isEmpty())
            return;
        Long companyId = data.getLong("companyId");
        String updateBy = data.getString("updateBy", payload.getString("uid", "system"));
        Set<String> providedFields = data.fieldNames();
        CategoryRequest categoryRequest = data.mapTo(CategoryRequest.class);
        // CategoryRequest defaults status to ACTIVE for normal API creation. For a
        // partial MD sync, an omitted status must remain omitted instead of
        // accidentally reactivating the local record.
        if (!data.containsKey("status")) {
            categoryRequest.setStatus(null);
        }
        RequestContext context = RequestContext.of(companyId, updateBy);
        List<Map<String, Object>> definitions = data.getJsonArray("attributes") == null ? null
                : data.getJsonArray("attributes").stream().map(value -> JsonObject.mapFrom(value).getMap()).toList();
        boolean complete = Boolean.TRUE.equals(payload.getBoolean("catalogComplete"));
        ItemService.receiveMasterData(complete,
                () -> categoryService.syncFromMasterData(context, categoryRequest, providedFields, definitions, !complete));
    }
}
