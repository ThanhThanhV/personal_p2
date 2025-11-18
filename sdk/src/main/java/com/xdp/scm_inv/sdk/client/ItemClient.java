package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedItemAPI;
import com.xdp.scm_inv.sdk.cache.ReferCacheService;
import com.xdp.scm_inv.sdk.cache.ReferIndex;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class ItemClient extends ReferCacheService<Long, ItemDTO> {

    @Autowired
    private SharedItemAPI sharedItemAPI;

    @Override
    public String getPrefix() {
        return "scm:inventory:item";
    }

    @Override
    protected void registerIndexes() {
        // Register code index
        registerIndex(new ReferIndex<>(
                "code",
                ItemDTO::getCode,
                this::fetchByCode
        ));
        registerIndex(new ReferIndex<>(
                "sku",
                ItemDTO::getSku,
                this::fetchByCode
        ));

    }


    @Override
    protected List<ItemDTO> fetchByIds(RequestContext requestContext, Set<Long> ids) {
        return sharedItemAPI.getByIds(requestContext.getCompanyId(), requestContext.getRequester(), ids);
    }

    public Map<String, ItemDTO> getCacheByCodes(RequestContext requestContext, Set<String> codes) {
        return getMapIndex(requestContext, "code", codes);
    }

    public List<ItemDTO> getByCode(RequestContext requestContext, Set<String> codes) {
        return getByIndex(requestContext, "code", codes);
    }

    public List<ItemDTO> getBySku(RequestContext requestContext, Set<String> skus) {
        return getByIndex(requestContext, "sku", skus);
    }


    protected List<ItemDTO> fetchByCode(RequestContext requestContext, Set<String> codes) {
        return sharedItemAPI.getByCodes(requestContext.getCompanyId(), requestContext.getRequester(), codes);
    }

}

