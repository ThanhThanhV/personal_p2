package com.xdp.inv.event;

import com.xdp.inv.service.SiteService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.SiteDTO;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Deprecated(forRemoval = true)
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
        String uid = data.getString("updateBy", payload.getString("uid", "system"));
        RequestContext context = RequestContext.of(cid, uid);

        SiteDTO siteDTO = data.mapTo(SiteDTO.class);

        log.info("---> SiteSync.process() ---> With Site ID: {}", siteDTO.getId());

        siteService.syncFromMasterData(context, siteDTO, !Boolean.TRUE.equals(payload.getBoolean("catalogComplete")));
    }
}
