package com.xdp.inv.cache;

import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Service
public class ItemCacheService extends BaseCacheAdvancedService<ItemDTO, Long> {

    public ItemCacheService(RedissonClient redissonClient) {
        super(redissonClient);
    }

    @Override
    protected String getCachePrefix() {
        return "scm-inv:item"; // prefix cho Redis key
    }

    @Override
    protected Long getKey(ItemDTO value) {
        return value.getId();
    }

    @Override
    protected String getCode(ItemDTO value) {
        return value.getCode();
    }

    @Override
    protected Long getVersion(ItemDTO value) {
        return value.getVersion();
    }

    @Override
    protected List<ItemDTO> loadFromDB(Long companyId, Collection<Long> ids) {
        return new ArrayList<>();
    }

    @Override
    protected List<ItemDTO> loadFromDBByCodes(Long companyId, Collection<String> codes) {
        return new ArrayList<>();
    }

}