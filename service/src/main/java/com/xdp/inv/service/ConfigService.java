package com.xdp.inv.service;

import com.xdp.inv.repository.ConfigRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@Slf4j
public class ConfigService {

    private final static String ITEM_SITE = "item_site";

    @Autowired
    private ConfigRepo repo;

    public boolean isCompany(RequestContext context) {
        return repo
                .findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                        context.getCompanyId(), ITEM_SITE, ApplicationConstants.STATUS_ACTIVE
                )
                .map(cfg -> isCompany(cfg.getConfig()))
                .orElse(true);
    }

    public static boolean isCompany(Map<String, Object> config) {
        if (config == null) {
            return true;
        }

        Object type = config.get("type");
        if (type == null) {
            return true;
        }

        return "COMPANY".equalsIgnoreCase(type.toString());
    }

}