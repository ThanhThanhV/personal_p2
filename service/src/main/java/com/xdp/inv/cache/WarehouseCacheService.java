package com.xdp.inv.cache;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.custom.WarehouseCustomRepo;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.TimeUnit;

@Service
public class WarehouseCacheService extends BaseCacheService<WarehouseDTO, Long> {

    final WarehouseRepo warehouseRepo;
    final WarehouseCustomRepo warehouseCustomRepo;

    public WarehouseCacheService(RedissonClient redissonClient, WarehouseRepo warehouseRepo, WarehouseCustomRepo warehouseCustomRepo) {
        super(redissonClient);
        this.warehouseRepo = warehouseRepo;
        this.warehouseCustomRepo = warehouseCustomRepo;
    }

    @Override
    protected String getCacheName() {
        return "SCM-INV:WAREHOUSE_CACHE:";
    }

    @Override
    protected List<WarehouseDTO> loadFromDbByIds(RequestContext context, Set<Long> ids) {
        return warehouseRepo.getByIds(context.getCompanyId(), ids).toList();
    }

    @Override
    protected List<WarehouseDTO> loadFromDbByCodes(RequestContext context, Set<String> codes) {
        return warehouseRepo.getByCodes(context.getCompanyId(), codes).toList();
    }

    @Override
    protected Long getId(WarehouseDTO record) {
        return record.getId();
    }

    @Override
    protected String getCode(WarehouseDTO record) {
        return record.getCode();
    }

    @Override
    protected Long getVersion(WarehouseDTO record) {
        return record.getVersion();
    }

    @Override
    protected Date getLastModified(WarehouseDTO record) {
        return record.getModifiedDate();
    }

    @Override
    protected Date getMaxLastModifiedDateInDB(RequestContext context) {
        return warehouseRepo.getMaxLastModifiedDate(context.getCompanyId());
    }

    public List<WarehouseDTO> getListBy(RequestContext context, WarehouseSearch search) {
        if (ObjectUtils.isEmpty(search)) return List.of();
        String payloadKey = getCacheName() + search.buildKey(context.getCompanyId());

        RMapCache<String, CacheEntry<List<WarehouseDTO>>> cache = searchCache(context);
        CacheEntry<List<WarehouseDTO>> entry = cache.get(payloadKey);

        if (ObjectUtils.isEmpty(entry) || isOutdated(context, entry)) {
            List<WarehouseDTO> dbData = warehouseCustomRepo.getListBy(context, search);
            Date modifiedDate = dbData.stream()
                    .map(this::getLastModified)
                    .filter(Objects::nonNull)
                    .max(Date::compareTo)
                    .orElse(new Date());

            cache.put(payloadKey, new CacheEntry<>(dbData, null, modifiedDate),
                    getTtl().toSeconds(), TimeUnit.SECONDS);
            dbData.forEach(i -> put(context, i));
            return dbData;
        }

        return entry.getData();
    }

}
