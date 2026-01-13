package com.xdp.inv.event;

import com.xdp.inv.service.SiteService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import io.vertx.core.json.JsonObject;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class SiteSync implements MDSync {

    @Autowired
    SiteService siteService;

    @Override
    public String getEntity() {
        return "site";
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

        SiteDTO siteDTO = data.mapTo(SiteDTO.class);

        siteService.syncFromMasterData(context, siteDTO);
    }
}