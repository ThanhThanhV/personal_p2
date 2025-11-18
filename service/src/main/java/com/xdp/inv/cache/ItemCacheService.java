package com.xdp.inv.cache;

import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemCacheService extends BaseCacheServiceV2<Long, ItemDTO> {

    final ItemRepo itemRepo;
    final ItemExchangeCacheServiceV2 itemExchangeCacheService;
    private final ItemClient itemClient;
    private final ItemExchangeRepo itemExchangeRepo;

    public ItemCacheService(RedissonClient redissonClient, ItemRepo itemRepo, ItemExchangeCacheServiceV2 itemExchangeCacheService, ItemClient itemClient, ItemExchangeRepo itemExchangeRepo) {
        super(redissonClient);
        this.itemRepo = itemRepo;
        this.itemExchangeCacheService = itemExchangeCacheService;
        this.itemClient = itemClient;
        this.itemExchangeRepo = itemExchangeRepo;
    }

    @Override
    protected String getCacheName() {
        return "SCM-INV:ITEM_CACHE:";
    }

    @Override
    protected ItemDTO getFromDbById(RequestContext context, Long id) {
        return getFromDbByIds(context, List.of(id)).stream().findFirst().orElse(null);
    }

    @Override
    protected ItemDTO getFromDbByCode(RequestContext context, String code) {
        return getFromDbByCodes(context, List.of(code)).stream().findFirst().orElse(null);
    }

    @Override
    protected List<ItemDTO> getFromDbByIds(RequestContext context, List<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) return Collections.emptyList();
        Map<Long, List<ItemExchangeDTO>> itemExchangeDTOByMap = itemExchangeCacheService
                .getListByIds(context, ids)
                .stream()
                .collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));

        return itemRepo.getItemDTOByIds(context.getCompanyId(), new HashSet<>(ids))
                .peek(dto -> dto.setExchanges(itemExchangeDTOByMap.get(dto.getId())))
                .toList();
    }

    @Override
    protected List<ItemDTO> getFromDbByCodes(RequestContext context, List<String> codes) {
        if (ObjectUtils.isEmpty(codes)) return Collections.emptyList();

        Map<Long, List<ItemExchangeDTO>> itemExchangeDTOByMap = itemExchangeCacheService
                .getListByCodes(context, codes)
                .stream()
                .collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));

        return itemRepo.getItemDTOByCodes(context.getCompanyId(), new HashSet<>(codes))
                .peek(dto -> dto.setExchanges(itemExchangeDTOByMap.get(dto.getId())))
                .toList();
    }

    @Override
    protected Date getMaxLastModifiedInDb(RequestContext context) {
        return itemRepo.getMaxLastModifiedDate(context.getCompanyId());
    }

    @Override
    protected Date getLastModified(ItemDTO dto) {
        return dto.getModifiedDate();
    }

    @Override
    protected Long getId(ItemDTO dto) {
        return dto.getId();
    }

    @Override
    protected String getCode(ItemDTO dto) {
        return dto.getCode();
    }

    // ======================================================
    // ========== Public API để dùng ngoài service ==========
    // ======================================================

    public List<ItemDTO> getByIds(RequestContext context, Set<Long> ids) {
        return getListByIds(context, new ArrayList<>(ids));
    }

    public List<ItemDTO> getByCodes(RequestContext context, Set<String> codes) {
        return getListByCodes(context, new ArrayList<>(codes));
    }

    @Transactional(readOnly = true)
    public List<ItemDTO> getListByIds(RequestContext context, Set<Long> ids) {
        if(ids == null || ids.isEmpty())
            return Collections.emptyList();
        List<ItemDTO> results=new ArrayList<>();
        Map<Long,ItemDTO> cached= itemClient.getCacheByIds(context,ids);
        if (cached != null && !cached.isEmpty()) {
            results.addAll(cached.values());
            ids.removeAll(cached.keySet());
        }
        if(ids.isEmpty()){
            return results;
        }
        Map<Long,List<ItemExchangeDTO>> dbData = itemExchangeRepo.getItemExchangeDTOByIds(context.getCompanyId(), new HashSet<>(ids)).collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));
        List<ItemDTO> miss=itemRepo.getItemDTOByIds(context.getCompanyId(), new HashSet<>(ids)).map(
                item -> {
                    List<ItemExchangeDTO> exchanges = dbData.getOrDefault(item.getId(), Collections.emptyList());
                    item.setExchanges(exchanges);
                    return item;
                }
        ).toList();
        itemClient.putCache(context,miss);
        results.addAll(miss);
        return results;
    }


    @Transactional(readOnly = true)
    public Map<Long, ItemDTO> getMapDTOByIds(RequestContext context, Set<Long> ids) {
        List<ItemDTO> list = getListByIds(context, ids);
        return list.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(ItemDTO::getId, Function.identity(), (a, b) -> a));
    }

    public void invalidateCache(RequestContext context, Long itemId) {
        String mapName = getMapName(context);
        RMapCache<String, CacheEntry<ItemDTO>> cache = redissonClient.getMapCache(mapName);

        // Xóa cache theo item
        String key = buildKey("ITEM_ID", itemId);
        cache.remove(key);

        String idKey = buildKey("ID", itemId);
        cache.remove(idKey);

        // Xóa cache tổng (all_items)
        cache.remove("ALL_ITEMS");
    }

}
