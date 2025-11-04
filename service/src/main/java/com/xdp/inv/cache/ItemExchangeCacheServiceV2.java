package com.xdp.inv.cache;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class ItemExchangeCacheServiceV2 extends BaseCacheServiceV2<Long, ItemExchangeDTO> {

    final ItemExchangeRepo itemExchangeRepo;

    public ItemExchangeCacheServiceV2(RedissonClient redissonClient, ItemExchangeRepo itemExchangeRepo) {
        super(redissonClient);
        this.itemExchangeRepo = itemExchangeRepo;
    }

    @Override
    protected String getCacheName() {
        return "SCM-INV:ITEM_EXCHANGE_CACHE:";
    }

    @Override
    protected ItemExchangeDTO getFromDbById(RequestContext context, Long id) {
        return getFromDbByIds(context, List.of(id)).stream().findFirst().orElse(null);
    }

    @Override
    protected ItemExchangeDTO getFromDbByCode(RequestContext context, String code) {
        return getFromDbByCodes(context, List.of(code)).stream().findFirst().orElse(null);
    }

    @Override
    protected List<ItemExchangeDTO> getFromDbByIds(RequestContext context, List<Long> ids) {
        return Collections.emptyList();
    }

    @Override
    protected List<ItemExchangeDTO> getFromDbByCodes(RequestContext context, List<String> codes) {
        return Collections.emptyList();
    }

    @Override
    protected Date getMaxLastModifiedInDb(RequestContext context) {
        return itemExchangeRepo.getMaxLastModifiedDate(context.getCompanyId());
    }

    @Override
    protected Date getLastModified(ItemExchangeDTO dto) {
        return dto.getModifiedDate();
    }

    @Override
    protected Long getId(ItemExchangeDTO dto) {
        return dto.getId();
    }

    @Override
    protected String getCode(ItemExchangeDTO dto) {
        return null;
    }

    // ======================================================
    // ========== Public API để dùng ngoài service ==========
    // ======================================================

    public List<ItemExchangeDTO> getByItemIds(RequestContext context, Set<Long> itemIds) {
        return getListByItemIds(context, itemIds);
    }

    public List<ItemExchangeDTO> getListByItemIds(RequestContext context, Set<Long> itemIds) {
        if (ObjectUtils.isEmpty(itemIds)) return Collections.emptyList();

        String mapName = getMapName(context);
        RMapCache<String, CacheEntry<List<ItemExchangeDTO>>> cache = redissonClient.getMapCache(mapName);

        List<ItemExchangeDTO> result = new ArrayList<>();
        List<Long> missingIds = new ArrayList<>();

        for (Long itemId : itemIds) {
            String keyId = buildKey("ITEM_ID", itemId);
            CacheEntry<List<ItemExchangeDTO>> entry = cache.get(keyId);
            if (entry != null && !isOutdated(context, entry)) {
                result.addAll(entry.getData());
            } else if (mightExist(context, keyId)) {
                missingIds.add(itemId);
            } else {
                missingIds.add(itemId);
            }
        }

        if (!missingIds.isEmpty()) {
            // Lấy dữ liệu từ DB chỉ cho những item còn thiếu
            List<ItemExchangeDTO> dbData = itemExchangeRepo.getItemExchangeDTOByIds(context.getCompanyId(), new HashSet<>(missingIds)).toList();

            // Nhóm lại theo itemId vì 1 item có thể có nhiều ItemExchangeDTO
            Map<Long, List<ItemExchangeDTO>> grouped = dbData.stream()
                    .collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));

            // Ghi vào cache
            grouped.forEach((id, list) -> put(context, id, list));

            result.addAll(dbData);
        }

        return result;
    }

    private void put(RequestContext context, Long itemId, List<ItemExchangeDTO> list) {
        String key = buildKey("ITEM_ID", itemId);
        String mapName = getMapName(context);
        RMapCache<String, CacheEntry<List<ItemExchangeDTO>>> cache = redissonClient.getMapCache(mapName);
        CacheEntry<List<ItemExchangeDTO>> entry = new CacheEntry<>(list, new Date());
        cache.put(key, entry);
    }

}
