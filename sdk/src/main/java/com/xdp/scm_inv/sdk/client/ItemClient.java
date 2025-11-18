package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedItemAPI;
import com.xdp.scm_inv.sdk.cache.BaseCacheService;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * ItemClient - Client để lấy thông tin Item với caching
 * - Ưu tiên lấy từ cache (Redis)
 * - Nếu không có trong cache thì gọi API và lưu vào cache
 * - Hỗ trợ multi-tenant theo companyId
 * - Có Bloom Filter để giảm cache miss
 * - Có distributed lock để tránh cache stampede
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ItemClient extends BaseCacheService<Long, ItemDTO> {
    @Autowired
    private SharedItemAPI sharedItemAPI;

    @Autowired
    RedissonClient redissonClient;

    @Override
    public RedissonClient getRedissonClient() {
        return redissonClient;
    }

    @Override
    public String getPrefix() {
        return "scm:inventory:item";
    }

    @Override
    protected List<ItemDTO> fetchByIds(RequestContext requestContext, Set<Long> ids) {
        List<ItemDTO> raws = sharedItemAPI.getByIds(requestContext.getCompanyId(), requestContext.getRequester(), ids);
        putCache(requestContext, raws);
        return raws;
    }

    @Override
    public List<ItemDTO> fetchByCode(RequestContext requestContext, Set codes) {
        List<ItemDTO> raws = sharedItemAPI.getByCodes(requestContext.getCompanyId(), requestContext.getRequester(), codes);
        putCache(requestContext, raws);
        return raws;
    }

    public List<ItemDTO> putCache(RequestContext requestContext, List<ItemDTO> items) {
        if(items==null || items.isEmpty()) {
            return new ArrayList<>();
        }
        items.forEach(raw -> {
            getCache().put(requestContext, raw.getId(), raw);
            getCacheCode().put(requestContext, raw.getCode(), raw.getId());
        });
        return items;
    }


    public List<ItemDTO> putCache(RequestContext requestContext, ItemDTO... items) {
        if(items==null || items.length==0) {
            return new ArrayList<>();
        }
        return putCache(requestContext,List.of(items));
    }

}

