package com.xdp.inv.event;

import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.service.CategoryService;
import com.xdp.lib.dto.RequestContext;
import io.vertx.core.json.JsonObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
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
        String updateBy = data.getString("updateBy");
        CategoryRequest categoryRequest = data.mapTo(CategoryRequest.class);
        RequestContext context = RequestContext.of(companyId, updateBy);
        categoryService.syncFromMasterData(context, categoryRequest);
    }
}